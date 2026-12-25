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
package org.xbmc.kore.player;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Fingers on the picture: one tap, a double tap on a half (and each further tap), holding, dragging up or down, and two
 * fingers that zoom and move. The system's own zoom detector isn't used, because it wants the fingers far apart.
 */
final class Touches implements View.OnTouchListener {
    private static final long TAP_MS = 280, HOLD_MS = 450;

    interface Does {
        void tap();

        /** The second tap in a row on that half counts 1, the third 2 and so on */
        void jump(boolean ahead, int times);

        void hold(boolean on);

        void pinchStarts();

        /** That much further apart around this point, which moved, too */
        void pinch(float factor, float x, float y, float dx, float dy);

        void pinchEnds();

        /** One finger moves the picture inside its frame instead of dragging all of it */
        boolean movable();

        void move(float dx, float dy);

        /** Down, or up (less than 0) */
        void drag(float down);

        /** 0: it was something else after all */
        void drop(float down);
    }

    private final Does does;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int slop;
    private int taps;
    private long lastTap;
    private boolean lastAhead, held, moved, dragging, moving;
    private float downX, downY, lastX, lastY;
    /** On the screen: while it's dragged, the view moves along, and everything measured in it would, too */
    private float downRawY;
    /** Two fingers have been there: no tap and no drag comes out of it anymore */
    private boolean two, pinching;
    private float span, middleX, middleY;

    Touches(Does does) {
        this.does = does;
    }

    private final Runnable single = () -> {
        taps = 0;
        tapOnce();
    };

    private void tapOnce() {
        does.tap();
    }

    private final Runnable holding = this::holdNow;

    private void holdNow() {
        held = true;
        does.hold(true);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View v, MotionEvent e) {
        float dx = e.getX() - downX, dy = e.getY() - downY;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                downRawY = e.getRawY();
                held = moved = dragging = moving = two = pinching = false;
                // Asked each time: it's another number of pixels in 4K
                slop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
                main.postDelayed(holding, HOLD_MS);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (held) break;
                two = true;
                main.removeCallbacks(holding);
                if (dragging) end(0);
                measure(e, -1);
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (two) measure(e, e.getActionIndex());
                break;
            case MotionEvent.ACTION_MOVE:
                if (held) break;
                if (two) {
                    if (e.getPointerCount() > 1) pinched(e);
                    break;
                }
                if (!moved && Math.hypot(dx, dy) > slop * 1.5) {
                    moved = true;
                    main.removeCallbacks(holding);
                    moving = does.movable();
                    // From the very top it's the system's own gesture
                    dragging = !moving && Math.abs(dy) > Math.abs(dx) && downY > v.getHeight() * 0.08f;
                    lastX = e.getX();
                    lastY = e.getY();
                }
                if (dragging) does.drag(e.getRawY() - downRawY);
                if (moving) does.move(e.getX() - lastX, e.getY() - lastY);
                lastX = e.getX();
                lastY = e.getY();
                break;
            case MotionEvent.ACTION_UP:
                main.removeCallbacks(holding);
                if (held) does.hold(false);
                else if (two) pinchDone();
                else if (dragging) end(e.getRawY() - downRawY);
                else if (!moved) tapped(e.getX() > v.getWidth() / 2f);
                break;
            case MotionEvent.ACTION_CANCEL:
                main.removeCallbacks(holding);
                if (held) does.hold(false);
                if (two) pinchDone();
                if (dragging) end(0);
                break;
            default:
        }
        return true;
    }

    /** Where the fingers are now (but the one that's leaving): what counts is how it changes from here */
    private void measure(MotionEvent e, int without) {
        int count = 0;
        float x = 0, y = 0;
        for (int n = 0; n < e.getPointerCount(); n++) {
            if (n == without) continue;
            x += e.getX(n);
            y += e.getY(n);
            count++;
        }
        middleX = x / count;
        middleY = y / count;
        float apart = 0;
        for (int n = 0; n < e.getPointerCount(); n++)
            if (n != without) apart += (float) Math.hypot(e.getX(n) - middleX, e.getY(n) - middleY);
        // On average from their middle, times two: between two fingers it's the distance
        span = Math.max(1, 2 * apart / count);
    }

    private void pinched(MotionEvent e) {
        float wasSpan = span, wasX = middleX, wasY = middleY;
        measure(e, -1);
        if (!pinching) {
            if (Math.abs(span - wasSpan) < slop && Math.hypot(middleX - wasX, middleY - wasY) < slop) {
                // Not yet: still counted from where they came down
                span = wasSpan;
                middleX = wasX;
                middleY = wasY;
                return;
            }
            pinching = true;
            does.pinchStarts();
            return;
        }
        does.pinch(span / wasSpan, middleX, middleY, middleX - wasX, middleY - wasY);
    }

    private void pinchDone() {
        if (pinching) does.pinchEnds();
        pinching = false;
    }

    private void end(float down) {
        dragging = false;
        does.drop(down);
    }

    private void tapped(boolean ahead) {
        long now = SystemClock.uptimeMillis();
        // Once jumping, there's more time for the next tap
        boolean more = taps > 0 && now - lastTap < (taps > 1 ? 2 * TAP_MS : TAP_MS) && ahead == lastAhead;
        taps = more ? taps + 1 : 1;
        lastTap = now;
        lastAhead = ahead;
        main.removeCallbacks(single);
        if (taps == 1) main.postDelayed(single, TAP_MS);
        else does.jump(ahead, taps - 1);
    }

    void forget() {
        main.removeCallbacksAndMessages(null);
    }
}
