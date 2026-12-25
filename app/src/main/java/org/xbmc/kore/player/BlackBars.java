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
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.SurfaceView;

import androidx.annotation.NonNull;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Looks at the video while it plays for black bars that are a part of it, and keeps what it found out for the next time.
 * No video is read for that: it's a small picture of what's on the screen anyway, a few times a second at first.
 */
final class BlackBars {
    interface Changed {
        /** Known: from the last time, so the video has only just begun */
        void to(Bars now, boolean known);
    }

    private static final int LONG_SIDE = 640;
    private static final long LEARNING_MS = 250, SURE_MS = 500, UNSURE_MS = 1000;
    /** It's been looking for so long that it's in no hurry anymore */
    private static final int MANY = 120;
    /** The picture has to be higher than half of the video. In a standing one there can be much more around it */
    private static final float MOST = 0.5f, MOST_STANDING = 0.72f;
    private static final String FILE = "player_bars";
    private static final int KEEP = 2000;
    private static final String WANTED = "bars";

    private static final ExecutorService LOOKING = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bars");
        t.setDaemon(true);
        return t;
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final SurfaceView stage;
    private final Changed changed;

    /** Which video, as it's kept. Empty: not known yet */
    private String key = "";
    private int width, height;
    private Bars.Watch upright, across;
    private Bars now = Bars.NONE;
    private boolean on = true, busy;
    /** Known from the last time, and somebody wanted to have the bars */
    private boolean known, wanted;
    /** Counts the videos, for answers that come too late */
    private int video, looks;
    private long nextAt, lastPosition = -1;

    BlackBars(Context context, SurfaceView stage, Changed changed) {
        this.context = context.getApplicationContext();
        this.stage = stage;
        this.changed = changed;
        forget();
    }

    /** Another video, or the same one again */
    void forget() {
        video++;
        key = "";
        busy = known = wanted = false;
        looks = 0;
        lastPosition = -1;
        upright = across = new Bars.Watch(MOST);
        now = Bars.NONE;
    }

    /** What's to be cut off now */
    Bars now() {
        return now;
    }

    void on(boolean on) {
        this.on = on;
        if (!key.isEmpty()) decide(false);
    }

    /** As soon as it's known which video it is */
    void is(String name, long duration, int width, int height) {
        if (!key.isEmpty() || duration <= 0 || width <= 0 || height <= 0) return;
        this.width = width;
        this.height = height;
        // The same video from another place, or under another address the next time, is still the same
        key = key(name + "|" + duration + "|" + width + "x" + height);
        String[] kept = prefs().getString(key, "").split(";");
        upright = load(kept, 0, width > height ? MOST : MOST_STANDING);
        across = load(kept, 1, MOST);
        known = upright.state() == Bars.Watch.State.CUT || across.state() == Bars.Watch.State.CUT;
        wanted = kept.length > 2 && kept[2].equals(WANTED);
        decide(true);
    }

    /** From time to time, with the place where the video is */
    void look(long position, long duration, long uptime) {
        if (!on || busy || key.isEmpty() || uptime < nextAt || position == lastPosition) return;
        if (upright.state() == Bars.Watch.State.LEAVE && across.state() == Bars.Watch.State.LEAVE) return;
        if (!stage.getHolder().getSurface().isValid()) return;
        float by = Math.min(1, (float) LONG_SIDE / Math.max(width, height));
        int w = Math.max(16, Math.round(width * by)), h = Math.max(16, Math.round(height * by)), of = video;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        lastPosition = position;
        busy = true;
        try {
            PixelCopy.request(stage, b, result -> {
                if (result != PixelCopy.SUCCESS) done(of);
                else LOOKING.execute(() -> {
                    int[] p = new int[w * h];
                    b.getPixels(p, 0, w, 0, 0, w, h);
                    b.recycle();
                    Bars.Look l = Bars.look(p, w, h);
                    main.post(() -> seen(of, l, position, duration));
                });
            }, main);
        } catch (IllegalArgumentException e) {
            // The surface went meanwhile
            done(of);
        }
    }

    private void done(int of) {
        if (of != video) return;
        busy = false;
        boolean learning = upright.state() == Bars.Watch.State.LEARNING || across.state() == Bars.Watch.State.LEARNING;
        boolean soon = upright.suspicious() || across.suspicious() || now.any() && !known;
        long in = soon ? LEARNING_MS : !learning || now.any() ? SURE_MS : looks < MANY ? LEARNING_MS : UNSURE_MS;
        // The ticks aren't on time to the millisecond
        nextAt = SystemClock.uptimeMillis() + in - 50;
    }

    private void seen(int of, Bars.Look l, long position, long duration) {
        if (of != video) return;
        looks++;
        boolean one = upright.see(l.upright, position, duration), other = across.see(l.across, position, duration);
        done(of);
        if (!one && !other) return;
        keep();
        decide(false);
        Now.INSTANCE.note("black bars at " + position / 1000 + " s, look " + looks + ": " + this);
    }

    private void decide(boolean known) {
        Bars is = on ? new Bars(across.a(), upright.a(), across.b(), upright.b()) : Bars.NONE;
        if (is.same(now)) return;
        now = is;
        changed.to(is, known);
    }

    /** Somebody has brought the bars back, or cut them off again. That's how it is with this video from now on */
    void want(boolean bars) {
        if (key.isEmpty() || bars == wanted) return;
        wanted = bars;
        keep();
    }

    boolean wanted() {
        return wanted;
    }

    /** They come and go, so they stay */
    boolean moving() {
        return upright.state() == Bars.Watch.State.LEAVE && upright.from() < Long.MAX_VALUE;
    }

    @NonNull
    @Override
    public String toString() {
        return now.any() ? now + (wanted ? ", but somebody wants to have them" : " cut off") : !on ? "not cut off" : upright.state() == Bars.Watch.State.CUT ? "gone, maybe it's the credits" : moving() ? "they come and go" : upright.state() == Bars.Watch.State.LEAVE ? "none"
                         : "not sure";
    }

    // ---- For the next time

    private static String save(Bars.Watch w) {
        return w.state().ordinal() + "," + w.known()[0] + "," + w.known()[1] + "," + w.from() + "," + w.to();
    }

    private static Bars.Watch load(String[] kept, int which, float most) {
        try {
            String[] p = kept[which].split(",");
            Bars.Watch.State s = Bars.Watch.State.values()[Integer.parseInt(p[0])];
            // Learning starts over
            if (s != Bars.Watch.State.LEARNING) return new Bars.Watch(most, s, Float.parseFloat(p[1]), Float.parseFloat(p[2]), Long.parseLong(p[3]), Long.parseLong(p[4]));
        } catch (RuntimeException e) {
            // Nothing there, or nothing that makes sense
        }
        return new Bars.Watch(most);
    }

    private void keep() {
        SharedPreferences.Editor e = prefs().edit().putString(key, save(upright) + ";" + save(across) + (wanted ? ";" + WANTED : ""));
        Map<String, ?> all = prefs().getAll();
        // Any of them: it finds out again when it's needed
        if (all.size() > KEEP) for (String k : all.keySet()) if (!k.equals(key) && k.hashCode() % 10 == 0) e.remove(k);
        e.apply();
    }

    /** Nobody can tell from it which video it was */
    static String key(String of) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(of.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int n = 0; n < 8; n++) b.append(Character.forDigit(h[n] >> 4 & 15, 16)).append(Character.forDigit(h[n] & 15, 16));
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private SharedPreferences prefs() {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
