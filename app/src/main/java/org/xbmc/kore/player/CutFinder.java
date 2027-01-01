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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Asks SponsorBlock what isn't music in a music video, once it's known which one on YouTube that is: by the link in Kodi's
 * library or in the file's name, or by looking for it there. Only if that's switched on, or somebody presses the button.
 */
final class CutFinder {
    private static final long AGAIN_MS = TimeUnit.DAYS.toMillis(30);
    /** Between two looks at the same video, also when it didn't work */
    private static final long REST_MS = TimeUnit.MINUTES.toMillis(5);
    /** A copy of a video is as long as the video, to that. Another one hardly ever is */
    private static final long EXACT_MS = 350;
    private static final int TO_ASK = 4, TO_CHOOSE = 12;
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
    private static final Map<String, Long> LOOKED = new HashMap<>();

    private CutFinder() { }

    /** For the tests */
    static void forgetLooks() {
        MAIN.post(LOOKED::clear);
    }

    /** While it plays, if it's wanted and hasn't been asked lately. Who listens to the store hears about it */
    static void maybe(Context context, HostInfo host, String file, long lengthMs) {
        if (host == null || !isLikeAClip(lengthMs) || KodiStream.isWeb(file) || !PlayerSettings.on(context, PlayerSettings.CUTS)
            || !PlayerSettings.on(context, PlayerSettings.SPONSORBLOCK)) return;
        CutStore.Known known = CutStore.of(context, file);
        if (known.own != null) return;
        long now = System.currentTimeMillis();
        boolean other = Math.abs(known.lengthMs - lengthMs) > CutStore.SAME_LENGTH_MS,
                lately = !other && !isDue(known, now);
        if (lately && known.by == CutStore.BY_HAND) return;
        Long last = LOOKED.get(file);
        if (last != null && Math.abs(now - last) < REST_MS) return;
        LOOKED.put(file, now);
        // Kodi may have got to know the link since then. That one is certain, and asking Kodi costs nothing
        start(context, host, file, lengthMs, known, lately, false, r -> { });
    }

    /** What's been found stays, until somebody wants it to be looked at again. What hasn't may have been marked since then */
    static boolean isDue(CutStore.Known known, long now) {
        return known.found.isEmpty() && Math.abs(now - known.askedAt) >= AGAIN_MS;
    }

    /** As long as a music video is */
    static boolean isLikeAClip(long lengthMs) {
        return lengthMs >= SHORTEST_MS && lengthMs <= LONGEST_MS;
    }

    /** Because somebody wants to know */
    static void ask(Context context, HostInfo host, String file, long lengthMs, Done done) {
        start(context, host, file, lengthMs, CutStore.of(context, file), false, true, done);
    }

    /** Somebody has shown which one it is. What's on that channel is by that band then, whatever it's called there */
    static void is(Context context, HostInfo host, String file, long lengthMs, String video, @Nullable YouTube.Found on, Done done) {
        Context app = context.getApplicationContext();
        ONE.execute(() -> {
            if (on != null && on.channel != null) {
                Song s = song(host, file);
                if (!s.bands.isEmpty()) CutStore.keepChannel(app, YouTube.joined(s.bands.get(0)), on.channel, on.by);
            }
            Answer a = new Answer();
            a.video = video;
            a.by = CutStore.BY_HAND;
            try {
                a.marks(get(SponsorBlock.address(video), null), lengthMs);
            } catch (IOException | RuntimeException e) {
                a.failed(e);
            }
            tell(app, file, lengthMs, a, done);
        });
    }

    private static void start(Context context, HostInfo host, String file, long lengthMs, CutStore.Known known, boolean onlyLink, boolean byHand, Done done) {
        Context app = context.getApplicationContext();
        boolean search = byHand || PlayerSettings.on(app, PlayerSettings.CUTS_SEARCH);
        ONE.execute(() -> {
            Song song = song(host, file);
            if (onlyLink && (song.video == null || song.video.equals(known.video))) return;
            Answer a = new Answer();
            if (!song.music && !byHand) a.result = Result.NOT_ASKED;
            else a = find(app, song, lengthMs, () -> lengthMs, known, false, search);
            tell(app, file, lengthMs, a, done);
        });
    }

    /** To a fraction of a second. It may take a moment to find out. 0: it can't be told */
    interface Exactly {
        long ms();
    }

    /**
     * Which video it is, and what's marked in it. It waits for the answers, so not on the main thread
     *
     * @param stays What was found by its name before is still the one
     */
    static Answer find(Context app, Song song, long lengthMs, Exactly exactly, CutStore.Known known, boolean stays, boolean search) {
        Answer a = new Answer();
        try {
            if (known.by == CutStore.BY_HAND && known.video != null) {
                // What somebody has said is still true
                a.video = known.video;
                a.by = known.by;
            } else if (song.video != null) {
                a.video = song.video;
                a.by = CutStore.BY_LINK;
            } else if (stays && known.video != null) {
                a.video = known.video;
            }
            if (a.video != null) a.marks(get(SponsorBlock.address(a.video), null), lengthMs);
            else if (search) look(app, song, lengthMs, exactly, a);
        } catch (IOException | RuntimeException e) {
            a.failed(e);
        }
        return a;
    }

    private static void tell(Context app, String file, long lengthMs, Answer a, Done done) {
        MAIN.post(() -> {
            if (a.result != Result.NO_ANSWER) CutStore.keepFound(app, file, lengthMs, a.video, a.by, a.cuts, System.currentTimeMillis());
            done.done(a.result);
        });
    }

    interface Choice {
        /** Null: YouTube doesn't answer */
        void of(@Nullable List<YouTube.Found> all);
    }

    /** For when it can't be told: what it could be */
    static void choice(HostInfo host, String file, long lengthMs, Choice then) {
        ONE.execute(() -> {
            List<YouTube.Found> all = null;
            try {
                Song s = song(host, file);
                all = YouTube.toChoose(search(s, s.bands.isEmpty() ? "" : s.bands.get(0)), lengthMs, TO_CHOOSE);
            } catch (IOException | RuntimeException e) {
                Log.i("CutFinder", "No answer: " + e.getClass().getSimpleName());
            }
            List<YouTube.Found> which = all;
            MAIN.post(() -> then.of(which));
        });
    }

    // ---- On its own thread

    static final class Answer {
        Result result = Result.WHICH_ONE;
        @Nullable String video;
        int by = CutStore.BY_NAME;
        Cuts cuts = Cuts.NONE;

        void marks(@Nullable JsonNode answer, long lengthMs) {
            cuts = answer == null ? Cuts.NONE : SponsorBlock.read(answer, video, lengthMs);
            result = cuts.isEmpty() ? Result.NOTHING : Result.FOUND;
        }

        void failed(Exception e) {
            // Without the address: it's about what somebody listens to
            Log.i("CutFinder", "No answer: " + e.getClass().getSimpleName());
            result = Result.NO_ANSWER;
        }
    }

    static final class Song {
        /** The first one is the one it's filed under */
        final List<String> bands = new ArrayList<>();
        String title = "";
        @Nullable String video;
        boolean music;
        /** YouTube was asked for it, which doesn't like too much of that */
        boolean searched;
    }

    /** What Kodi knows about it, and otherwise what its name says */
    private static Song song(HostInfo host, String file) {
        Song s = new Song();
        String type = "";
        try {
            JsonNode d = ResumePoints.connection(host).execute(new GenericApiMethod("Files.GetFileDetails").param("file", file).param("media", "video")
                                                                       .params("properties", "title", "artist", "uniqueid")).get(WAIT_MS, TimeUnit.MILLISECONDS).path("filedetails");
            type = d.path("type").asText("");
            s.title = d.path("title").asText("");
            for (JsonNode a : d.path("artist")) if (!a.asText("").isEmpty()) s.bands.add(a.asText());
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
        if (parts != null && (s.bands.isEmpty() || s.title.isEmpty() || !said)) {
            s.bands.clear();
            s.bands.add(parts[0]);
            s.title = parts[1];
        } else if (s.title.isEmpty()) {
            s.title = name.replaceFirst("\\.[A-Za-z0-9]{2,5}$", "");
        }
        return s;
    }

    private static List<YouTube.Found> search(Song song, String band) throws IOException {
        JsonNode answer = get(YouTube.search, YouTube.question(band, song.title));
        List<YouTube.Found> all = answer == null ? new ArrayList<>() : YouTube.read(answer);
        // It nearly always finds something. If it doesn't and doesn't say so, it doesn't want to
        if (all.isEmpty() && (answer == null || !"0".equals(answer.path("estimatedResults").asText("")))) throw new IOException("Nothing at all");
        return all;
    }

    /**
     * By band, song and length. The same video is there more than once sometimes, and then it's the one somebody has marked. If
     * the band isn't named (it may have another name by now), only its exact length tells
     */
    private static void look(Context app, Song song, long lengthMs, Exactly exactly, Answer a) throws IOException {
        String band = song.bands.isEmpty() ? "" : song.bands.get(0);
        String[] theirs = band.isEmpty() ? null : CutStore.channelOf(app, YouTube.joined(band));
        String channel = theirs == null ? null : theirs[0];
        // By the name it has there
        song.searched = true;
        List<YouTube.Found> all = search(song, theirs == null ? band : theirs[1]);
        YouTube.Song ours = new YouTube.Song(song.bands, song.title, lengthMs);
        int asked = 0;
        for (boolean sure : new boolean[]{true, false}) {
            for (YouTube.Found f : YouTube.which(all, ours, channel, sure)) {
                if (asked++ == TO_ASK) return;
                JsonNode marks = get(SponsorBlock.address(f.id), null);
                if (!sure) {
                    long is = marks == null ? 0 : SponsorBlock.exactLength(marks, f.id, f.lengthMs);
                    if (is <= 0 || Math.abs(is - exactly.ms()) > EXACT_MS) continue;
                }
                String before = a.video;
                a.video = f.id;
                a.marks(marks, lengthMs);
                if (a.result == Result.FOUND) return;
                // Nobody has marked it. Then it's the first one of them
                if (before != null) a.video = before;
            }
            if (a.video != null) return;
        }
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
