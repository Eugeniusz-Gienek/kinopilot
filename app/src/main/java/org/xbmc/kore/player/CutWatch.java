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

/**
 * Follows a video's position, told now and then, and says when it's time to jump over a cut. Only when the video has got
 * there by itself: who goes into a cut by hand wants to see it.
 */
final class CutWatch {
    /** Nothing ahead. Look again after that many ms. Go to that place. Or it's the end of it */
    static final int NOTHING = 0, LOOK = 1, JUMP = 2, END = 3;
    /** That far it may be off without somebody having moved it */
    private static final long OFF_MS = 1500;
    /** What starts there starts from the beginning */
    private static final long START_MS = 3000, LATE_START_MS = 8000;
    /** It may be moved meanwhile, and not everybody says so */
    private static final long AT_MOST_MS = 15_000, AT_LEAST_MS = 20;

    private Cuts cuts = Cuts.NONE;
    private boolean fresh = true;
    private long last, lastTime;
    /** Somebody has gone into that one by hand */
    private int stays = -1;
    private long value;

    /** Another video, or the same one from the beginning */
    void begins(Cuts cuts) {
        this.cuts = cuts;
        fresh = true;
        stays = -1;
    }

    /** They've been found or changed while it plays */
    void set(Cuts cuts) {
        if (this.cuts.equals(cuts)) return;
        this.cuts = cuts;
        stays = -1;
    }

    /** How long to wait, or where to go */
    long value() {
        return value;
    }

    /** @param time A clock's that goes on while the video plays; with the video's speed, if it isn't the usual one */
    int at(long ms, long time, long lengthMs) {
        boolean byItself = fresh ? ms < LATE_START_MS : ms < START_MS && ms < last - OFF_MS || ms >= last - OFF_MS && ms <= last + (time - lastTime) + OFF_MS;
        fresh = false;
        last = ms;
        lastTime = time;
        if (cuts.isEmpty()) return NOTHING;
        int in = cuts.in(ms);
        if (in < 0) {
            stays = -1;
        } else {
            if (!byItself) stays = in;
            if (stays != in) {
                if (cuts.isEnd(in, lengthMs)) return END;
                value = cuts.to(in);
                last = value;
                return JUMP;
            }
        }
        int next = cuts.after(ms);
        value = Math.max(AT_LEAST_MS, Math.min(AT_MOST_MS, next < 0 ? AT_MOST_MS : cuts.from(next) - ms));
        return LOOK;
    }
}
