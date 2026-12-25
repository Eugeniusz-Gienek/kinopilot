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

import android.database.AbstractCursor;
import android.database.Cursor;

import androidx.annotation.Nullable;

import org.xbmc.kore.utils.BandName;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * A list's rows once under each of their artists, sorted by artist, then title. Reads from the cursor it's made of,
 * which stays its owner's to close.
 */
final class RepeatedRowsCursor extends AbstractCursor {
    private static final class Row {
        final int position;
        final String artist, artistKey, titleKey;

        Row(int position, String artist, String title) {
            this.position = position;
            this.artist = artist;
            this.artistKey = artist == null ? null : BandName.key(MusicListTools.withoutCommonTokens(artist));
            this.titleKey = title == null ? "" : MusicListTools.withoutCommonTokens(title);
        }
    }

    private final Cursor cursor;
    private final List<Row> rows;

    private RepeatedRowsCursor(Cursor cursor, List<Row> rows) {
        this.cursor = cursor;
        this.rows = rows;
    }

    /** @param artists Everyone on each row, in the cursor's order; a row without any goes last */
    static RepeatedRowsCursor byArtist(Cursor cursor, List<List<String>> artists, int titleColumn, boolean descending) {
        List<Row> rows = new ArrayList<>(), unknown = new ArrayList<>();
        for (int i = 0; i < artists.size() && cursor.moveToPosition(i); i++) {
            String title = cursor.getString(titleColumn);
            for (String artist : artists.get(i)) rows.add(new Row(i, artist, title));
            if (artists.get(i).isEmpty()) unknown.add(new Row(i, null, title));
        }
        final Collator collator = Collator.getInstance();
        collator.setStrength(Collator.PRIMARY);
        Comparator<Row> byTitle = (a, b) -> collator.compare(a.titleKey, b.titleKey);
        Comparator<Row> byArtist = (a, b) -> {
            int c = collator.compare(a.artistKey, b.artistKey);
            // The same letters to the collator, but not one band
            if (c == 0) c = a.artistKey.compareTo(b.artistKey);
            return c != 0 ? c : byTitle.compare(a, b);
        };
        Collections.sort(rows, descending ? Collections.reverseOrder(byArtist) : byArtist);
        Collections.sort(unknown, descending ? Collections.reverseOrder(byTitle) : byTitle);
        rows.addAll(unknown);
        return new RepeatedRowsCursor(cursor, rows);
    }

    /** The artist this row is listed under, null for none */
    @Nullable
    String artist() {
        return rows.get(getPosition()).artist;
    }

    @Override
    public boolean onMove(int oldPosition, int newPosition) {
        return cursor.moveToPosition(rows.get(newPosition).position);
    }

    @Override
    public boolean isClosed() {
        return super.isClosed() || cursor.isClosed();
    }

    @Override
    public int getCount() { return rows.size(); }

    @Override
    public String[] getColumnNames() { return cursor.getColumnNames(); }

    @Override
    public String getString(int column) { return cursor.getString(column); }

    @Override
    public short getShort(int column) { return cursor.getShort(column); }

    @Override
    public int getInt(int column) { return cursor.getInt(column); }

    @Override
    public long getLong(int column) { return cursor.getLong(column); }

    @Override
    public float getFloat(int column) { return cursor.getFloat(column); }

    @Override
    public double getDouble(int column) { return cursor.getDouble(column); }

    @Override
    public boolean isNull(int column) { return cursor.isNull(column); }
}
