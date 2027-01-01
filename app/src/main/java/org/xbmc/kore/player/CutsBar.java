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
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

/** A whole video as the wave of its sound, with two handles: where the music begins, and where it ends */
public final class CutsBar extends View {
    private static final float APART = 3, WIDE = 2, HANDLE = 3, KNOB = 9, REACH = 32;
    private static final int LOOK_MS = 150;
    /** So much stays between the two */
    static final long LEAST_MS = 5000;

    interface Moves {
        void moved(long begins, long ends);

        /** Somewhere else than the handles */
        void touched(long ms);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp = getResources().getDisplayMetrics().density;
    private final int music, rest, hand;
    @Nullable private Wave wave;
    @Nullable private Moves moves;
    private Cuts between = Cuts.NONE;
    private long length = 1, begins, ends = 1, at = -1;
    private int holds;
    private float downX, holdsOff;
    private boolean slides;

    public CutsBar(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        music = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);
        hand = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface);
        rest = MaterialColors.compositeARGBWithAlpha(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant), 90);
    }

    void listen(Moves m) {
        moves = m;
    }

    void show(@Nullable Wave w, long length, long begins, long ends, Cuts between) {
        wave = w;
        this.length = Math.max(1, length);
        this.begins = begins;
        this.ends = ends;
        this.between = between;
        invalidate();
    }

    /** -1: it doesn't play */
    void at(long ms) {
        if (ms == at) return;
        at = ms;
        invalidate();
    }

    private float left() {
        return getPaddingLeft() + KNOB * dp;
    }

    private float width() {
        return Math.max(1, getWidth() - getPaddingLeft() - getPaddingRight() - 2 * KNOB * dp);
    }

    private float x(long ms) {
        return left() + width() * ms / length;
    }

    private long ms(float x) {
        return Math.max(0, Math.min(length, Math.round((double) (x - left()) / width() * length)));
    }

    private boolean played(long ms) {
        return ms >= begins && ms < ends && between.in(ms) < 0;
    }

    @Override
    protected void onDraw(@NonNull Canvas c) {
        float top = getPaddingTop() + 2 * KNOB * dp, bottom = getHeight() - getPaddingBottom() - 2 * KNOB * dp, middle = (top + bottom) / 2;
        int count = Math.max(1, Math.round(width() / (APART * dp)));
        Wave w = wave;
        float[] heights = w == null || w.state() == Wave.State.NONE ? null : w.bars(count);
        float apart = width() / count, wide = WIDE * dp;
        for (int n = 0; n < count; n++) {
            float x = left() + (n + 0.5f) * apart, h = Math.max(wide, heights == null ? 0 : Math.max(0, heights[n]) * (bottom - top)) / 2;
            paint.setColor(played((long) ((n + 0.5) * length / count)) ? music : rest);
            c.drawRoundRect(x - wide / 2, middle - h, x + wide / 2, middle + h, wide / 2, wide / 2, paint);
        }
        if (at >= 0) {
            paint.setColor(hand);
            c.drawRect(x(at) - dp / 2, top - 4 * dp, x(at) + dp / 2, bottom + 4 * dp, paint);
        }
        handle(c, x(begins), top, bottom, false);
        handle(c, x(ends), top, bottom, true);
        if (w != null && w.state() == Wave.State.LISTENING) postInvalidateDelayed(LOOK_MS);
    }

    /** The first one has its knob above, the other one below: so both can be reached when they're near each other */
    private void handle(Canvas c, float x, float top, float bottom, boolean below) {
        paint.setColor(music);
        float half = HANDLE * dp / 2, knob = KNOB * dp;
        c.drawRect(x - half, top - (below ? 0 : knob), x + half, bottom + (below ? knob : 0), paint);
        c.drawCircle(x, below ? bottom + knob : top - knob, knob, paint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                slides = false;
                float toBegin = Math.abs(downX - x(begins)), toEnd = Math.abs(downX - x(ends));
                boolean upper = e.getY() < getHeight() / 2f;
                if (Math.min(toBegin, toEnd) > REACH * dp) holds = 0;
                else holds = toBegin <= REACH * dp && toEnd <= REACH * dp ? upper ? 1 : 2 : toBegin < toEnd ? 1 : 2;
                holdsOff = holds == 0 ? 0 : downX - x(holds == 1 ? begins : ends);
                // The sheet stays where it is
                if (holds != 0 && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!slides && Math.abs(e.getX() - downX) < ViewConfiguration.get(getContext()).getScaledTouchSlop()) return true;
                slides = true;
                if (holds == 0 || moves == null) return true;
                long to = ms(e.getX() - holdsOff);
                if (holds == 1) begins = Math.min(to, ends - LEAST_MS);
                else ends = Math.max(to, begins + LEAST_MS);
                moves.moved(begins, ends);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (!slides && moves != null) moves.touched(ms(downX));
                return true;
            default:
                return true;
        }
    }
}
