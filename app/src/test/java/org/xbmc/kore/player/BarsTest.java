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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Random;

public class BarsTest {
    private static final int W = 640, H = 360;
    /** 2.4:1 in 16:9 */
    private static final int BAR = 47;

    // ---- Pictures

    /** Something with a bit of everything in it, between black lines above and below */
    private static int[] picture(int bar, int light, long seed) {
        int[] p = new int[W * H];
        Random r = new Random(seed);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int v = y < bar || y >= H - bar ? r.nextInt(9) : light / 2 + r.nextInt(light / 2 + 1);
            p[y * W + x] = 0xFF000000 | v << 16 | v << 8 | v;
        }
        return p;
    }

    private static void box(int[] p, int left, int top, int right, int bottom) {
        for (int y = top; y < bottom; y++) Arrays.fill(p, y * W + left, y * W + right, 0xFFE0E0E0);
    }

    private static Bars.Look look(int[] p) {
        return Bars.look(p, W, H);
    }

    @Test
    public void seesBars() {
        Bars.Look l = look(picture(BAR, 200, 1));
        assertNotNull(l.upright);
        assertEquals(BAR / (float) H, l.upright.a, 0.001);
        assertEquals(BAR / (float) H, l.upright.b, 0.001);
        assertTrue(l.upright.edge > 0.9f);
        assertNotNull(l.across);
        assertEquals(0, l.across.a, 0);
    }

    @Test
    public void seesNothingInTheDark() {
        assertNull(look(picture(H / 2, 0, 1)).upright);
    }

    @Test
    public void seesSubtitlesInTheBar() {
        int[] p = picture(BAR, 200, 1);
        box(p, 250, H - 30, 390, H - 18);
        Bars.Look l = look(p);
        assertNotNull(l.upright);
        assertEquals(BAR / (float) H, l.upright.a, 0.001);
        assertEquals(18 / (float) H, l.upright.b, 0.001);
    }

    @Test
    public void aLogoHasNoEdges() {
        int[] p = picture(H / 2, 0, 1);
        for (int k = 0; k < 90; k++) box(p, W / 2 - k * 2 - 2, 90 + k, W / 2 + k * 2 + 2, 91 + k);
        for (int k = 0; k < 90; k++) box(p, W / 2 - (90 - k) * 2, 180 + k, W / 2 + (90 - k) * 2, 181 + k);
        Bars.Look l = look(p);
        assertNotNull(l.upright);
        assertTrue("" + l.upright.edge, l.upright.edge < 0.05f);
    }

    // ---- Whole videos, looked at four times a second

    private interface Video {
        /** Null: black */
        Bars.Pair at(long ms);
    }

    private static final float B = BAR / (float) H;
    private static final Bars.Pair BARS = new Bars.Pair(B, B, 0.9f), FULL = new Bars.Pair(0, 0, 1);

    private static final class Played {
        /** When it cut something off for the first time, and how often it changed its mind after that */
        long cutAt = -1;
        int changes;
        Bars.Watch watch;
    }

    private static Played play(Video v, Bars.Watch w, long from, long seconds) {
        Played p = new Played();
        p.watch = w;
        for (long at = from; at < seconds * 1000; at += 250) {
            float was = w.a();
            w.see(v.at(at), at, seconds * 1000);
            if ((was > 0) != (w.a() > 0)) {
                if (p.cutAt < 0) p.cutAt = at;
                else p.changes++;
            }
        }
        return p;
    }

    private static Played play(Video v, long seconds) {
        return play(v, new Bars.Watch(0.5f), 0, seconds);
    }

    private static Bars.Watch again(Bars.Watch w) {
        return new Bars.Watch(0.5f, w.state(), w.known()[0], w.known()[1], w.from(), w.to());
    }

    @Test
    public void cutsTheUsualOnesAfterTwoSeconds() {
        Played p = play(t -> BARS, 264);
        assertTrue("" + p.cutAt, p.cutAt >= 1500 && p.cutAt < 2500);
        assertEquals(0, p.changes);
        assertEquals(B, p.watch.a(), 0.001);
    }

    @Test
    public void leavesThoseWithout() {
        Played p = play(t -> FULL, 264);
        assertEquals(-1, p.cutAt);
        assertEquals(Bars.Watch.State.LEAVE, p.watch.state());
    }

    /** A logo over all of it, a fade, the film with bars, and at the end all of the screen for who made it */
    @Test
    public void logosAndCreditsDontCount() {
        Video v = t -> t < 5000 ? FULL : t < 5600 ? null : t < 235_000 ? BARS : FULL;
        Played p = play(v, 264);
        assertTrue("" + p.cutAt, p.cutAt > 5600 && p.cutAt < 8500);
        assertEquals(0, p.changes);
        assertEquals(Bars.Watch.State.CUT, p.watch.state());
        // And the next time from the very beginning
        Played next = play(v, again(p.watch), 0, 264);
        assertEquals(-1, next.cutAt);
        assertEquals(B, next.watch.a(), 0.001);
    }

    /** They're there for longer than ten seconds, slide away, and come and go from then on */
    @Test
    public void leavesThoseThatMove() {
        Video v = t -> {
            if (t < 14_000) return BARS;
            if (t < 15_000) {
                float left = B * (15_000 - t) / 1000;
                return new Bars.Pair(left, left, 0.9f);
            }
            return t / 1000 % 40 < 25 ? FULL : BARS;
        };
        Played p = play(v, 230);
        assertEquals(1, p.changes);
        assertEquals(Bars.Watch.State.LEAVE, p.watch.state());
        Played next = play(v, again(p.watch), 0, 230);
        assertEquals(-1, next.cutAt);
        // Somebody starts in the middle of it
        assertEquals(Bars.Watch.State.LEAVE, play(v, new Bars.Watch(0.5f), 100_000, 230).watch.state());
    }

    // A real one: a dark screen full of thin lines, a picture between wide bars, and the bars get torn off again and again.
    // The numbers are from three moments of it

    private static final Bars.Pair LINES = new Bars.Pair(0.0417f, 0.0333f, 0.05f), WIDE = new Bars.Pair(0.2139f, 0.2056f, 0.86f),
            TORN = new Bars.Pair(0, 0.0417f, 0.12f);

    @Test
    public void leavesBarsAfterALongBeginningWithoutThem() {
        Played p = play(t -> t < 20_000 ? LINES : t % 40_000 < 25_000 ? WIDE : TORN, 217);
        assertEquals(-1, p.cutAt);
        assertEquals(Bars.Watch.State.LEAVE, p.watch.state());
    }

    /** Never longer than a third of a second, so there's never more than one look at it */
    @Test
    public void leavesBarsThatAreGoneForMoments() {
        for (int phase = 0; phase < 250; phase += 50) {
            int shift = phase;
            Played p = play(t -> t < 8000 ? LINES : t > 15_000 && (t + shift) % 4100 < 330 ? TORN : WIDE, 217);
            assertEquals(Bars.Watch.State.LEAVE, p.watch.state());
            assertEquals(1, p.changes);
            // Somebody has seen it only from the middle on, and starts over
            Bars.Watch late = play(t -> WIDE, new Bars.Watch(0.5f), 100_000, 217).watch;
            Played over = play(t -> t < 8000 ? LINES : t > 15_000 && (t + shift) % 4100 < 330 ? TORN : WIDE, again(late), 0, 217);
            assertEquals(Bars.Watch.State.LEAVE, over.watch.state());
        }
    }

    /** A minute of names. The first time that could be anything */
    @Test
    public void longCreditsAreKnownTheNextTime() {
        Video v = t -> t < 200_000 ? BARS : FULL;
        Played p = play(v, 264);
        assertEquals(1, p.changes);
        assertEquals(Bars.Watch.State.CUT, p.watch.state());
        Played next = play(v, again(p.watch), 0, 264);
        assertEquals(-1, next.cutAt);
        assertEquals(B, next.watch.a(), 0.001);
        // Back to the middle of it
        for (long t = 100_000; t < 103_000; t += 250) p.watch.see(BARS, t, 264_000);
        assertEquals(B, p.watch.a(), 0.001);
    }

    @Test
    public void leavesThoseThatMoveLate() {
        // At first after a while, then in what could be the credits
        for (int go : new int[]{170, 230}) {
            Video v = t -> t / 1000 >= go && t / 1000 < go + 10 ? FULL : BARS;
            Played p = play(v, 264);
            assertEquals("" + go, Bars.Watch.State.LEAVE, p.watch.state());
        }
    }

    @Test
    public void thinBarsCount() {
        Played p = play(t -> new Bars.Pair(6 / 360f, 7 / 360f, 0.9f), 264);
        assertEquals(6 / 360f, p.watch.a(), 0.001);
        assertEquals(0, p.changes);
    }

    @Test
    public void leavesThoseWithSubtitlesInTheBar() {
        Video v = t -> t / 1000 % 10 < 3 && t > 20_000 ? new Bars.Pair(B, 0.05f, 0.1f) : BARS;
        Played p = play(v, 264);
        assertEquals(0, p.watch.a(), 0);
        assertEquals(Bars.Watch.State.LEAVE, p.watch.state());
        assertTrue("" + p.changes, p.changes <= 3);
    }

    /** Much of it is as black as the bars */
    @Test
    public void takesItsTimeInTheDark() {
        Random r = new Random(5);
        Video v = t -> t / 1000 % 7 < 4 ? new Bars.Pair(B + r.nextFloat() * 0.3f, B + r.nextFloat() * 0.3f, 0.02f) : new Bars.Pair(B, B, 0.2f);
        Played p = play(v, 264);
        assertTrue("" + p.cutAt, p.cutAt > 4000 && p.cutAt < 30_000);
        assertEquals(0, p.changes);
        assertEquals(B, p.watch.a(), 0.001);
    }

    @Test
    public void somethingDarkAtTheEdgeIsNoBar() {
        // Changes all the time, as it does in a dark scene, and then it gets light
        Random r = new Random(6);
        Video v = t -> t < 40_000 ? new Bars.Pair(0.02f + r.nextFloat() * 0.2f, 0.02f + r.nextFloat() * 0.2f, r.nextFloat()) : FULL;
        Played p = play(v, 264);
        assertEquals(-1, p.cutAt);
        assertEquals(Bars.Watch.State.LEAVE, p.watch.state());
    }

    /** It takes a card on black for the picture, and finds out */
    @Test
    public void getsOverAMistake() {
        Video v = t -> t < 6000 ? new Bars.Pair(0.24f, 0.24f, 0.6f) : BARS;
        Played p = play(v, 264);
        assertEquals(2, p.changes);
        assertEquals(B, p.watch.a(), 0.001);
        assertEquals(Bars.Watch.State.CUT, p.watch.state());
    }

    @Test
    public void aFlashIsNoReason() {
        Video v = t -> t == 60_000 ? FULL : BARS;
        Played p = play(v, 264);
        assertEquals(0, p.changes);
    }

    /** Next to the picture's edge the black isn't black, sometimes for a few lines and sometimes not */
    @Test
    public void dirtDoesntMatter() {
        Random r = new Random(7);
        Video v = t -> new Bars.Pair(B - r.nextInt(5) / 360f, B - r.nextInt(4) / 360f, r.nextInt(4) == 0 ? 0.01f : 0.9f);
        for (int n = 0; n < 200; n++) {
            Played p = play(v, 264);
            assertTrue("" + p.cutAt, p.cutAt < 6000);
            assertTrue("" + p.changes, p.changes == 0);
            assertEquals(B, p.watch.a(), 0.012);
        }
    }

    @Test
    public void seesPastTheDirt() {
        int[] p = picture(BAR, 200, 1);
        Random r = new Random(8);
        // Gray spots in the bar, up to a dozen lines from the picture
        for (int n = 0; n < 250; n++) {
            int v = 30 + r.nextInt(30);
            p[(BAR - 1 - r.nextInt(12)) * W + r.nextInt(W)] = 0xFF000000 | v << 16 | v << 8 | v;
        }
        Bars.Look l = look(p);
        assertNotNull(l.upright);
        assertEquals(BAR / (float) H, l.upright.a, 0.001);
        assertTrue(l.upright.edge > 0.9f);
    }

    @Test
    public void filmsHaveLongerCredits() {
        long hours = 7_200_000;
        assertEquals(144_000, Bars.Watch.intro(hours));
        assertEquals(hours - 600_000, Bars.Watch.credits(hours));
        assertEquals(10_000, Bars.Watch.intro(264_000));
        assertEquals(6000, Bars.Watch.intro(40_000));
    }
}
