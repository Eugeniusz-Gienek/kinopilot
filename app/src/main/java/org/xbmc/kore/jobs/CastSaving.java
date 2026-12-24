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

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.jsonrpc.method.XBMC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Saving the YouTube video that's cast to Kodi into its music video library, through the YouTube Cast Receiver
 * add-on (0.11.0 or newer). The receiver tells remotes what's cast in Window(Home).Property(ytcast.video_id)
 * and (ytcast.title), takes JSONRPC.NotifyAll's "ytcast.save", and reports how the save goes in
 * Window(Home).Property(ytcast.save.*) (0.11.2 or newer). Nothing shows where the add-on isn't installed.
 * <p>
 * Kodi is asked every few seconds while a media actions bar is on screen, every second while a save goes on;
 * the save is shown in the toolbars ({@link KodiJobs}).
 */
@MainThread
public final class CastSaving {
    private CastSaving() { }

    private static final String HOME = "Window(Home).Property(";
    private static final String VIDEO_ID = HOME + "ytcast.video_id)", TITLE = HOME + "ytcast.title)";
    @VisibleForTesting
    static final String[] SAVE_NAMES = {"serial", "state", "step", "where", "percent", "title", "result", "sure",
                                        "in_library", "kind", "message"};
    private static final long LOOK_MS = 3000, FOLLOW_MS = 1000;
    /** How long to wait for the receiver to report a save it was asked for (one without reports never does) */
    private static final long NO_NEWS_MS = 20000;

    /** The cast that's playing */
    public static final class Cast {
        public final String videoId, title;

        Cast(String videoId, String title) {
            this.videoId = videoId;
            this.title = title;
        }
    }

    /** A save, as the receiver reports it */
    public static final class Save {
        public final int serial;
        public final String state, step, where, title, result, kind, message;
        /** 0-100, -1 when unknown */
        public final int percent;
        public final boolean sure;
        /** null when it couldn't be told */
        public final Boolean inLibrary;

        Save(Map<String, String> v) {
            serial = number(v.get("serial"), 0);
            state = v.get("state");
            step = v.get("step");
            where = v.get("where");
            title = v.get("title");
            result = v.get("result");
            kind = v.get("kind");
            message = v.get("message");
            percent = number(v.get("percent"), -1);
            sure = "true".equals(v.get("sure"));
            inLibrary = "true".equals(v.get("in_library")) ? Boolean.TRUE :
                        "false".equals(v.get("in_library")) ? Boolean.FALSE : null;
        }

        public boolean running() {
            return "progress".equals(state);
        }
    }

    public interface Listener {
        /**
         * @param cast What's cast now, null when nothing is (or the receiver isn't there)
         * @param save The last save the receiver reported, null if none
         */
        void onCastChanged(@Nullable Cast cast, @Nullable Save save);
    }

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final List<Listener> listeners = new ArrayList<>();
    private static Context app;
    private static Cast cast;
    private static Save save;
    private static boolean known;
    private static int announced = -1;
    /** A save was asked for at this time, with the receiver's serial then; 0 when none is awaited */
    private static long askedAt;
    private static int askedAfter;
    private static HostConnection connection;

    @Nullable
    public static Cast cast() {
        return cast;
    }

    @Nullable
    public static Save save() {
        return save;
    }

    /** A save this app asked for and the receiver hasn't reported on yet */
    public static boolean awaited() {
        return askedAt != 0;
    }

    public static void addListener(@NonNull Context context, @NonNull Listener listener) {
        app = context.getApplicationContext();
        if (!listeners.contains(listener)) listeners.add(listener);
        listener.onCastChanged(cast, save);
        poll(0);
    }

    public static void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    /** Asks the receiver to save the cast (already confirmed here, so the TV doesn't ask again) */
    public static void ask(@NonNull Context context, @NonNull Cast what) {
        app = context.getApplicationContext();
        HostConnection c = HostManager.getInstance(app).getConnection();
        if (c == null) return;
        askedAt = SystemClock.elapsedRealtime();
        askedAfter = save != null ? save.serial : 0;
        KodiJobs.running(KodiJobs.SAVE, app.getString(R.string.cast_saving, what.title,
                                                      app.getString(R.string.cast_save_asking)), -1);
        new GenericApiMethod("JSONRPC.NotifyAll")
                .param("sender", app.getPackageName())
                .param("message", "ytcast.save")
                .param("data", GenericApiMethod.object().put("confirmed", true))
                .execute(c, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        poll(FOLLOW_MS);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        askedAt = 0;
                        KodiJobs.finished(KodiJobs.SAVE, app.getString(R.string.cast_save_failed, description), true);
                    }
                }, handler);
    }

    private static final Runnable looking = CastSaving::look;

    private static void poll(long delay) {
        handler.removeCallbacks(looking);
        if (wanted()) handler.postDelayed(looking, delay);
    }

    private static boolean wanted() {
        return !listeners.isEmpty() || askedAt != 0 || (save != null && save.running());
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
            announced = -1;
            cast = null;
            save = null;
        }
        String[] labels = new String[2 + SAVE_NAMES.length];
        labels[0] = VIDEO_ID;
        labels[1] = TITLE;
        for (int i = 0; i < SAVE_NAMES.length; i++) labels[2 + i] = HOME + "ytcast.save." + SAVE_NAMES[i] + ")";
        new XBMC.GetInfoLabels(labels).execute(c, new ApiCallback<Map<String, String>>() {
            @Override
            public void onSuccess(Map<String, String> result) {
                if (connection != c) return;
                heard(result);
                poll(save != null && save.running() || askedAt != 0 ? FOLLOW_MS : LOOK_MS);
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
        save = null;
        known = false;
        connection = null;
        askedAt = 0;
        KodiJobs.Job job = KodiJobs.get(KodiJobs.SAVE);
        if (job != null && !job.finished) KodiJobs.gone(KodiJobs.SAVE);
        tell();
        poll(LOOK_MS);
    }

    private static void heard(Map<String, String> labels) {
        String id = value(labels, VIDEO_ID);
        Cast nowCast = TextUtils.isEmpty(id) ? null : new Cast(id, value(labels, TITLE));
        Map<String, String> values = new HashMap<>();
        for (String name : SAVE_NAMES) values.put(name, value(labels, HOME + "ytcast.save." + name + ")"));
        Save nowSave = TextUtils.isEmpty(values.get("state")) ? null : new Save(values);

        if (!known) {  // what was there before this app looked isn't news, unless it's still going
            known = true;
            announced = nowSave == null || nowSave.running() ? (nowSave == null ? 0 : nowSave.serial - 1)
                                                             : nowSave.serial;
        }
        cast = nowCast;
        save = nowSave;
        if (save != null && save.serial > announced && (askedAt == 0 || save.serial > askedAfter)) {
            if (save.running()) {
                askedAt = 0;
                KodiJobs.running(KodiJobs.SAVE, runningText(app, save), save.percent);
            } else {
                askedAt = 0;
                announced = save.serial;
                KodiJobs.finished(KodiJobs.SAVE, resultText(app, save), problem(save));
            }
        } else if (askedAt != 0 && SystemClock.elapsedRealtime() - askedAt > NO_NEWS_MS) {
            askedAt = 0;
            KodiJobs.finished(KodiJobs.SAVE, app.getString(R.string.cast_save_no_news), true);
        }
        tell();
    }

    private static void tell() {
        for (Listener listener : new ArrayList<>(listeners)) listener.onCastChanged(cast, save);
    }

    /** "Saving “Title”: downloading the video 45%" */
    @NonNull
    public static String runningText(@NonNull Context context, @NonNull Save save) {
        String words;
        if ("mvget".equals(save.where) && !"sent".equals(save.step) && !TextUtils.isEmpty(save.step)) {
            words = context.getString(R.string.cast_save_step_mvget, save.step);
        } else {
            words = context.getString(stepWords(save.step));
        }
        if (save.percent >= 0 && !"mvget".equals(save.where)) words += " " + save.percent + "%";
        return context.getString(R.string.cast_saving, TextUtils.isEmpty(save.title) ? "…" : save.title, words);
    }

    private static int stepWords(@Nullable String step) {
        if (step == null) return R.string.cast_save_step_looking;
        switch (step) {
            case "folder": return R.string.cast_save_step_folder;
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
    public static String resultText(@NonNull Context context, @NonNull Save save) {
        String name = TextUtils.isEmpty(save.result) ? save.title : save.result;
        switch (save.state) {
            case "done":
                if (Boolean.FALSE.equals(save.inLibrary)) return context.getString(R.string.cast_saved_not_in_library, name);
                return context.getString(save.sure ? R.string.cast_saved : R.string.cast_saved_check, name);
            case "cancelled":
                return context.getString(R.string.cast_save_cancelled);
            default:
                if ("nothing".equals(save.kind)) return context.getString(R.string.cast_save_nothing);
                String message = TextUtils.isEmpty(save.message) ? "?" : save.message;
                // These wait for an answer on the TV (install something, pick a folder)
                if ("engine".equals(save.kind) || "ffmpeg".equals(save.kind)) {
                    return context.getString(R.string.cast_save_see_tv, message);
                }
                return context.getString(R.string.cast_save_failed, message);
        }
    }

    private static boolean problem(Save save) {
        return !"done".equals(save.state) || Boolean.FALSE.equals(save.inLibrary) || !save.sure;
    }

    private static String value(Map<String, String> labels, String key) {
        String v = labels == null ? null : labels.get(key);
        return v == null ? "" : v.trim();
    }

    private static int number(String s, int otherwise) {
        try {
            return TextUtils.isEmpty(s) ? otherwise : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }
}
