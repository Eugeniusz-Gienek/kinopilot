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

/**
 * Fingers on a touchpad, as a laptop understands them: one moves the pointer, a tap clicks, held still it's the menu, held
 * and then moved it drags (or a tap and then a held one), two fingers scroll and tap for the right button, three go back or
 * home. Distances are in dp, times in milliseconds. It knows nothing of Android, so it can be tested without a phone.
 */
final class Gestures {
    static final int LEFT = 0, RIGHT = 1;

    interface Does {
        /** The pointer, by that much */
        void move(float dx, float dy);

        void button(int which, boolean down);

        /** So many notches of a wheel: down (or right) is more than 0 */
        void scroll(int notches, boolean sideways);

        void back();

        void home();
    }

    static final int DOWN = 0, MORE = 1, MOVE = 2, LESS = 3, UP = 4, CANCEL = 5;

    /** Less than that is a finger that holds still */
    private static final float SLOP = 8;
    private static final long TAP_MS = 250, AGAIN_MS = 300, HOLD_MS = 450;
    private static final float AGAIN_NEAR = 40;
    /** One notch. The lists in Kodi move by a row then */
    private static final float NOTCH = 26;
    /** When two fingers leave while moving, it rolls on: slower and slower, and it stops when somebody touches the pad */
    private static final float ROLLS_FROM = 0.35f, ROLLS_MOST = 3.5f, SLOWS_IN_MS = 420;

    private final Does does;

    private int fingers;
    private float downX, downY, x, y;
    private long downAt, movedAt, tappedAt = -10_000;
    private float tappedX, tappedY;
    private boolean moved, dragging, canceled;
    /** Two fingers: undecided, up and down, or sideways */
    private int way;
    private static final int NO_WAY = 0, UPRIGHT = 1, SIDEWAYS = 2;
    private float rest, speed;
    private long rolledAt;
    private boolean rolling;
    /** As somebody likes it: 1 is as it comes */
    private float pointers = 1, scrolls = 1;

    void setSpeeds(float pointer, float scrolling) {
        pointers = pointer;
        scrolls = scrolling;
    }

    Gestures(Does does) {
        this.does = does;
    }

    /**
     * @param count How many fingers are on the pad, with the one that comes or goes
     * @param x     In the middle of them, and y too
     */
    void on(int what, int count, float x, float y, long at) {
        switch (what) {
            case DOWN:
                rolling = false;
                fingers = 1;
                moved = canceled = false;
                begin(x, y, at);
                // A tap, and now one that may stay: it drags. Let go at once, and it's the second click of two
                if (at - tappedAt < AGAIN_MS && near(x - tappedX, y - tappedY, AGAIN_NEAR)) {
                    dragging = true;
                    does.button(LEFT, true);
                }
                break;
            case MORE:
                if (dragging) letGo();
                if (count > fingers) fingers = count;
                // The middle has jumped: from here it counts. A finger that comes late doesn't make a tap of it
                moved |= at - downAt > TAP_MS;
                this.x = downX = x;
                this.y = downY = y;
                movedAt = at;
                way = NO_WAY;
                rest = speed = 0;
                break;
            case MOVE:
                if (!canceled) move(count, x, y, at);
                break;
            case LESS:
                // What's left of them only waits to be lifted, too
                if (fingers == 2 && !canceled) letRoll(at);
                this.x = x;
                this.y = y;
                canceled |= moved;
                break;
            case UP:
                up(x, y, at);
                break;
            default:
                if (dragging) letGo();
                fingers = 0;
                rolling = false;
                break;
        }
    }

    private void begin(float x, float y, long at) {
        this.x = downX = x;
        this.y = downY = y;
        downAt = movedAt = at;
        way = NO_WAY;
        rest = speed = 0;
    }

    private static boolean near(float dx, float dy, float most) {
        return Math.hypot(dx, dy) <= most;
    }

    private void letGo() {
        dragging = false;
        does.button(LEFT, false);
    }

    private void move(int count, float x, float y, long at) {
        if (count < fingers) return;
        if (!moved || way == NO_WAY && fingers > 1) {
            if (near(x - downX, y - downY, SLOP)) return;
            // Held for a while, and now it goes: with the button down
            if (fingers == 1 && !dragging && at - downAt >= HOLD_MS) {
                dragging = true;
                does.button(LEFT, true);
            }
            moved = true;
            way = Math.abs(y - downY) >= Math.abs(x - downX) ? UPRIGHT : SIDEWAYS;
            this.x = x;
            this.y = y;
            movedAt = at;
            return;
        }
        float dx = x - this.x, dy = y - this.y;
        long ms = Math.max(1, at - movedAt);
        this.x = x;
        this.y = y;
        movedAt = at;
        if (fingers == 1) {
            float gain = pointers * gain((float) Math.hypot(dx, dy) / ms);
            does.move(dx * gain, dy * gain);
        } else if (fingers == 2) {
            float by = way == UPRIGHT ? dy : dx;
            speed = 0.6f * speed + 0.4f * by / ms;
            scroll(by);
        }
    }

    /** The faster a finger, the further the pointer: slowly it's exact, and quickly one swipe crosses the screen */
    static float gain(float dpPerMs) {
        return 0.45f + Math.max(0, Math.min(1.6f, (dpPerMs - 0.15f) * 1.2f));
    }

    /** Fingers up show what's further down, as on the phone itself */
    private void scroll(float by) {
        rest -= by * scrolls;
        int notches = (int) (rest / NOTCH);
        if (notches == 0) return;
        rest -= notches * NOTCH;
        does.scroll(notches, way == SIDEWAYS);
    }

    private void letRoll(long at) {
        if (way == NO_WAY || Math.abs(speed) < ROLLS_FROM || at - movedAt > 60) return;
        speed = Math.max(-ROLLS_MOST, Math.min(ROLLS_MOST, speed));
        rolling = true;
        rolledAt = at;
    }

    boolean isRolling() {
        return rolling;
    }

    /** From time to time while it's rolling */
    void rollOn(long at) {
        if (!rolling) return;
        long ms = at - rolledAt;
        if (ms <= 0) return;
        rolledAt = at;
        scroll(speed * ms);
        speed *= (float) Math.exp(-ms / SLOWS_IN_MS);
        if (Math.abs(speed) < 0.06f) rolling = false;
    }

    private void up(float x, float y, long at) {
        int were = fingers;
        fingers = 0;
        if (dragging) {
            letGo();
            // The second of two clicks: a third one is another click then, not a drag
            tappedAt = -10_000;
            return;
        }
        if (were == 3 && moved) {
            if (way == UPRIGHT && this.y < downY) does.home();
            else if (way == SIDEWAYS) does.back();
            return;
        }
        if (moved) return;
        long ms = at - downAt;
        if (were == 1) {
            if (ms >= HOLD_MS) {
                click(RIGHT);
            } else {
                click(LEFT);
                tappedAt = at;
                tappedX = x;
                tappedY = y;
            }
        } else if (ms < 2 * TAP_MS) {
            if (were == 2) click(RIGHT);
            else if (were == 3) does.back();
        }
    }

    private void click(int which) {
        does.button(which, true);
        does.button(which, false);
    }
}
