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
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.xbmc.kore.BuildConfig;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Kodi can leave out by itself what isn't music, with any remote and without this phone: by edit lists next to the videos.
 * Only an add-on can write them there, the YouTube Cast Receiver (from 0.15.0 on). This hands over what's known here, and
 * takes what's newer there (from a tablet, say): the newer one counts, and what's done by hand counts for more.
 * From then on every change goes there by itself. Nothing of it happens before somebody has asked for it.
 */
final class KodiSkips {
    /** Whether that Kodi can do it */
    enum There { NOT_KNOWN, NO, TOO_OLD, YES }

    enum End { NONE, SAVED, REMOVED, NO_ANSWER, NO_KODI }

    interface Listener {
        void changed();
    }

    private static final String HOME = "Window(Home).Property(", CAN = HOME + "ytcast.skips)", ANSWER = HOME + "ytcast.skips.answer)", VERSION = HOME + "ytcast.version)";
    private static final String WANTED = "cuts_on_kodi_", WAITING = "cuts_to_kodi_";
    /** In one message. And how long Kodi may take for it: its disks may have to wake up */
    private static final int MANY = 50;
    private static final long ANSWER_MS = 60_000, LOOK_MS = 250, WAIT_MS = 6000;
    /** Several changes go together */
    private static final long SOON_MS = 3000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArraySet<Listener> LISTENERS = new CopyOnWriteArraySet<>();
    private static final ExecutorService ONE = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "skips");
        t.setDaemon(true);
        return t;
    });

    private static There there = There.NOT_KNOWN;
    private static int thereFor = -1, files;
    private static boolean runs;
    private static int done, total;
    private static End end = End.NONE;
    @NonNull private static Sum sum = new Sum();

    /** What became of it */
    static final class Sum {
        int written, removed, newer, theirs, failed;
    }

    private KodiSkips() { }

    static void listen(Listener l) {
        LISTENERS.add(l);
    }

    static void leave(Listener l) {
        LISTENERS.remove(l);
    }

    private static void tell() {
        for (Listener l : LISTENERS) l.changed();
    }

    static There there(@Nullable HostInfo host) {
        return host == null || host.getId() != thereFor ? There.NOT_KNOWN : there;
    }

    /** So many videos there have an edit list from here */
    static int files() {
        return files;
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

    static End end() {
        return end;
    }

    @NonNull
    static Sum sum() {
        return sum;
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    /** Somebody has asked for it, for that Kodi */
    static boolean wanted(Context context, @Nullable HostInfo host) {
        return host != null && prefs(context).getBoolean(WANTED + host.getId(), false);
    }

    /** Whether the add-on is there by now */
    static void look(Context context, @NonNull HostInfo host) {
        Context app = context.getApplicationContext();
        ONE.execute(() -> {
            try {
                ask(host);
                send(app, host, null);
            } catch (Exception e) {
                Log.i("KodiSkips", "No Kodi: " + e.getClass().getSimpleName());
            }
        });
    }

    /** All of them, for the first time or to compare once more */
    static void save(Context context, @NonNull HostInfo host) {
        begin(context, host, app -> {
            prefs(app).edit().putBoolean(WANTED + host.getId(), true).apply();
            List<String> all = new ArrayList<>();
            for (CutSweep.Clip c : CutSweep.clips(host)) all.add(c.file);
            MAIN.post(() -> {
                total = all.size();
                tell();
            });
            if (ask(host) != There.YES) return End.NO_ANSWER;
            for (int from = 0; from < all.size() || from == 0; from += MANY) {
                List<String> some = all.subList(from, Math.min(all.size(), from + MANY));
                if (!hand(app, host, some, from + MANY >= all.size(), sum)) return End.NO_ANSWER;
                int by = some.size();
                MAIN.post(() -> {
                    done += by;
                    tell();
                });
            }
            ask(host);
            return End.SAVED;
        });
    }

    /** As if it had never been there. What's known here stays */
    static void remove(Context context, @NonNull HostInfo host) {
        begin(context, host, app -> {
            JsonNode r = say(host, "ytcast.skips_clear", GenericApiMethod.object());
            if (r == null) return End.NO_ANSWER;
            prefs(app).edit().remove(WANTED + host.getId()).remove(WAITING + host.getId()).apply();
            MAIN.post(() -> {
                sum.removed = r.path("removed").asInt();
                sum.failed = r.path("failed").size();
            });
            ask(host);
            return End.REMOVED;
        });
    }

    private interface Work {
        End does(Context app) throws Exception;
    }

    private static void begin(Context context, HostInfo host, Work work) {
        if (runs) return;
        Context app = context.getApplicationContext();
        runs = true;
        done = total = 0;
        end = End.NONE;
        sum = new Sum();
        tell();
        ONE.execute(() -> {
            End how = End.NO_KODI;
            try {
                how = work.does(app);
            } catch (Exception e) {
                Log.i("KodiSkips", "No Kodi: " + e.getClass().getSimpleName());
            }
            End is = how;
            MAIN.post(() -> {
                runs = false;
                end = is;
                tell();
            });
        });
    }

    // ---- By itself, once it's wanted

    @Nullable private static Context context;
    private static final Runnable SOON = () -> {
        Context app = context;
        HostInfo host = app == null ? null : HostManager.getInstance(app).getHostInfo();
        if (host != null) ONE.execute(() -> send(app, host, null));
    };

    /** Something else is known about that video now */
    static void changed(Context c, String file) {
        context = c.getApplicationContext();
        MAIN.post(() -> {
            HostInfo host = HostManager.getInstance(context).getHostInfo();
            if (!wanted(context, host)) return;
            Set<String> all = new HashSet<>(prefs(context).getStringSet(WAITING + host.getId(), new HashSet<>()));
            if (all.add(file)) prefs(context).edit().putStringSet(WAITING + host.getId(), all).apply();
            MAIN.removeCallbacks(SOON);
            MAIN.postDelayed(SOON, SOON_MS);
        });
    }

    /** Kodi plays it. Somebody else may have changed something about it, on another phone */
    static void plays(Context c, @NonNull HostInfo host, String file) {
        Context app = c.getApplicationContext();
        if (wanted(app, host)) ONE.execute(() -> send(app, host, file));
    }

    /** What has been waiting for Kodi, and that one */
    private static void send(Context app, HostInfo host, @Nullable String file) {
        if (!wanted(app, host)) return;
        String key = WAITING + host.getId();
        Set<String> waiting = new HashSet<>(prefs(app).getStringSet(key, new HashSet<>()));
        if (file == null && waiting.isEmpty()) return;
        List<String> all = new ArrayList<>(waiting);
        if (file != null && !waiting.contains(file)) all.add(file);
        try {
            if (ask(host) != There.YES) return;
            for (int from = 0; from < all.size(); from += MANY) {
                List<String> some = all.subList(from, Math.min(all.size(), from + MANY));
                if (!hand(app, host, some, false, new Sum())) return;
                // It may have become more meanwhile
                Set<String> left = new HashSet<>(prefs(app).getStringSet(key, new HashSet<>()));
                left.removeAll(some);
                prefs(app).edit().putStringSet(key, left).apply();
            }
            ask(host);
            MAIN.post(KodiSkips::tell);
        } catch (Exception e) {
            // It stays on the list for the next time
            Log.i("KodiSkips", "No Kodi: " + e.getClass().getSimpleName());
        }
    }

    // ---- With Kodi, on its own thread

    private static There ask(HostInfo host) throws Exception {
        JsonNode r = labels(host, CAN, VERSION);
        String can = r.path(CAN).asText("");
        There is = !can.isEmpty() ? There.YES : r.path(VERSION).asText("").isEmpty() ? There.NO : There.TOO_OLD;
        int n = can.isEmpty() ? 0 : new ObjectMapper().readTree(can).path("files").asInt();
        MAIN.post(() -> {
            boolean other = there != is || files != n || thereFor != host.getId();
            there = is;
            files = n;
            thereFor = host.getId();
            if (other) tell();
        });
        return is;
    }

    private static JsonNode labels(HostInfo host, String... names) throws Exception {
        return ResumePoints.connection(host).execute(new GenericApiMethod("XBMC.GetInfoLabels").params("labels", names)).get(WAIT_MS, TimeUnit.MILLISECONDS);
    }

    /** False: no answer */
    private static boolean hand(Context app, HostInfo host, List<String> some, boolean last, Sum sum) throws Exception {
        Map<String, CutStore.Known> all = CutStore.all(app);
        ObjectNode data = GenericApiMethod.object();
        ArrayNode clips = data.putArray("clips");
        for (String f : some) {
            CutStore.Known k = CutStore.in(all, f);
            ObjectNode c = clips.addObject().put("file", f).put("length", k.lengthMs).put("found", k.found.toString()).put("by", k.by).put("hand", k.handAt).put("at", k.foundAt);
            if (k.own != null) c.put("own", k.own.toString());
            if (k.video != null) c.put("video", k.video);
        }
        if (last) data.put("all", true);
        JsonNode r = say(host, "ytcast.skips", data);
        if (r == null || r.has("error")) return false;
        MAIN.post(() -> {
            sum.written += r.path("written").asInt();
            sum.removed += r.path("removed").asInt();
            sum.newer += r.path("here").size();
            sum.theirs += r.path("theirs").size();
            sum.failed += r.path("failed").size();
            for (JsonNode h : r.path("here")) {
                String video = h.path("video").asText(null);
                CutStore.take(app, h.path("file").asText(), h.path("length").asLong(), h.path("own").isTextual() ? Cuts.parse(h.path("own").asText()) : null,
                              Cuts.parse(h.path("found").asText("")), YouTube.isId(video) ? video : null, h.path("by").asInt(), h.path("hand").asLong(), h.path("at").asLong());
            }
            tell();
        });
        return true;
    }

    /** Null: no answer */
    @Nullable
    private static JsonNode say(HostInfo host, String message, ObjectNode data) throws Exception {
        String word = UUID.randomUUID().toString().substring(0, 8);
        data.put("ask", word);
        ResumePoints.connection(host).execute(new GenericApiMethod("JSONRPC.NotifyAll").param("sender", BuildConfig.APPLICATION_ID).param("message", message).param("data", data)).get(WAIT_MS, TimeUnit.MILLISECONDS);
        for (long waited = 0; waited < ANSWER_MS; waited += LOOK_MS) {
            Thread.sleep(LOOK_MS);
            String answer = labels(host, ANSWER).path(ANSWER).asText("");
            if (!answer.contains(word)) continue;
            JsonNode r = new ObjectMapper().readTree(answer);
            if (word.equals(r.path("ask").asText())) return r;
        }
        return null;
    }
}
