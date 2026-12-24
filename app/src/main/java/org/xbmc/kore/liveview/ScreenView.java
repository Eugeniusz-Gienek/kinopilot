/*
 * Copyright 2026 Eugeniusz-Gienek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.xbmc.kore.liveview;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.InputType;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import org.xbmc.kore.utils.UIUtils;

/**
 * Kodi's screen, used like a laptop's touchpad: a finger moves the pointer, a tap clicks, two fingers tapped
 * right-click, two fingers up or down scroll, a double tap held drags, pinching zooms (around the pointer, the
 * view following it). Typing goes to Kodi as keys.
 */
public final class ScreenView extends View {
    interface Input {
        void pointer(int buttons, int x, int y);

        void key(boolean down, int keysym);
    }

    static final int LEFT = 1, RIGHT = 4, WHEEL_UP = 8, WHEEL_DOWN = 16;
    private static final float MAX_ZOOM = 8f;
    private static final long TAP_MS = 250, DOUBLE_TAP_MS = 300;
    private static final int UNDECIDED = 0, SCROLL = 1, PINCH = 2;

    private Input input;
    private volatile Bitmap bitmap;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint cursorFill = new Paint(Paint.ANTI_ALIAS_FLAG), cursorLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cursor = new Path();
    private final float density, slop, scrollStep, margin;

    // What's shown: the screen scaled to fit, times zoom, its top left corner at offX/offY
    private float zoom = 1f, offX, offY;
    // The pointer, in Kodi's screen pixels
    private float cx = -1, cy = -1;
    private int buttons, sentX = -1, sentY = -1, sentButtons = -1;

    // The gesture under way
    private int fingers;
    private boolean moved, dragging, twoDecided;
    private int twoMode;
    private float downX, downY, lastX, lastY;
    private long downTime, lastMoveTime, twoDownTime;
    private float startSpan, startZoom, startMidX, startMidY, lastMidY, scrollLeft;
    private long lastTapTime;
    private float lastTapX, lastTapY;

    public ScreenView(Context context) {
        this(context, null);
    }

    public ScreenView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        scrollStep = 28 * density;
        margin = 48 * density;
        setBackgroundColor(Color.BLACK);
        setFocusable(true);
        setFocusableInTouchMode(true);
        cursorFill.setColor(Color.WHITE);
        cursorLine.setColor(Color.BLACK);
        cursorLine.setStyle(Paint.Style.STROKE);
        cursorLine.setStrokeWidth(1.5f * density);
        cursorLine.setStrokeJoin(Paint.Join.ROUND);
        float d = density;
        cursor.moveTo(0, 0);
        cursor.lineTo(0, 17 * d);
        cursor.lineTo(4.5f * d, 13 * d);
        cursor.lineTo(7.5f * d, 19.5f * d);
        cursor.lineTo(10 * d, 18.5f * d);
        cursor.lineTo(7 * d, 12 * d);
        cursor.lineTo(12.5f * d, 12 * d);
        cursor.close();
    }

    void setInput(Input input) {
        this.input = input;
    }

    // ---- The picture (sizes and updates come from the VNC client's thread)

    /** Kodi's screen is this size now: a new picture, all black until the update that follows */
    void resized(int w, int h) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
        b.setHasAlpha(false);
        b.eraseColor(Color.BLACK);
        bitmap = b;
        post(() -> {
            if (cx < 0 || cx >= w || cy < 0 || cy >= h) {
                cx = w / 2f;
                cy = h / 2f;
            }
            place();
            invalidate();
        });
    }

    /** That part of Kodi's screen changed */
    void updated(Framebuffer fb, int x, int y, int w, int h) {
        Bitmap b = bitmap;
        if (b == null || b.getWidth() != fb.width() || b.getHeight() != fb.height()) return;
        b.setPixels(fb.pixels(), y * fb.width() + x, fb.width(), x, y, w, h);
        postInvalidateOnAnimation();
    }

    /** Nothing to show (not connected) */
    void clear() {
        bitmap = null;
        invalidate();
    }

    boolean hasPicture() {
        return bitmap != null;
    }

    /** Back to the whole screen */
    void fit() {
        zoom = 1f;
        place();
        invalidate();
    }

    float zoom() {
        return zoom;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        place();
    }

    private float baseScale(Bitmap b) {
        if (getWidth() == 0 || getHeight() == 0) return 1f;
        return Math.min(getWidth() / (float) b.getWidth(), getHeight() / (float) b.getHeight());
    }

    /** Keeps the picture on screen (centred where it's smaller) and the pointer in view */
    private void place() {
        Bitmap b = bitmap;
        if (b == null) return;
        float s = baseScale(b) * zoom;
        float vx = offX + cx * s, vy = offY + cy * s;
        float m = Math.min(margin, Math.min(getWidth(), getHeight()) / 4f);
        if (vx < m) offX += m - vx;
        else if (vx > getWidth() - m) offX -= vx - (getWidth() - m);
        if (vy < m) offY += m - vy;
        else if (vy > getHeight() - m) offY -= vy - (getHeight() - m);
        float dw = b.getWidth() * s, dh = b.getHeight() * s;
        offX = dw <= getWidth() ? (getWidth() - dw) / 2f : Math.max(getWidth() - dw, Math.min(0, offX));
        offY = dh <= getHeight() ? (getHeight() - dh) / 2f : Math.max(getHeight() - dh, Math.min(0, offY));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Bitmap b = bitmap;
        if (b == null) return;
        float s = baseScale(b) * zoom;
        canvas.save();
        canvas.translate(offX, offY);
        canvas.scale(s, s);
        canvas.drawBitmap(b, 0, 0, bitmapPaint);
        canvas.restore();
        canvas.save();
        canvas.translate(offX + cx * s, offY + cy * s);
        canvas.drawPath(cursor, cursorFill);
        canvas.drawPath(cursor, cursorLine);
        canvas.restore();
    }

    // ---- Touchpad

    private void send() {
        Bitmap b = bitmap;
        if (input == null || b == null) return;
        int x = Math.round(Math.max(0, Math.min(b.getWidth() - 1, cx)));
        int y = Math.round(Math.max(0, Math.min(b.getHeight() - 1, cy)));
        if (x == sentX && y == sentY && buttons == sentButtons) return;
        sentX = x;
        sentY = y;
        sentButtons = buttons;
        input.pointer(buttons, x, y);
    }

    private void click(int button) {
        buttons |= button;
        send();
        buttons &= ~button;
        send();
    }

    /** The finger moved this far (view pixels) in that time: the pointer goes further the faster it moves */
    private void moveBy(float dx, float dy, long ms) {
        Bitmap b = bitmap;
        if (b == null) return;
        float speed = (float) Math.hypot(dx, dy) / Math.max(1, ms) / density;
        float gain = 1f + Math.max(0f, Math.min(2.5f, (speed - 0.25f) * 2.5f));
        float s = baseScale(b) * (float) Math.sqrt(zoom);
        cx = Math.max(0, Math.min(b.getWidth() - 1, cx + dx * gain / s));
        cy = Math.max(0, Math.min(b.getHeight() - 1, cy + dy * gain / s));
        send();
        place();
        invalidate();
    }

    private void zoomTo(float z) {
        Bitmap b = bitmap;
        if (b == null) return;
        z = Math.max(1f, Math.min(MAX_ZOOM, z));
        float s0 = baseScale(b) * zoom, s1 = baseScale(b) * z;
        // Around the pointer: it stays where it is on the glass
        offX = offX + cx * s0 - cx * s1;
        offY = offY + cy * s0 - cy * s1;
        zoom = z;
        place();
        invalidate();
    }

    private static float span(MotionEvent e) {
        return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (bitmap == null) return false;
        long t = e.getEventTime();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                requestFocus();
                fingers = 1;
                moved = false;
                twoMode = UNDECIDED;
                twoDecided = false;
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                downTime = lastMoveTime = t;
                // A second tap, held: drag (let go at once, it's a double click)
                if (t - lastTapTime < DOUBLE_TAP_MS
                    && Math.hypot(downX - lastTapX, downY - lastTapY) < 4 * slop) {
                    dragging = true;
                    buttons |= LEFT;
                    send();
                }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                fingers = Math.max(fingers, e.getPointerCount());
                if (e.getPointerCount() == 2) {
                    twoDownTime = t;
                    startSpan = Math.max(1, span(e));
                    startZoom = zoom;
                    startMidX = (e.getX(0) + e.getX(1)) / 2;
                    startMidY = lastMidY = (e.getY(0) + e.getY(1)) / 2;
                    scrollLeft = 0;
                    twoMode = UNDECIDED;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (fingers == 1) {
                    float x = e.getX(), y = e.getY();
                    if (!moved && Math.hypot(x - downX, y - downY) > slop) {
                        moved = true;
                        lastX = x;
                        lastY = y;
                        lastMoveTime = t;
                    }
                    if (moved) {
                        moveBy(x - lastX, y - lastY, t - lastMoveTime);
                        lastX = x;
                        lastY = y;
                        lastMoveTime = t;
                    }
                } else if (e.getPointerCount() >= 2) {
                    float sp = span(e);
                    float midX = (e.getX(0) + e.getX(1)) / 2, midY = (e.getY(0) + e.getY(1)) / 2;
                    if (twoMode == UNDECIDED) {
                        if (Math.abs(sp - startSpan) > 2 * slop) twoMode = PINCH;
                        else if (Math.hypot(midX - startMidX, midY - startMidY) > slop) {
                            twoMode = SCROLL;
                            lastMidY = midY;
                        }
                    }
                    if (twoMode == PINCH) {
                        zoomTo(startZoom * sp / startSpan);
                    } else if (twoMode == SCROLL) {
                        // Like a phone's lists: fingers up shows what's below
                        scrollLeft += midY - lastMidY;
                        lastMidY = midY;
                        while (scrollLeft <= -scrollStep) {
                            click(WHEEL_DOWN);
                            scrollLeft += scrollStep;
                        }
                        while (scrollLeft >= scrollStep) {
                            click(WHEEL_UP);
                            scrollLeft -= scrollStep;
                        }
                    }
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerCount() == 2 && !twoDecided) {
                    twoDecided = true;
                    if (twoMode == UNDECIDED && t - twoDownTime < 2 * TAP_MS) {
                        click(RIGHT);
                        UIUtils.haptic(this, HapticFeedbackConstants.CONTEXT_CLICK);
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    dragging = false;
                    buttons &= ~LEFT;
                    send();
                    lastTapTime = 0;
                } else if (fingers == 1 && !moved && t - downTime < TAP_MS) {
                    click(LEFT);
                    lastTapTime = t;
                    lastTapX = e.getX();
                    lastTapY = e.getY();
                } else {
                    lastTapTime = 0;
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (buttons != 0) {
                    buttons = 0;
                    send();
                }
                return true;
            default:
                return true;
        }
    }

    // ---- Keys

    private void tap(int keysym) {
        if (input == null) return;
        input.key(true, keysym);
        input.key(false, keysym);
    }

    void typeKey(int keysym) {
        tap(keysym);
    }

    private void type(CharSequence text) {
        String s = text.toString();
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            tap(Keysyms.ofChar(c));
            i += Character.charCount(c);
        }
    }

    /** A key from the keyboard (or a soft keyboard's key event): false when it's not one to send */
    private boolean key(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_VOLUME_UP
            || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE) return false;
        if (input == null) return false;
        if (e.getAction() == KeyEvent.ACTION_MULTIPLE) {
            if (e.getCharacters() != null) type(e.getCharacters());
            return true;
        }
        int sym = Keysyms.ofKeyCode(code);
        if (sym == 0) {
            int ch = e.getUnicodeChar(e.getMetaState());
            if (ch <= 0) return false;
            sym = Keysyms.ofChar(ch);
        }
        input.key(e.getAction() == KeyEvent.ACTION_DOWN, sym);
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return key(event) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return key(event) || super.onKeyUp(keyCode, event);
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
        return key(event) || super.onKeyMultiple(keyCode, repeatCount, event);
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo out) {
        // As a password field: keyboards type letters straight away, no suggestions or words held back
        out.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        out.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN
                         | EditorInfo.IME_ACTION_NONE;
        return new Keyboard();
    }

    /** The soft keyboard: what it types, as keys */
    private final class Keyboard extends BaseInputConnection {
        /** What a keyboard that holds words back has typed so far (already sent) */
        private String composing = "";

        Keyboard() {
            super(ScreenView.this, false);
        }

        private void composeTo(String text) {
            int same = 0;
            while (same < composing.length() && same < text.length() && composing.charAt(same) == text.charAt(same))
                same++;
            for (int i = composing.codePointCount(same, composing.length()); i > 0; i--) tap(Keysyms.BACKSPACE);
            type(text.substring(same));
            composing = text;
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            composeTo(text.toString());
            composing = "";
            return true;
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            composeTo(text.toString());
            return true;
        }

        @Override
        public boolean finishComposingText() {
            composing = "";
            return true;
        }

        @Override
        public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            for (int i = 0; i < beforeLength; i++) tap(Keysyms.BACKSPACE);
            for (int i = 0; i < afterLength; i++) tap(Keysyms.DELETE);
            return true;
        }

        @Override
        public boolean sendKeyEvent(KeyEvent event) {
            key(event);
            return true;
        }

        @Override
        public boolean performEditorAction(int actionCode) {
            tap(Keysyms.RETURN);
            return true;
        }
    }
}
