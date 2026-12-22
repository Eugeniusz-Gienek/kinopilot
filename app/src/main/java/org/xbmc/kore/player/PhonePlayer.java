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
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.PreferenceManager;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.ArrayList;
import java.util.List;

/**
 * Playing Kodi's things on this phone: in Kinopilot's own player, or another app, as set (or asked each time).
 * What only Kodi can play (an add-on's items, live TV, disc images) is said plainly.
 */
public final class PhonePlayer {
    public static final String PREF = "pref_phone_player";
    public static final String BUILT_IN = "builtin", ASK = "ask", OTHER_APP = "other";

    private PhonePlayer() {
    }

    public static String mode(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getString(PREF, BUILT_IN);
    }

    /** One file */
    public static void play(Activity activity, PlayItem item) {
        List<PlayItem> one = new ArrayList<>();
        one.add(item);
        play(activity, one, 0);
    }

    /** These, from the one at start (what can't be played here is left out of a queue) */
    public static void play(Activity activity, List<PlayItem> items, int start) {
        if (items.isEmpty()) return;
        PlayItem first = items.get(Math.max(0, Math.min(start, items.size() - 1)));
        int why = KodiStream.whyNot(first.file);
        if (why != KodiStream.OK) {
            cant(activity, why);
            return;
        }
        List<PlayItem> playable = new ArrayList<>();
        int at = 0;
        for (PlayItem i : items) {
            if (i == first) at = playable.size();
            if (KodiStream.whyNot(i.file) == KodiStream.OK) playable.add(i);
        }
        int from = at;
        switch (mode(activity)) {
            case OTHER_APP:
                openElsewhere(activity, first);
                break;
            case ASK:
                new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.player_ask_title)
                        .setItems(new CharSequence[]{activity.getString(R.string.player_ask_built_in),
                                          activity.getString(R.string.player_ask_other)},
                                  (d, which) -> {
                                      if (which == 0) PlayerActivity.start(activity, playable, from, PlayerActivity.ASK);
                                      else openElsewhere(activity, first);
                                  })
                        .show();
                break;
            default:
                PlayerActivity.start(activity, playable, from, PlayerActivity.ASK);
        }
    }

    /** Hands the file to another app on the phone (it gets Kodi's login in the address, as it can't take it else) */
    public static void openElsewhere(Activity activity, PlayItem item) {
        HostInfo host = HostManager.getInstance(activity).getHostInfo();
        if (host == null) return;
        Uri uri = Uri.parse(KodiStream.urlWithLogin(host, item.file));
        Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.video ? "video/*" : "audio/*");
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            new MaterialAlertDialogBuilder(activity)
                    .setMessage(R.string.player_no_other_app)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }

    static void cant(Activity activity, int why) {
        new MaterialAlertDialogBuilder(activity)
                .setMessage(why == KodiStream.DISC ? R.string.player_cant_disc : R.string.player_cant_not_file)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    /** One song from Kodi's library */
    public static void playSong(Activity activity, int songId) {
        HostManager hm = HostManager.getInstance(activity);
        if (hm.getHostInfo() == null) return;
        new GenericApiMethod("AudioLibrary.GetSongDetails").param("songid", songId)
                .param("properties", GenericApiMethod.array().add("file").add("title").add("displayartist")
                                                     .add("album").add("thumbnail"))
                .execute(hm.getConnection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        if (activity.isFinishing()) return;
                        PlayItem item = song(r.path("songdetails"));
                        if (item != null) play(activity, item);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                    }
                }, new Handler(Looper.getMainLooper()));
    }

    static PlayItem song(JsonNode s) {
        String file = s.path("file").asText("");
        if (file.isEmpty()) return null;
        String artist = s.path("displayartist").asText("");
        String album = s.path("album").asText("");
        return new PlayItem(file, s.path("title").asText(file), false)
                .subtitle(album.isEmpty() ? artist : artist.isEmpty() ? album : artist + " · " + album)
                .art(s.path("thumbnail").asText(null))
                .library(PlayItem.SONG, s.path("songid").asInt());
    }

    /**
     * Songs from Kodi's library, played on the phone in their order
     * @param field Kodi's filter field for AudioLibrary.GetSongs (albumid, artistid, genreid...), with id
     * @param byTrack In the album's order (else by artist, album and track)
     * @param startSongId The song to start with (-1: the first)
     */
    public static void playSongs(Activity activity, String field, int id, boolean byTrack, int startSongId) {
        HostManager hm = HostManager.getInstance(activity);
        if (hm.getHostInfo() == null) return;
        ObjectNode filter = GenericApiMethod.object();
        filter.put(field, id);
        ObjectNode sort = GenericApiMethod.object();
        sort.put("method", byTrack ? "track" : "artist");
        sort.put("order", "ascending");
        new GenericApiMethod("AudioLibrary.GetSongs")
                .param("properties", GenericApiMethod.array().add("file").add("title").add("displayartist")
                                                     .add("album").add("thumbnail").add("track"))
                .param("filter", filter)
                .param("sort", sort)
                .execute(hm.getConnection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        if (activity.isFinishing()) return;
                        List<PlayItem> items = new ArrayList<>();
                        int start = 0;
                        for (JsonNode s : r.path("songs")) {
                            PlayItem item = song(s);
                            if (item == null) continue;
                            if (item.libraryId == startSongId) start = items.size();
                            items.add(item);
                        }
                        if (!items.isEmpty()) play(activity, items, start);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                    }
                }, new Handler(Looper.getMainLooper()));
    }
}
