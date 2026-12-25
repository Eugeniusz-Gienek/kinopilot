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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Black bars that are a part of the video itself: how much of it they take on each side, 0 to 1 */
final class Bars {
    static final Bars NONE = new Bars(0, 0, 0, 0);

    final float left, top, right, bottom;

    Bars(float left, float top, float right, float bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    boolean any() {
        return left + top + right + bottom > 0;
    }

    /** What's left of the video's size between them */
    float across() {
        return 1 - left - right;
    }

    float down() {
        return 1 - top - bottom;
    }

    boolean same(Bars o) {
        return left == o.left && top == o.top && right == o.right && bottom == o.bottom;
    }

    @NonNull
    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%.1f%% top, %.1f%% bottom, %.1f%% left, %.1f%% right", top * 100, bottom * 100, left * 100, right * 100);
    }

    // ---- One moment of the video

    /** Two sides that belong together, and what's between them */
    static final class Pair {
        /** How far it's black from the one side and from the other, 0 to 1 */
        final float a, b;
        /** How much of the picture's edges, where the black ends, has something on it. The bars of a film end in a full line, a logo on black doesn't */
        final float edge;

        Pair(float a, float b, float edge) {
            this.a = a;
            this.b = b;
            this.edge = edge;
        }
    }

    static final class Look {
        /** Null: it's all black, so there's nothing to learn from it */
        @Nullable final Pair upright, across;

        Look(@Nullable Pair upright, @Nullable Pair across) {
            this.upright = upright;
            this.across = across;
        }
    }

    /** Bars aren't always completely black, and next to a picture they never are (0 to 255) */
    private static final int LIT = 26, BRIGHT = 70;

    /** The brightest of the three colors */
    private static int light(int c) {
        return Math.max(c >> 16 & 255, Math.max(c >> 8 & 255, c & 255));
    }

    /**
     * A line is a part of the picture if a good piece of it is lit. Compressing a video leaves some dirt next to the picture's
     * edge, but that's never bright. Subtitles are, so a few spots of them are enough
     */
    private static boolean picture(int lit, int bright, int of) {
        return lit > of * 8 / 100 || bright > Math.max(1, of / 200);
    }

    /** From a small picture of the whole video, bars and all */
    static Look look(int[] pixels, int w, int h) {
        int[] rows = new int[h], columns = new int[w], brightRows = new int[h], brightColumns = new int[w];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int l = light(pixels[y * w + x]);
            if (l > LIT) rows[y]++;
            if (l > BRIGHT) brightRows[y]++;
        }
        int top = 0, bottom = 0, left = 0, right = 0;
        while (top < h && !picture(rows[top], brightRows[top], w)) top++;
        if (top == h) return new Look(null, null);
        while (!picture(rows[h - 1 - bottom], brightRows[h - 1 - bottom], w)) bottom++;
        int high = h - top - bottom;
        for (int y = top; y < h - bottom; y++) for (int x = 0; x < w; x++) {
            int l = light(pixels[y * w + x]);
            if (l > LIT) columns[x]++;
            if (l > BRIGHT) brightColumns[x]++;
        }
        while (left < w && !picture(columns[left], brightColumns[left], high)) left++;
        if (left == w) return new Look(null, null);
        while (!picture(columns[w - 1 - right], brightColumns[w - 1 - right], high)) right++;
        return new Look(pair(rows, top, bottom, w), pair(columns, left, right, high));
    }

    private static Pair pair(int[] lit, int a, int b, int of) {
        int n = lit.length, one = 0, other = 0;
        // The very first line can be half black
        for (int k = 0; k < 4; k++) {
            one = Math.max(one, lit[Math.min(n - 1, a + k)]);
            other = Math.max(other, lit[Math.max(0, n - 1 - b - k)]);
        }
        return new Pair((float) a / n, (float) b / n, (float) Math.min(one, other) / Math.max(1, of));
    }

    // ---- And all of it

    /**
     * Finds out about two sides while the video plays. The usual ones have their bars from the beginning to the end. Many
     * begin with somebody's logo over all of it, or end like that with who made it: that doesn't count. But if the bars come
     * and go in between, somebody wanted it like that, and nothing is cut off
     */
    static final class Watch {
        enum State { LEARNING, CUT, LEAVE }

        /** Narrower than the first: no bars. Wider than the second: bars. In between it's hard to say */
        private static final float NOTHING = 0.010f, SOME = 0.013f;
        /** That much more or less is still the same bar, with some dirt at its edge. And both sides are as good as equal */
        private static final float SAME = 0.012f, EVEN = 0.02f;
        /** How much of an edge has to be seen to be sure right away, or to count at all */
        private static final float CLEAR = 0.4f, FAINT = 0.15f;
        private static final float ENOUGH = 4, FOR_FAINT = 0.2f;
        private static final long LONG_ENOUGH_MS = 1800, WITHOUT_MS = 1000;
        private static final int WITHOUT = 3;
        /** From here on (in percent) it may be the credits already when the bars go away */
        private static final int LATE = 60;

        private final float most;
        private State state = State.LEARNING;
        private float a, b, weight;
        /** What was seen so far of the bars that it seems to be */
        private final List<Float> as = new ArrayList<>(), bs = new ArrayList<>();
        /** Everything that was seen between the logo and the credits: when, and how far it was black from both sides */
        private final List<float[]> all = new ArrayList<>();
        private static final int REMEMBER = 5000;
        /** Where bars were seen first, where the ones being looked at are from and to */
        private long from = Long.MAX_VALUE, first, last;
        /** Where the bars went away late in the video. Maybe that's the credits, or else they come back */
        private long to = Long.MAX_VALUE;
        private boolean away;
        private int without, inTheWay, flashes, mistakes, over, back;
        private long withoutFirst, withoutLast;

        /** Most: how much both can take together */
        Watch(float most) {
            this.most = most;
        }

        /** As it was found out some other time */
        Watch(float most, State state, float a, float b, long from, long to) {
            this(most);
            this.to = to;
            this.state = state;
            this.a = a;
            this.b = b;
            this.from = from;
        }

        State state() {
            return state;
        }

        float a() {
            return state == State.CUT && !away ? a : 0;
        }

        float b() {
            return state == State.CUT && !away ? b : 0;
        }

        /** The bars it knows, also while they aren't cut off for a moment */
        float[] known() {
            return new float[]{a, b};
        }

        long from() {
            return from;
        }

        long to() {
            return to;
        }

        /** Something just got in the way of what's been decided: better look again soon */
        boolean suspicious() {
            return inTheWay > 0;
        }

        /** Until there: a logo. In a film there may be several */
        static long intro(long duration) {
            return Math.min(duration * 15 / 100, Math.max(10_000, duration / 50));
        }

        /** From there on: who made it */
        static long credits(long duration) {
            return duration - Math.min(duration * 15 / 100, 600_000);
        }

        /** True if it knows better now */
        boolean see(@Nullable Pair p, long at, long duration) {
            if (p == null || state == State.LEAVE || duration <= 0) return false;
            // Bars that were there once end any intro
            boolean intro = at < Math.min(from, intro(duration)), credits = at > Math.min(to, credits(duration));
            if (state == State.CUT) return !intro && (credits ? atTheEnd(p) : check(p, at, at > duration / 100 * LATE));
            if (credits) return false;
            if (!intro && all.size() < REMEMBER) all.add(new float[]{at / 1000f, p.a, p.b});
            if (Math.min(p.a, p.b) < NOTHING) {
                weight = 0;
                if (intro) return false;
                if (without++ == 0) withoutFirst = withoutLast = at;
                withoutFirst = Math.min(withoutFirst, at);
                withoutLast = Math.max(withoutLast, at);
                if (without < WITHOUT || withoutLast - withoutFirst < WITHOUT_MS) return false;
                state = State.LEAVE;
                return true;
            }
            learn(p, at);
            if (weight < ENOUGH || last - first < LONG_ENOUGH_MS) return false;
            a = usual(as);
            b = usual(bs);
            from = Math.min(from, first);
            inTheWay = 0;
            // It's black there now, but was it always?
            state = wasPicture() ? State.LEAVE : State.CUT;
            return true;
        }

        /** Before there were bars, and longer than a logo takes, there was something to see in their place */
        private boolean wasPicture() {
            int n = 0;
            float least = Float.MAX_VALUE, most = 0;
            for (float[] l : all) {
                if (l[1] >= a - SAME && l[2] >= b - SAME) continue;
                n++;
                least = Math.min(least, l[0]);
                most = Math.max(most, l[0]);
            }
            return n >= WITHOUT && most - least >= WITHOUT_MS / 1000f;
        }

        private void learn(Pair p, long at) {
            // Wider than thought is just something dark at the edge. Narrower means that it was something dark until now
            boolean wider = p.a > a + SAME || p.b > b + SAME, narrower = p.a < a - SAME || p.b < b - SAME;
            if (weight > 0 && wider && !narrower) return;
            if (weight == 0 || narrower) {
                weight = 0;
                as.clear();
                bs.clear();
                if (p.a < SOME || p.b < SOME || p.a + p.b > most || Math.abs(p.a - p.b) > EVEN || p.edge < FAINT) return;
                // What comes next is compared with this one, so that it can't wander off
                a = p.a;
                b = p.b;
                first = last = at;
            }
            if (p.edge < FAINT) return;
            as.add(p.a);
            bs.add(p.b);
            first = Math.min(first, at);
            last = Math.max(last, at);
            weight += p.edge >= CLEAR ? 1 : FOR_FAINT;
        }

        /** A little narrower than most of the time: better a line of black than one of the picture gone */
        private static float usual(List<Float> seen) {
            Collections.sort(seen);
            return seen.get(seen.size() / 4);
        }

        private boolean check(Pair p, long at, boolean late) {
            // Somebody went back to where they were still there
            boolean again = away;
            away = false;
            if (p.a >= a - SAME && p.b >= b - SAME) {
                inTheWay = 0;
                return again;
            }
            boolean gone = Math.min(p.a, p.b) < NOTHING;
            if (gone) flashes++;
            // Once can be a flash. Some clips tear their bars off for just a moment, but not only once
            if (++inTheWay < 2 && flashes < 2) return again;
            inTheWay = flashes = 0;
            if (gone && late) {
                // For now there's all of it to see. The next time it's known what this is
                to = at - 2 * WITHOUT_MS;
                away = true;
                over = WITHOUT;
                back = 0;
                return true;
            }
            weight = 0;
            // All the way to the edge: they do move. Otherwise it may have been a mistake, but not twice
            state = gone || ++mistakes > 1 ? State.LEAVE : State.LEARNING;
            return true;
        }

        /** The credits can be as big as they want, but if the picture comes back with its bars, it wasn't them */
        private boolean atTheEnd(Pair p) {
            if (Math.min(p.a, p.b) < NOTHING) {
                over++;
                back = 0;
            } else if (over >= WITHOUT && p.edge >= CLEAR && Math.abs(p.a - a) <= SAME && Math.abs(p.b - b) <= SAME && ++back >= ENOUGH) {
                state = State.LEAVE;
                return true;
            }
            return false;
        }
    }
}
