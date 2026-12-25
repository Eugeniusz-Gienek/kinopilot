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

import androidx.annotation.Nullable;

import org.xbmc.kore.ui.sections.file.MediaFileListFragment.FileLocation;
import org.xbmc.kore.ui.widgets.LetterIndex;
import org.xbmc.kore.utils.Artists;
import org.xbmc.kore.utils.BandName;

import java.text.CollationKey;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How the Files list is shown: sorting, list style and filtering, all done on the phone so switching is instant.
 */
public final class FileListView {
    private FileListView() { }

    public static final String SORT_FILE = "file";
    public static final String SORT_TITLE = "title";
    public static final String SORT_ARTIST = "artist";
    public static final String SORT_DATE = "date";
    public static final String SORT_SIZE = "size";

    /** Title on top, artist | album below (the original layout) */
    public static final String STYLE_TITLE_ARTIST = "title_artist";
    /** Artist on top, title | album below */
    public static final String STYLE_ARTIST_TITLE = "artist_title";
    /** Just the file name */
    public static final String STYLE_FILENAME = "filename";

    private static final String DELIMITER = "  |  ";

    public static boolean isParent(FileLocation f) {
        return f != null && f.isDirectory && "..".equals(f.title);
    }

    /** Last path segment, without a trailing slash */
    public static String fileName(FileLocation f) {
        if (f.file == null) return f.title;
        String p = f.file;
        if (p.endsWith("/") || p.endsWith("\\")) p = p.substring(0, p.length() - 1);
        int slash = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        return slash >= 0 ? p.substring(slash + 1) : p;
    }

    /**
     * "Nightwish - Moondance.mp3" -> {"Nightwish", "Moondance"}; null when the name isn't "Artist - Title".
     * Used for files without tags, where Kodi only knows the file name.
     */
    public static String[] artistTitleFromFileName(String fileName) {
        String name = withoutExtension(fileName);
        if (name == null) return null;
        // "Artist - Title", also with en/em dashes, and "Artist- Title" (the space before the dash forgotten):
        // the first one in the name
        int best = -1, bestLength = 0;
        for (String separator : new String[] {" - ", " – ", " — "}) {
            int sep = name.indexOf(separator);
            if (sep > 0 && (best < 0 || sep < best)) {
                best = sep;
                bestLength = separator.length();
            }
        }
        for (String separator : new String[] {"- ", "– ", "— "}) {
            for (int sep = name.indexOf(separator, 1); sep > 0; sep = name.indexOf(separator, sep + 1)) {
                // " - " is the usual separator, found above
                if (name.charAt(sep - 1) == ' ') continue;
                if (best < 0 || sep < best) {
                    best = sep;
                    bestLength = separator.length();
                }
                break;
            }
        }
        if (best > 0) return split(name, best, bestLength);
        // "ARTIST-Title": a bare hyphen only counts after an all-caps artist, so "Anti-Hero" stays one title
        int hyphen = name.indexOf('-');
        if (hyphen >= 2 && isAllCaps(name.substring(0, hyphen))) return split(name, hyphen, 1);
        return null;
    }

    private static String[] split(String name, int at, int separatorLength) {
        String artist = name.substring(0, at).trim();
        String title = name.substring(at + separatorLength).trim();
        return artist.isEmpty() || title.isEmpty() ? null : new String[] {artist, title};
    }

    /** At least two letters, none of them lower case */
    private static boolean isAllCaps(String s) {
        int letters = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) {
                if (Character.isLowerCase(c)) return false;
                letters++;
            }
        }
        return letters >= 2;
    }

    /** "Song.mp3" -> "Song" (only short extensions, so "Mr. Brightside" stays whole) */
    static String withoutExtension(String fileName) {
        if (fileName == null) return null;
        int dot = fileName.lastIndexOf('.');
        return dot > 0 && fileName.length() - dot <= 6 ? fileName.substring(0, dot) : fileName;
    }

    /** Artist tag, or the artist part of an "Artist - Title" file name; null if neither */
    static String effectiveArtist(FileLocation f) {
        if (notEmpty(f.artist)) return f.artist;
        if (f.isDirectory) return null;
        String[] parsed = artistTitleFromFileName(fileName(f));
        return parsed == null ? null : parsed[0];
    }

    /** Title tag, or the title part of an "Artist - Title" file name, or Kodi's label */
    static String effectiveTitle(FileLocation f) {
        String name = fileName(f);
        boolean realTitle = notEmpty(f.rawTitle) && !f.rawTitle.equals(name);
        if (realTitle || f.isDirectory) return notEmpty(f.rawTitle) ? f.rawTitle : (f.title == null ? "" : f.title);
        String[] parsed = artistTitleFromFileName(name);
        if (parsed != null) return parsed[1];
        return notEmpty(f.rawTitle) ? f.rawTitle : (f.title == null ? "" : f.title);
    }

    public static String displayTitle(FileLocation f, String style) {
        if (f.isDirectory || isParent(f)) return f.title;
        if (STYLE_FILENAME.equals(style)) return fileName(f);
        if (STYLE_ARTIST_TITLE.equals(style)) {
            String artist = effectiveArtist(f);
            if (notEmpty(artist)) return artist;
        }
        return f.title;
    }

    public static String displayDetails(FileLocation f, String style) {
        // That Kodi can't find it matters in any style
        if (f.isDirectory || f.missing) return f.details;
        if (STYLE_FILENAME.equals(style)) return null;
        if (STYLE_ARTIST_TITLE.equals(style) && notEmpty(effectiveArtist(f))) {
            String title = effectiveTitle(f);
            return notEmpty(f.album) ? title + DELIMITER + f.album : title;
        }
        return f.details;
    }

    public static boolean isTextSort(String sort) {
        return SORT_FILE.equals(sort) || SORT_TITLE.equals(sort) || SORT_ARTIST.equals(sort);
    }

    /** The text the list is sorted (and letter-indexed) by */
    public static String sortKey(FileLocation f, String sort) {
        if (f.isDirectory) return f.title == null ? "" : f.title;
        switch (sort) {
            case SORT_TITLE:
                return effectiveTitle(f);
            case SORT_ARTIST: {
                // The band (tags first, then the file name); files without one are listed last, under "#"
                String band = band(f);
                return band == null ? "" : band;
            }
            case SORT_FILE:
            default:
                return fileName(f);
        }
    }

    /**
     * @param sortItems Whether to sort at all (sources keep Kodi's order)
     * @return The list to show: ".." first, then directories, then files, filtered by query
     */
    public static List<FileLocation> apply(List<FileLocation> items, boolean sortItems, final String sort,
                                           final boolean descending, String query, String style) {
        return apply(items, sortItems, sort, descending, query, style, true);
    }

    /**
     * @param foldersFirst False to sort folders together with the files (by name, or date when sorting by date)
     */
    public static List<FileLocation> apply(List<FileLocation> items, boolean sortItems, final String sort,
                                           final boolean descending, String query, String style,
                                           boolean foldersFirst) {
        return apply(items, sortItems, sort, descending, query, style, foldersFirst, false);
    }

    /**
     * @param everyArtist Whether a file by several artists is listed under each of them, when sorted by artist
     */
    public static List<FileLocation> apply(List<FileLocation> items, boolean sortItems, final String sort,
                                           final boolean descending, String query, String style,
                                           boolean foldersFirst, boolean everyArtist) {
        List<FileLocation> result = new ArrayList<>();
        if (items == null) return result;

        String q = normalize(query);
        List<FileLocation> dirs = new ArrayList<>();
        List<FileLocation> files = new ArrayList<>();
        FileLocation parent = null;
        for (FileLocation f : items) {
            if (isParent(f)) {
                parent = f;
                continue;
            }
            if (!q.isEmpty() && !matches(f, q, style)) continue;
            if (f.isDirectory && foldersFirst) dirs.add(f); else files.add(f);
        }

        // By all the files, not only what's searched for: who's an artist on their own shows from the others
        if (sortItems && everyArtist && SORT_ARTIST.equals(sort)) files = underEveryArtist(files, items);

        if (sortItems) {
            final Collator collator = Collator.getInstance();
            collator.setStrength(Collator.PRIMARY);
            sort(dirs, collator, descending, null, f -> new String[] {f.title});
            if (SORT_ARTIST.equals(sort)) {
                // Files with no band at all (no artist tag, no "Band - Song" name) go last, whichever the
                // direction, by file name
                List<FileLocation> banded = new ArrayList<>(files.size()), untagged = new ArrayList<>();
                for (FileLocation f : files) (f.isDirectory || band(f) != null ? banded : untagged).add(f);
                // By band, the same band together however it's spelled (see BandName.key), then by title. Folders
                // (sorted among the files) go by their name
                sort(banded, collator, descending, null, f -> new String[] {bandKey(f), effectiveTitle(f), fileName(f)});
                sort(untagged, collator, descending, null, f -> new String[] {fileName(f)});
                files = banded;
                files.addAll(untagged);
            } else {
                Comparator<FileLocation> before =
                        SORT_DATE.equals(sort) ? (a, b) -> (a.modifiedFull == null ? "" : a.modifiedFull)
                                .compareTo(b.modifiedFull == null ? "" : b.modifiedFull) :
                        SORT_SIZE.equals(sort) ? (a, b) -> Long.compare(a.sizeBytes, b.sizeBytes) : null;
                sort(files, collator, descending, before, f -> new String[] {sortKey(f, sort), fileName(f)});
            }
        }

        if (parent != null) result.add(parent);
        result.addAll(dirs);
        result.addAll(files);
        return result;
    }

    /**
     * The files once under each of their artists (see Artists): the file itself under its band, copies under the others
     * @param all What tells who's an artist on their own
     */
    private static List<FileLocation> underEveryArtist(List<FileLocation> files, List<FileLocation> all) {
        List<List<String>> credits = new ArrayList<>(all.size());
        for (FileLocation f : all) credits.add(credited(f));
        Map<FileLocation, List<String>> artists = new IdentityHashMap<>();
        List<List<String>> apart = Artists.apart(credits);
        for (int i = 0; i < apart.size(); i++) artists.put(all.get(i), apart.get(i));

        List<FileLocation> result = new ArrayList<>(files.size());
        for (FileLocation f : files) {
            List<String> names = artists.get(f);
            if (names == null || names.isEmpty()) {
                result.add(f);
                continue;
            }
            String band = BandName.key(band(f));
            for (String name : names) {
                result.add(BandName.key(name).equals(band) ? f : new FileLocation(f, name));
            }
        }
        return result;
    }

    private static List<String> credited(FileLocation f) {
        if (f.isDirectory) return Collections.emptyList();
        List<String> artists = f.artists;
        // f.artist: for folder listings cached before the list of them was
        if (artists == null && notEmpty(f.artist)) artists = Collections.singletonList(f.band != null ? f.band : f.artist);
        if (artists == null) {
            String[] parsed = artistTitleFromFileName(fileName(f));
            if (parsed != null && !parsed[0].matches("\\d{1,2}")) artists = Collections.singletonList(parsed[0]);
        }
        return Artists.credited(artists, effectiveTitle(f));
    }

    /** Each file once, for playing and counting what a list shows */
    static List<FileLocation> eachOnce(List<FileLocation> shown) {
        Set<String> seen = new HashSet<>();
        List<FileLocation> once = new ArrayList<>(shown.size());
        for (FileLocation f : shown) if (f.file == null || seen.add(f.file)) once.add(f);
        return once;
    }

    /** What a file is sorted by: the first text, and if that's the same, the next one */
    private interface Texts {
        String[] of(FileLocation f);
    }

    /** A file with what it's sorted by, worked out once: a few hundred files are compared thousands of times */
    private static final class Row {
        final FileLocation file;
        private final String[] texts;
        private final CollationKey[] keys;

        Row(FileLocation file, String[] texts) {
            this.file = file;
            this.texts = texts;
            keys = new CollationKey[texts.length];
        }

        CollationKey key(int i, Collator collator) {
            if (keys[i] == null) keys[i] = collator.getCollationKey(texts[i] == null ? "" : texts[i]);
            return keys[i];
        }
    }

    /** @param before What counts more than the texts, null for nothing */
    private static void sort(List<FileLocation> files, Collator collator, boolean descending,
                             @Nullable Comparator<FileLocation> before, Texts texts) {
        List<Row> rows = new ArrayList<>(files.size());
        for (FileLocation f : files) rows.add(new Row(f, texts.of(f)));
        Comparator<Row> comparator = (a, b) -> {
            int c = before == null ? 0 : before.compare(a.file, b.file);
            for (int i = 0; c == 0 && i < a.keys.length; i++) c = a.key(i, collator).compareTo(b.key(i, collator));
            return c;
        };
        Collections.sort(rows, descending ? Collections.reverseOrder(comparator) : comparator);
        files.clear();
        for (Row row : rows) files.add(row.file);
    }

    private static String bandKey(FileLocation f) {
        return BandName.key(f.isDirectory ? f.title : band(f));
    }

    /**
     * The file's band: from its artist tags (see BandName); for a file without them, from a name like
     * "Band Name - Song name". Null for folders and files with neither.
     */
    static String band(FileLocation f) {
        if (f.listedUnder != null) return f.listedUnder;
        String tagged = taggedBand(f);
        return tagged != null ? tagged : bandFromFileName(f);
    }

    /** The band from the file's artist tags, null without them */
    private static String taggedBand(FileLocation f) {
        if (f.isDirectory || f.listedUnder != null) return null;
        // f.artist: for folder listings cached before bands were
        return f.band != null ? f.band : BandName.of(f.artist);
    }

    /** The band from a name like "Band Name - Song name", null if the name isn't like that */
    static String bandFromFileName(FileLocation f) {
        if (f.isDirectory) return null;
        String[] parsed = artistTitleFromFileName(fileName(f));
        if (parsed == null) return null;
        // "01 - Intro.mp3": a track number, not a band
        if (parsed[0].matches("\\d{1,2}")) return null;
        return BandName.of(parsed[0]);
    }

    /**
     * Band names to show between the groups of the list, when it's sorted by artist (see BandName.groups)
     * @param unknown Name of the group of files without an artist in their tags, listed last
     * @return Each item's group, null for folders; null when the list isn't sorted by artist or has no files
     */
    public static String[] groups(List<FileLocation> shown, String sort, String unknown) {
        if (!SORT_ARTIST.equals(sort) || shown == null) return null;
        List<String> bands = new ArrayList<>(shown.size());
        // A group is named as the tags spell the band, rather than a file name
        boolean[] fromTags = new boolean[shown.size()];
        boolean anyFile = false;
        for (int i = 0; i < shown.size(); i++) {
            FileLocation f = shown.get(i);
            if (f.isDirectory || isParent(f)) {
                bands.add(null);
                continue;
            }
            anyFile = true;
            String band = band(f);
            bands.add(band != null ? band : unknown);
            fromTags[i] = taggedBand(f) != null;
        }
        return anyFile ? BandName.groups(bands, fromTags) : null;
    }

    private static boolean matches(FileLocation f, String normalizedQuery, String style) {
        return normalize(f.title).contains(normalizedQuery) ||
               normalize(f.details).contains(normalizedQuery) ||
               normalize(fileName(f)).contains(normalizedQuery) ||
               normalize(f.artist).contains(normalizedQuery) ||
               normalize(f.album).contains(normalizedQuery) ||
               normalize(displayTitle(f, style)).contains(normalizedQuery);
    }

    /**
     * Letter index of the shown list: first letter of each sort key ("#" for digits and symbols), in list order,
     * each letter once, with the position of its first item. Built from the files only (folders are listed on
     * top, mixing their letters in put e.g. an "X" folder's letter between A and B); from the folders when
     * there are no files.
     */
    public static void letters(List<FileLocation> shown, String sort, List<String> outLetters, List<Integer> outPositions) {
        letters(shown, sort, true, outLetters, outPositions, new ArrayList<>());
    }

    /**
     * @param foldersFirst Whether folders are listed on top (see {@link #apply}). Then, if there are folders and
     *                     files, the index has two groups: the folders' letters, then the files' letters
     * @param outIsFolder For each letter, whether it belongs to the folders group
     */
    public static void letters(List<FileLocation> shown, String sort, boolean foldersFirst,
                               List<String> outLetters, List<Integer> outPositions, List<Boolean> outIsFolder) {
        outLetters.clear();
        outPositions.clear();
        outIsFolder.clear();
        if (!isTextSort(sort)) return;
        boolean hasFiles = false, hasFolders = false;
        for (FileLocation f : shown) {
            if (isParent(f)) continue;
            if (f.isDirectory) hasFolders = true; else hasFiles = true;
        }
        boolean twoGroups = foldersFirst && hasFiles && hasFolders;
        Set<String> seenFolders = new HashSet<>();
        Set<String> seenFiles = new HashSet<>();
        for (int i = 0; i < shown.size(); i++) {
            FileLocation f = shown.get(i);
            if (isParent(f)) continue;
            boolean folderGroup = twoGroups && f.isDirectory;
            String letter = letterOf(sortKey(f, sort));
            if ((folderGroup ? seenFolders : seenFiles).add(letter)) {
                outLetters.add(letter);
                outPositions.add(i);
                outIsFolder.add(folderGroup);
            }
        }
    }

    /** First letter, upper case and without diacritics; "#" for digits, symbols and empty keys */
    static String letterOf(String key) {
        return LetterIndex.letterOf(key);
    }

    /** Lower case, diacritics removed (also ł/Ł, which Unicode doesn't decompose) */
    static String normalize(String s) {
        return LetterIndex.normalize(s);
    }

    private static boolean notEmpty(String s) {
        return s != null && !s.trim().isEmpty();
    }
}
