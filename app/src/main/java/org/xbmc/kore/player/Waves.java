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
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.extractor.ExtractorsFactory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/**
 * The wave of what's playing: from the last time if there was one, or made now (see WaveReader). Only ever one at a time.
 * They're in Android's folder for things an app can do without, 1 kB each, under a number that doesn't tell what it was.
 */
@OptIn(markerClass = UnstableApi.class)
final class Waves {
    /** So many are kept, and the ones used longest ago go. In memory it's just for going back and forth in a queue */
    private static final int KEEP = 2000, NEAR = 12;
    /** That long it's still true that the player has enough. And if nobody says it for that long, nobody is there */
    private static final long EASY_MS = 1500, ALONE_MS = 60_000;

    private static final ExecutorService ONE = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "wave");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // For the main thread
    private static final Map<String, Wave> LAST = new LinkedHashMap<String, Wave>(NEAR, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Wave> e) {
            return size() > NEAR;
        }
    };
    @Nullable private static Job job;
    private static volatile long easyAt;

    private Waves() { }

    // ---- On the main thread

    /**
     * Again and again while it plays. It's the same one as long as the key is the same, and it fills up by itself.
     *
     * @param files   Reads them as the player does
     * @param costs   Whether reading it once more costs money. It's asked from another thread, and may take a moment
     * @param keep    For the next time, too
     */
    static Wave of(Context context, String key, Uri uri, DataSource.Factory sources, ExtractorsFactory files, long lengthMs, boolean network, BooleanSupplier costs, boolean keep) {
        if (job != null && job.key.equals(key) && !job.rests) return job.wave;
        if (job != null) job.over = true;
        Wave w = LAST.get(key);
        if (w == null) LAST.put(key, w = new Wave());
        job = new Job(context.getApplicationContext(), key, w, uri, sources, files, lengthMs, network, costs, keep);
        if (w.state() == Wave.State.LISTENING) ONE.execute(job);
        return w;
    }

    /** The player has enough for a while. If it doesn't say so, it needs everything for itself */
    static void easy() {
        easyAt = SystemClock.elapsedRealtime();
    }

    /** Nobody wants to see it now */
    static void leave() {
        if (job != null) job.over = true;
        job = null;
    }

    static void clear(Context context) {
        File[] all = folder(context.getApplicationContext()).listFiles();
        if (all != null) for (File f : all) if (!f.delete()) Log.d("Waves", "One stays");
        LAST.clear();
    }

    // ---- And not there

    private static final class Job implements Runnable, WaveReader.Go {
        private final Context app;
        final String key;
        final Wave wave;
        private final Uri uri;
        private final DataSource.Factory sources;
        private final ExtractorsFactory files;
        private final long lengthMs;
        private final boolean network, keep;
        private final BooleanSupplier costs;
        private volatile long began = SystemClock.elapsedRealtime();
        volatile boolean over;
        /** It isn't through, and could go on from there */
        volatile boolean rests;

        Job(Context app, String key, Wave wave, Uri uri, DataSource.Factory sources, ExtractorsFactory files, long lengthMs, boolean network, BooleanSupplier costs, boolean keep) {
            this.app = app;
            this.key = key;
            this.wave = wave;
            this.uri = uri;
            this.sources = sources;
            this.files = files;
            this.lengthMs = lengthMs;
            this.network = network;
            this.costs = costs;
            this.keep = keep;
        }

        @Override
        public boolean now() {
            return SystemClock.elapsedRealtime() - easyAt < EASY_MS;
        }

        @Override
        public boolean over() {
            return over || SystemClock.elapsedRealtime() - Math.max(began, easyAt) > ALONE_MS;
        }

        @Override
        public void run() {
            if (over) return;
            // Behind everything the player does. One step lower, and Android would only let it use the slowest part of the processor
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE);
            began = SystemClock.elapsedRealtime();
            File f = new File(folder(app), hash(key));
            if (wave.load(read(f))) {
                if (!f.setLastModified(System.currentTimeMillis())) Log.d("Waves", "It's as old as before");
                return;
            }
            if (costs.getAsBoolean()) {
                notNow("that would cost money");
                return;
            }
            try {
                WaveReader.read(uri, sources, files, wave, lengthMs, network, this);
                Now.INSTANCE.later((wave.state() == Wave.State.DONE ? "a wave after " : "nothing to make a wave of, after ") + (SystemClock.elapsedRealtime() - began) + " ms");
                if (keep && wave.state() == Wave.State.DONE) write(f, wave.save());
            } catch (WaveReader.Stopped e) {
                rests = true;
            } catch (IOException e) {
                notNow(e.toString());
            }
        }

        /** Then there's just the line. The next time it may work */
        private void notNow(String why) {
            Now.INSTANCE.later("no wave: " + why);
            wave.is(Wave.State.NONE);
            MAIN.post(() -> {
                if (LAST.get(key) == wave) LAST.remove(key);
            });
        }
    }

    private static File folder(Context app) {
        return new File(app.getCacheDir(), "waves");
    }

    private static String hash(String key) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int n = 0; n < 12; n++) b.append(Character.forDigit(h[n] >> 4 & 15, 16)).append(Character.forDigit(h[n] & 15, 16));
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Nullable
    private static byte[] read(@NonNull File f) {
        if (!f.exists()) return null;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] b = new byte[Wave.SPOTS + 1];
            for (int n; (n = in.read(b)) > 0 && all.size() < 2 * b.length; ) all.write(b, 0, n);
            return all.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    /** If it can't be kept, it's made again the next time */
    private static void write(File f, byte[] what) {
        File dir = f.getParentFile(), fresh = new File(dir, f.getName() + ".new");
        if (dir == null || !dir.isDirectory() && !dir.mkdirs()) return;
        try (OutputStream o = new FileOutputStream(fresh)) {
            o.write(what);
        } catch (IOException e) {
            if (!fresh.delete()) Log.d("Waves", "A piece of it stays");
            return;
        }
        if (!fresh.renameTo(f)) Log.d("Waves", "It isn't kept");
        File[] all = dir.listFiles();
        if (all == null || all.length <= KEEP) return;
        long[] times = new long[all.length];
        for (int n = 0; n < all.length; n++) times[n] = all[n].lastModified();
        Integer[] order = new Integer[all.length];
        Arrays.setAll(order, n -> n);
        Arrays.sort(order, Comparator.comparingLong(n -> times[n]));
        for (int n = 0; n < all.length - KEEP * 9 / 10; n++) if (!all[order[n]].delete()) Log.d("Waves", "An old one stays");
    }
}
