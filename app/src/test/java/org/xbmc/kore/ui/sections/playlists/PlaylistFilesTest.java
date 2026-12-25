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
package org.xbmc.kore.ui.sections.playlists;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Playlists' files that aren't in Kodi's library */
public class PlaylistFilesTest {
    private static final String A = "/clips/Own songs/Band - \"One\".mp4", B = "smb://nas/home videos/Zoo, 2019.mkv";

    @Test
    public void whatIsKeptComesBack() {
        Map<String, List<String>> all = new LinkedHashMap<>();
        PlaylistFiles.add(all, Arrays.asList(A, B), Arrays.asList("Кухня", "Morning"));
        assertEquals(all, PlaylistFiles.parse(PlaylistFiles.toJson(all)));
        assertEquals(Arrays.asList(A, B), all.get("Кухня"));
    }

    @Test
    public void nothingUsefulIsNothing() {
        assertTrue(PlaylistFiles.parse(null).isEmpty());
        assertTrue(PlaylistFiles.parse("").isEmpty());
        assertTrue(PlaylistFiles.parse("{oops").isEmpty());
        assertTrue(PlaylistFiles.parse("[1]").isEmpty());
        assertTrue(PlaylistFiles.parse("{\"Kitchen\":[],\"Morning\":3}").isEmpty());
    }

    @Test
    public void addingTwiceIsAddingOnce() {
        Map<String, List<String>> all = new LinkedHashMap<>();
        PlaylistFiles.add(all, Collections.singletonList(A), Collections.singletonList("Kitchen"));
        PlaylistFiles.add(all, Arrays.asList(B, A), Collections.singletonList("Kitchen"));
        assertEquals(Arrays.asList(A, B), all.get("Kitchen"));
        assertEquals(new LinkedHashSet<>(Collections.singletonList("Kitchen")), PlaylistFiles.playlistsOf(all, B));
    }

    @Test
    public void takingOff() {
        Map<String, List<String>> all = new LinkedHashMap<>();
        PlaylistFiles.add(all, Arrays.asList(A, B), Arrays.asList("Kitchen", "Morning"));
        assertTrue(PlaylistFiles.remove(all, A, "Kitchen"));
        assertEquals(Collections.singletonList(B), all.get("Kitchen"));
        assertEquals(Arrays.asList(A, B), all.get("Morning"));
        assertFalse(PlaylistFiles.remove(all, A, "Kitchen"));
        // Off all of them; the ones without files are gone from here
        assertTrue(PlaylistFiles.remove(all, B, null));
        assertEquals(new ArrayList<>(Collections.singletonList("Morning")), new ArrayList<>(all.keySet()));
    }

    @Test
    public void onlyWhatPlaysAgainLater() {
        assertTrue(PlaylistFiles.canKeep(A));
        assertTrue(PlaylistFiles.canKeep(B));
        assertTrue(PlaylistFiles.canKeep("C:\\clips\\clip.avi"));
        assertTrue(PlaylistFiles.canKeep("http://nas.local:8080/clips/clip.mp4"));
        assertTrue(PlaylistFiles.canKeep("http://127001.example.org/clip.mp4"));
        assertFalse(PlaylistFiles.canKeep(null));
        assertFalse(PlaylistFiles.canKeep(""));
        // What the YouTube Cast Receiver plays
        assertFalse(PlaylistFiles.canKeep("http://127.0.0.1:41234/manifest/loKqHFV5o2M.mpd"));
        assertFalse(PlaylistFiles.canKeep("http://localhost/x.mpd"));
        assertFalse(PlaylistFiles.canKeep("plugin://plugin.video.youtube/play/?video_id=loKqHFV5o2M"));
        assertFalse(PlaylistFiles.canKeep("pvr://channels/tv/All/1.pvr"));
    }

    @Test
    public void filesByFolder() {
        Map<String, List<String>> folders = PlaylistFiles.byFolder(Arrays.asList("/a/1.mp4", "/b/2.mp4", "/a/3.mp4", "D:\\c\\4.mp4"));
        assertEquals(Arrays.asList("/a/", "/b/", "D:\\c\\"), new ArrayList<>(folders.keySet()));
        assertEquals(Arrays.asList("/a/1.mp4", "/a/3.mp4"), folders.get("/a/"));
    }

    @Test
    public void aPlaceIsNoFolderOfKodis() {
        assertTrue(PlaylistFiles.isPlace(PlaylistFiles.place("Kitchen")));
        assertFalse(PlaylistFiles.isPlace("/clips/"));
        assertFalse(PlaylistFiles.isPlace(null));
    }

    @Test
    public void playlistsAmongTags() {
        assertEquals(new LinkedHashSet<>(Arrays.asList("Kitchen", "Morning")),
                     TagPlaylists.playlistsIn(Arrays.asList("Live", "Playlist: Kitchen", "Playlist: Morning")));
    }
}
