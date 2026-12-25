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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class FitTest {
    private static void check(Fit f, int width, int height) {
        assertEquals(width + "x" + height, f.width + "x" + f.height);
    }

    @Test
    public void smallAndOddSizesReachTheEdges() {
        check(Fit.inside(1280, 720, 3840, 1644), 2923, 1644);
        check(Fit.inside(2560, 1440, 3840, 1644), 2923, 1644);
        check(Fit.inside(1920, 800, 3840, 1644), 3840, 1600);
        check(Fit.inside(720, 576, 2560, 1096), 1370, 1096);
        check(Fit.inside(1080, 1920, 1096, 2560), 1096, 1948);
    }

    @Test
    public void fillingLeavesNoBars() {
        check(Fit.covering(3840, 2160, 3840, 1644), 3840, 2160);
        assertEquals(24, Fit.lost(3840, 2160, 3840, 1644));
        assertEquals(0, Fit.lost(3840, 1644, 3840, 1644));
    }

    @Test
    public void alwaysTouchesTwoEdges() {
        Random r = new Random(4);
        for (int n = 0; n < 50_000; n++) {
            int w = 16 + r.nextInt(8000), h = 16 + r.nextInt(8000), boxW = 100 + r.nextInt(4000), boxH = 100 + r.nextInt(4000);
            Fit in = Fit.inside(w, h, boxW, boxH), over = Fit.covering(w, h, boxW, boxH);
            String what = w + "x" + h + " in " + boxW + "x" + boxH;
            assertTrue(what, in.width <= boxW && in.height <= boxH && (in.width == boxW || in.height == boxH));
            assertTrue(what, over.width >= boxW && over.height >= boxH && (over.width == boxW || over.height == boxH));
        }
    }

    @Test
    public void fullPanelOnlyWhereItShows() {
        // A phone with a 3840x1644 panel that normally runs at 2560x1096
        assertTrue(Panel.worthIt(3840, 2160, 2560, 1096));
        assertTrue(Panel.worthIt(2560, 1440, 2560, 1096));
        assertTrue(Panel.worthIt(2160, 3840, 2560, 1096));
        assertFalse(Panel.worthIt(1920, 1080, 2560, 1096));
        assertFalse(Panel.worthIt(2560, 1080, 2560, 1096));
        assertFalse(Panel.worthIt(640, 480, 2560, 1096));
    }
}
