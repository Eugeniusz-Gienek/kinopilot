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
package org.xbmc.kore.jobs;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.jsonrpc.method.XBMC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Saving YouTube videos cast to Kodi into its music video library, through the YouTube Cast Receiver add-on, which
 * keeps the saves in a queue on Kodi (so it goes on when this app is closed). The receiver tells remotes:
 * <ul>
 *     <li>what's cast: Window(Home).Property(ytcast.video_id), (ytcast.title), and (ytcast.saved) when it was saved
 *     before</li>
 *     <li>the queue: Window(Home).Property(ytcast.save.queue), JSON {"jobs": [...], "done": [...]}</li>
 *     <li>what became of a save asked for: Window(Home).Property(ytcast.save.answer)</li>
 * </ul>
 * and takes JSONRPC.NotifyAll's ytcast.save, ytcast.save_cancel and ytcast.save_move. Nothing shows where the add-on
 * isn't running. Kodi is asked every few seconds while something here shows it, every second while a save goes on;
 * the running save is shown in the toolbars ({@link KodiJobs}).
 */
@MainThread
public final class CastSaving {
    private CastSaving() { }

    private static final String HOME = "Window(Home).Property(";
    private static final String VIDEO_ID = HOME + "ytcast.video_id)", TITLE = HOME + "ytcast.title)",
            SAVED = HOME + "ytcast.saved)", QUEUE = HOME + "ytcast.save.queue)", ANSWER = HOME + "ytcast.save.answer)";
    private static final long LOOK_MS = 3000, FOLLOW_MS = 1000;
    /** How long to wait for the receiver's answer to a save asked for (an older receiver never answers) */
    private static final long NO_NEWS_MS = 20000;
    /** How long finished saves keep the queue button showing */
    public static final long RECENT_MS = 30 * 60 * 1000L;
    private static final ObjectMapper mapper = new ObjectMapper();

    /** The cast that's playing */
    public static final class Cast {
        public final String videoId, title;
        /** The file it was saved as before, "" if it wasn't */
        public final String savedAs;

        Cast(String videoId, String title, String savedAs) {
            this.videoId = videoId;
            this.title = title;
            this.savedAs = savedAs;
        }
    }

    /** One save in the receiver's queue */
    public static final class Item {
        public final int id;
        public final String videoId, title, state, where, step, file, kind, message;
        /** 0-100, -1 when unknown */
        public final int percent;
        public final boolean sure;
        /** null when it couldn't be told */
        public final Boolean inLibrary;
        /** When it ended (Unix time, s), 0 if it hasn't */
        public final long at;

        Item(JsonNode n) {
            id = n.path("id").asInt();
            videoId = n.path("video_id").asText("");
            title = n.path("title").asText("");
            state = n.path("state").asText("");
            where = n.path("where").asText("box");
            step = n.path("step").asText("");
            file = n.path("file").asText("");
            kind = n.path("kind").asText("");
            message = n.path("message").asText("");
            percent = n.has("percent") ? n.path("percent").asInt(-1) : -1;
            sure = n.path("sure").asBoolean(false);
            inLibrary = n.path("in_library").isBoolean() ? n.path("in_library").asBoolean() : null;
            at = n.path("at").asLong(0);
        }

        public boolean saving() {
            return "saving".equals(state);
        }

        public boolean waiting() {
            return "waiting".equals(state);
        }

        /** Finished, but not quite as wanted: failed, stopped, not in Kodi's library, or mvtag isn't sure */
        public boolean problem() {
            return !"done".equals(state) || Boolean.FALSE.equals(inLibrary) || !sure;
        }

        /** Its percentage where it means something (mvget's own steps don't have one that fits) */
        public int shownPercent() {
            return "mvget".equals(where) ? -1 : percent;
        }
    }

    /** The receiver's saves: the running one first, then the waiting ones; and the last finished, newest first */
    public static final class Queue {
        public final List<Item> jobs, done;
        /** What's wrong with the login for YouTube Premium's sound, in Kodi's words, "" when nothing is; and since when */
        public final String trouble;
        public final long troubleSince;

        Queue(List<Item> jobs, List<Item> done, String trouble, long troubleSince) {
            this.jobs = Collections.unmodifiableList(jobs);
            this.done = Collections.unmodifiableList(done);
            this.trouble = trouble;
            this.troubleSince = troubleSince;
        }

        @VisibleForTesting
        @Nullable
        static Queue parse(String json) {
            List<Item> jobs = new ArrayList<>(), done = new ArrayList<>();
            JsonNode root;
            try {
                root = mapper.readTree(json);
                for (JsonNode n : root.path("jobs")) jobs.add(new Item(n));
                for (JsonNode n : root.path("done")) done.add(new Item(n));
            } catch (Exception e) {
                return null;
            }
            JsonNode login = root.path("login");
            return new Queue(jobs, done, login.path("message").asText(""), login.path("since").asLong(0));
        }

        @Nullable
        public Item running() {
            return !jobs.isEmpty() && jobs.get(0).saving() ? jobs.get(0) : null;
        }

        public int waitingCount() {
            int n = 0;
            for (Item i : jobs) if (i.waiting()) n++;
            return n;
        }

        @Nullable
        public Item find(String videoId) {
            for (Item i : jobs) if (i.videoId.equals(videoId)) return i;
            return null;
        }

        /** How many saves go before this one */
        public int ahead(@NonNull Item item) {
            return Math.max(0, jobs.indexOf(item));
        }

        /** Something to show: saves running or waiting, or finished within the last half hour, or a trouble */
        public boolean worthShowing(long nowMs) {
            if (!jobs.isEmpty() || !trouble.isEmpty()) return true;
            for (Item i : done) if (i.at > 0 && nowMs - i.at * 1000L < RECENT_MS) return true;
            return false;
        }
    }

    public interface Listener {
        /**
         * @param cast What's cast now, null when nothing is (or the receiver isn't there)
         * @param queue The receiver's saves, null when it isn't there or doesn't tell (older than 0.12)
         */
        void onCastChanged(@Nullable Cast cast, @Nullable Queue queue);
    }

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final List<Listener> listeners = new ArrayList<>();
    private static final Set<Integer> announced = new HashSet<>();
    private static Context app;
    private static Cast cast;
    private static Queue queue;
    private static boolean known;
    private static HostConnection connection;
    /** A save asked for: its word, when, and its title for the toolbar; asked is null when none is awaited */
    private static String asked;
    private static long askedAt;
    private static String askedTitle;
    private static String lastAnswer = "";

    @Nullable
    public static Cast cast() {
        return cast;
    }

    @Nullable
    public static Queue queue() {
        return queue;
    }

    /** A save this app asked for and the receiver hasn't answered yet */
    public static boolean awaited() {
        return asked != null;
    }

    public static void addListener(@NonNull Context context, @NonNull Listener listener) {
        app = context.getApplicationContext();
        if (!listeners.contains(listener)) listeners.add(listener);
        listener.onCastChanged(cast, queue);
        poll(0);
    }

    public static void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    /**
     * Asks the receiver to save the cast, already confirmed here
     * @param again It was saved before, and is to be saved once more (asked here too)
     */
    public static void ask(@NonNull Context context, @NonNull Cast what, boolean again) {
        app = context.getApplicationContext();
        HostConnection c = HostManager.getInstance(app).getConnection();
        if (c == null) return;
        final String word = UUID.randomUUID().toString().substring(0, 8);
        asked = word;
        askedAt = SystemClock.elapsedRealtime();
        askedTitle = what.title;
        if (queue == null || queue.running() == null) {
            KodiJobs.running(KodiJobs.SAVE, app.getString(R.string.cast_saving, what.title,
                                                          app.getString(R.string.cast_save_asking)), -1);
        }
        ObjectNode data = GenericApiMethod.object().put("confirmed", true).put("ask", word);
        if (again) data.put("again", true);
        send(c, "ytcast.save", data, () -> {
            if (word.equals(asked)) asked = null;
        });
        tell();
        poll(FOLLOW_MS);
    }

    /** Takes a waiting save off the queue, or stops the running one */
    public static void cancel(@NonNull Context context, int id) {
        command(context, "ytcast.save_cancel", GenericApiMethod.object().put("id", id));
    }

    /** Puts a waiting save at that place among the waiting ones (0: next) */
    public static void move(@NonNull Context context, int id, int position) {
        command(context, "ytcast.save_move", GenericApiMethod.object().put("id", id).put("position", position));
    }

    private static void command(Context context, String message, ObjectNode data) {
        app = context.getApplicationContext();
        HostConnection c = HostManager.getInstance(app).getConnection();
        if (c == null) return;
        send(c, message, data, null);
        poll(300);
    }

    private static void send(HostConnection c, String message, ObjectNode data, @Nullable Runnable failed) {
        new GenericApiMethod("JSONRPC.NotifyAll")
                .param("sender", app.getPackageName())
                .param("message", message)
                .param("data", data)
                .execute(c, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) { }

                    @Override
                    public void onError(int errorCode, String description) {
                        if (failed != null) failed.run();
                        Toast.makeText(app, app.getString(R.string.cast_save_failed, description),
                                       Toast.LENGTH_LONG).show();
                        dropAsking();
                        tell();
                    }
                }, handler);
    }

    /** The toolbar's "waiting for Kodi" goes, unless a save is running */
    private static void dropAsking() {
        KodiJobs.Job job = KodiJobs.get(KodiJobs.SAVE);
        if (job != null && !job.finished && (queue == null || queue.running() == null)) KodiJobs.gone(KodiJobs.SAVE);
    }

    private static final Runnable looking = CastSaving::look;

    private static void poll(long delay) {
        handler.removeCallbacks(looking);
        if (wanted()) handler.postDelayed(looking, delay);
    }

    private static boolean wanted() {
        return !listeners.isEmpty() || asked != null || (queue != null && !queue.jobs.isEmpty());
    }

    private static void look() {
        if (app == null) return;
        HostConnection c = HostManager.getInstance(app).getConnection();
        if (c == null) {
            reset();
            return;
        }
        if (c != connection) {  // another Kodi: start over
            connection = c;
            known = false;
            announced.clear();
            cast = null;
            queue = null;
        }
        new XBMC.GetInfoLabels(VIDEO_ID, TITLE, SAVED, QUEUE, ANSWER).execute(c, new ApiCallback<Map<String, String>>() {
            @Override
            public void onSuccess(Map<String, String> result) {
                if (connection != c) return;
                heard(result);
                boolean busy = asked != null || (queue != null && !queue.jobs.isEmpty());
                poll(busy ? FOLLOW_MS : LOOK_MS);
            }

            @Override
            public void onError(int errorCode, String description) {
                if (listeners.isEmpty()) {  // nobody looking, and Kodi gone: stop following
                    reset();
                    return;
                }
                poll(LOOK_MS);
            }
        }, handler);
    }

    private static void reset() {
        cast = null;
        queue = null;
        known = false;
        connection = null;
        asked = null;
        KodiJobs.Job job = KodiJobs.get(KodiJobs.SAVE);
        if (job != null && !job.finished) KodiJobs.gone(KodiJobs.SAVE);
        tell();
        poll(LOOK_MS);
    }

    private static void heard(Map<String, String> labels) {
        String id = value(labels, VIDEO_ID);
        cast = TextUtils.isEmpty(id) ? null : new Cast(id, value(labels, TITLE), value(labels, SAVED));
        String json = value(labels, QUEUE);
        queue = TextUtils.isEmpty(json) ? null : Queue.parse(json);
        if (!known) {  // what finished before this app looked isn't news
            known = true;
            if (asked == null) lastAnswer = value(labels, ANSWER);
            if (queue != null) for (Item i : queue.done) announced.add(i.id);
        }
        answered(value(labels, ANSWER));
        if (queue != null) SavedVideos.look(app, connection, queue.done);
        if (queue != null) {
            for (int i = queue.done.size() - 1; i >= 0; i--) {  // oldest first, so the newest stays shown
                Item item = queue.done.get(i);
                if (announced.add(item.id) && !"cancelled".equals(item.state)) {
                    KodiJobs.finished(KodiJobs.SAVE, resultText(app, item), item.problem());
                }
            }
            Item running = queue.running();
            if (running != null) {
                KodiJobs.running(KodiJobs.SAVE, runningText(app, running, queue.waitingCount()),
                                 running.shownPercent());
            } else if (asked == null) {
                dropAsking();
            }
        }
        if (queue != null && !queue.trouble.isEmpty() && newTrouble(queue.troubleSince)) {
            KodiJobs.finished(KodiJobs.SAVE, queue.trouble, true);
        }
        if (asked != null && SystemClock.elapsedRealtime() - askedAt > NO_NEWS_MS) {
            asked = null;
            KodiJobs.finished(KodiJobs.SAVE, app.getString(R.string.cast_save_no_news), true);
        }
        tell();
    }

    /** Each is said once, also when it came up while this app wasn't there; the queue shows it for as long as it lasts */
    private static boolean newTrouble(long since) {
        android.content.SharedPreferences told = app.getSharedPreferences("cast_login_trouble", Context.MODE_PRIVATE);
        String key = String.valueOf(connection == null ? 0 : connection.getHostInfo().getId());
        if (told.getLong(key, 0) == since) return false;
        told.edit().putLong(key, since).apply();
        return true;
    }

    /** The receiver's word on the save this app asked for */
    private static void answered(String json) {
        if (asked == null || TextUtils.isEmpty(json) || json.equals(lastAnswer)) return;
        JsonNode answer;
        try {
            answer = mapper.readTree(json);
        } catch (Exception e) {
            return;
        }
        if (!asked.equals(answer.path("ask").asText())) return;
        lastAnswer = json;
        String word = answer.path("answer").asText();
        if ("folder".equals(word)) {  // the TV asks for the library folder: the answer comes after that
            askedAt = SystemClock.elapsedRealtime() + 5 * 60 * 1000L;
            KodiJobs.running(KodiJobs.SAVE, app.getString(R.string.cast_saving, askedTitle,
                                                          app.getString(R.string.cast_save_step_folder)), -1);
            return;
        }
        asked = null;
        switch (word) {
            case "queued":
                int ahead = answer.path("ahead").asInt(0);
                if (ahead > 0) {
                    Toast.makeText(app, app.getResources().getQuantityString(R.plurals.cast_queue_added, ahead, ahead),
                                   Toast.LENGTH_LONG).show();
                }
                break;
            case "duplicate":
                Toast.makeText(app, R.string.cast_queue_duplicate, Toast.LENGTH_LONG).show();
                dropAsking();
                break;
            case "nothing":
                KodiJobs.finished(KodiJobs.SAVE, app.getString(R.string.cast_save_nothing), true);
                break;
            case "engine":
                KodiJobs.finished(KodiJobs.SAVE, app.getString(R.string.cast_save_see_tv,
                                                               app.getString(R.string.cast_save_engine)), true);
                break;
            default:  // cancelled: no on the TV
                dropAsking();
        }
    }

    private static void tell() {
        for (Listener listener : new ArrayList<>(listeners)) listener.onCastChanged(cast, queue);
    }

    /** "downloading the video 45%" */
    @NonNull
    public static String stepText(@NonNull Context context, @NonNull Item item) {
        String words;
        if ("mvget".equals(item.where) && !"sent".equals(item.step) && !TextUtils.isEmpty(item.step)) {
            words = context.getString(R.string.cast_save_step_mvget, item.step);
        } else {
            words = context.getString(stepWords(item.step));
        }
        if (item.shownPercent() >= 0) words += " " + item.shownPercent() + "%";
        return words;
    }

    /** "Saving “Title”: downloading the video 45% · 2 waiting" */
    @NonNull
    public static String runningText(@NonNull Context context, @NonNull Item item, int waiting) {
        String text = context.getString(R.string.cast_saving, TextUtils.isEmpty(item.title) ? "…" : item.title,
                                        stepText(context, item));
        if (waiting > 0) {
            text += " · " + context.getResources().getQuantityString(R.plurals.cast_queue_waiting_count, waiting, waiting);
        }
        return text;
    }

    private static int stepWords(@Nullable String step) {
        if (step == null) return R.string.cast_save_step_looking;
        switch (step) {
            case "video": return R.string.cast_save_step_video;
            case "audio": return R.string.cast_save_step_audio;
            case "convert": return R.string.cast_save_step_convert;
            case "repack": return R.string.cast_save_step_repack;
            case "tagging": return R.string.cast_save_step_tagging;
            case "library": return R.string.cast_save_step_library;
            case "sent": return R.string.cast_save_step_sent;
            default: return R.string.cast_save_step_looking;
        }
    }

    /** What came of a save that's over */
    @NonNull
    public static String resultText(@NonNull Context context, @NonNull Item item) {
        String name = TextUtils.isEmpty(item.file) ? item.title : item.file;
        switch (item.state) {
            case "done":
                if (Boolean.FALSE.equals(item.inLibrary)) return context.getString(R.string.cast_saved_not_in_library, name);
                return context.getString(item.sure ? R.string.cast_saved : R.string.cast_saved_check, name);
            case "cancelled":
                return context.getString(R.string.cast_save_cancelled);
            default:
                String message = TextUtils.isEmpty(item.message) ? item.kind : item.message;
                if ("ffmpeg".equals(item.kind)) return context.getString(R.string.cast_save_see_tv, message);
                return context.getString(R.string.cast_save_failed, message);
        }
    }

    private static String value(Map<String, String> labels, String key) {
        String v = labels == null ? null : labels.get(key);
        return v == null ? "" : v.trim();
    }
}
