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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;

/** The player's pieces that don't need a Kodi: addresses, what can play, subtitle names, items passed around */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class PlayerPiecesTest {
    private static HostInfo host(String user, String password) {
        return new HostInfo("Kodi", "192.168.1.20", HostConnection.PROTOCOL_HTTP, 8080, 9090, user, password,
                            false, 9777, false, false);
    }

    @Test
    public void addresses() {
        HostInfo h = host("kodi", "p@ss word");
        String url = KodiStream.url(h, "smb://nas/Music videos/Band - Song.mkv");
        assertEquals("http://192.168.1.20:8080/vfs/smb%3A%2F%2Fnas%2FMusic%20videos%2FBand%20-%20Song.mkv", url);
        // Another app gets the login in the address, encoded
        assertTrue(KodiStream.urlWithLogin(h, "/a.mp3").startsWith("http://kodi:p%40ss%20word@192.168.1.20:8080/vfs/"));
        assertEquals("https://example.com/a.mp4", KodiStream.url(h, "https://example.com/a.mp4"));
    }

    @Test
    public void whatOnlyKodiPlays() {
        assertEquals(KodiStream.OK, KodiStream.whyNot("/storage/videos/film.mkv"));
        assertEquals(KodiStream.OK, KodiStream.whyNot("nfs://nas/music/a.flac"));
        assertEquals(KodiStream.NOT_A_FILE, KodiStream.whyNot("plugin://plugin.video.youtube/play/?video_id=x"));
        assertEquals(KodiStream.NOT_A_FILE, KodiStream.whyNot("pvr://channels/tv/1"));
        assertEquals(KodiStream.DISC, KodiStream.whyNot("smb://nas/films/Film.iso"));
        assertEquals(KodiStream.DISC, KodiStream.whyNot("smb://nas/films/Film/VIDEO_TS/VIDEO_TS.IFO"));
        assertTrue(PlayItem.looksLikeAudio("/m/Song.FLAC"));
        assertFalse(PlayItem.looksLikeAudio("/m/Clip.mkv"));
    }

    @Test
    public void subtitleFilesNextToTheVideo() {
        HostInfo h = host(null, null);
        PlayItem item = new PlayItem("smb://nas/films/Some Film (2020).mkv", "Some Film", true);
        String base = "some film (2020)";
        Subtitles.add(h, item, "smb://nas/films/Some Film (2020).srt", "Some Film (2020).srt", base);
        Subtitles.add(h, item, "smb://nas/films/Some Film (2020).pl.srt", "Some Film (2020).pl.srt", base);
        Subtitles.add(h, item, "smb://nas/films/Some Film (2020).eng.forced.ass", "Some Film (2020).eng.forced.ass", base);
        // Not this one's: another film, and not subtitles
        Subtitles.add(h, item, "smb://nas/films/Some Film (2020) Extras.srt", "Some Film (2020) Extras.srt", base);
        Subtitles.add(h, item, "smb://nas/films/Some Film 2.srt", "Some Film 2.srt", base);
        Subtitles.add(h, item, "smb://nas/films/Some Film (2020).nfo", "Some Film (2020).nfo", base);
        assertEquals(3, item.subtitleUrls.size());
        assertEquals("", item.subtitleLanguages.get(0));
        assertEquals("pl", item.subtitleLanguages.get(1));
        assertEquals("eng", item.subtitleLanguages.get(2));
        assertEquals(MimeTypes.APPLICATION_SUBRIP, item.subtitleTypes.get(1));
        assertEquals(MimeTypes.TEXT_SSA, item.subtitleTypes.get(2));
    }

    @Test
    public void kodiTimesAndItems() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        long ms = ((1 * 60 + 2) * 60 + 3) * 1000 + 45;
        assertEquals(ms, Handoff.millis(Handoff.time(ms)));
        assertEquals(1, Handoff.time(ms).path("hours").asInt());
        assertEquals(45, Handoff.time(ms).path("milliseconds").asInt());

        PlayItem film = Handoff.item(json.readTree(
                "{\"type\":\"movie\",\"id\":12,\"file\":\"smb://nas/f.mkv\",\"title\":\"F\",\"thumbnail\":\"image://t/\"}"));
        assertTrue(film.video);
        assertEquals(PlayItem.MOVIE, film.kind);
        assertEquals(12, film.libraryId);
        PlayItem song = Handoff.item(json.readTree(
                "{\"type\":\"song\",\"id\":5,\"file\":\"/m/s.flac\",\"title\":\"S\",\"artist\":[\"A\",\"B\"],\"album\":\"Al\"}"));
        assertFalse(song.video);
        assertEquals("A, B · Al", song.subtitle);
        PlayItem file = Handoff.item(json.readTree(
                "{\"type\":\"unknown\",\"id\":0,\"file\":\"/v/clip.mp4\",\"label\":\"clip.mp4\",\"title\":\"\"}"));
        assertEquals("clip.mp4", file.title);
        assertNull(file.kind);
    }

    @Test
    public void itemsSurviveTheSession() {
        HostInfo h = host(null, null);
        PlayItem item = new PlayItem("/films/A.mkv", "A", true).subtitle("2020").art("image://x/")
                .library(PlayItem.MOVIE, 42);
        item.subtitleUrls.add("http://192.168.1.20:8080/vfs/a.srt");
        item.subtitleTypes.add(MimeTypes.APPLICATION_SUBRIP);
        item.subtitleLanguages.add("pl");
        MediaItem m = item.toMediaItem(h, 7);
        assertEquals(Uri.parse(KodiStream.url(h, "/films/A.mkv")), m.requestMetadata.mediaUri);
        assertNotNull(m.localConfiguration);
        assertEquals(1, m.localConfiguration.subtitleConfigurations.size());
        PlayItem back = PlayItem.of(m);
        assertNotNull(back);
        assertEquals("/films/A.mkv", back.file);
        assertEquals(PlayItem.MOVIE, back.kind);
        assertEquals(42, back.libraryId);
        assertTrue(back.video);
        assertEquals("pl", back.subtitleLanguages.get(0));
        assertEquals(7, PlayItem.hostOf(m));
        assertNull(PlayItem.fromBundle(null));
    }

    @Test
    public void techInAFewWords() {
        androidx.media3.common.Format video = new androidx.media3.common.Format.Builder()
                .setSampleMimeType(androidx.media3.common.MimeTypes.VIDEO_H264).setWidth(1920).setHeight(1080)
                .setFrameRate(23.976f).build();
        org.junit.Assert.assertEquals("H.264 · 1920×1080 · 23.976 fps", PlayerTech.video(video));
        androidx.media3.common.Format audio = new androidx.media3.common.Format.Builder()
                .setSampleMimeType(androidx.media3.common.MimeTypes.AUDIO_AC3).setChannelCount(6).setSampleRate(48000)
                .setLanguage("pol").build();
        java.util.Locale was = java.util.Locale.getDefault();
        java.util.Locale.setDefault(java.util.Locale.ENGLISH);
        try {
            // Media3 keeps languages as two-letter codes ("pol" → "pl"); shown by name
            org.junit.Assert.assertEquals("AC-3 · 5.1 · 48 kHz · Polish", PlayerTech.audio(audio));
        } finally {
            java.util.Locale.setDefault(was);
        }
        org.junit.Assert.assertEquals("44.1 kHz", PlayerTech.audio(new androidx.media3.common.Format.Builder()
                .setSampleRate(44100).build()));
        org.junit.Assert.assertEquals("2.0", PlayerTech.channels(2));
        org.junit.Assert.assertEquals("MATROSKA", PlayerTech.codec("video/x-matroska"));
    }
}
