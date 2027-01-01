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

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatSeekBar;

import java.util.Arrays;

/**
 * The slider with the position, drawn as the sound's wave if there is one: louder parts are higher. It stays a slider in every
 * other way, for fingers, keys and screen readers.
 */
public class WaveBar extends AppCompatSeekBar {
    /** In dp */
    private static final float APART = 3, WIDE = 1.8f, HAND = 3, HAND_HELD = 5;
    /** The new height gets nearer by that part with each picture */
    private static final float NEARER = 0.22f, NEAR = 0.004f;
    /** While it fills up */
    private static final int LOOK_MS = 120;
    private static final int REST = 0x70FFFFFF, LOADED = 0xA6FFFFFF, CUT = 0x30FFFFFF;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    @Nullable private Wave wave;
    private int version = -1;
    private Cuts cuts = Cuts.NONE;
    private long length = 1;
    private float[] heights = new float[0], goals = new float[0];

    public WaveBar(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    /** Null: just a line */
    void wave(@Nullable Wave w) {
        if (w == wave) return;
        wave = w;
        version = -1;
        // The new one grows out of the line, too
        Arrays.fill(heights, 0);
        invalidate();
    }

    /** What isn't played is hardly there */
    void cuts(Cuts cuts, long lengthMs) {
        if (cuts.equals(this.cuts) && lengthMs == length) return;
        this.cuts = cuts;
        length = Math.max(1, lengthMs);
        invalidate();
    }

    boolean isWave() {
        return wave != null && wave.state() != Wave.State.NONE;
    }

    @Nullable
    Wave wave() {
        return wave;
    }

    @Override
    protected void onDraw(@NonNull Canvas c) {
        Wave w = wave;
        if (w == null || w.state() == Wave.State.NONE) {
            super.onDraw(c);
            return;
        }
        float dp = getResources().getDisplayMetrics().density;
        int left = getPaddingLeft(), width = getWidth() - left - getPaddingRight(), high = getHeight();
        int count = Math.round(width / (APART * dp));
        if (count <= 0) return;
        boolean moves = heights(w, count);

        // Bars next to each other from one end to the other, so each one is where its sound is
        float apart = (float) width / count, wide = WIDE * dp, middle = high / 2f, room = high - 2 * dp;
        boolean mirrored = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float max = Math.max(1, getMax()), at = getProgress() / max, loaded = Math.max(at, getSecondaryProgress() / max);
        float from = 0;
        for (int i = 0; i <= cuts.count(); i++) {
            float to = i == cuts.count() ? 1 : Math.min(1, (float) cuts.from(i) / length);
            part(c, from, Math.min(to, at), played(), left, width, mirrored, apart, wide, middle, room);
            part(c, Math.max(from, at), Math.min(to, loaded), LOADED, left, width, mirrored, apart, wide, middle, room);
            part(c, Math.max(from, loaded), to, REST, left, width, mirrored, apart, wide, middle, room);
            if (i == cuts.count()) break;
            from = Math.min(1, (float) cuts.to(i) / length);
            part(c, to, from, CUT, left, width, mirrored, apart, wide, middle, room);
        }
        float x = left + width * (mirrored ? 1 - at : at);
        float hand = (isPressed() ? HAND_HELD : HAND) * dp / 2;
        paint.setColor(0xFFFFFFFF);
        c.drawRoundRect(x - hand, dp, x + hand, high - dp, hand, hand, paint);

        if (moves) postInvalidateOnAnimation();
        else if (w.state() == Wave.State.LISTENING) postInvalidateDelayed(LOOK_MS);
    }

    /** The bars from there to there (0 to 1). One that's cut in two has both colours */
    private void part(Canvas c, float from, float to, int colour, int left, int width, boolean mirrored, float apart, float wide, float middle, float room) {
        if (to <= from) return;
        float a = left + width * (mirrored ? 1 - to : from), b = left + width * (mirrored ? 1 - from : to);
        int count = heights.length, first = Math.max(0, (int) ((a - left) / apart) - 1), last = Math.min(count - 1, (int) ((b - left) / apart) + 1);
        paint.setColor(colour);
        c.save();
        c.clipRect(a, 0, b, getHeight());
        for (int n = first; n <= last; n++) {
            float x = left + (n + 0.5f) * apart, h = Math.max(wide, heights[mirrored ? count - 1 - n : n] * room) / 2;
            c.drawRoundRect(x - wide / 2, middle - h, x + wide / 2, middle + h, wide / 2, wide / 2, paint);
        }
        c.restore();
    }

    /** True: they're on their way */
    private boolean heights(Wave w, int count) {
        int now = w.version();
        if (now != version || goals.length != count) {
            version = now;
            goals = w.bars(count);
            if (heights.length != count) heights = new float[count];
        }
        boolean still = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled(), moves = false;
        for (int n = 0; n < count; n++) {
            float goal = Math.max(0, goals[n]), off = goal - heights[n];
            if (still || Math.abs(off) < NEAR) heights[n] = goal;
            else {
                heights[n] += off * NEARER;
                moves = true;
            }
        }
        return moves;
    }

    private int played() {
        ColorStateList tint = getThumbTintList();
        if (tint == null) tint = getProgressTintList();
        if (tint != null) return tint.getDefaultColor();
        TypedValue v = new TypedValue();
        return getContext().getTheme().resolveAttribute(android.R.attr.colorAccent, v, true) ? v.data : 0xFFFFFFFF;
    }
}
