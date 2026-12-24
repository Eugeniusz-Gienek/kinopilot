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

import static org.junit.Assert.assertEquals;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.LinkedHashMap;
import java.util.Map;

/** What a library update found, from Kodi's counts before and after */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class LibraryCountsTest {
    private final Context context = ApplicationProvider.getApplicationContext();

    private static LibraryCounts counts(int movies, int episodes, int musicVideos) {
        Map<String, Integer> c = new LinkedHashMap<>();
        c.put("VideoLibrary.GetMovies", movies);
        c.put("VideoLibrary.GetEpisodes", episodes);
        c.put("VideoLibrary.GetMusicVideos", musicVideos);
        return new LibraryCounts(c);
    }

    @Test
    public void added() {
        LibraryCounts before = counts(10, 100, 500);
        assertEquals("", counts(10, 100, 500).added(context, before));
        assertEquals("1 new music video", counts(10, 100, 501).added(context, before));
        assertEquals("1 new movie, 2 new episodes, 3 new music videos", counts(11, 102, 503).added(context, before));
        assertEquals(6, counts(11, 102, 503).change(before));
        assertEquals(-4, counts(10, 97, 499).change(before));
    }

    @Test
    @Config(qualifiers = "pl")
    public void addedInPolish() {
        LibraryCounts before = counts(0, 0, 0);
        assertEquals("1 nowy teledysk", counts(0, 0, 1).added(context, before));
        assertEquals("2 nowe teledyski", counts(0, 0, 2).added(context, before));
        assertEquals("5 nowych teledysków", counts(0, 0, 5).added(context, before));
    }
}
