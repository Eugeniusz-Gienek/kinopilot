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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Color;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.color.MaterialColors;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.xbmc.kore.R;

/** Size and colour of the band names */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class BandLookTest {
    private static final int[] THEMES = {R.style.Theme_Kore_Default_Light, R.style.Theme_Kore_Default_Dark, R.style.Theme_Kore_Yellow_Light,
                                         R.style.Theme_Kore_Yellow_Dark, R.style.Theme_Kore_Purple_Light, R.style.Theme_Kore_Green_Dark};

    private static TextView header(int theme) {
        Context context = new ContextThemeWrapper(ApplicationProvider.getApplicationContext(), theme);
        return (TextView) LayoutInflater.from(context).inflate(R.layout.list_band_header, null, false);
    }

    /** Whoever never touches it sees no difference */
    @Test
    public void asAlwaysAtFirst() {
        for (int theme : THEMES) {
            TextView header = header(theme);
            float size = header.getTextSize();
            int color = header.getCurrentTextColor();
            BandLook.apply(header);
            assertEquals(size, header.getTextSize(), 0.01f);
            assertEquals(color, header.getCurrentTextColor());
            assertEquals(header.getResources().getDimensionPixelSize(R.dimen.band_header_height), BandLook.height(header));
        }
    }

    @Test
    public void readableOnEveryTheme() {
        for (int theme : THEMES) {
            TextView header = header(theme);
            int background = MaterialColors.getColor(header, android.R.attr.colorBackground);
            for (int color : BandLookSheet.COLORS) {
                BandLook.setColor(header.getContext(), color);
                BandLook.apply(header);
                double contrast = ColorUtils.calculateContrast(header.getCurrentTextColor(), background);
                assertTrue(Integer.toHexString(color) + " has " + contrast, contrast >= 3);
            }
        }
        // The far ends, too
        assertTrue(ColorUtils.calculateContrast(BandLook.readable(Color.WHITE, Color.WHITE), Color.WHITE) >= 3);
        assertTrue(ColorUtils.calculateContrast(BandLook.readable(Color.BLACK, Color.BLACK), Color.BLACK) >= 3);
    }

    /** Only changed when it has to be, and still the same kind of colour then */
    @Test
    public void asChosen() {
        int yellow = 0xFFFDD835;
        assertEquals(yellow, BandLook.readable(yellow, 0xFF101418));
        int onWhite = BandLook.readable(yellow, Color.WHITE);
        assertNotEquals(yellow, onWhite);
        float[] was = new float[3], is = new float[3];
        ColorUtils.colorToHSL(yellow, was);
        ColorUtils.colorToHSL(onWhite, is);
        assertEquals(was[0], is[0], 3);
    }

    @Test
    public void biggerNamesNeedMoreRoom() {
        TextView header = header(R.style.Theme_Kore_Default_Dark);
        Context context = header.getContext();
        int before = BandLook.height(header);
        BandLook.setSize(context, BandLook.BIGGEST);
        BandLook.apply(header);
        assertTrue(BandLook.height(header) > header.getTextSize());
        assertTrue(BandLook.height(header) >= before);
        // Nonsense from somewhere stays within what's offered
        BandLook.setSize(context, 500);
        assertEquals(BandLook.BIGGEST, BandLook.size(context));
        BandLook.reset(context);
        assertEquals(BandLook.USUAL, BandLook.size(context));
        assertEquals(BandLook.THEME, BandLook.color(context));
    }
}
