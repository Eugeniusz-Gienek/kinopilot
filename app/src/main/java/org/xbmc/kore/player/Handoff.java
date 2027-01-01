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

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.ArrayList;
import java.util.List;

/**
 * Moving what plays between Kodi and the phone, at the same spot: Kodi's video (or its music queue) carries on in
 * the phone's player with Kodi paused, and what the phone plays carries on in Kodi.
 */
public final class Handoff {
    /** Done (or not): the text to say when not, null when it worked */
    public interface Done {
        void done(@Nullable String problem);
    }

    private static final int MUSIC_PLAYLIST = 0;
    private static final int SEEK_TRIES = 10;
    private static final long SEEK_TRY_MS = 500;

    private Handoff() {
    }

    private static HostConnection http(HostInfo host) {
        return ResumePoints.connection(host);
    }

    private static ArrayNode props(String... names) {
        ArrayNode a = GenericApiMethod.array();
        for (String n : names) a.add(n);
        return a;
    }

    static ObjectNode time(long ms) {
        ObjectNode t = GenericApiMethod.object();
        long s = ms / 1000;
        t.put("hours", (int) (s / 3600));
        t.put("minutes", (int) ((s / 60) % 60));
        t.put("seconds", (int) (s % 60));
        t.put("milliseconds", (int) (ms % 1000));
        return t;
    }

    static long millis(JsonNode t) {
        return ((t.path("hours").asLong() * 60 + t.path("minutes").asLong()) * 60 + t.path("seconds").asLong()) * 1000
               + t.path("milliseconds").asLong();
    }

    /** What Kodi plays, as the phone's player takes it */
    static PlayItem item(JsonNode i) {
        String file = i.path("file").asText("");
        String type = i.path("type").asText("");
        boolean video = !"song".equals(type) && !"audio".equals(i.path("mediatype").asText(""));
        String title = i.path("title").asText("");
        if (title.isEmpty()) title = i.path("label").asText(file);
        String sub;
        if ("episode".equals(type)) sub = i.path("showtitle").asText("");
        else {
            JsonNode artist = i.path("artist");
            sub = artist.isArray() && artist.size() > 0 ? join(artist) : i.path("displayartist").asText("");
            String album = i.path("album").asText("");
            if (!album.isEmpty()) sub = sub.isEmpty() ? album : sub + " · " + album;
        }
        PlayItem p = new PlayItem(file, title, video).subtitle(sub).art(i.path("thumbnail").asText(null));
        int id = i.path("id").asInt(-1);
        if (id > 0 && (PlayItem.MOVIE.equals(type) || PlayItem.EPISODE.equals(type)
                       || PlayItem.MUSIC_VIDEO.equals(type) || PlayItem.SONG.equals(type))) p.library(type, id);
        return p;
    }

    private static String join(JsonNode array) {
        StringBuilder b = new StringBuilder();
        for (JsonNode a : array) {
            if (b.length() > 0) b.append(", ");
            b.append(a.asText());
        }
        return b.toString();
    }

    // ---- Kodi to the phone

    /** Takes what Kodi plays to the phone's player, at the same spot, and pauses Kodi */
    public static void toPhone(Activity activity) {
        HostInfo host = HostManager.getInstance(activity).getHostInfo();
        if (host == null) return;
        HostConnection kodi = http(host);
        Handler main = new Handler(Looper.getMainLooper());
        new GenericApiMethod("Player.GetActivePlayers").execute(kodi, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode players) {
                JsonNode player = null;
                for (JsonNode p : players) {
                    String type = p.path("type").asText("");
                    if ("video".equals(type) || "audio".equals(type)) {
                        player = p;
                        break;
                    }
                }
                if (player == null) {
                    say(activity, activity.getString(R.string.player_kodi_idle));
                    return;
                }
                takeFrom(activity, kodi, player.path("playerid").asInt(), "audio".equals(player.path("type").asText()),
                         main);
            }

            @Override
            public void onError(int errorCode, String description) {
                say(activity, activity.getString(R.string.player_kodi_failed, description));
            }
        }, main);
    }

    private static void takeFrom(Activity activity, HostConnection kodi, int playerId, boolean music, Handler main) {
        new GenericApiMethod("Player.GetItem").param("playerid", playerId)
                .param("properties", props("file", "title", "artist", "displayartist", "album", "showtitle",
                                           "thumbnail"))
                .execute(kodi, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        PlayItem now = item(r.path("item"));
                        if (music) now.video = false;
                        int why = KodiStream.whyNot(now.file);
                        if (why != KodiStream.OK) {
                            PhonePlayer.cant(activity, why);
                            return;
                        }
                        new GenericApiMethod("Player.GetProperties").param("playerid", playerId)
                                .param("properties", props("time", "position", "playlistid"))
                                .execute(kodi, new ApiCallback<JsonNode>() {
                                    @Override
                                    public void onSuccess(JsonNode p) {
                                        long at = millis(p.path("time"));
                                        int position = p.path("position").asInt(-1);
                                        int playlist = p.path("playlistid").asInt(-1);
                                        if (music && position >= 0 && playlist >= 0) {
                                            takeQueue(activity, kodi, playerId, playlist, position, now, at, main);
                                        } else {
                                            List<PlayItem> one = new ArrayList<>();
                                            one.add(now);
                                            // Kodi's time is without what it leaves out
                                            KodiEdl.of(activity, kodi.getHostInfo(), now.file, main, edl ->
                                                    go(activity, kodi, playerId, one, 0, edl == null ? at : edl.real(at)));
                                        }
                                    }

                                    @Override
                                    public void onError(int errorCode, String description) {
                                        say(activity, activity.getString(R.string.player_kodi_failed, description));
                                    }
                                }, main);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        say(activity, activity.getString(R.string.player_kodi_failed, description));
                    }
                }, main);
    }

    /** Music: Kodi's whole queue comes along, from the song playing */
    private static void takeQueue(Activity activity, HostConnection kodi, int playerId, int playlist, int position,
                                  PlayItem now, long at, Handler main) {
        new GenericApiMethod("Playlist.GetItems").param("playlistid", playlist)
                .param("properties", props("file", "title", "artist", "displayartist", "album", "thumbnail"))
                .execute(kodi, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        List<PlayItem> items = new ArrayList<>();
                        int start = 0;
                        int n = 0;
                        for (JsonNode i : r.path("items")) {
                            PlayItem p = item(i);
                            p.video = false;
                            if (n == position) start = items.size();
                            if (KodiStream.whyNot(p.file) == KodiStream.OK) items.add(p);
                            n++;
                        }
                        if (items.isEmpty() || !items.get(start).file.equals(now.file)) {
                            items.clear();
                            items.add(now);
                            start = 0;
                        }
                        go(activity, kodi, playerId, items, start, at);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        List<PlayItem> one = new ArrayList<>();
                        one.add(now);
                        go(activity, kodi, playerId, one, 0, at);
                    }
                }, main);
    }

    private static void go(Activity activity, HostConnection kodi, int playerId, List<PlayItem> items, int start,
                           long at) {
        if (activity.isFinishing()) return;
        new GenericApiMethod("Player.PlayPause").param("playerid", playerId).param("play", false)
                .execute(kodi, null, null);
        PlayerActivity.start(activity, items, start, at);
    }

    // ---- The phone to Kodi

    interface Playing {
        void is(String file, String title);
    }

    /** Silent if it plays nothing, or doesn't answer */
    static void whatKodiPlays(Activity activity, Playing playing) {
        HostInfo host = HostManager.getInstance(activity).getHostInfo();
        if (host == null) return;
        HostConnection kodi = http(host);
        Handler main = new Handler(Looper.getMainLooper());
        new GenericApiMethod("Player.GetActivePlayers").execute(kodi, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode players) {
                if (players.size() == 0) return;
                new GenericApiMethod("Player.GetItem").param("playerid", players.get(0).path("playerid").asInt())
                        .param("properties", props("file", "title"))
                        .execute(kodi, new ApiCallback<JsonNode>() {
                            @Override
                            public void onSuccess(JsonNode r) {
                                playing.is(r.path("item").path("file").asText(""), name(r.path("item")));
                            }

                            @Override
                            public void onError(int errorCode, String description) { }
                        }, main);
            }

            @Override
            public void onError(int errorCode, String description) { }
        }, main);
    }

    private static String name(JsonNode item) {
        String title = item.path("title").asText("");
        return title.isEmpty() ? item.path("label").asText(item.path("file").asText("")) : title;
    }

    /**
     * Carries on in Kodi from where the phone is: the same item still paused there just goes on; anything else
     * starts at that spot (music with the rest of the phone's queue). Asks first when Kodi plays something else, unless
     * somebody has said already that it may stop (sure).
     */
    static void toKodi(Activity activity, List<PlayItem> queue, int index, long at, boolean sure, Done done) {
        HostInfo host = HostManager.getInstance(activity).getHostInfo();
        if (host == null || queue.isEmpty()) {
            done.done(null);
            return;
        }
        Handler main = new Handler(Looper.getMainLooper());
        PlayItem item = queue.get(index);
        if (!item.video) toKodi(activity, host, queue, index, at, sure, main, done);
        else KodiEdl.of(activity, host, item.file, main, edl -> toKodi(activity, host, queue, index, edl == null ? at : edl.kodi(at), sure, main, done));
    }

    /** @param at In Kodi's time */
    private static void toKodi(Activity activity, HostInfo host, List<PlayItem> queue, int index, long at, boolean sure, Handler main, Done done) {
        HostConnection kodi = http(host);
        PlayItem item = queue.get(index);
        new GenericApiMethod("Player.GetActivePlayers").execute(kodi, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode players) {
                if (players.size() == 0) {
                    open(kodi, queue, index, at, main, done);
                    return;
                }
                int playerId = players.get(0).path("playerid").asInt();
                new GenericApiMethod("Player.GetItem").param("playerid", playerId)
                        .param("properties", props("file", "title"))
                        .execute(kodi, new ApiCallback<JsonNode>() {
                            @Override
                            public void onSuccess(JsonNode r) {
                                String file = r.path("item").path("file").asText("");
                                if (file.equals(item.file)) {
                                    seek(kodi, playerId, at, main, true, done);
                                    return;
                                }
                                if (sure || activity.isFinishing()) {
                                    open(kodi, queue, index, at, main, done);
                                    return;
                                }
                                new MaterialAlertDialogBuilder(activity)
                                        .setMessage(activity.getString(R.string.player_kodi_replace, name(r.path("item")), item.title))
                                        .setPositiveButton(R.string.player_to_kodi,
                                                           (d, w) -> open(kodi, queue, index, at, main, done))
                                        .setNegativeButton(android.R.string.cancel, (d, w) -> done.done(""))
                                        .setOnCancelListener(d -> done.done(""))
                                        .show();
                            }

                            @Override
                            public void onError(int errorCode, String description) {
                                open(kodi, queue, index, at, main, done);
                            }
                        }, main);
            }

            @Override
            public void onError(int errorCode, String description) {
                done.done(description);
            }
        }, main);
    }

    private static ObjectNode kodiItem(PlayItem p) {
        ObjectNode i = GenericApiMethod.object();
        if (p.libraryId > 0 && PlayItem.MOVIE.equals(p.kind)) i.put("movieid", p.libraryId);
        else if (p.libraryId > 0 && PlayItem.EPISODE.equals(p.kind)) i.put("episodeid", p.libraryId);
        else if (p.libraryId > 0 && PlayItem.MUSIC_VIDEO.equals(p.kind)) i.put("musicvideoid", p.libraryId);
        else i.put("file", p.file);
        return i;
    }

    private static void open(HostConnection kodi, List<PlayItem> queue, int index, long at, Handler main, Done done) {
        PlayItem item = queue.get(index);
        if (item.video || queue.size() == 1) {
            ObjectNode options = GenericApiMethod.object();
            options.set("resume", time(at));
            new GenericApiMethod("Player.Open").param("item", kodiItem(item)).param("options", options)
                    .execute(kodi, new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode result) {
                            done.done(null);
                        }

                        @Override
                        public void onError(int errorCode, String description) {
                            done.done(description);
                        }
                    }, main);
            return;
        }
        // Music: the phone's queue goes over, then on from that song and spot
        ArrayNode files = GenericApiMethod.array();
        for (PlayItem p : queue) {
            ObjectNode f = GenericApiMethod.object();
            f.put("file", p.file);
            files.add(f);
        }
        new GenericApiMethod("Playlist.Clear").param("playlistid", MUSIC_PLAYLIST).execute(kodi, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                new GenericApiMethod("Playlist.Add").param("playlistid", MUSIC_PLAYLIST).param("item", files)
                        .execute(kodi, new ApiCallback<JsonNode>() {
                            @Override
                            public void onSuccess(JsonNode result) {
                                ObjectNode where = GenericApiMethod.object();
                                where.put("playlistid", MUSIC_PLAYLIST);
                                where.put("position", index);
                                new GenericApiMethod("Player.Open").param("item", where)
                                        .execute(kodi, new ApiCallback<JsonNode>() {
                                            @Override
                                            public void onSuccess(JsonNode result) {
                                                if (at < 2000) done.done(null);
                                                else seekWhenPlaying(kodi, at, main, SEEK_TRIES, done);
                                            }

                                            @Override
                                            public void onError(int errorCode, String description) {
                                                done.done(description);
                                            }
                                        }, main);
                            }

                            @Override
                            public void onError(int errorCode, String description) {
                                done.done(description);
                            }
                        }, main);
            }

            @Override
            public void onError(int errorCode, String description) {
                done.done(description);
            }
        }, main);
    }

    /** Kodi's player is there once the song started: then to the spot */
    private static void seekWhenPlaying(HostConnection kodi, long at, Handler main, int triesLeft, Done done) {
        new GenericApiMethod("Player.GetActivePlayers").execute(kodi, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode players) {
                if (players.size() > 0) {
                    seek(kodi, players.get(0).path("playerid").asInt(), at, main, false, done);
                } else if (triesLeft > 0) {
                    main.postDelayed(() -> seekWhenPlaying(kodi, at, main, triesLeft - 1, done), SEEK_TRY_MS);
                } else {
                    done.done(null);
                }
            }

            @Override
            public void onError(int errorCode, String description) {
                done.done(null);
            }
        }, main);
    }

    private static void seek(HostConnection kodi, int playerId, long at, Handler main, boolean unpause, Done done) {
        ObjectNode value = GenericApiMethod.object();
        value.set("time", time(at));
        new GenericApiMethod("Player.Seek").param("playerid", playerId).param("value", value)
                .execute(kodi, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        if (unpause) {
                            new GenericApiMethod("Player.PlayPause").param("playerid", playerId).param("play", true)
                                    .execute(kodi, null, null);
                        }
                        done.done(null);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        done.done(description);
                    }
                }, main);
    }

    private static void say(Activity activity, String text) {
        if (activity.isFinishing()) return;
        new MaterialAlertDialogBuilder(activity).setMessage(text).setPositiveButton(android.R.string.ok, null).show();
    }
}
