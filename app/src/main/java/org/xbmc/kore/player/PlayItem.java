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

import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;

import org.xbmc.kore.host.HostInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * One thing to play on the phone: a file of Kodi's, what it's called, and where it sits in Kodi's library (for
 * carrying on where it was left, there and here)
 */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlayItem {
    /** Kodi's library kinds this player keeps the resume point of, with Kodi */
    public static final String MOVIE = "movie", EPISODE = "episode", MUSIC_VIDEO = "musicvideo", SONG = "song";

    public final String file;
    public String title, subtitle;
    /** Kodi's image path (image://...), turned into an address when shown */
    public String art;
    public boolean video;
    /** Kodi's library kind (or null) and id */
    public String kind;
    public int libraryId;
    /** Subtitle files next to it: addresses, their types, languages (may be empty) */
    public final ArrayList<String> subtitleUrls = new ArrayList<>(), subtitleTypes = new ArrayList<>(),
            subtitleLanguages = new ArrayList<>();

    public PlayItem(@NonNull String file, String title, boolean video) {
        this.file = file;
        this.title = title;
        this.video = video;
    }

    private static final java.util.Set<String> AUDIO = new java.util.HashSet<>(java.util.Arrays.asList(
            "mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma", "ape", "aiff", "aif", "alac", "mka",
            "dsf", "dff", "wv", "mpc"));

    /** A music file, by its name (for places that mix all kinds of files) */
    public static boolean looksLikeAudio(String path) {
        int dot = path == null ? -1 : path.lastIndexOf('.');
        return dot >= 0 && AUDIO.contains(path.substring(dot + 1).toLowerCase(java.util.Locale.ROOT));
    }

    public PlayItem subtitle(String s) {
        subtitle = s;
        return this;
    }

    public PlayItem art(String kodiImage) {
        art = kodiImage;
        return this;
    }

    public PlayItem library(String kind, int id) {
        this.kind = kind;
        libraryId = id;
        return this;
    }

    private static final String K_FILE = "file", K_TITLE = "title", K_SUB = "subtitle", K_ART = "art",
            K_VIDEO = "video", K_KIND = "kind", K_ID = "id", K_HOST = "host", K_SUB_URLS = "subUrls",
            K_SUB_TYPES = "subTypes", K_SUB_LANGS = "subLangs";

    public Bundle toBundle() {
        Bundle b = new Bundle();
        b.putString(K_FILE, file);
        b.putString(K_TITLE, title);
        b.putString(K_SUB, subtitle);
        b.putString(K_ART, art);
        b.putBoolean(K_VIDEO, video);
        b.putString(K_KIND, kind);
        b.putInt(K_ID, libraryId);
        b.putStringArrayList(K_SUB_URLS, subtitleUrls);
        b.putStringArrayList(K_SUB_TYPES, subtitleTypes);
        b.putStringArrayList(K_SUB_LANGS, subtitleLanguages);
        return b;
    }

    @Nullable
    public static PlayItem fromBundle(@Nullable Bundle b) {
        if (b == null || b.getString(K_FILE) == null) return null;
        PlayItem i = new PlayItem(b.getString(K_FILE), b.getString(K_TITLE), b.getBoolean(K_VIDEO));
        i.subtitle = b.getString(K_SUB);
        i.art = b.getString(K_ART);
        i.kind = b.getString(K_KIND);
        i.libraryId = b.getInt(K_ID);
        addAll(i.subtitleUrls, b.getStringArrayList(K_SUB_URLS));
        addAll(i.subtitleTypes, b.getStringArrayList(K_SUB_TYPES));
        addAll(i.subtitleLanguages, b.getStringArrayList(K_SUB_LANGS));
        return i;
    }

    private static void addAll(List<String> to, @Nullable List<String> from) {
        if (from != null) to.addAll(from);
    }

    /**
     * As the player takes it. The address goes in the request metadata as well (what a session passes on), with
     * everything else in the extras, so the player's side can build it again.
     */
    public MediaItem toMediaItem(HostInfo host, int hostId) {
        Bundle extras = toBundle();
        extras.putInt(K_HOST, hostId);
        String url = KodiStream.url(host, file);
        MediaMetadata.Builder meta = new MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(subtitle)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(video ? MediaMetadata.MEDIA_TYPE_VIDEO : MediaMetadata.MEDIA_TYPE_MUSIC)
                .setExtras(extras);
        String artUrl = art == null ? null : host.getImageUrl(art);
        if (artUrl != null) meta.setArtworkUri(Uri.parse(artUrl));
        MediaItem.Builder b = new MediaItem.Builder()
                .setMediaId(file)
                .setUri(url)
                .setMediaMetadata(meta.build())
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse(url))
                                                                          .setExtras(extras).build());
        List<MediaItem.SubtitleConfiguration> subs = new ArrayList<>();
        for (int n = 0; n < subtitleUrls.size(); n++) {
            subs.add(new MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitleUrls.get(n)))
                             .setMimeType(n < subtitleTypes.size() ? subtitleTypes.get(n) : MimeTypes.APPLICATION_SUBRIP)
                             .setLanguage(n < subtitleLanguages.size() ? emptyToNull(subtitleLanguages.get(n)) : null)
                             .setSelectionFlags(0)
                             .build());
        }
        if (!subs.isEmpty()) b.setSubtitleConfigurations(subs);
        return b.build();
    }

    private static String emptyToNull(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    /** Back from the player's item (what the session passed on) */
    @Nullable
    public static PlayItem of(@Nullable MediaItem item) {
        if (item == null) return null;
        Bundle e = item.mediaMetadata.extras;
        if (e == null) e = item.requestMetadata.extras;
        return fromBundle(e);
    }

    /** The Kodi it came from */
    public static int hostOf(@Nullable MediaItem item) {
        if (item == null) return -1;
        Bundle e = item.mediaMetadata.extras != null ? item.mediaMetadata.extras : item.requestMetadata.extras;
        return e == null ? -1 : e.getInt(K_HOST, -1);
    }
}
