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
package org.xbmc.kore.ui.viewgroups;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.preference.PreferenceManager;

import com.google.android.material.color.MaterialColors;

import org.xbmc.kore.R;
import org.xbmc.kore.Settings;

/** How the band names between the groups of a list look: their size and colour, as chosen in {@link BandLookSheet} */
public final class BandLook {
    private BandLook() { }

    /** In sp. The smallest and the biggest one offered, and the one they have when none was chosen */
    public static final int SMALLEST = 12, BIGGEST = 36, USUAL = 14;
    /** Instead of a colour (which are opaque, so never this): the theme's accent, which is the usual, or its text colour */
    public static final int THEME = 0, TEXT = 1;
    /** Names smaller than a headline are read from this contrast on */
    private static final double READABLE = 3;

    private static SharedPreferences prefs(Context c) {
        return PreferenceManager.getDefaultSharedPreferences(c);
    }

    static int size(Context c) {
        return Math.max(SMALLEST, Math.min(BIGGEST, prefs(c).getInt(Settings.KEY_PREF_BAND_NAMES_SIZE, USUAL)));
    }

    /** THEME, TEXT or a colour as it was chosen */
    static int color(Context c) {
        return prefs(c).getInt(Settings.KEY_PREF_BAND_NAMES_COLOR, THEME);
    }

    static void setSize(Context c, int sp) {
        prefs(c).edit().putInt(Settings.KEY_PREF_BAND_NAMES_SIZE, sp).apply();
    }

    static void setColor(Context c, int color) {
        prefs(c).edit().putInt(Settings.KEY_PREF_BAND_NAMES_COLOR, color).apply();
    }

    /** As they were before anything was chosen */
    static void reset(Context c) {
        prefs(c).edit().remove(Settings.KEY_PREF_BAND_NAMES_SIZE).remove(Settings.KEY_PREF_BAND_NAMES_COLOR).apply();
    }

    static boolean isAbout(@Nullable String key) {
        return Settings.KEY_PREF_BAND_NAMES_SIZE.equals(key) || Settings.KEY_PREF_BAND_NAMES_COLOR.equals(key);
    }

    /** What's chosen, on a list_band_header */
    static void apply(@NonNull TextView header) {
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, size(header.getContext()));
        header.setTextColor(shown(header, color(header.getContext())));
    }

    /** How high a header with this text size is: as always, or more when the letters need it */
    static int height(@NonNull TextView header) {
        Paint.FontMetricsInt letters = header.getPaint().getFontMetricsInt();
        float air = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12, header.getResources().getDisplayMetrics());
        return Math.max(header.getResources().getDimensionPixelSize(R.dimen.band_header_height),
                        Math.round(letters.bottom - letters.top + air));
    }

    /** The colour a choice has on this view's theme */
    @ColorInt
    static int shown(@NonNull View on, int choice) {
        if (choice == THEME) return MaterialColors.getColor(on, com.google.android.material.R.attr.colorPrimary);
        if (choice == TEXT) return MaterialColors.getColor(on, com.google.android.material.R.attr.colorOnSurface);
        return readable(choice, MaterialColors.getColor(on, android.R.attr.colorBackground));
    }

    /**
     * The same colour, only as much lighter or darker as it takes to be read on that background: one chosen in the
     * evening on a dark theme is still there in the morning on a light one
     */
    @ColorInt
    static int readable(@ColorInt int color, @ColorInt int background) {
        int opaque = ColorUtils.setAlphaComponent(color, 255), behind = ColorUtils.setAlphaComponent(background, 255);
        if (ColorUtils.calculateContrast(opaque, behind) >= READABLE) return opaque;
        boolean lighter = ColorUtils.calculateContrast(Color.WHITE, behind) > ColorUtils.calculateContrast(Color.BLACK, behind);
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(opaque, hsl);
        int now = opaque;
        while (ColorUtils.calculateContrast(now, behind) < READABLE && (lighter ? hsl[2] < 1 : hsl[2] > 0)) {
            hsl[2] = Math.max(0, Math.min(1, hsl[2] + (lighter ? 0.02f : -0.02f)));
            now = ColorUtils.HSLToColor(hsl);
        }
        return now;
    }
}
