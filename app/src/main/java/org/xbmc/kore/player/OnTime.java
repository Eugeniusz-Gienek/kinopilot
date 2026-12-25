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

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.view.Display;

import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Do the pictures get to the screen when their sound is heard? A phone can need longer for them than it admits, above all
 * for big ones. Where it says when a picture really was on the screen, that's compared with when it was due, and if they
 * come late, the next ones set out earlier. For the player's own thread, apart from what's said about it.
 */
final class OnTime {
    /** That many pictures make an opinion */
    static final int ENOUGH = 40;
    /** The most they're sent earlier, in refreshes of the screen: beyond that something else is wrong */
    static final int MOST = 3;
    /** Those on their way when something changes still come the old way */
    private static final int SETTLING = 10;
    private static final int LOOK_EVERY_MS = 250;

    /** What it came to, for the technical details */
    static final class Said {
        /** Positive: the pictures come too late, with what's done about it already in there */
        final float lateMs;
        final float soonerMs;

        Said(float lateMs, float soonerMs) {
            this.lateMs = lateMs;
            this.soonerMs = soonerMs;
        }
    }

    /** Null: nothing measured, or not yet */
    @Nullable static volatile Said said;
    /** The phone doesn't say when a picture was on the screen */
    static volatile boolean silent;

    /** The same kind of video in the same screen mode needs the same the next time */
    private static final Map<String, Integer> KNOWN = new ConcurrentHashMap<>();

    @Nullable private final Display display;
    private final long[] late = new long[ENOUGH];
    private int count, settling = SETTLING, steps;
    private String video = "", key = "", mode = "";
    private long refreshNs = 16_666_667, lookedAt;

    OnTime(Context context) {
        DisplayManager m = context.getSystemService(DisplayManager.class);
        display = m == null ? null : m.getDisplay(Display.DEFAULT_DISPLAY);
    }

    /** Another video, by its decoder and size */
    void video(String video) {
        this.video = video;
        lookedAt = 0;
        said = null;
        silent = false;
        again();
    }

    /** Something was interrupted: what's been measured until now doesn't belong to what comes */
    void again() {
        count = 0;
        settling = SETTLING;
    }

    /** How much earlier the pictures have to set out */
    long soonerNs() {
        long now = SystemClock.elapsedRealtime();
        if (display != null && now - lookedAt >= LOOK_EVERY_MS) {
            lookedAt = now;
            Display.Mode m = display.getMode();
            String k = video + "@" + m.getModeId();
            if (!k.equals(key)) {
                key = k;
                mode = String.format(Locale.ROOT, "%d×%d @ %.0f Hz", Panel.longSide(m), Panel.shortSide(m), m.getRefreshRate());
                refreshNs = (long) (1e9 / Math.max(1, m.getRefreshRate()));
                Integer known = KNOWN.get(key);
                steps = known == null ? 0 : known;
                said = null;
                again();
            }
        }
        return steps * refreshNs;
    }

    /** One was on the screen that much after it was due */
    void shown(long lateNs) {
        if (settling > 0) {
            settling--;
            return;
        }
        late[count++] = lateNs;
        if (count < ENOUGH) return;
        count = 0;
        long middle = middle(late);
        int now = steps(steps, middle, refreshNs);
        if (now != steps) {
            Now.INSTANCE.later(String.format(Locale.ROOT, "pictures %.1f ms late at %s: they set out %d instead of %d refreshes earlier",
                                             middle / 1e6, mode, now, steps));
            steps = now;
            KNOWN.put(key, steps);
            again();
            return;
        }
        said = new Said(middle / 1e6f, steps * refreshNs / 1e6f);
    }

    static long middle(long[] all) {
        long[] a = all.clone();
        Arrays.sort(a);
        return a[a.length / 2];
    }

    /**
     * A screen can only show something new with each refresh, so half of one off is as good as it gets. It takes clearly
     * more than that to change something, or it would go back and forth.
     */
    static int steps(int now, long lateNs, long refreshNs) {
        double off = lateNs / (double) refreshNs;
        if (Math.abs(off) < 0.75) return now;
        return Math.max(0, Math.min(MOST, now + (int) Math.round(off)));
    }
}
