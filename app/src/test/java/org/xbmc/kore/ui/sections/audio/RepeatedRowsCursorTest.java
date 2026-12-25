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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.database.MatrixCursor;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Music videos listed under each of their artists */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class RepeatedRowsCursorTest {
    private static List<String> rows(RepeatedRowsCursor c) {
        List<String> rows = new ArrayList<>();
        for (boolean more = c.moveToFirst(); more; more = c.moveToNext()) rows.add(c.artist() + ": " + c.getString(1) + " " + c.getInt(0));
        return rows;
    }

    @Test
    public void underEachArtist() {
        MatrixCursor c = new MatrixCursor(new String[] {"_id", "title"});
        c.addRow(new Object[] {1, "Nobody's"});
        c.addRow(new Object[] {2, "Paradise"});
        c.addRow(new Object[] {3, "Mother Earth"});
        c.addRow(new Object[] {4, "Coraline"});
        List<List<String>> artists = Arrays.asList(Collections.emptyList(), Arrays.asList("Within Temptation", "Tarja"),
                                                   Collections.singletonList("WITHIN TEMPTATION"), Collections.singletonList("The Hardkiss"));
        assertEquals(Arrays.asList("The Hardkiss: Coraline 4", "Tarja: Paradise 2", "WITHIN TEMPTATION: Mother Earth 3",
                                   "Within Temptation: Paradise 2", "null: Nobody's 1"),
                     rows(RepeatedRowsCursor.byArtist(c, artists, 1, false)));
        RepeatedRowsCursor down = RepeatedRowsCursor.byArtist(c, artists, 1, true);
        assertEquals(Arrays.asList("Within Temptation: Paradise 2", "WITHIN TEMPTATION: Mother Earth 3", "Tarja: Paradise 2",
                                   "The Hardkiss: Coraline 4", "null: Nobody's 1"), rows(down));
        // Whoever owns the rows closes them
        c.close();
        assertTrue(down.isClosed());
    }
}
