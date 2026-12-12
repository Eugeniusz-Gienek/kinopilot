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
package org.xbmc.kore.utils;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.elevation.SurfaceColors;

/**
 * Keeps a screen clear of the status and navigation bars on Android 15 and later.
 *
 * There apps are drawn behind the bars once they target Android 15, while older Android versions keep the
 * bars out of the way themselves. So on Android 15 and later this pads the screen's content by the size of
 * the bars, paints the strips behind the navigation bar the colour the bar used to have, and keeps the
 * content above the keyboard, as adjustResize used to. The screen then looks like it does on older
 * versions, where nothing changes.
 */
public class SystemBars {

    public static void keepClear(Activity activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return;
        View content = activity.findViewById(android.R.id.content);
        if (content == null) return;

        // Keyboard sizes come as insets too, instead of the window being resized or panned
        int softInput = activity.getWindow().getAttributes().softInputMode;
        activity.getWindow().setSoftInputMode(
                (softInput & ~WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST) |
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        Strips strips = new Strips(SurfaceColors.SURFACE_3.getColor(activity));
        content.setBackground(strips);
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() |
                                           WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            strips.set(bars);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(content);
    }

    /**
     * Paints the strips behind the navigation bar: at the bottom, or at a side in landscape. The status bar
     * stays transparent over the window background, as before.
     */
    private static final class Strips extends Drawable {
        private final Paint paint = new Paint();
        private Insets insets = Insets.NONE;

        Strips(int color) {
            paint.setColor(color);
        }

        void set(Insets insets) {
            if (insets.equals(this.insets)) return;
            this.insets = insets;
            invalidateSelf();
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (insets.bottom > 0)
                canvas.drawRect(b.left, b.bottom - insets.bottom, b.right, b.bottom, paint);
            if (insets.left > 0)
                canvas.drawRect(b.left, b.top + insets.top, b.left + insets.left, b.bottom, paint);
            if (insets.right > 0)
                canvas.drawRect(b.right - insets.right, b.top + insets.top, b.right, b.bottom, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
