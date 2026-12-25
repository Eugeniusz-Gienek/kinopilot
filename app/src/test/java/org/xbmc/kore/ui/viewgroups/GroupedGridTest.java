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
package org.xbmc.kore.ui.viewgroups;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Groups in a grid of several columns */
public class GroupedGridTest {
    private static GroupedGrid grid(int columns, String... groups) {
        return new GroupedGrid(groups.length, columns, i -> "/".equals(groups[i]) ? null : groups[i], i -> "/".equals(groups[i]), i -> false);
    }

    @Test
    public void everyGroupStartsInANewRow() {
        GroupedGrid g = grid(3, "A", "A", "A", "A", "B", "C", "C");
        assertArrayEquals(new int[] {0, 0, 0, 1, 2, 3, 3}, g.row);
        assertArrayEquals(new int[] {0, 1, 2, 0, 0, 0, 1}, g.column);
        // A's fourth and B's only one get the rest of their rows
        assertArrayEquals(new int[] {1, 1, 1, 3, 3, 1, 1}, g.span);
        assertArrayEquals(new int[] {0, 0, 0, 2, 2, 0, 0}, g.rest);
        assertArrayEquals(new boolean[] {true, true, true, false, true, true, true}, g.firstRow);
        assertEquals(4, g.rows());
    }

    @Test
    public void oneColumn() {
        GroupedGrid g = grid(1, "A", "A", "B");
        assertArrayEquals(new int[] {0, 1, 2}, g.row);
        assertArrayEquals(new int[] {1, 1, 1}, g.span);
        assertArrayEquals(new boolean[] {true, false, true}, g.firstRow);
    }

    @Test
    public void foldersHaveTheirOwnRows() {
        GroupedGrid g = grid(2, "/", "/", "A", "B", "/", "A");
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5}, g.row);
        assertArrayEquals(new int[] {2, 2, 2, 2, 2, 1}, g.span);
        assertArrayEquals(new int[] {0, 0, 1, 1, 0, 0}, g.rest);
    }

    @Test
    public void withoutGroupsItsAPlainGrid() {
        GroupedGrid g = new GroupedGrid(5, 2, i -> null, i -> i == 0, i -> false);
        assertArrayEquals(new int[] {0, 1, 1, 2, 2}, g.row);
        assertArrayEquals(new int[] {2, 1, 1, 1, 1}, g.span);
        assertArrayEquals(new int[] {0, 0, 0, 0, 0}, g.rest);
        assertEquals(0, new GroupedGrid(0, 2, i -> null, i -> false, i -> false).rows());
    }

    @Test
    public void videosStartBelowTheFolders() {
        // "..", three folders, then two videos
        GroupedGrid g = new GroupedGrid(6, 2, i -> null, i -> i == 0, i -> i == 4);
        assertArrayEquals(new int[] {0, 1, 1, 2, 3, 3}, g.row);
        assertArrayEquals(new int[] {0, 0, 0, 1, 0, 0}, g.rest);
    }
}
