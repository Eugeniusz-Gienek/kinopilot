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
package org.xbmc.kore.utils;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Everyone who's on a song */
public class ArtistsTest {
    private static List<String> credited(String artist, String title) {
        return Artists.credited(artist == null ? null : Collections.singletonList(artist), title);
    }

    @Test
    public void guests() {
        assertEquals(Arrays.asList("Kamelot", "Alissa White-Gluz"), credited("Kamelot feat. Alissa White-Gluz", "Sacrimony"));
        assertEquals(Arrays.asList("Within Temptation", "Tarja"), credited("Within Temptation", "Paradise (What About Us?) (feat. Tarja)"));
        assertEquals(Arrays.asList("Within Temptation", "Tarja"), credited("Within Temptation", "Paradise ft. Tarja [Official Video]"));
        assertEquals(Arrays.asList("NOAPOLOGY", "Kim", "Ross", "Shturmak"),
                     credited("NOAPOLOGY", "Highway To Hell (feat. Kim, Ross and Shturmak) (AC-DC Cover)"));
        assertEquals(Arrays.asList("Sershen", "Zarítskaya", "Halocene"),
                     credited("@Sershen", "Lovin' You (feat. @Zarítskaya & @Halocene)"));
        assertEquals(Arrays.asList("Band", "Florence and the Machine"), credited("Band", "Song (feat. Florence and the Machine)"));
        assertEquals(Arrays.asList("Band", "Гостя"), credited("Band", "Пісня (feat. Гостя) - Live"));
    }

    @Test
    public void eachOnce() {
        assertEquals(Arrays.asList("Nightwish", "Tarja"),
                     Artists.credited(Arrays.asList("Nightwish", "Tarja", "NIGHTWISH"), "Song (feat. TARJA)"));
        assertEquals(Arrays.asList("Apocalyptica", "Nina Hagen"), credited("Apocalyptica / Nina Hagen", "Seemann"));
    }

    @Test
    public void namesStayNames() {
        assertEquals(Collections.singletonList("AC/DC"), credited("AC/DC", "Thunderstruck"));
        assertEquals(Collections.singletonList("Feat Something"), credited("Feat Something", "A Feather"));
        assertEquals(Collections.singletonList("Daft Punk"), credited("Daft Punk", "Loft Music"));
        // Nobody known, so it's nobody's
        assertEquals(Collections.emptyList(), credited(null, "Song (feat. Tarja)"));
        assertEquals(Collections.emptyList(), Artists.credited(Arrays.asList(null, " "), "Song"));
    }

    @Test
    public void onlyWhoIsKnownIsTakenApart() {
        List<List<String>> songs = new ArrayList<>();
        songs.add(Collections.singletonList("Simon & Garfunkel"));
        songs.add(Collections.singletonList("Earth, Wind & Fire"));
        songs.add(Collections.singletonList("Tarja & Doro"));
        songs.add(Collections.singletonList("TARJA"));
        songs.add(Collections.singletonList("Bebe x Rexha"));
        songs.add(Arrays.asList("Delain", "Burton C. Bell"));
        songs.add(Collections.singletonList("Mike + The Mechanics"));
        songs.add(Collections.singletonList("AC/DC"));
        List<List<String>> apart = Artists.apart(songs);
        assertEquals(songs.get(0), apart.get(0));
        assertEquals(songs.get(1), apart.get(1));
        assertEquals(Arrays.asList("Tarja", "Doro"), apart.get(2));
        assertEquals(songs.get(3), apart.get(3));
        assertEquals(Arrays.asList("Bebe", "Rexha"), apart.get(4));
        assertEquals(songs.get(5), apart.get(5));
        assertEquals(songs.get(6), apart.get(6));
        assertEquals(songs.get(7), apart.get(7));
    }
}
