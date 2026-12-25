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

import org.xbmc.kore.utils.Artists;

import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An .nfo file for a video, from what its name says: the little text file next to a video in which Kodi reads what it is
 */
final class NfoText {
    private static final Pattern YEAR = Pattern.compile("^(.*\\S)\\s*[(\\[]((?:19|20)\\d\\d)[)\\]].*$");
    /** Brackets that say nothing about the song or film */
    private static final Pattern NOISE = Pattern.compile(
            "\\s*[(\\[](?:(?:official|music|lyrics?|video|audio|clip|hd|hq|uhd|4k|8k|hdr|\\d{3,4}p|visuali[sz]er)[\\s/-]*)+[)\\]]",
            Pattern.CASE_INSENSITIVE);

    private NfoText() { }

    /** What goes into the fields to begin with */
    static final class Guess {
        final String artist, title, year;

        private Guess(String artist, String title, String year) {
            this.artist = artist;
            this.title = title;
            this.year = year;
        }
    }

    /** @param artistTitle The name taken apart as "Artist - Title", null if it isn't like that */
    static Guess musicVideo(String fileName, String[] artistTitle) {
        String title = clean(artistTitle != null ? artistTitle[1] : base(fileName));
        return new Guess(artistTitle != null ? artistTitle[0].trim() : "", title, "");
    }

    static Guess film(String fileName) {
        String name = clean(base(fileName));
        if (name.indexOf(' ') < 0) name = name.replace('.', ' ').replace('_', ' ');
        Matcher m = YEAR.matcher(name);
        return m.matches() ? new Guess("", m.group(1).trim(), m.group(2)) : new Guess("", name, "");
    }

    private static String clean(String name) {
        String clean = NOISE.matcher(name).replaceAll("").trim();
        return clean.isEmpty() ? name : clean;
    }

    /** "/x/Song.live.mp4" -> "Song.live" */
    static String base(String file) {
        String name = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1);
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** What the .nfo has to be called: like the video */
    static String fileName(String file) {
        return base(file) + ".nfo";
    }

    static String forMusicVideo(String artist, String title) {
        StringBuilder text = new StringBuilder("<musicvideo>\n").append(tag("title", title));
        List<String> artists = artist.trim().isEmpty() ? Collections.emptyList()
                                                       : Artists.credited(Collections.singletonList(artist), null);
        for (String a : artists) text.append(tag("artist", a));
        return text.append("</musicvideo>\n").toString();
    }

    static String forFilm(String title, String year) {
        String y = year.trim();
        return "<movie>\n" + tag("title", title) + (y.isEmpty() ? "" : tag("year", y)) + "</movie>\n";
    }

    private static String tag(String name, String value) {
        String safe = value.trim().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "  <" + name + ">" + safe + "</" + name + ">\n";
    }
}
