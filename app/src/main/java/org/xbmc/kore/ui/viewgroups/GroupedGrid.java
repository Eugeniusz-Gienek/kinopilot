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

import androidx.annotation.VisibleForTesting;

import java.util.function.IntPredicate;

/**
 * Where each item of a grid goes when every group starts in a new row: what a group leaves empty in its last row goes to
 * its last item (which is then given a gap of that size, so it doesn't get any wider). Plain numbers, unit tested.
 */
final class GroupedGrid {
    final int columns;
    /** How many columns each item takes */
    final int[] span;
    /** The column and the row each item starts in */
    final int[] column, row;
    /** How many of an item's columns are the empty rest of the row */
    final int[] rest;
    /** Whether the item is in its group's first row, below the group's name */
    final boolean[] firstRow;

    interface Groups {
        /** null outside any group */
        String groupAt(int position);
    }

    /**
     * @param fullWidth The items that have a row of their own
     * @param newRow The items that start one, besides those that start a group
     */
    GroupedGrid(int count, int columns, Groups groups, IntPredicate fullWidth, IntPredicate newRow) {
        this.columns = columns;
        span = new int[count];
        column = new int[count];
        row = new int[count];
        rest = new int[count];
        firstRow = new boolean[count];
        int nextColumn = 0, thisRow = 0, groupRow = -1;
        String group = null;
        for (int i = 0; i < count; i++) {
            String its = groups.groupAt(i);
            boolean starts = its != null && (i == 0 || !its.equals(group));
            boolean full = fullWidth.test(i);
            if (nextColumn > 0 && (starts || full || newRow.test(i) || (its == null && group != null))) {
                // The row ends here
                rest[i - 1] = columns - nextColumn;
                span[i - 1] += rest[i - 1];
                nextColumn = 0;
                thisRow++;
            }
            group = its;
            if (starts) groupRow = thisRow;
            span[i] = full ? columns : 1;
            column[i] = nextColumn;
            row[i] = thisRow;
            firstRow[i] = its != null && thisRow == groupRow;
            nextColumn += span[i];
            if (nextColumn >= columns) {
                nextColumn = 0;
                thisRow++;
            }
        }
    }

    @VisibleForTesting
    int rows() {
        return row.length == 0 ? 0 : row[row.length - 1] + 1;
    }
}
