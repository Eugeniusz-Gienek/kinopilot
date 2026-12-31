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
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.service.library.LibrarySyncService;
import org.xbmc.kore.ui.sections.file.FolderCache;
import org.xbmc.kore.utils.LibraryUpdater;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What YouTube Cast Receiver saved shows up here by itself, whoever asked for it (this app, the TV, a browser): the
 * folder it went to is fetched again (see {@link FolderCache#changed}), and the Music videos section gets it too. Saves
 * that ended while the app was closed count as well: the last one seen is remembered for each Kodi.
 */
@MainThread
final class SavedVideos {
    private SavedVideos() { }

    private static final String SEEN = "saved_videos_seen";
    private static final Handler handler = new Handler(Looper.getMainLooper());

    /** @param done The receiver's finished saves */
    static void look(@NonNull Context app, @NonNull HostConnection connection, @NonNull List<CastSaving.Item> done) {
        HostInfo host = HostManager.getInstance(app).getHostInfo();
        if (host == null) return;
        final int hostId = host.getId();
        SharedPreferences seen = app.getSharedPreferences(SEEN, Context.MODE_PRIVATE);
        String key = String.valueOf(hostId);
        List<CastSaving.Item> news = since(done, seen.getLong(key, 0));
        if (news.isEmpty()) return;
        long latest = 0;
        for (CastSaving.Item item : news) latest = Math.max(latest, item.at);
        seen.edit().putLong(key, latest).apply();

        // The receiver tells the files' names; Kodi knows how it writes their folder, which is what the lists go by
        new GenericApiMethod("VideoLibrary.GetMusicVideos").param("filter", named(news))
                .param("properties", GenericApiMethod.array().add("file"))
                .execute(connection, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                Set<String> folders = folders(result);
                for (String folder : folders) FolderCache.changed(app, hostId, folder);
                if (folders.isEmpty()) {
                    FolderCache.changed(app, hostId, null);  // saved, but not in the library
                } else {
                    LibraryUpdater.syncLocalCopyOf(app, LibrarySyncService.SYNC_ALL_MUSIC_VIDEOS);
                }
            }

            @Override
            public void onError(int errorCode, String description) {
                FolderCache.changed(app, hostId, null);
            }
        }, handler);
    }

    /** The saves that brought a file and ended after that (Unix time, s) */
    @VisibleForTesting
    static List<CastSaving.Item> since(List<CastSaving.Item> done, long seen) {
        List<CastSaving.Item> news = new ArrayList<>();
        for (CastSaving.Item item : done) {
            if ("done".equals(item.state) && item.at > seen && !TextUtils.isEmpty(item.file)) news.add(item);
        }
        return news;
    }

    private static ObjectNode named(List<CastSaving.Item> items) {
        ObjectNode filter = GenericApiMethod.object();
        ArrayNode any = filter.putArray("or");
        for (CastSaving.Item item : items) {
            any.addObject().put("field", "filename").put("operator", "startswith").put("value", item.file + ".");
        }
        return filter;
    }

    /** The folders of the music videos Kodi found, as Kodi writes them */
    @VisibleForTesting
    static Set<String> folders(@Nullable JsonNode result) {
        Set<String> folders = new LinkedHashSet<>();
        if (result == null) return folders;
        for (JsonNode video : result.path("musicvideos")) {
            String file = video.path("file").asText("");
            int end = Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\'));
            if (end > 0) folders.add(file.substring(0, end + 1));
        }
        return folders;
    }
}
