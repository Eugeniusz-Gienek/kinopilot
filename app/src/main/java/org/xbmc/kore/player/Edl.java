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
 * What Kodi itself leaves out of a video, by the edit list (.edl) next to it. Kodi's time is the time without that then, so
 * there are two: the video's own and Kodi's.
 */
public final class Edl {
    public static final Edl NONE = new Edl(new long[0]);
    /** As the receiver writes them: the end goes on for that long after the video's end */
    private static final long BEYOND_MS = 2000, LEAST_LEFT_MS = 10_000;

    /** From, to, from, to... in the video's own time */
    private final long[] at;

    private Edl(long[] at) {
        this.at = at;
    }

    /** What Kodi makes of such a file. Only cuts are of interest here: nothing else changes the time */
    public static Edl parse(@Nullable String text) {
        if (text == null) return NONE;
        long[] at = new long[0];
        for (String line : text.split("\r?\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 3 || f[0].startsWith("##") || !f[2].equals("0")) continue;
            long from = ms(f[0]), to = ms(f[1]);
            if (from < 0 || from >= to) continue;
            boolean apart = true;
            for (int i = 0; i < at.length; i += 2) apart &= to < at[i] || from > at[i + 1];
            if (!apart) continue;
            at = Arrays.copyOf(at, at.length + 2);
            at[at.length - 2] = from;
            at[at.length - 1] = to;
            // They're apart, so that sorts them in pairs
            Arrays.sort(at);
        }
        return at.length == 0 ? NONE : new Edl(at);
    }

    /** "12.345" or "0:00:12.345". Less than 0: neither */
    private static long ms(String s) {
        try {
            double all = 0;
            for (String part : s.split(":")) all = all * 60 + Double.parseDouble(part);
            return Math.round(all * 1000);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** What the receiver writes for that */
    static Edl like(Cuts c, long lengthMs) {
        if (c.isEmpty() || lengthMs - c.length() < LEAST_LEFT_MS) return NONE;
        long[] at = new long[2 * c.count()];
        for (int i = 0; i < c.count(); i++) {
            at[2 * i] = c.isBeginning(i) ? 0 : c.from(i);
            at[2 * i + 1] = c.isEnd(i, lengthMs) ? lengthMs + BEYOND_MS : c.to(i);
        }
        return new Edl(at);
    }

    public boolean isEmpty() {
        return at.length == 0;
    }

    /** Where in the video it is when Kodi says that */
    public long real(long kodiMs) {
        long ms = kodiMs;
        for (int i = 0; i < at.length; i += 2) if (ms >= at[i]) ms += at[i + 1] - at[i];
        return ms;
    }

    /** What Kodi calls that place. Within what it leaves out it's where that begins */
    public long kodi(long realMs) {
        long ms = realMs;
        for (int i = 0; i < at.length; i += 2) if (realMs > at[i]) ms -= Math.min(realMs, at[i + 1]) - at[i];
        return ms;
    }

    /** The whole video's length, from what Kodi says its length is */
    public long length(long kodiMs) {
        long all = kodiMs;
        for (int i = 0; i < at.length; i += 2) all += at[i + 1] - at[i];
        return all;
    }

    /** What's left to do for somebody else, in Kodi's time */
    Cuts left(Cuts all) {
        if (isEmpty()) return all;
        long[] left = new long[2 * all.count()];
        for (int i = 0; i < all.count(); i++) {
            left[2 * i] = kodi(all.from(i));
            left[2 * i + 1] = kodi(all.to(i));
        }
        return Cuts.of(left);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Edl && Arrays.equals(at, ((Edl) o).at);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(at);
    }
}
