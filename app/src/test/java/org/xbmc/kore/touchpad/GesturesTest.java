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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Fingers on the pad, in dp and milliseconds */
public class GesturesTest {
    private final StringBuilder did = new StringBuilder();
    private float x, y;
    private int notches;
    private long t = 1000;

    private final Gestures g = new Gestures(new Gestures.Does() {
        @Override
        public void move(float dx, float dy) {
            x += dx;
            y += dy;
        }

        @Override
        public void button(int which, boolean down) {
            did.append(which == Gestures.LEFT ? 'L' : 'R').append(down ? '+' : '-');
        }

        @Override
        public void scroll(int n, boolean sideways) {
            notches += n;
            did.append(sideways ? 's' : 'v');
        }

        @Override
        public void back() {
            did.append("back");
        }

        @Override
        public void home() {
            did.append("home");
        }
    });

    private void on(int what, int count, float x, float y, int ms) {
        g.on(what, count, x, y, t += ms);
    }

    private String did() {
        String s = did.toString();
        did.setLength(0);
        return s;
    }

    private void tap(int ms) {
        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.MOVE, 1, 52, 51, 20);
        on(Gestures.UP, 1, 52, 51, ms);
    }

    @Test
    public void aTapClicksAndAHeldOneIsTheMenu() {
        tap(60);
        assertEquals("L+L-", did());
        tap(600);
        assertEquals("R+R-", did());
        // A slow one is still a tap
        tap(350);
        assertEquals("L+L-", did());
        assertEquals("it stays where it is", 0, x + y, 0);
    }

    @Test
    public void aFingerMovesThePointer() {
        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.MOVE, 1, 54, 50, 20);
        assertEquals("not yet", 0, x, 0);
        on(Gestures.MOVE, 1, 60, 50, 20);
        assertEquals("and without a jump then", 0, x, 0);
        for (int n = 1; n <= 20; n++) on(Gestures.MOVE, 1, 60 + n, 50, 16);
        assertEquals("slowly it's exact", 9, x, 0.01);
        on(Gestures.UP, 1, 80, 50, 10);
        assertEquals("", did());
        x = 0;
        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.MOVE, 1, 60, 50, 8);
        for (int n = 1; n <= 10; n++) on(Gestures.MOVE, 1, 60 + 20 * n, 50, 10);
        assertTrue("quickly it goes further: " + x, x > 300);
        on(Gestures.UP, 1, 260, 50, 8);
    }

    @Test
    public void asFastAsSomebodyLikesIt() {
        g.setSpeeds(2, 0.5f);
        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.MOVE, 1, 60, 50, 20);
        for (int n = 1; n <= 20; n++) on(Gestures.MOVE, 1, 60 + n, 50, 16);
        assertEquals(18, x, 0.01);
        on(Gestures.UP, 1, 80, 50, 10);
        on(Gestures.DOWN, 1, 50, 300, 500);
        on(Gestures.MORE, 2, 80, 300, 20);
        for (int n = 1; n <= 60; n++) on(Gestures.MOVE, 2, 80, 300 - 3 * n, 30);
        assertEquals(3, notches);
    }

    @Test
    public void draggingWithATapBeforeOrAfterHolding() {
        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.UP, 1, 50, 50, 60);
        assertEquals("L+L-", did());
        on(Gestures.DOWN, 1, 52, 50, 100);
        assertEquals("L+", did());
        for (int n = 1; n <= 20; n++) on(Gestures.MOVE, 1, 52 + 2 * n, 50, 16);
        assertTrue(x > 12);
        on(Gestures.UP, 1, 92, 50, 16);
        assertEquals("L-", did());

        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.MOVE, 1, 51, 50, 500);
        assertEquals("", did());
        on(Gestures.MOVE, 1, 70, 50, 16);
        assertEquals("L+", did());
        on(Gestures.UP, 1, 70, 50, 300);
        assertEquals("L-", did());
    }

    @Test
    public void twoTapsAreTwoClicks() {
        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.UP, 1, 50, 50, 60);
        on(Gestures.DOWN, 1, 50, 50, 100);
        on(Gestures.UP, 1, 50, 50, 60);
        assertEquals("L+L-L+L-", did());
        on(Gestures.DOWN, 1, 50, 50, 100);
        assertEquals("the third one is a new one", "", did());
        on(Gestures.UP, 1, 50, 50, 60);
        assertEquals("L+L-", did());
    }

    @Test
    public void twoFingers() {
        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.MORE, 2, 80, 50, 20);
        on(Gestures.LESS, 2, 110, 50, 60);
        on(Gestures.UP, 1, 110, 50, 20);
        assertEquals("R+R-", did());

        // Up: what's further down
        on(Gestures.DOWN, 1, 50, 300, 500);
        on(Gestures.MORE, 2, 80, 300, 20);
        for (int n = 1; n <= 50; n++) on(Gestures.MOVE, 2, 80, 300 - 3 * n, 30);
        on(Gestures.LESS, 2, 110, 150, 100);
        on(Gestures.UP, 1, 110, 150, 20);
        assertEquals(5, notches);
        assertFalse(did().contains("R"));
        assertFalse("it stood still at the end", g.isRolling());
        assertEquals("the pointer stays", 0, x + y, 0);

        notches = 0;
        on(Gestures.DOWN, 1, 50, 100, 500);
        on(Gestures.MORE, 2, 80, 100, 20);
        for (int n = 1; n <= 20; n++) on(Gestures.MOVE, 2, 80 + 4 * n, 100, 30);
        on(Gestures.LESS, 2, 150, 100, 100);
        on(Gestures.UP, 1, 150, 100, 20);
        assertTrue(did().matches("s+"));
        assertTrue(notches < 0);
    }

    /** With a swing it rolls on, slower and slower, until somebody touches the pad */
    @Test
    public void itRollsOn() {
        on(Gestures.DOWN, 1, 50, 300, 500);
        on(Gestures.MORE, 2, 80, 300, 20);
        for (int n = 1; n <= 10; n++) on(Gestures.MOVE, 2, 80, 300 - 20 * n, 10);
        on(Gestures.LESS, 2, 110, 100, 10);
        on(Gestures.UP, 1, 110, 100, 10);
        assertTrue(g.isRolling());
        int before = notches, steps = 0;
        for (; g.isRolling() && steps < 1000; steps++) g.rollOn(t += 16);
        assertTrue("" + steps, steps > 30 && steps < 250);
        assertTrue(before + " " + notches, notches > before + 10 && notches < before + 80);

        on(Gestures.DOWN, 1, 50, 300, 500);
        on(Gestures.MORE, 2, 80, 300, 20);
        for (int n = 1; n <= 10; n++) on(Gestures.MOVE, 2, 80, 300 - 20 * n, 10);
        on(Gestures.LESS, 2, 110, 100, 10);
        on(Gestures.UP, 1, 110, 100, 10);
        assertTrue(g.isRolling());
        on(Gestures.DOWN, 1, 50, 300, 100);
        assertFalse(g.isRolling());
    }

    @Test
    public void threeFingers() {
        on(Gestures.DOWN, 1, 50, 300, 500);
        on(Gestures.MORE, 2, 80, 300, 20);
        on(Gestures.MORE, 3, 100, 300, 20);
        on(Gestures.LESS, 3, 100, 300, 60);
        on(Gestures.LESS, 2, 100, 300, 10);
        on(Gestures.UP, 1, 100, 300, 10);
        assertEquals("back", did());

        on(Gestures.DOWN, 1, 50, 300, 500);
        on(Gestures.MORE, 2, 80, 300, 20);
        on(Gestures.MORE, 3, 100, 300, 20);
        for (int n = 1; n <= 10; n++) on(Gestures.MOVE, 3, 100, 300 - 10 * n, 16);
        on(Gestures.LESS, 3, 100, 200, 16);
        on(Gestures.LESS, 2, 100, 200, 10);
        on(Gestures.UP, 1, 100, 200, 10);
        assertEquals("home", did());
    }

    /** Android took the fingers away: nothing stays pressed */
    @Test
    public void nothingStaysPressed() {
        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.UP, 1, 50, 50, 60);
        on(Gestures.DOWN, 1, 50, 50, 100);
        on(Gestures.CANCEL, 1, 50, 50, 100);
        assertEquals("L+L-L+L-", did());
        on(Gestures.DOWN, 1, 50, 50, 500);
        on(Gestures.UP, 1, 50, 50, 60);
        on(Gestures.DOWN, 1, 50, 50, 100);
        on(Gestures.MORE, 2, 80, 50, 50);
        assertEquals("L+L-L+L-", did());
    }
}
