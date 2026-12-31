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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WaveTest {
    /** One after the other, from 0 to 1 */
    private static Wave of(double... levels) {
        Wave w = new Wave();
        for (int n = 0; n < Wave.SPOTS; n++) {
            double v = levels[n * levels.length / Wave.SPOTS];
            w.add(n, v * v * 100, 100);
        }
        w.is(Wave.State.DONE);
        return w;
    }

    @Test
    public void louderIsHigher() {
        float[] b = of(0.05, 0.5, 0.2, 0.5).bars(4);
        assertEquals(1, b[1], 0.01f);
        assertEquals(b[1], b[3], 0.01f);
        assertTrue(b[0] < b[2] && b[2] < b[1]);
        assertTrue("The quiet part is still there", b[0] > 0.05f);
    }

    /** Today's music is loud from beginning to end. What's left of the difference has to be seen */
    @Test
    public void showsTheDifferenceInLoudMusic() {
        float[] b = of(0.30, 0.34, 0.28, 0.36, 0.31).bars(5);
        assertTrue(b[3] - b[2] > 0.4f);
        // Nothing but one tone: that's as loud as it gets, and not nothing
        for (float v : of(0.3).bars(7)) assertEquals(1, v, 0.01f);
    }

    @Test
    public void silenceIsNothing() {
        for (float v : of(0).bars(7)) assertEquals(0, v, 0);
        float[] b = of(0, 0.5, 0.4).bars(3);
        assertEquals(0, b[0], 0.01f);
    }

    /** A bang isn't a reason to make everything else small */
    @Test
    public void oneBangIsNotTheMeasure() {
        double[] l = new double[100];
        java.util.Arrays.fill(l, 0.1);
        l[50] = 1;
        l[20] = 0.05;
        float[] b = of(l).bars(100);
        assertEquals(1, b[50], 0.01f);
        assertTrue(b[10] > 0.9f);
    }

    @Test
    public void saysWhatItDoesNotKnow() {
        Wave w = new Wave();
        assertEquals(0, w.unknown(0));
        for (int n = 0; n < 500; n++) w.add(n, 1, 10);
        float[] b = w.bars(10);
        assertTrue(b[4] >= 0 && b[5] < 0);
        assertEquals(500, w.unknown(0));
        assertEquals(700, w.unknown(700));
        w.silence(0, 600);
        assertEquals(600, w.unknown(0));
        // When that's all there will be, the others are like those next to them
        w.is(Wave.State.DONE);
        for (float v : w.bars(10)) assertTrue(v >= 0);
        assertEquals(Wave.SPOTS, of(1).unknown(0));
    }

    /** The first quiet notes of a song aren't the loudest ones, although nothing else is known yet */
    @Test
    public void aQuietBeginningIsQuiet() {
        Wave w = new Wave();
        for (int n = 0; n < 50; n++) w.add(n, 0.01 * 0.01 * 100, 100);
        for (int n = 0; n < 5; n++) assertTrue(w.bars(100)[n] < 0.3f);
        // The loud part follows
        for (int n = 50; n < 100; n++) w.add(n, 0.25 * 0.25 * 100, 100);
        float[] b = w.bars(100);
        assertTrue(b[2] < 0.3f && b[7] > 0.9f && b[50] < 0);
        // In the end it goes by the song itself, however quiet that is
        w = of(0.001, 0.01);
        assertEquals(1, w.bars(2)[1], 0.01f);
    }

    @Test
    public void isTheSameTheNextTime() {
        Wave w = of(0.05, 0.5, 0.2, 0, 0.7), again = new Wave();
        byte[] kept = w.save();
        assertTrue(again.load(kept));
        assertEquals(Wave.State.DONE, again.state());
        assertArrayEquals(w.bars(50), again.bars(50), 0.03f);
        assertArrayEquals(kept, again.save());

        assertFalse(new Wave().load(null));
        assertFalse(new Wave().load(new byte[3]));
        assertFalse(new Wave().load(new byte[Wave.SPOTS + 1]));
        assertFalse(new Wave().load(new Wave().save()));
        kept[0] = 77;
        assertFalse("From another version", new Wave().load(kept));
    }

    @Test
    public void knowsWhereItIs() {
        assertEquals(0, Wave.spot(0, 200_000_000));
        assertEquals(500, Wave.spot(100_000_000, 200_000_000));
        assertEquals(Wave.SPOTS - 1, Wave.spot(300_000_000, 200_000_000));
        assertEquals(0, Wave.spot(-5, 200_000_000));
        assertEquals(100_000_000, Wave.time(500, 200_000_000));
        // Three hours don't fit into an int anymore
        long film = 3 * 3600_000_000L;
        assertEquals(750, Wave.spot(film / 4 * 3, film));
        assertEquals(film / 4 * 3, Wave.time(750, film));
    }

    /** More bars than there are spots, or none at all */
    @Test
    public void fitsAnyWidth() {
        assertEquals(0, of(0.5).bars(0).length);
        assertEquals(2500, of(0.1, 0.5).bars(2500).length);
        for (float v : of(0.1, 0.5).bars(2500)) assertTrue(v > 0 && v <= 1);
        assertEquals(1, new Wave().bars(1).length);
    }
}
