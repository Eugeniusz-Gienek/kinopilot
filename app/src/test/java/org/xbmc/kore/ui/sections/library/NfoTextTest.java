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
package org.xbmc.kore.ui.sections.library;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** .nfo files made from what a video's name says */
public class NfoTextTest {
    @Test
    public void calledLikeTheVideo() {
        assertEquals("TARJA - Jingle Bells.nfo", NfoText.fileName("/media/KitchenMedia/Wideo/TARJA - Jingle Bells.mkv"));
        assertEquals("Mr. Big - To Be With You.nfo", NfoText.fileName("smb://box/clips/Mr. Big - To Be With You.mp4"));
        assertEquals("clip.nfo", NfoText.fileName("C:\\clips\\clip.avi"));
    }

    @Test
    public void whatTheNameSays() {
        NfoText.Guess song = NfoText.musicVideo("/x/a.mp4", new String[] {"Band", "Song (Official Video) [4K]"});
        assertEquals("Band", song.artist);
        assertEquals("Song", song.title);
        assertEquals("Song (Live in Wacken)", NfoText.musicVideo("/x/a.mp4", new String[] {"Band", "Song (Live in Wacken)"}).title);
        assertEquals("Emptiness", NfoText.musicVideo("/x/Emptiness.mp4", null).title);
        assertEquals("", NfoText.musicVideo("/x/Emptiness.mp4", null).artist);
        NfoText.Guess film = NfoText.film("/films/Old Film (1999) 1080p.mkv");
        assertEquals("Old Film", film.title);
        assertEquals("1999", film.year);
        assertEquals("Some Film", NfoText.film("/films/Some.Film.mkv").title);
        assertEquals("", NfoText.film("/films/Some.Film.mkv").year);
    }

    @Test
    public void whatKodiReads() {
        assertEquals("<musicvideo>\n  <title>Q&amp;A &lt;3</title>\n  <artist>Kamelot</artist>\n  <artist>Alissa White-Gluz</artist>\n</musicvideo>\n",
                     NfoText.forMusicVideo("Kamelot feat. Alissa White-Gluz", " Q&A <3 "));
        assertEquals("<musicvideo>\n  <title>Emptiness</title>\n</musicvideo>\n", NfoText.forMusicVideo("", "Emptiness"));
        assertEquals("<movie>\n  <title>Old Film</title>\n  <year>1999</year>\n</movie>\n", NfoText.forFilm("Old Film", "1999"));
        assertEquals("<movie>\n  <title>Old Film</title>\n</movie>\n", NfoText.forFilm("Old Film", ""));
    }
}
