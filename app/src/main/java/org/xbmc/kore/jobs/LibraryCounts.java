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
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.PluralsRes;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How many movies, episodes and music videos (or songs) Kodi's library holds, so a library update can say what it
 * found: "2 new music videos" rather than just "done". Kodi itself doesn't tell how far an update is.
 */
public final class LibraryCounts {
    private static final String[] VIDEO = {"VideoLibrary.GetMovies", "VideoLibrary.GetEpisodes",
                                           "VideoLibrary.GetMusicVideos"};
    private static final String[] MUSIC = {"AudioLibrary.GetSongs"};
    private static final Handler handler = new Handler(Looper.getMainLooper());

    /** Kodi's method -> how many */
    final Map<String, Integer> counts;

    LibraryCounts(Map<String, Integer> counts) {
        this.counts = counts;
    }

    public interface Counted {
        /** @param counts null when Kodi couldn't be asked */
        void onCounted(@Nullable LibraryCounts counts);
    }

    /** Counts the video library (music false) or the music library */
    public static void count(@NonNull Context context, boolean music, @NonNull Counted done) {
        HostConnection connection = HostManager.getInstance(context).getConnection();
        if (connection == null) {
            done.onCounted(null);
            return;
        }
        final String[] methods = music ? MUSIC : VIDEO;
        final Map<String, Integer> counts = new LinkedHashMap<>();
        final int[] pending = {methods.length};
        final boolean[] failed = {false};
        final Runnable answered = () -> {
            if (--pending[0] == 0) done.onCounted(failed[0] ? null : new LibraryCounts(counts));
        };
        for (final String method : methods) {
            new GenericApiMethod(method)
                    .param("limits", GenericApiMethod.object().put("start", 0).put("end", 1))
                    .execute(connection, new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode result) {
                            JsonNode total = result == null ? null : result.path("limits").path("total");
                            if (total == null || !total.isNumber()) failed[0] = true;
                            else counts.put(method, total.asInt());
                            answered.run();
                        }

                        @Override
                        public void onError(int errorCode, String description) {
                            failed[0] = true;
                            answered.run();
                        }
                    }, handler);
        }
    }

    /** How many more there are now than before, in all (negative: fewer) */
    public int change(@NonNull LibraryCounts before) {
        int change = 0;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            Integer was = before.counts.get(e.getKey());
            if (was != null) change += e.getValue() - was;
        }
        return change;
    }

    /** "1 new music video, 2 new episodes", or "" when nothing came in */
    @NonNull
    public String added(@NonNull Context context, @NonNull LibraryCounts before) {
        Resources res = context.getResources();
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            Integer was = before.counts.get(e.getKey());
            int more = was == null ? 0 : e.getValue() - was;
            if (more > 0) parts.add(res.getQuantityString(plural(e.getKey()), more, more));
        }
        return TextUtils.join(", ", parts);
    }

    @PluralsRes
    private static int plural(String method) {
        switch (method) {
            case "VideoLibrary.GetMovies": return R.plurals.library_new_movies;
            case "VideoLibrary.GetEpisodes": return R.plurals.library_new_episodes;
            case "VideoLibrary.GetMusicVideos": return R.plurals.library_new_music_videos;
            default: return R.plurals.library_new_songs;
        }
    }
}
