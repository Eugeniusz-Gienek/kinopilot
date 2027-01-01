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
package org.xbmc.kore.touchpad;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.Collections;

/** The pad itself: it only passes on what the fingers do */
public final class PadView extends View {
    private final float density;
    @Nullable private Gestures gestures;

    public PadView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
    }

    void setGestures(Gestures gestures) {
        this.gestures = gestures;
    }

    float widthDp() {
        return Math.max(1, getWidth() / density);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // A swipe that begins at the edge belongs to the pad. Android only allows so much of it, and takes the lowest part
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, getWidth(), getHeight())));
    }

    private final Runnable rolls = new Runnable() {
        @Override
        public void run() {
            if (gestures == null || !gestures.isRolling()) return;
            gestures.rollOn(android.os.SystemClock.uptimeMillis());
            postOnAnimation(this);
        }
    };

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (gestures == null) return false;
        int action = e.getActionMasked(), count = e.getPointerCount();
        // In the middle of all that are there. One that's just leaving isn't any more
        int without = action == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
        float x = 0, y = 0;
        int n = 0;
        for (int i = 0; i < count; i++) {
            if (i == without) continue;
            x += e.getX(i);
            y += e.getY(i);
            n++;
        }
        x /= n * density;
        y /= n * density;
        int what;
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                // Neither the side menu nor anything else gets it
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                what = Gestures.DOWN;
                break;
            case MotionEvent.ACTION_POINTER_DOWN: what = Gestures.MORE; break;
            case MotionEvent.ACTION_MOVE: what = Gestures.MOVE; break;
            case MotionEvent.ACTION_POINTER_UP: what = Gestures.LESS; break;
            case MotionEvent.ACTION_UP: what = Gestures.UP; break;
            default: what = Gestures.CANCEL; break;
        }
        gestures.on(what, count, x, y, e.getEventTime());
        if (gestures.isRolling()) {
            removeCallbacks(rolls);
            postOnAnimation(rolls);
        }
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(rolls);
    }
}
