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

public class ZoomTest {
    private static final int W = 3840, H = 1644;

    private static Zoom of(int videoW, int videoH) {
        Zoom z = new Zoom();
        z.sizes(videoW, videoH, W, H);
        return z;
    }

    private static void pinch(Zoom z, float to) {
        z.start();
        for (int n = 0; n < 20; n++) z.pinch((float) Math.pow(to, 0.05), W / 2f, H / 2f, 0, 0);
        z.end();
    }

    @Test
    public void firstFillsThenFollows() {
        Zoom z = of(3840, 2160);
        pinch(z, 3);
        assertEquals(Zoom.Step.FILLS, z.step());
        assertEquals(z.filling(), z.scale(), 0);
        pinch(z, 2);
        assertEquals(Zoom.Step.FREE, z.step());
        assertEquals(z.filling() * 2, z.scale(), 0.01);
    }

    @Test
    public void backTheSameWay() {
        Zoom z = of(3840, 2160);
        pinch(z, 3);
        pinch(z, 2);
        pinch(z, 0.7f);
        assertEquals(z.filling() * 1.4, z.scale(), 0.01);
        pinch(z, 0.6f);
        assertEquals(Zoom.Step.FILLS, z.step());
        pinch(z, 0.8f);
        assertEquals(Zoom.Step.WHOLE, z.step());
        assertEquals(1, z.scale(), 0);
        pinch(z, 0.5f);
        assertEquals(Zoom.Step.WHOLE, z.step());
    }

    @Test
    public void allTheWayBackInOneGo() {
        Zoom z = of(3840, 2160);
        pinch(z, 3);
        pinch(z, 2);
        pinch(z, 0.2f);
        assertEquals(Zoom.Step.WHOLE, z.step());
    }

    @Test
    public void noStepNobodySees() {
        // As wide as the screen but for a hair
        Zoom z = of(3840, 1632);
        pinch(z, 2);
        assertEquals(Zoom.Step.FREE, z.step());
        assertEquals(2, z.scale(), 0.01);
        pinch(z, 0.55f);
        assertEquals(1.1, z.scale(), 0.01);
        pinch(z, 0.85f);
        assertEquals(Zoom.Step.WHOLE, z.step());
        assertEquals(0, z.offsetX(), 0);
    }

    @Test
    public void whatsUnderTheFingersStaysThere() {
        Zoom z = of(3840, 1644);
        z.start();
        // A point right of the middle and above it
        z.pinch(2, W * 0.75f, H * 0.25f, 0, 0);
        assertEquals(-W * 0.25f, z.offsetX(), 0.5);
        assertEquals(H * 0.25f, z.offsetY(), 0.5);
    }

    @Test
    public void movesButNeverPastTheEdge() {
        Zoom z = of(3840, 1644);
        pinch(z, 2);
        z.move(100, -50);
        assertEquals(100, z.offsetX(), 0.5);
        assertEquals(-50, z.offsetY(), 0.5);
        z.move(100_000, 100_000);
        assertEquals(W / 2f, z.offsetX(), 0.5);
        assertEquals(H / 2f, z.offsetY(), 0.5);
    }

    @Test
    public void staysPutWhenTheScreenGetsMorePixels() {
        Zoom z = new Zoom();
        z.sizes(3840, 2160, 2560, 1096);
        pinch(z, 2);
        pinch(z, 2);
        z.move(200, 100);
        float scale = z.scale(), x = z.offsetX() / 2560, y = z.offsetY() / 1096;
        z.sizes(3840, 2160, W, H);
        assertEquals(scale, z.scale(), 0.01);
        assertEquals(x, z.offsetX() / W, 0.001);
        assertEquals(y, z.offsetY() / H, 0.001);
    }

    @Test
    public void onlyMovesWhenZoomed() {
        Zoom z = of(3840, 2160);
        z.move(300, 300);
        assertEquals(0, z.offsetX(), 0);
        z.go(Zoom.Step.FILLS);
        z.move(300, 300);
        assertEquals(0, z.offsetY(), 0);
    }

    @Test
    public void saysWhenItTookAStep() {
        Zoom z = of(3840, 2160);
        z.start();
        assertFalse(z.pinch(1.03f, 0, 0, 0, 0));
        assertTrue(z.pinch(1.05f, 0, 0, 0, 0));
        assertFalse(z.pinch(1.5f, 0, 0, 0, 0));
        assertEquals(z.filling(), z.scale(), 0);
    }

    @Test
    public void notBiggerThanTheMost() {
        Zoom z = of(3840, 1644);
        pinch(z, 50);
        assertEquals(Zoom.MOST, z.scale(), 0.01);
    }

    // ---- With black bars in the video

    /** 2.4:1 in 16:9, on a screen of 2.34:1 */
    private static final Bars BARS = new Bars(0, 280 / 2160f, 0, 280 / 2160f);

    private static Zoom without(Bars bars) {
        Zoom z = of(3840, 2160);
        z.cut(bars);
        return z;
    }

    @Test
    public void barsGoAndThePictureFitsTheScreen() {
        Zoom z = without(BARS);
        assertEquals(Zoom.Step.WHOLE, z.step());
        assertEquals(1, z.scale(), 0);
        // All of it would be 1644 high. Now it's as wide as the screen: as many pixels as the video has
        assertEquals(2160 / 1644f, z.all(), 0.001);
        assertEquals(3840, z.pictureW());
        assertEquals(1600, z.pictureH());
        assertEquals(1.0275, z.filling(), 0.001);
        z.cut(Bars.NONE);
        assertEquals(1, z.all(), 0);
    }

    @Test
    public void unevenBarsStillLeaveThePictureInTheMiddle() {
        Zoom z = without(new Bars(0, 0.1f, 0, 0.2f));
        // Its middle is above that of the video, so the video goes down
        assertEquals(0.05f * 1644 * z.all(), z.offsetY(), 1);
        assertEquals(0, z.offsetX(), 0.01);
        z.go(Zoom.Step.BARS);
        assertEquals(0, z.offsetY(), 0);
        assertEquals(1, z.all(), 0);
    }

    @Test
    public void buttonGoesRound() {
        Zoom z = without(BARS);
        assertEquals(Zoom.Step.FILLS, z.next());
        z.go(z.next());
        assertEquals(Zoom.Step.BARS, z.next());
        z.go(z.next());
        assertEquals(Zoom.Step.WHOLE, z.next());
        Zoom plain = of(3840, 2160);
        assertEquals(Zoom.Step.FILLS, plain.next());
        plain.go(plain.next());
        assertEquals(Zoom.Step.WHOLE, plain.next());
        // Just as wide as the screen without them: filling it would be the same
        Zoom same = without(new Bars(0, (2160 - 1644) / 4320f, 0, (2160 - 1644) / 4320f));
        assertEquals(Zoom.Step.BARS, same.next());
    }

    @Test
    public void fingersGetTheBarsBack() {
        Zoom z = without(BARS);
        pinch(z, 0.8f);
        assertEquals(Zoom.Step.BARS, z.step());
        assertEquals(1, z.all(), 0);
        pinch(z, 0.5f);
        assertEquals(Zoom.Step.BARS, z.step());
        pinch(z, 1.5f);
        assertEquals(Zoom.Step.WHOLE, z.step());
        pinch(z, 1.5f);
        assertEquals(Zoom.Step.FILLS, z.step());
        pinch(z, 2);
        assertEquals(Zoom.Step.FREE, z.step());
        pinch(z, 0.1f);
        assertEquals(Zoom.Step.WHOLE, z.step());
        // The same where filling the screen makes no difference
        z = without(new Bars(0, (2160 - 1644) / 4320f, 0, (2160 - 1644) / 4320f));
        pinch(z, 0.8f);
        assertEquals(Zoom.Step.BARS, z.step());
        pinch(z, 1.5f);
        assertEquals(Zoom.Step.WHOLE, z.step());
        pinch(z, 2);
        assertEquals(Zoom.Step.FREE, z.step());
    }

    @Test
    public void whatTheFingersDidStays() {
        Zoom z = of(3840, 2160);
        pinch(z, 3);
        pinch(z, 2);
        z.move(200, 40);
        float all = z.all(), x = z.offsetX(), y = z.offsetY();
        z.cut(new Bars(0, 0.13f, 0, 0.12f));
        assertEquals(all, z.all(), 0.001);
        assertEquals(x, z.offsetX(), 0.5);
        assertEquals(y, z.offsetY(), 0.5);
        z.cut(Bars.NONE);
        assertEquals(all, z.all(), 0.001);
        assertEquals(y, z.offsetY(), 0.5);
    }

    @Test
    public void barsAtTheSidesTakeNothingAway() {
        // 4:3 in 16:9: it's as high as the screen already
        Zoom z = without(new Bars(0.125f, 0, 0.125f, 0));
        assertEquals(1, z.all(), 0.001);
        assertFalse(z.hasBars());
        // But standing it gets bigger
        z.sizes(3840, 2160, 1644, 3840);
        assertTrue(z.hasBars());
        assertEquals(1 / 0.75f, z.all(), 0.001);
    }

    @Test
    public void knowsWhereThePictureIs() {
        Zoom z = without(BARS);
        assertArrayEquals(new int[]{0, 22, 3840, 1622}, z.visible());
        z.go(Zoom.Step.BARS);
        // 1644 high with its bars, and in the middle
        assertArrayEquals(new int[]{459, 213, 3382, 1431}, z.visible());
        z.go(Zoom.Step.FILLS);
        assertArrayEquals(new int[]{0, 0, 3840, 1644}, z.visible());
    }

    @Test
    public void withoutAScreenNothingBreaks() {
        Zoom z = new Zoom();
        z.cut(BARS);
        z.cut(Bars.NONE);
        z.sizes(3840, 2160, W, H);
        assertEquals(1, z.all(), 0);
    }
}
