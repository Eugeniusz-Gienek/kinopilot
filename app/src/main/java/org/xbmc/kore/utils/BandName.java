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

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The band a song or video belongs to, from the artists Kodi's tags credit, for sorting and grouping by artist.
 * <p>
 * The first credited artist is the band, without guests after "feat.", "ft." or "featuring". Commas, "&amp;",
 * "and" or "x" are left alone: plenty of band names have them ("Earth, Wind &amp; Fire"), and Kodi has already
 * split the tags into separate artists where they said so. A file name ("Band Name - Song name") only stands in
 * when there are no artist tags: names are too often a mess to overrule the tags.
 */
public final class BandName {
    private BandName() { }

    /** Kodi's separator when it joins several artists into one text (displayartist) */
    private static final String KODI_SEPARATOR = " / ";

    /** "Kamelot feat. Alissa White-Gluz", "Apocalyptica (ft. Nina Hagen)": the guests start here */
    private static final Pattern GUESTS =
            Pattern.compile("\\s*[(\\[]?\\s*\\b(?:feat\\.?|fet\\.|ft\\.?|featuring)\\s+.*$", Pattern.CASE_INSENSITIVE);

    /**
     * @param artists The artists Kodi credits, first one first
     * @return The band, or null when there's no artist
     */
    @Nullable
    public static String of(@Nullable List<String> artists) {
        if (artists == null) return null;
        for (String artist : artists) {
            String band = of(artist);
            if (band != null) return band;
        }
        return null;
    }

    /**
     * @param artist An artist as Kodi shows it, maybe several joined ("Apocalyptica / Nina Hagen")
     * @return The band, or null when there's no artist
     */
    @Nullable
    public static String of(@Nullable String artist) {
        if (artist == null) return null;
        String band = artist.trim();
        int separator = band.indexOf(KODI_SEPARATOR);
        if (separator > 0) band = band.substring(0, separator).trim();
        Matcher guests = GUESTS.matcher(band);
        // Only after a name: a band called "Feat Something" stays whole
        if (guests.find() && guests.start() > 0) band = band.substring(0, guests.start()).trim();
        return band.isEmpty() ? null : band;
    }

    /**
     * Same band, whatever the spelling: case, accents, spaces and punctuation don't count, so
     * "Alissa White Gluz" and "Alissa White-Gluz" are one band
     */
    public static String key(@Nullable String band) {
        if (band == null) return "";
        synchronized (KEYS) {
            String known = KEYS.get(band);
            if (known != null) return known;
        }
        String lower = band.toLowerCase(Locale.ROOT).replace('ł', 'l').replace('ß', 's');
        String plain = ACCENTS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD)).replaceAll("");
        String letters = NEITHER_LETTERS_NOR_DIGITS.matcher(plain).replaceAll("");
        // A name of symbols only (there are such bands) keeps its symbols
        String key = letters.isEmpty() ? plain.trim() : letters;
        synchronized (KEYS) {
            KEYS.put(band, key);
        }
        return key;
    }

    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+"), NEITHER_LETTERS_NOR_DIGITS = Pattern.compile("[^\\p{L}\\p{N}]+");

    /** Lists ask about the same few hundred bands again and again, and working a key out takes its time */
    private static final int MOST_KEYS = 4000;
    private static final Map<String, String> KEYS = new LinkedHashMap<String, String>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MOST_KEYS;
        }
    };

    /**
     * Group names for a list already sorted by band: next to each other, the same band (see {@link #key}) is one
     * group, named as its first item spells it
     * @param bands Each item's band, in list order; null for items outside any group (folders...)
     * @return Each item's group name, null for items outside any group
     */
    public static String[] groups(List<String> bands) {
        return groups(bands, null);
    }

    /**
     * Like {@link #groups(List)}, but a group is named as its first preferred item spells it, if it has one
     * @param preferred Which items' spellings to prefer (from tags rather than file names); may be null
     */
    public static String[] groups(List<String> bands, @Nullable boolean[] preferred) {
        String[] names = new String[bands.size()];
        int start = 0;
        while (start < names.length) {
            String band = bands.get(start);
            if (band == null) {
                start++;
                continue;
            }
            // The group: this item and the next ones of the same band
            String key = key(band);
            int end = start + 1;
            while (end < names.length && bands.get(end) != null && key.equals(key(bands.get(end)))) end++;
            String name = band;
            if (preferred != null) {
                for (int i = start; i < end; i++) {
                    if (preferred[i]) {
                        name = bands.get(i);
                        break;
                    }
                }
            }
            for (int i = start; i < end; i++) names[i] = name;
            start = end;
        }
        return names;
    }
}
