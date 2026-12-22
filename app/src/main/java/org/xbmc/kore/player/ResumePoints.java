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

import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Where something was left: for Kodi's library videos it's Kodi's own resume point (so Kodi and the phone carry on
 * from each other), for other files the phone keeps it. Played to the end, a library video counts as watched.
 */
public final class ResumePoints {
    /** Kodi's own rules: not worth carrying on before this, counted as watched after that */
    static final long IGNORE_START_MS = 60_000;
    static final double WATCHED_AT = 0.92;
    private static final String FILE = "player_resume";
    private static final int KEEP = 300;

    public interface Got {
        /** @param positionMs 0 for none */
        void got(long positionMs);
    }

    private ResumePoints() {
    }

    @Nullable
    static HostInfo host(Context context, int hostId) {
        for (HostInfo h : HostManager.getInstance(context).getHosts()) {
            if (h.getId() == hostId) return h;
        }
        return null;
    }

    static HostConnection connection(HostInfo host) {
        HostConnection c = new HostConnection(host);
        c.setProtocol(HostConnection.PROTOCOL_HTTP);
        return c;
    }

    /** Kodi's library method names and keys for a kind, null when it keeps no resume point */
    @Nullable
    private static String[] library(String kind) {
        if (PlayItem.MOVIE.equals(kind)) return new String[]{"VideoLibrary.GetMovieDetails",
                "VideoLibrary.SetMovieDetails", "movieid", "moviedetails"};
        if (PlayItem.EPISODE.equals(kind)) return new String[]{"VideoLibrary.GetEpisodeDetails",
                "VideoLibrary.SetEpisodeDetails", "episodeid", "episodedetails"};
        if (PlayItem.MUSIC_VIDEO.equals(kind)) return new String[]{"VideoLibrary.GetMusicVideoDetails",
                "VideoLibrary.SetMusicVideoDetails", "musicvideoid", "musicvideodetails"};
        return null;
    }

    private static SharedPreferences own(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static String key(int hostId, String file) {
        return hostId + "|" + file;
    }

    /** Where to carry on from, 0 when from the start */
    public static void get(Context context, int hostId, PlayItem item, Handler main, Got got) {
        String[] lib = library(item.kind);
        HostInfo host = host(context, hostId);
        if (lib == null || host == null || item.libraryId <= 0) {
            got.got(local(context, hostId, item.file));
            return;
        }
        new GenericApiMethod(lib[0]).param(lib[2], item.libraryId)
                .param("properties", GenericApiMethod.array().add("resume"))
                .execute(connection(host), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        double seconds = r.path(lib[3]).path("resume").path("position").asDouble(0);
                        got.got(seconds * 1000 >= IGNORE_START_MS ? (long) (seconds * 1000) : 0);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        got.got(local(context, hostId, item.file));
                    }
                }, main);
    }

    static long local(Context context, int hostId, String file) {
        String v = own(context).getString(key(hostId, file), null);
        if (v == null) return 0;
        try {
            return Long.parseLong(v.substring(0, v.indexOf(',')));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * Notes where it was left: at the start, nothing; near the end, watched (library) or forgotten (files);
     * otherwise the point to carry on from
     */
    public static void save(Context context, int hostId, PlayItem item, long positionMs, long durationMs,
                            Handler handler) {
        if (item == null || durationMs <= 0) return;
        boolean finished = positionMs >= durationMs * WATCHED_AT;
        boolean early = positionMs < IGNORE_START_MS;
        String[] lib = library(item.kind);
        HostInfo host = host(context, hostId);
        if (lib != null && host != null && item.libraryId > 0) {
            if (early && !finished) return;
            ObjectNode resume = GenericApiMethod.object();
            resume.put("position", finished ? 0 : positionMs / 1000.0);
            resume.put("total", finished ? 0 : durationMs / 1000.0);
            GenericApiMethod set = new GenericApiMethod(lib[1]).param(lib[2], item.libraryId).param("resume", resume);
            if (!finished) {
                set.execute(connection(host), null, handler);
                return;
            }
            // Watched: one more play, like Kodi counts it
            new GenericApiMethod(lib[0]).param(lib[2], item.libraryId)
                    .param("properties", GenericApiMethod.array().add("playcount"))
                    .execute(connection(host), new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode r) {
                            int plays = r.path(lib[3]).path("playcount").asInt(0);
                            set.param("playcount", plays + 1)
                               .param("lastplayed", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                                       .format(new Date()))
                               .execute(connection(host), null, handler);
                        }

                        @Override
                        public void onError(int errorCode, String description) {
                            set.execute(connection(host), null, handler);
                        }
                    }, handler);
            return;
        }
        SharedPreferences.Editor e = own(context).edit();
        String k = key(hostId, item.file);
        if (early || finished) e.remove(k);
        else e.putString(k, positionMs + "," + System.currentTimeMillis());
        e.apply();
        trim(context);
    }

    /** Only the newest few hundred kept */
    private static void trim(Context context) {
        Map<String, ?> all = own(context).getAll();
        if (all.size() <= KEEP) return;
        List<Map.Entry<String, ?>> list = new ArrayList<>(all.entrySet());
        Collections.sort(list, (a, b) -> Long.compare(when(a.getValue()), when(b.getValue())));
        SharedPreferences.Editor e = own(context).edit();
        for (int n = 0; n < list.size() - KEEP; n++) e.remove(list.get(n).getKey());
        e.apply();
    }

    private static long when(Object v) {
        try {
            String s = String.valueOf(v);
            return Long.parseLong(s.substring(s.indexOf(',') + 1));
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
