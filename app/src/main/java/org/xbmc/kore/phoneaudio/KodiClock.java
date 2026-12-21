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
package org.xbmc.kore.phoneaudio;

/**
 * Where Kodi's playback is, on the phone's clock, from what Kodi answers when asked for the playing time.
 * <p>
 * Kodi's answer is late twice over: the request takes a while there and back, and Kodi only updates the time it
 * reports every 200 ms or so (VideoPlayer's play state). So each answer says Kodi was at least that far at the
 * moment it answered; the answer that was freshest says it best. Kept: the largest of (reported - moment asked,
 * halfway), over the answers since the last jump. The more answers, the closer it gets.
 */
final class KodiClock {
    /** Answers that took longer than this aren't worth much */
    static final long SLOW_MS = 200;
    /** An answer this much later than expected, or this much earlier: Kodi jumped (seek, next chapter...) */
    static final long JUMP_AHEAD_MS = 300, JUMP_BACK_MS = 700;
    private static final int KEEP = 60;
    private static final long KEEP_MS = 30000;

    private final long[] offsets = new long[KEEP];
    private final long[] times = new long[KEEP];
    private int count, next;
    private double speed;
    private long stillAt = -1;
    private boolean jumped;

    /** Forget it all (another file, stopped) */
    void reset() {
        count = 0;
        next = 0;
        speed = 0;
        stillAt = -1;
        jumped = false;
    }

    /**
     * An answer from Kodi
     * @param sentMs The phone's clock when asked
     * @param receivedMs The phone's clock when answered
     * @param kodiMs Kodi's playing time
     * @param kodiSpeed Kodi's speed: 1 playing, 0 paused, else fast forward or rewind
     */
    void add(long sentMs, long receivedMs, long kodiMs, double kodiSpeed) {
        long rtt = receivedMs - sentMs;
        if (kodiSpeed != 1) {
            if (speed == 1 || kodiSpeed != speed) jumped = true;
            count = 0;
            next = 0;
            speed = kodiSpeed;
            stillAt = kodiMs;
            return;
        }
        if (speed != 1) {
            // Just started or resumed
            count = 0;
            next = 0;
            jumped = true;
        }
        speed = 1;
        stillAt = -1;
        if (rtt < 0 || rtt > SLOW_MS) return;
        long offset = kodiMs - (sentMs + rtt / 2);
        if (count > 0) {
            long best = best(receivedMs);
            if (offset > best + JUMP_AHEAD_MS || offset < best - JUMP_BACK_MS) {
                count = 0;
                next = 0;
                jumped = true;
            }
        }
        offsets[next] = offset;
        times[next] = receivedMs;
        next = (next + 1) % KEEP;
        if (count < KEEP) count++;
    }

    private long best(long nowMs) {
        long best = Long.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            if (nowMs - times[i] > KEEP_MS && count > 1) continue;
            if (offsets[i] > best) best = offsets[i];
        }
        return best == Long.MIN_VALUE ? offsets[(next - 1 + KEEP) % KEEP] : best;
    }

    /** Kodi plays at normal speed and there's an answer to go by */
    boolean playing() {
        return speed == 1 && count > 0;
    }

    /** How many answers it goes by: the more, the closer */
    int answers() {
        return count;
    }

    /** Paused (or fast forward, rewind): where Kodi stands; -1 when playing or not known */
    long stillAt() {
        return stillAt;
    }

    double speed() {
        return speed;
    }

    /** Kodi's playing time now, on the phone's clock at nowMs (only when playing()) */
    long kodiAt(long nowMs) {
        return nowMs + best(nowMs);
    }

    /** Kodi jumped, paused or resumed since last asked */
    boolean takeJump() {
        boolean j = jumped;
        jumped = false;
        return j;
    }
}
