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
package org.xbmc.kore.ui.sections.file;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;
import org.xbmc.kore.ui.sections.file.MediaFileListFragment.FileLocation;
import org.xbmc.kore.utils.BandName;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Files sorted by artist: by band (tags first, then the file name), one group per band, unknown last */
public class FileListViewBandTest {

    private static FileLocation file(String name, String band) {
        FileLocation f = new FileLocation(name, "/music/" + name, false, null, false, null, null, null, null);
        f.artist = band;
        f.band = band;
        return f;
    }

    private static FileLocation folder(String name) {
        return new FileLocation(name, "/music/" + name + "/", true, null, false, null, null, null, null);
    }

    private static List<FileLocation> items() {
        return Arrays.asList(file("b.mkv", "Nightwish"), file("zz.mkv", null), file("a.mkv", "Kamelot"),
                             file("c.mkv", "KAMELOT"), file("aa.mkv", null), folder("Live"),
                             // The tags win over a file name that says another band (or misspells it)
                             file("NIGHTWISH - Song.mkv", "Kamelot"),
                             // No tags: the file name stands in
                             file("nightwish - Amaranth.mkv", null),
                             // No tags, and a track number isn't a band
                             file("01 - Intro.mkv", null));
    }

    private static List<String> names(List<FileLocation> shown) {
        List<String> names = new ArrayList<>();
        for (FileLocation f : shown) names.add(f.title);
        return names;
    }

    @Test
    public void sortedByArtistGroupsByBandWithUnknownLast() {
        List<FileLocation> shown = FileListView.apply(items(), true, FileListView.SORT_ARTIST, false, "",
                                                      FileListView.STYLE_TITLE_ARTIST, true);
        assertEquals(Arrays.asList("Live", "a.mkv", "c.mkv", "NIGHTWISH - Song.mkv",
                                   "nightwish - Amaranth.mkv", "b.mkv",
                                   "01 - Intro.mkv", "aa.mkv", "zz.mkv"),
                     names(shown));
        // The Nightwish group is named as the tags spell it, not as the file name does
        assertArrayEquals(new String[] {null, "Kamelot", "Kamelot", "Kamelot", "Nightwish", "Nightwish",
                                        "Unknown", "Unknown", "Unknown"},
                          FileListView.groups(shown, FileListView.SORT_ARTIST, "Unknown"));
    }

    @Test
    public void descendingStillListsUnknownLast() {
        List<FileLocation> shown = FileListView.apply(items(), true, FileListView.SORT_ARTIST, true, "",
                                                      FileListView.STYLE_TITLE_ARTIST, true);
        assertEquals(Arrays.asList("Live", "b.mkv", "nightwish - Amaranth.mkv",
                                   "NIGHTWISH - Song.mkv", "c.mkv", "a.mkv",
                                   "zz.mkv", "aa.mkv", "01 - Intro.mkv"),
                     names(shown));
    }

    @Test
    public void noGroupsUnlessSortedByArtist() {
        List<FileLocation> shown = FileListView.apply(items(), true, FileListView.SORT_FILE, false, "",
                                                      FileListView.STYLE_TITLE_ARTIST, true);
        assertNull(FileListView.groups(shown, FileListView.SORT_FILE, "Unknown"));
        assertNull(FileListView.groups(Arrays.asList(folder("Only folders")), FileListView.SORT_ARTIST, "Unknown"));
    }

    @Test
    public void fileNamesWithTheSpaceBeforeTheDashForgotten() {
        assertArrayEquals(new String[] {"DIANNE", "After the Storm - WAV"},
                          FileListView.artistTitleFromFileName("DIANNE- After the Storm - WAV.wav"));
        assertArrayEquals(new String[] {"Dianne", "Flameborn"},
                          FileListView.artistTitleFromFileName("Dianne– Flameborn.flac"));
        // The usual separator, when it comes first, still wins
        assertArrayEquals(new String[] {"Epica", "Cry- for the Moon"},
                          FileListView.artistTitleFromFileName("Epica - Cry- for the Moon.mkv"));
        assertArrayEquals(new String[] {"Nightwish", "Amaranth"},
                          FileListView.artistTitleFromFileName("Nightwish - Amaranth.mkv"));
        // A hyphen inside a word isn't a separator
        assertNull(FileListView.artistTitleFromFileName("Anti-Hero.mp3"));
        assertNull(FileListView.artistTitleFromFileName("- Intro.mp3"));

        FileLocation storm = file("DIANNE- After the Storm - WAV.wav", null);
        FileLocation call = file("DIANNE - The Elders' Call - WAV.wav", null);
        assertEquals("DIANNE", FileListView.band(storm));
        assertEquals(BandName.key(FileListView.band(call)), BandName.key(FileListView.band(storm)));
    }

    private static FileLocation song(String name, String title, String... artists) {
        FileLocation f = file(name, artists.length > 0 ? artists[0] : null);
        f.rawTitle = title;
        if (artists.length > 0) f.artists = Arrays.asList(artists);
        return f;
    }

    /** "Under every artist": who's listed where, and that it's still the one file */
    @Test
    public void underEveryArtist() {
        List<FileLocation> items = Arrays.asList(
                song("1.mkv", "Paradise (feat. Tarja)", "Within Temptation"),
                song("2.mkv", "Until Silence", "Tarja"),
                song("Tarja & Doro - Walking.mkv", null),
                song("Simon & Garfunkel - The Boxer.mkv", null),
                song("noname.mkv", null), folder("Live"));
        List<FileLocation> shown = FileListView.apply(items, true, FileListView.SORT_ARTIST, false, "", FileListView.STYLE_FILENAME,
                                                      true, true);
        assertEquals(Arrays.asList("Live", "Tarja & Doro - Walking.mkv", "Simon & Garfunkel - The Boxer.mkv", "1.mkv", "2.mkv",
                                   "Tarja & Doro - Walking.mkv", "1.mkv", "noname.mkv"), names(shown));
        assertArrayEquals(new String[] {null, "Doro", "Simon & Garfunkel", "Tarja", "Tarja", "Tarja", "Within Temptation", "?"},
                          FileListView.groups(shown, FileListView.SORT_ARTIST, "?"));
        assertEquals(items.size(), FileListView.eachOnce(shown).size());
        // Searched for: only what matches, still under everyone
        shown = FileListView.apply(items, true, FileListView.SORT_ARTIST, false, "walking", FileListView.STYLE_FILENAME, true, true);
        assertEquals(2, shown.size());
        // Any other order has each file once
        assertEquals(items.size(), FileListView.apply(items, true, FileListView.SORT_FILE, false, "", FileListView.STYLE_FILENAME,
                                                      true, true).size());
    }
}
