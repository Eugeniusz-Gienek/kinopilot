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

import androidx.annotation.Nullable;

import java.util.Arrays;

/**
 * The parts of a video that aren't played: what comes before the music, and after it. In milliseconds of the whole video,
 * sorted and apart from each other. The video itself stays as it is.
 */
final class Cuts {
    static final Cuts NONE = new Cuts(new long[0]);
    /** That near to the beginning is the beginning, and that near to the end is the end */
    static final long EDGE_MS = 1000, REST_MS = 2500;
    /** Shorter ones aren't worth a jump, and shorter bits between two aren't worth a stop */
    private static final long LEAST_MS = 700;

    /** From, to, from, to... */
    private final long[] at;

    private Cuts(long[] at) {
        this.at = at;
    }

    /** In any order: from, to, from, to... */
    static Cuts of(long... fromTo) {
        int n = fromTo.length / 2;
        long[][] all = new long[n][];
        for (int i = 0; i < n; i++) all[i] = new long[]{Math.max(0, fromTo[2 * i]), fromTo[2 * i + 1]};
        Arrays.sort(all, (a, b) -> Long.compare(a[0], b[0]));
        long[] at = new long[2 * n];
        int count = 0;
        for (long[] c : all) {
            if (c[1] - c[0] < LEAST_MS) continue;
            if (count > 0 && c[0] - at[count - 1] < LEAST_MS) {
                at[count - 1] = Math.max(at[count - 1], c[1]);
            } else {
                at[count++] = c[0];
                at[count++] = c[1];
            }
        }
        return count == 0 ? NONE : new Cuts(Arrays.copyOf(at, count));
    }

    /** Only from there to there, and without what's cut in between */
    static Cuts around(long begins, long ends, long lengthMs, Cuts between) {
        long[] all = Arrays.copyOf(between.at, between.at.length + 4);
        for (int i = 0; i < between.at.length; i++) all[i] = Math.max(begins, Math.min(ends, all[i]));
        int n = between.at.length;
        all[n] = 0;
        all[n + 1] = begins <= EDGE_MS / 2 ? 0 : begins;
        all[n + 2] = ends >= lengthMs - EDGE_MS / 2 ? lengthMs : ends;
        all[n + 3] = lengthMs;
        return of(all);
    }

    boolean isEmpty() {
        return at.length == 0;
    }

    int count() {
        return at.length / 2;
    }

    long from(int i) {
        return at[2 * i];
    }

    long to(int i) {
        return at[2 * i + 1];
    }

    boolean isBeginning(int i) {
        return i == 0 && from(0) <= EDGE_MS;
    }

    /** Nothing worth playing comes after it */
    boolean isEnd(int i, long lengthMs) {
        return i == count() - 1 && to(i) >= lengthMs - REST_MS;
    }

    /** Where it starts to be played */
    long begins() {
        return isEmpty() || !isBeginning(0) ? 0 : to(0);
    }

    long ends(long lengthMs) {
        int last = count() - 1;
        return last < 0 || !isEnd(last, lengthMs) ? lengthMs : from(last);
    }

    /** What's cut out of the middle */
    Cuts between(long lengthMs) {
        int first = !isEmpty() && isBeginning(0) ? 1 : 0, last = count() - (!isEmpty() && isEnd(count() - 1, lengthMs) ? 1 : 0);
        return last <= first ? NONE : new Cuts(Arrays.copyOfRange(at, 2 * first, 2 * last));
    }

    /** The one that's there, or -1 */
    int in(long ms) {
        for (int i = 0; i < count(); i++) if (ms >= from(i) && ms < to(i)) return i;
        return -1;
    }

    /** The first one that begins after that, or -1 */
    int after(long ms) {
        for (int i = 0; i < count(); i++) if (from(i) > ms) return i;
        return -1;
    }

    /** All of them together */
    long length() {
        long all = 0;
        for (int i = 0; i < count(); i++) all += to(i) - from(i);
        return all;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Cuts && Arrays.equals(at, ((Cuts) o).at);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(at);
    }

    /** To keep it: "0-14200 232000-260000" */
    @Override
    public String toString() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < count(); i++) b.append(i == 0 ? "" : " ").append(from(i)).append('-').append(to(i));
        return b.toString();
    }

    static Cuts parse(@Nullable String kept) {
        if (kept == null || kept.trim().isEmpty()) return NONE;
        String[] all = kept.trim().split("[ -]");
        long[] at = new long[all.length];
        try {
            for (int i = 0; i < all.length; i++) at[i] = Long.parseLong(all[i]);
        } catch (NumberFormatException e) {
            return NONE;
        }
        return of(at);
    }
}
