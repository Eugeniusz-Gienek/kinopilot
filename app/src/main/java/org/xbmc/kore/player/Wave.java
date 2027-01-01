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
 * How loud a video or a song is, from its beginning to its end. It's filled while somebody listens to it (see WaveReader)
 * and drawn at the same time, so everything here can be called from any thread.
 */
final class Wave {
    /** More than there's room for on any screen */
    static final int SPOTS = 1000;
    /** 0: nobody has listened there yet. 1: silence. Up to 255: as loud as it gets */
    private static final byte[] NOTHING = new byte[SPOTS];
    private static final int VERSION = 1;
    /** One step of what's kept */
    private static final double STEP_DB = 0.35;
    /** So much is left of the quietest parts, and the rest shows the difference between them and the loudest ones */
    private static final float LEAST = 0.12f;
    /** How loud music is most of the time. As long as only some of it is known, it's measured by that */
    private static final float USUAL = 0.2f;

    enum State { LISTENING, DONE, NONE }

    private final double[] power = new double[SPOTS];
    private final int[] heard = new int[SPOTS];
    private State state = State.LISTENING;
    private volatile int version;

    /** Changes with each news */
    int version() {
        return version;
    }

    synchronized State state() {
        return state;
    }

    /** That's all there will be. None: there's no sound in it, or nobody can read it */
    synchronized void is(State now) {
        state = now;
        version++;
    }

    static int spot(long timeUs, long lengthUs) {
        return (int) Math.max(0, Math.min(SPOTS - 1, timeUs * SPOTS / Math.max(1, lengthUs)));
    }

    /** Where it begins */
    static long time(int spot, long lengthUs) {
        return lengthUs * spot / SPOTS;
    }

    /** The sum of the squares of so many samples (from -1 to 1) */
    synchronized void add(int spot, double squares, int samples) {
        if (spot < 0 || spot >= SPOTS || samples <= 0) return;
        power[spot] += squares;
        heard[spot] += samples;
        version++;
    }

    /** Nothing was there to be heard */
    synchronized void silence(int from, int to) {
        for (int n = Math.max(0, from); n < Math.min(SPOTS, to); n++) if (heard[n] == 0) heard[n] = 1;
        version++;
    }

    synchronized boolean knows(int spot) {
        return heard[spot] > 0;
    }

    /** The first one from there on nobody has listened to, or SPOTS */
    synchronized int unknown(int from) {
        int n = Math.max(0, from);
        while (n < SPOTS && heard[n] > 0) n++;
        return n;
    }

    /**
     * As many bars as there's room for, from 0 (silence) to 1 (the loudest). Below 0: nobody knows yet.
     *
     * It's the loudness and not the peaks: those are at the top all the time in today's music. And even that hardly changes
     * in some, so what's drawn goes from the quietest parts to the loudest ones of this very song.
     */
    synchronized float[] bars(int count) {
        float[] all = new float[Math.max(0, count)];
        for (int n = 0; n < all.length; n++) {
            int from = (int) ((long) n * SPOTS / count), to = Math.max(from + 1, (int) ((long) (n + 1) * SPOTS / count));
            double sum = 0;
            int known = 0;
            for (int s = from; s < to; s++) {
                if (heard[s] == 0) continue;
                sum += power[s] / heard[s];
                known++;
            }
            all[n] = known == 0 ? -1 : (float) Math.sqrt(sum / known);
        }
        // From a long film only pieces are heard, and there may be none for this bar
        if (state == State.DONE) fill(all);
        return stretch(all, state == State.LISTENING ? USUAL : 0);
    }

    private static void fill(float[] all) {
        int last = -1;
        for (int n = 0; n < all.length; n++) {
            if (all[n] < 0) continue;
            for (int k = last + 1; k < n; k++) all[k] = last < 0 ? all[n] : all[last] + (all[n] - all[last]) * (k - last) / (n - last);
            last = n;
        }
        if (last >= 0) Arrays.fill(all, last + 1, all.length, all[last]);
    }

    private static float[] stretch(float[] all, float usual) {
        float[] known = new float[all.length];
        int count = 0;
        for (float v : all) if (v >= 0) known[count++] = v;
        if (count == 0) return all;
        Arrays.sort(known, 0, count);
        // Not the very loudest: a single bang would make everything else small
        float most = Math.max(known[Math.round((count - 1) * 0.98f)], usual * (all.length - count) / all.length), least = known[Math.round((count - 1) * 0.05f)];
        float low = most < 1e-4f ? 0 : 0.8f * least / most;
        for (int n = 0; n < all.length; n++) {
            if (all[n] < 0) continue;
            float v = most < 1e-4f ? 0 : all[n] / most;
            all[n] = v == 0 ? 0 : Math.max(0, Math.min(1, LEAST + (1 - LEAST) * (v - low) / (1 - low)));
        }
        return all;
    }

    /** That much quieter than the music is no music any more. A spot has to be in such company to count */
    private static final double QUIET = Math.pow(10, -2.3);
    private static final long COMPANY_MS = 5000;

    /**
     * Where the music seems to begin and to end, in ms: what's nearly silent before and after it isn't a part of it. It can't
     * tell music from talking. Null as long as it isn't known.
     */
    @Nullable
    synchronized long[] music(long lengthMs) {
        if (state != State.DONE || lengthMs <= 0) return null;
        double[] all = new double[SPOTS], known = new double[SPOTS];
        int count = 0;
        for (int n = 0; n < SPOTS; n++) {
            all[n] = heard[n] == 0 ? -1 : power[n] / heard[n];
            if (all[n] >= 0) known[count++] = all[n];
        }
        if (count < SPOTS / 2) return null;
        Arrays.sort(known, 0, count);
        double least = known[Math.round((count - 1) * 0.7f)] * QUIET;
        if (least <= 0) return null;
        int company = (int) Math.max(2, Math.min(SPOTS / 10, COMPANY_MS * SPOTS / lengthMs)), first = -1, last = -1;
        for (int n = 0; n < SPOTS; n++) {
            if (all[n] < least) continue;
            if (first < 0 && loud(all, n, n + company, least)) first = n;
            if (loud(all, n + 1 - company, n + 1, least)) last = n;
        }
        if (first < 0 || last < first) return null;
        return new long[]{lengthMs * first / SPOTS, lengthMs * (last + 1) / SPOTS};
    }

    /** Most of them are */
    private static boolean loud(double[] all, int from, int to, double least) {
        from = Math.max(0, from);
        to = Math.min(SPOTS, to);
        int is = 0;
        for (int n = from; n < to; n++) if (all[n] >= least || all[n] < 0) is++;
        return is >= (to - from) * 0.75f;
    }

    // ---- For the next time

    synchronized byte[] save() {
        byte[] b = new byte[SPOTS + 1];
        b[0] = VERSION;
        for (int n = 0; n < SPOTS; n++) {
            if (heard[n] == 0) continue;
            double db = 10 * Math.log10(Math.max(1e-12, power[n] / heard[n]));
            b[n + 1] = (byte) Math.max(1, Math.min(255, 255 + Math.round(db / STEP_DB)));
        }
        return b;
    }

    /** False: there's nothing in it that makes sense */
    synchronized boolean load(@Nullable byte[] b) {
        if (b == null || b.length != SPOTS + 1 || b[0] != VERSION || Arrays.equals(NOTHING, Arrays.copyOfRange(b, 1, b.length))) return false;
        for (int n = 0; n < SPOTS; n++) {
            int is = b[n + 1] & 255;
            heard[n] = is == 0 ? 0 : 1;
            power[n] = is <= 1 ? 0 : Math.pow(10, (is - 255) * STEP_DB / 10);
        }
        state = State.DONE;
        version++;
        return true;
    }
}
