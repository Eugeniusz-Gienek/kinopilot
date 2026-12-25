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

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everyone who's on a song, for listing it under each of them when a list is sorted by artist. {@link BandName} has
 * the one band it belongs to otherwise.
 * <p>
 * Credited are the artists in the tags (or in a "Band - Song" file name), and the guests after "feat." there or in
 * the title. "A &amp; B" may be two artists or one ("Simon &amp; Garfunkel"), which no text tells. So it's taken
 * apart only when the same list knows at least one of them on their own; "A x B" and "A vs. B" always are.
 */
public final class Artists {
    private Artists() { }

    /** Where guests start: "feat. Tarja", "(ft. Nina Hagen)"; up to the end of the brackets, or of the text */
    private static final Pattern GUESTS = Pattern.compile("(?<![\\p{L}\\p{N}])(?:feat\\.?|fet\\.|ft\\.?|featuring)\\s+([^()\\[\\]]+)",
                                                          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** Between two artists for sure */
    private static final String SURE = "\\s+(?:[x×/]|vs\\.?)\\s+";
    /** Between two artists, or in the middle of one's name. Not before "the": "Florence and the Machine" */
    private static final String MAYBE = "\\s*,\\s+|\\s+(?:[&+]|and|und|et|y|i|і|й|та)\\s+(?!(?:the|his|her|die|das)\\s)";

    private static final Pattern SURE_JOINT = Pattern.compile(SURE, Pattern.CASE_INSENSITIVE);
    private static final Pattern JOINT = Pattern.compile(SURE + "|" + MAYBE, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /**
     * Who a song credits, first one first, each once. Names that may be several artists are still whole here (see
     * {@link #apart}), except among guests: those are lists of names.
     * @param artists From the tags or the file name; may be null
     * @param title May be null
     */
    public static List<String> credited(@Nullable List<String> artists, @Nullable String title) {
        List<String> main = new ArrayList<>(), guests = new ArrayList<>();
        if (artists != null) {
            for (String artist : artists) {
                if (artist == null) continue;
                // Kodi's " / " when it joins several into one text
                for (String one : artist.split(" / ")) {
                    main.add(BandName.of(one));
                    addGuests(guests, one);
                }
            }
        }
        // Nobody to begin with: guests alone don't make it anyone's song
        if (title != null && !main.isEmpty()) addGuests(guests, title);
        main.addAll(guests);
        return each(main);
    }

    private static void addGuests(List<String> to, String text) {
        Matcher m = GUESTS.matcher(text);
        while (m.find()) {
            // Not at the very start: a band called "Feat Something"
            if (m.start() == 0) continue;
            String names = m.group(1);
            // "Song feat. Someone - Live"
            int dash = names.indexOf(" - ");
            if (dash > 0) names = names.substring(0, dash);
            Collections.addAll(to, JOINT.split(names));
        }
    }

    /** Without the empty ones, and each artist once however it's spelled */
    private static List<String> each(List<String> names) {
        Map<String, String> byKey = new LinkedHashMap<>();
        for (String name : names) {
            if (name == null) continue;
            // "@Halocene", as video titles have it
            String clean = name.trim().replaceFirst("^@", "").trim();
            String key = BandName.key(clean);
            if (!key.isEmpty() && !byKey.containsKey(key)) byKey.put(key, clean);
        }
        return new ArrayList<>(byKey.values());
    }

    /**
     * Takes names of several artists apart, where the other songs show that's what they are
     * @param songs Everyone credited per song (see {@link #credited})
     * @return The same with "Tarja &amp; Doro" as two artists, if any song here has either of them on their own
     */
    public static List<List<String>> apart(List<List<String>> songs) {
        Set<String> known = new HashSet<>();
        for (List<String> song : songs)
            for (String name : song) if (!JOINT.matcher(name).find()) known.add(BandName.key(name));
        List<List<String>> result = new ArrayList<>(songs.size());
        for (List<String> song : songs) {
            List<String> names = new ArrayList<>();
            for (String name : song) {
                for (String sure : SURE_JOINT.split(name)) {
                    String[] parts = JOINT.split(sure);
                    boolean several = false;
                    for (String part : parts) several |= parts.length > 1 && known.contains(BandName.key(part));
                    if (several) Collections.addAll(names, parts);
                    else names.add(sure);
                }
            }
            result.add(each(names));
        }
        return result;
    }
}
