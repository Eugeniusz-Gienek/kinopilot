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
package org.xbmc.kore.ui.sections.audio;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.provider.MediaDatabase;
import org.xbmc.kore.ui.viewgroups.BandHeaderDecoration;
import org.xbmc.kore.ui.viewgroups.BandLookSheet;
import org.xbmc.kore.ui.widgets.LetterIndex;
import org.xbmc.kore.utils.BandName;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * What the Files list has, for the Music lists: sort and direction, list style, A–Z strip and band names when
 * sorted by artist. The lists are read from the phone's copy of Kodi's library, so sorting is done there (SQL).
 */
final class MusicListTools {

    /** A way to sort a list */
    static final class Sort {
        /** Saved in the settings */
        final String key;
        /** Its item in the sort menu */
        final int menuId;
        /** What the list is ordered by, most significant first (SQL) */
        final String[] order;
        /** Column (SQL) whose empty values go last, whichever the direction; null for none */
        final String unknownLast;
        /** Cursor column of what it's sorted by, for the A–Z strip and the scroller's bubble; -1 for none */
        final int keyColumn;
        /** How keyColumn reads: TEXT (letters), YEAR or DURATION (seconds) */
        final int keyType;
        /** Whether keyColumn is the artist: band names between the groups */
        final boolean byArtist;
        /** Reads the key when keyColumn alone can't (see withReader); null to read keyColumn */
        KeyReader reader;

        Sort(String key, int menuId, String unknownLast, int keyColumn, int keyType, boolean byArtist,
             String... order) {
            this.key = key;
            this.menuId = menuId;
            this.order = order;
            this.unknownLast = unknownLast;
            this.keyColumn = keyColumn;
            this.keyType = keyType;
            this.byArtist = byArtist;
        }

        /** Reads the key with this rather than from keyColumn */
        Sort withReader(KeyReader reader) {
            this.reader = reader;
            return this;
        }

        String keyOf(Cursor c) {
            return reader != null ? reader.read(c) : c.getString(keyColumn);
        }
    }

    interface KeyReader {
        @Nullable String read(Cursor c);
    }

    static final int TEXT = 0, YEAR = 1, DURATION = 2;

    /** Orders by a text column like Kodi does ("The Hardkiss" under H), ignoring case */
    static String text(String column) {
        return MediaDatabase.sortCommonTokens(column) + " COLLATE NOCASE";
    }

    static final String STYLE_TITLE_ARTIST = "title_artist", STYLE_ARTIST_TITLE = "artist_title";

    private static final int[] SORT_MENU_IDS = {
            R.id.music_sort_title, R.id.music_sort_name, R.id.music_sort_artist, R.id.music_sort_artist_year,
            R.id.music_sort_album, R.id.music_sort_year, R.id.music_sort_duration
    };

    private final Context context;
    private final String list;
    private final List<Sort> sorts;
    private final boolean hasStyle;
    private final Runnable onChanged;

    private Sort sort;
    private boolean descending;
    private String style;

    private LetterIndex letterIndex;
    private BandHeaderDecoration bandHeaders;
    private MenuItem bandLook;
    private Cursor cursor;
    /** The screen's context, in the app's language (for "Unknown artist") */
    private Context viewContext;

    /**
     * @param list Which list, for its settings ("songs", "albums"...)
     * @param hasStyle Whether the list offers "title, then artist" / "artist, then title"
     * @param onChanged Called after the sort or style changed (reload the list)
     * @param sorts The sorts it offers, the default first
     */
    MusicListTools(@NonNull Context context, @NonNull String list, boolean hasStyle, @NonNull Runnable onChanged,
                   @NonNull Sort... sorts) {
        this.context = context.getApplicationContext();
        this.list = list;
        this.sorts = Arrays.asList(sorts);
        this.hasStyle = hasStyle;
        this.onChanged = onChanged;
        load();
    }

    private SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    private String key(String what) {
        return "pref_music_" + what + "_" + list;
    }

    private void load() {
        SharedPreferences prefs = prefs();
        String saved = prefs.getString(key("sort"), null);
        sort = sorts.get(0);
        for (Sort s : sorts) if (s.key.equals(saved)) sort = s;
        descending = prefs.getBoolean(key("sort_desc"), false);
        style = prefs.getString(key("style"), STYLE_TITLE_ARTIST);
    }

    /** The saved sort, for a list that kept its sort elsewhere before (see AlbumListFragment) */
    boolean hasSavedSort() {
        return prefs().contains(key("sort"));
    }

    void setSort(String sortKey) {
        for (Sort s : sorts) if (s.key.equals(sortKey)) sort = s;
    }

    Sort sort() {
        return sort;
    }

    boolean descending() {
        return descending;
    }

    boolean artistOnTop() {
        return hasStyle && STYLE_ARTIST_TITLE.equals(style);
    }

    /** ORDER BY for the list's query */
    String orderBy() {
        StringBuilder order = new StringBuilder();
        if (sort.unknownLast != null) {
            order.append("(CASE WHEN ").append(sort.unknownLast).append(" IS NULL OR ")
                 .append(sort.unknownLast).append(" = '' THEN 1 ELSE 0 END) ASC");
        }
        for (String column : sort.order) {
            if (order.length() > 0) order.append(", ");
            order.append(column).append(descending ? " DESC" : " ASC");
        }
        return order.toString();
    }

    /**
     * WHERE for a search in any of these columns
     * @param out Gets the arguments, one per column
     * @return null when there's nothing to search
     */
    @Nullable
    static String searchIn(@Nullable String query, List<String> out, String... columns) {
        out.clear();
        if (query == null || query.trim().isEmpty()) return null;
        StringBuilder where = new StringBuilder();
        for (String column : columns) {
            if (where.length() > 0) where.append(" OR ");
            where.append(column).append(" LIKE ?");
            out.add("%" + query.trim() + "%");
        }
        return "(" + where + ")";
    }

    // ---- Menu

    void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
        inflater.inflate(R.menu.music_list_tools, menu);
        for (int id : SORT_MENU_IDS) {
            MenuItem item = menu.findItem(id);
            if (item != null) item.setVisible(false);
        }
        for (Sort s : sorts) {
            MenuItem item = menu.findItem(s.menuId);
            if (item == null) continue;
            item.setVisible(true);
            item.setChecked(s == sort);
        }
        MenuItem desc = menu.findItem(R.id.music_sort_descending);
        if (desc != null) desc.setChecked(descending);
        MenuItem styleMenu = menu.findItem(R.id.action_music_style);
        if (styleMenu != null) styleMenu.setVisible(hasStyle);
        MenuItem styleItem = menu.findItem(artistOnTop() ? R.id.music_style_artist_title : R.id.music_style_title_artist);
        if (styleItem != null) styleItem.setChecked(true);
        bandLook = menu.findItem(R.id.action_band_look);
        if (bandLook != null) bandLook.setVisible(showsBandNames());
    }

    private boolean showsBandNames() {
        return sort.byArtist && Settings.showBandNames(context);
    }

    /** @return Whether the item was one of these tools' (the list is then reloaded through onChanged) */
    boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_band_look) {
            if (viewContext != null) BandLookSheet.show(viewContext);
            return true;
        }
        SharedPreferences.Editor editor = prefs().edit();
        if (id == R.id.music_sort_descending) {
            descending = !descending;
            item.setChecked(descending);
            editor.putBoolean(key("sort_desc"), descending);
        } else if (id == R.id.music_style_title_artist || id == R.id.music_style_artist_title) {
            style = id == R.id.music_style_artist_title ? STYLE_ARTIST_TITLE : STYLE_TITLE_ARTIST;
            item.setChecked(true);
            editor.putString(key("style"), style);
        } else {
            Sort chosen = null;
            for (Sort s : sorts) if (s.menuId == id) chosen = s;
            if (chosen == null) return false;
            sort = chosen;
            item.setChecked(true);
            editor.putString(key("sort"), sort.key);
        }
        editor.apply();
        onChanged.run();
        return true;
    }

    // ---- A–Z strip and band names

    /** Adds the A–Z strip and the band names to the list's screen */
    void attach(@NonNull View root, @NonNull RecyclerView list) {
        viewContext = root.getContext();
        letterIndex = LetterIndex.attach(root, list);
        bandHeaders = new BandHeaderDecoration(list);
    }

    void detach() {
        letterIndex = null;
        bandHeaders = null;
        cursor = null;
        viewContext = null;
    }

    /** The list got new data */
    void onCursor(@Nullable Cursor newCursor) {
        cursor = newCursor;
        refresh();
    }

    /** Updates the A–Z strip and band names, e.g. after the settings changed */
    void refresh() {
        if (bandLook != null) bandLook.setVisible(showsBandNames());
        Cursor c = cursor;
        if (c == null || c.isClosed() || sort.keyColumn < 0 || sort.keyType != TEXT) {
            if (letterIndex != null) letterIndex.hide();
            if (bandHeaders != null) bandHeaders.setGroups(null);
            return;
        }
        List<String> keys = new ArrayList<>(c.getCount());
        int position = c.getPosition();
        if (c.moveToFirst()) {
            do {
                keys.add(sort.keyOf(c));
            } while (c.moveToNext());
        }
        c.moveToPosition(position);

        if (letterIndex != null) {
            List<String> sortedBy = new ArrayList<>(keys.size());
            for (String k : keys) sortedBy.add(k == null || k.trim().isEmpty() ? "" : withoutCommonTokens(k));
            List<String> letters = new ArrayList<>();
            List<Integer> positions = new ArrayList<>();
            LetterIndex.lettersOf(sortedBy, letters, positions);
            letterIndex.show(letters, positions, null,
                             Settings.showLetterIndexInMusic(context) && keys.size() >= LetterIndex.MIN_ITEMS);
        }

        if (bandHeaders != null) {
            if (showsBandNames()) {
                String unknown = (viewContext != null ? viewContext : context).getString(R.string.unknown_artist);
                List<String> bands = new ArrayList<>(keys.size());
                for (String k : keys) {
                    String band = BandName.of(k);
                    bands.add(band != null ? band : unknown);
                }
                final String[] groups = BandName.groups(bands);
                bandHeaders.setGroups(p -> p < groups.length ? groups[p] : null);
            } else {
                bandHeaders.setGroups(null);
            }
        }
    }

    /** "The Hardkiss" -> "Hardkiss", as the list is sorted (see MediaDatabase.sortCommonTokens) */
    static String withoutCommonTokens(String text) {
        String t = text.trim();
        return t.regionMatches(true, 0, "The ", 0, 4) && t.length() > 4 ? t.substring(4) : t;
    }

    /** The fast scroller's bubble for the item the cursor is on */
    String sectionName(Cursor c, int fallbackColumn) {
        int column = sort.keyColumn >= 0 ? sort.keyColumn : fallbackColumn;
        if (column < 0) return "";
        switch (sort.keyColumn >= 0 ? sort.keyType : TEXT) {
            case YEAR: {
                int year = c.getInt(column);
                return year > 0 ? String.valueOf(year) : "";
            }
            case DURATION: {
                // Whole minutes
                return String.format(Locale.getDefault(), "%d′", c.getInt(column) / 60);
            }
            default: {
                String text = sort.keyColumn >= 0 ? sort.keyOf(c) : c.getString(column);
                return text == null || text.trim().isEmpty() ? "#" : LetterIndex.letterOf(withoutCommonTokens(text));
            }
        }
    }
}
