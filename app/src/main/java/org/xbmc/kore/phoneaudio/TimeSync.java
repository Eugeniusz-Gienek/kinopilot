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

import java.util.Arrays;

/**
 * How far the server's clock is from ours, as Snapcast works it out: each Time exchange gives the trip there
 * (server received - client sent) and back (client received - server sent); half their difference is the offset,
 * the network time cancelling out. The median of the last ones is used, so a slow trip doesn't throw it off.
 */
final class TimeSync {
    private final long[] diffs = new long[100];
    private int count, next;
    private volatile long offsetUs;
    private volatile boolean valid;

    /**
     * @param toServerUs Server received - client sent (the Time answer's payload)
     * @param toClientUs Client received - server sent
     */
    synchronized void add(long toServerUs, long toClientUs) {
        diffs[next] = (toServerUs - toClientUs) / 2;
        next = (next + 1) % diffs.length;
        if (count < diffs.length) count++;
        long[] sorted = Arrays.copyOf(diffs, count);
        Arrays.sort(sorted);
        offsetUs = sorted[count / 2];
        valid = true;
    }

    boolean isValid() {
        return valid;
    }

    synchronized int samples() {
        return count;
    }

    /** Server time minus ours */
    long offsetUs() {
        return offsetUs;
    }

    long serverToLocalUs(long serverUs) {
        return serverUs - offsetUs;
    }

    long localToServerUs(long localUs) {
        return localUs + offsetUs;
    }
}
