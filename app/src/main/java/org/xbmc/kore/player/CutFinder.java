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
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.xbmc.kore.BuildConfig;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.ui.sections.file.FileListView;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Asks SponsorBlock what isn't music in a music video, once it's known which one on YouTube that is: by the link in Kodi's
 * library or in the file's name, or by looking for it there. Only if that's switched on, or somebody presses the button.
 */
final class CutFinder {
    /** Marks that were found stay as they are for longer: they hardly change */
    private static final long AGAIN_MS = TimeUnit.DAYS.toMillis(30), FOUND_AGAIN_MS = TimeUnit.DAYS.toMillis(120);
    /** After it didn't work, by the video */
    private static final long REST_MS = TimeUnit.MINUTES.toMillis(5);
    private static final long SHORTEST_MS = 45_000, LONGEST_MS = 15 * 60_000;
    private static final int WAIT_MS = 10_000, MOST_BYTES = 8_000_000;

    /** What came out of it. Nothing: nobody has marked that video yet */
    enum Result { FOUND, NOTHING, WHICH_ONE, NO_ANSWER, NOT_ASKED }

    interface Done {
        void done(Result r);
    }

    private static final ExecutorService ONE = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cuts");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String, Long> FAILED = new HashMap<>();

    private CutFinder() { }

    /** While it plays, if it's wanted and hasn't been asked lately. Who listens to the store hears about it */
    static void maybe(Context context, HostInfo host, String file, long lengthMs) {
        if (host == null || lengthMs < SHORTEST_MS || lengthMs > LONGEST_MS || KodiStream.isWeb(file) || !PlayerSettings.on(context, PlayerSettings.CUTS)
            || !PlayerSettings.on(context, PlayerSettings.SPONSORBLOCK)) return;
        CutStore.Known known = CutStore.of(context, file);
        if (known.own != null) return;
        long now = System.currentTimeMillis();
        boolean other = Math.abs(known.lengthMs - lengthMs) > CutStore.SAME_LENGTH_MS;
        if (!other && Math.abs(now - known.askedAt) < (known.found.isEmpty() ? AGAIN_MS : FOUND_AGAIN_MS)) return;
        Long failed = FAILED.get(file);
        if (failed != null && Math.abs(now - failed) < REST_MS) return;
        // Not twice at the same time either
        FAILED.put(file, now);
        ask(context, host, file, lengthMs, null, false, r -> {
            if (r != Result.NO_ANSWER) FAILED.remove(file);
        });
    }

    /** @param video Somebody says which one it is, or null */
    static void ask(Context context, HostInfo host, String file, long lengthMs, @Nullable String video, boolean byHand, Done done) {
        Context app = context.getApplicationContext();
        boolean search = byHand || PlayerSettings.on(app, PlayerSettings.CUTS_SEARCH);
        // What somebody has said once is still true
        String known = video != null ? video : CutStore.of(app, file).video;
        ONE.execute(() -> {
            Result r;
            String is = known;
            Cuts cuts = Cuts.NONE;
            try {
                Song song = is == null ? song(host, file) : null;
                if (song != null && !song.music && !byHand) {
                    r = Result.NOT_ASKED;
                } else {
                    if (song != null) is = song.video != null ? song.video : search ? look(song, lengthMs) : null;
                    if (is == null) {
                        r = Result.WHICH_ONE;
                    } else {
                        JsonNode answer = get(SponsorBlock.address(is), null);
                        if (answer != null) cuts = SponsorBlock.read(answer, is, lengthMs);
                        r = cuts.isEmpty() ? Result.NOTHING : Result.FOUND;
                    }
                }
            } catch (IOException | RuntimeException e) {
                // Without the address: it's about what somebody listens to
                Log.i("CutFinder", "No answer: " + e.getClass().getSimpleName());
                r = Result.NO_ANSWER;
            }
            Result result = r;
            String which = is;
            Cuts found = cuts;
            MAIN.post(() -> {
                if (result != Result.NO_ANSWER) CutStore.keepFound(app, file, lengthMs, which, found, System.currentTimeMillis());
                done.done(result);
            });
        });
    }

    // ---- On its own thread

    private static final class Song {
        String band = "", title = "";
        @Nullable String video;
        boolean music;
    }

    /** What Kodi knows about it, and otherwise what its name says */
    static Song song(HostInfo host, String file) {
        Song s = new Song();
        String type = "";
        try {
            JsonNode d = ResumePoints.connection(host).execute(new GenericApiMethod("Files.GetFileDetails").param("file", file).param("media", "video")
                                                                       .params("properties", "title", "artist", "uniqueid")).get(WAIT_MS, TimeUnit.MILLISECONDS).path("filedetails");
            type = d.path("type").asText("");
            s.title = d.path("title").asText("");
            s.band = d.path("artist").path(0).asText("");
            String id = d.path("uniqueid").path("youtube").asText(null);
            if (YouTube.isId(id)) s.video = id;
        } catch (Exception e) {
            // Kodi only tells about what's in its sources. The name is still there
            Log.i("CutFinder", "Kodi doesn't say: " + e.getClass().getSimpleName());
        }
        String name = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1);
        if (s.video == null) s.video = YouTube.idInName(name);
        String[] parts = FileListView.artistTitleFromFileName(name.replaceFirst("\\s*\\[[A-Za-z0-9_-]{11}](?=\\.[A-Za-z0-9]+$)", ""));
        boolean said = PlayItem.MUSIC_VIDEO.equals(type);
        s.music = said || parts != null && !PlayItem.MOVIE.equals(type) && !PlayItem.EPISODE.equals(type);
        if (parts != null && (s.band.isEmpty() || s.title.isEmpty() || !said)) {
            s.band = parts[0];
            s.title = parts[1];
        } else if (s.title.isEmpty()) {
            s.title = name.replaceFirst("\\.[A-Za-z0-9]{2,5}$", "");
        }
        return s;
    }

    @Nullable
    private static String look(Song song, long lengthMs) throws IOException {
        JsonNode answer = get(YouTube.search, YouTube.question(song.band, song.title));
        YouTube.Found f = answer == null ? null : YouTube.best(YouTube.read(answer), song.band, song.title, lengthMs);
        return f == null ? null : f.id;
    }

    /** Null: it has nothing about that */
    @Nullable
    private static JsonNode get(String address, @Nullable String question) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setConnectTimeout(WAIT_MS);
            c.setReadTimeout(WAIT_MS);
            c.setRequestProperty("User-Agent", "Kinopilot/" + BuildConfig.VERSION_NAME);
            if (question != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                // No to everything they'd like to remember
                c.setRequestProperty("Cookie", "SOCS=CAE=");
                try (OutputStream o = c.getOutputStream()) {
                    o.write(question.getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = c.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null;
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("It says " + code);
            try (InputStream in = new Limited(c.getInputStream())) {
                return new ObjectMapper().readTree(in);
            }
        } finally {
            c.disconnect();
        }
    }

    /** Whoever answers doesn't decide how much memory that takes */
    private static final class Limited extends java.io.FilterInputStream {
        private int left = MOST_BYTES;

        Limited(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            if (left-- <= 0) throw new IOException("Too much");
            return super.read();
        }

        @Override
        public int read(byte[] b, int from, int count) throws IOException {
            if (left <= 0) throw new IOException("Too much");
            int n = super.read(b, from, Math.min(count, left));
            left -= Math.max(0, n);
            return n;
        }
    }
}
