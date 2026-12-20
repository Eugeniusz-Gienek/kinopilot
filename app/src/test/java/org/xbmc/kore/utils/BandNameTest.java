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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** The band of a song or video, from the artists its tags credit */
public class BandNameTest {

    @Test
    public void guestsAreNotTheBand() {
        assertEquals("Kamelot", BandName.of("Kamelot feat. Alissa White-Gluz"));
        assertEquals("Kamelot", BandName.of("Kamelot Feat Alissa White-Gluz"));
        assertEquals("Apocalyptica", BandName.of("Apocalyptica (ft. Nina Hagen)"));
        assertEquals("Apocalyptica", BandName.of("Apocalyptica featuring Nina Hagen"));
        assertEquals("Apocalyptica", BandName.of("Apocalyptica fet. Nina Hagen"));
    }

    @Test
    public void kodiJoinedArtistsGiveTheFirst() {
        assertEquals("Apocalyptica", BandName.of("Apocalyptica / Nina Hagen"));
    }

    @Test
    public void bandNamesWithJoinWordsStayWhole() {
        assertEquals("Earth, Wind & Fire", BandName.of("Earth, Wind & Fire"));
        assertEquals("Simon & Garfunkel", BandName.of("Simon & Garfunkel"));
        assertEquals("Florence + the Machine", BandName.of("Florence + the Machine"));
        assertEquals("Of Monsters and Men", BandName.of("Of Monsters and Men"));
        // "ft" inside a word, or a band starting with it, isn't a guest
        assertEquals("Daft Punk", BandName.of("Daft Punk"));
        assertEquals("Soft Cell", BandName.of("Soft Cell"));
        assertEquals("FT Island", BandName.of("FT Island"));
    }

    @Test
    public void firstCreditedArtistIsTheBand() {
        assertEquals("Beyond the Black",
                     BandName.of(Arrays.asList("Beyond the Black", "Dämmerland", "Jennifer Haben")));
        assertEquals("Nightwish", BandName.of(Arrays.asList(" ", "Nightwish")));
        assertNull(BandName.of(Collections.emptyList()));
        assertNull(BandName.of((String) null));
        assertNull(BandName.of("  "));
    }

    @Test
    public void spellingDoesNotSplitABand() {
        assertEquals(BandName.key("Alissa White Gluz"), BandName.key("Alissa White-Gluz"));
        assertEquals(BandName.key("Mötley Crüe"), BandName.key("MOTLEY CRUE"));
        assertEquals(BandName.key("Łzy"), BandName.key("lzy"));
        assertNotEquals(BandName.key("Nightwish"), BandName.key("Night Wish Tribute"));
        // Only symbols: still a name
        assertEquals("†††", BandName.key("†††"));
    }

    @Test
    public void neighboursOfOneBandAreOneGroup() {
        String[] groups = BandName.groups(Arrays.asList("Kamelot", "KAMELOT", null, "Nightwish", "Night-wish",
                                                        "Unknown artist"));
        assertArrayEquals(new String[] {"Kamelot", "Kamelot", null, "Nightwish", "Nightwish", "Unknown artist"},
                          groups);
    }

    @Test
    public void aGroupIsNamedAsThePreferredItemSpellsIt() {
        // "apocalyptica" from a file name first, "Apocalyptica" from the tags second: the tags name the group
        String[] groups = BandName.groups(Arrays.asList("apocalyptica", "Apocalyptica", "Nightwish"),
                                          new boolean[] {false, true, false});
        assertArrayEquals(new String[] {"Apocalyptica", "Apocalyptica", "Nightwish"}, groups);
    }
}
