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
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.TimeUnit;

/**
 * Asks SponsorBlock about all music videos in Kodi's library, one after the other and not in a hurry: then it's known before
 * they're played, also without the internet. It can be stopped any time, and goes on from there the next time.
 */
final class CutSweep {
    enum End { NONE, DONE, STOPPED, NO_ANSWER, NO_KODI }

    /** One music video in Kodi's library */
    static final class Clip {
        final String file, name;
        final CutFinder.Song song = new CutFinder.Song();
        /** In whole seconds only. 0: Kodi doesn't know */
        final long lengthMs;

        Clip(JsonNode v) {
            file = v.path("file").asText("");
            for (JsonNode a : v.path("artist")) if (!a.asText("").isEmpty()) song.bands.add(a.asText());
            song.title = v.path("title").asText("");
            song.music = true;
            String link = v.path("uniqueid").path("youtube").asText(null);
            song.video = YouTube.isId(link) ? link : YouTube.idInName(file);
            long s = v.path("streamdetails").path("video").path(0).path("duration").asLong(0);
            lengthMs = 1000 * (s > 0 ? s : v.path("runtime").asLong(0));
            name = song.bands.isEmpty() ? song.title : song.bands.get(0) + " - " + song.title;
        }

        /** It can be asked about: a link is enough, and otherwise it's as long as a clip */
        boolean canBe() {
            return lengthMs > 0 && (song.video != null || CutFinder.isLikeAClip(lengthMs) && !song.title.isEmpty());
        }

        /**
         * Nobody has set it by hand, and it isn't known yet, or by now Kodi has its link
         *
         * @param since {@link #unfinished}
         */
        boolean isNew(CutStore.Known k, long now, long since) {
            if (k.own != null || !canBe()) return false;
            return k.askedAt == 0 || k.askedAt < since || CutFinder.isDue(k, now) || song.video != null && k.by != CutStore.BY_HAND && !song.video.equals(k.video);
        }
    }

    interface Listener {
        void changed();
    }

    private static final int PAGE = 500, LONG_MS = 60_000, ENOUGH = 4;
    /** Between two: nobody is kept busy by this. YouTube least of all */
    private static final long PAUSE_MS = 150, AFTER_SEARCH_MS = 900, AFTER_FAILURE_MS = 3000;
    /** Only the tests are in a hurry */
    static long hurry = 1;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArraySet<Listener> LISTENERS = new CopyOnWriteArraySet<>();

    /** When all of them were asked about again. It's kept until that's finished, so that it can go on from where it was */
    static final String SINCE = "cuts_all_since";

    private static boolean runs, waits, some;
    private static volatile boolean stopped;
    private static int done, total, marked, unclear;
    @Nullable private static String current;
    private static End end = End.NONE;

    private CutSweep() { }

    static void listen(Listener l) {
        LISTENERS.add(l);
    }

    static void leave(Listener l) {
        LISTENERS.remove(l);
    }

    private static void changed() {
        for (Listener l : LISTENERS) l.changed();
    }

    static boolean runs() {
        return runs;
    }

    static int done() {
        return done;
    }

    static int total() {
        return total;
    }

    /** Of those that have been asked about now */
    static int marked() {
        return marked;
    }

    static int unclear() {
        return unclear;
    }

    @Nullable
    static String current() {
        return current;
    }

    /** There's no answer right now */
    static boolean waits() {
        return waits;
    }

    /** What's older than this is still to be asked about again. 0: it's all done */
    static long unfinished(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getLong(SINCE, 0);
    }

    /** It was only about those that somebody has picked */
    static boolean some() {
        return some;
    }

    /** How the last one went */
    static End end() {
        return end;
    }

    static void stop() {
        stopped = true;
    }

    /** All music videos, sorted by band and song. It waits for Kodi */
    static List<Clip> clips(HostInfo host) throws Exception {
        List<Clip> all = new ArrayList<>();
        for (int from = 0, of = 1; from < of; from += PAGE) {
            JsonNode r;
            try {
                r = page(host, from, "title", "artist", "file", "runtime", "streamdetails", "uniqueid");
            } catch (java.util.concurrent.ExecutionException e) {
                // Kodis before 20 don't know links
                r = page(host, from, "title", "artist", "file", "runtime", "streamdetails");
            }
            for (JsonNode v : r.path("musicvideos")) if (!v.path("file").asText("").isEmpty()) all.add(new Clip(v));
            of = r.path("limits").path("total").asInt(0);
        }
        Collections.sort(all, (a, b) -> a.name.toLowerCase(Locale.getDefault()).compareTo(b.name.toLowerCase(Locale.getDefault())));
        return all;
    }

    private static JsonNode page(HostInfo host, int from, String... properties) throws Exception {
        return ResumePoints.connection(host).execute(new GenericApiMethod("VideoLibrary.GetMusicVideos").params("properties", properties)
                                                             .param("limits", GenericApiMethod.object().put("start", from).put("end", from + PAGE))).get(LONG_MS, TimeUnit.MILLISECONDS);
    }

    /** @param again Those that are known already, too. What somebody has set by hand stays in any case */
    static void start(@NonNull Context context, @NonNull HostInfo host, boolean again) {
        start(context, host, again, null);
    }

    /** @param only Just these, whether they're known already or not */
    static void start(@NonNull Context context, @NonNull HostInfo host, boolean again, @Nullable Set<String> only) {
        if (runs) return;
        some = only != null;
        Context app = context.getApplicationContext();
        runs = true;
        stopped = false;
        waits = false;
        done = total = marked = unclear = 0;
        if (again) PreferenceManager.getDefaultSharedPreferences(app).edit().putLong(SINCE, System.currentTimeMillis()).apply();
        current = null;
        end = End.NONE;
        changed();
        CutSweepService.start(context);
        Thread t = new Thread(() -> {
            End how = End.NO_KODI;
            try {
                how = sweep(app, host, only);
            } catch (Exception e) {
                Log.i("CutSweep", "No Kodi: " + e.getClass().getSimpleName());
            }
            End is = how;
            MAIN.post(() -> {
                runs = waits = false;
                current = null;
                if (is == End.DONE && only == null) PreferenceManager.getDefaultSharedPreferences(app).edit().remove(SINCE).apply();
                end = is;
                changed();
            });
        }, "sweep");
        t.setDaemon(true);
        t.start();
    }

    private static End sweep(Context app, HostInfo host, @Nullable Set<String> only) throws Exception {
        List<Clip> all = new ArrayList<>();
        Map<String, CutStore.Known> known = CutStore.all(app);
        long now = System.currentTimeMillis(), since = unfinished(app);
        for (Clip c : clips(host)) {
            CutStore.Known k = CutStore.in(known, c.file);
            if (only == null ? c.isNew(k, now, since) : only.contains(c.file) && k.own == null && c.canBe()) all.add(c);
        }
        // After a break it goes on with those that haven't had their turn
        if (only != null) Collections.sort(all, (a, b) -> Long.compare(CutStore.in(known, a.file).askedAt, CutStore.in(known, b.file).askedAt));
        boolean search = PlayerSettings.on(app, PlayerSettings.CUTS_SEARCH);
        MAIN.post(() -> {
            total = all.size();
            changed();
        });
        int failed = 0, missed = 0;
        for (Clip c : all) {
            if (stopped) return End.STOPPED;
            MAIN.post(() -> {
                current = c.name;
                changed();
            });
            CutStore.Known k = CutStore.in(known, c.file);
            CutFinder.Answer a = CutFinder.find(app, c.song, c.lengthMs, () -> exactly(app, host, c), k, true, search);
            if (a.result == CutFinder.Result.NO_ANSWER) {
                waiting(true);
                Thread.sleep(AFTER_FAILURE_MS / hurry);
                if (stopped) return End.STOPPED;
                a = CutFinder.find(app, c.song, c.lengthMs, () -> exactly(app, host, c), k, true, search);
            }
            if (a.result == CutFinder.Result.NO_ANSWER) {
                // Maybe it's only this one. If it's the next ones as well, it isn't
                if (++failed == ENOUGH) return End.NO_ANSWER;
                continue;
            }
            if (failed > 0) missed += failed;
            failed = 0;
            waiting(false);
            CutFinder.Answer is = a;
            MAIN.post(() -> {
                done++;
                if (is.result == CutFinder.Result.FOUND) marked++;
                if (is.result == CutFinder.Result.WHICH_ONE) unclear++;
                CutStore.keepFound(app, c.file, c.lengthMs, is.video, is.by, is.cuts, System.currentTimeMillis());
                changed();
            });
            Thread.sleep((c.song.searched ? AFTER_SEARCH_MS : PAUSE_MS) / hurry);
        }
        return failed + missed > 0 ? End.NO_ANSWER : End.DONE;
    }

    private static void waiting(boolean is) {
        MAIN.post(() -> {
            if (waits == is) return;
            waits = is;
            changed();
        });
    }

    /** Its first bytes say so. Only for those where nothing else tells */
    private static long exactly(Context app, HostInfo host, Clip c) {
        MediaMetadataRetriever m = new MediaMetadataRetriever();
        try {
            String url = KodiStream.url(host, c.file);
            Map<String, String> login = KodiStream.loginFor(app, Uri.parse(url));
            m.setDataSource(url, login == null ? new HashMap<>() : login);
            String ms = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return ms == null ? 0 : Long.parseLong(ms);
        } catch (RuntimeException e) {
            return 0;
        } finally {
            try {
                m.release();
            } catch (Exception ignored) {
            }
        }
    }
}
