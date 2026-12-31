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

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.xbmc.kore.R;

import java.util.function.IntPredicate;

/**
 * Band names between the groups of a list sorted by artist, with the current one pinned at the top while
 * scrolling. They're drawn around the items, not added as items, so positions (clicks, the A–Z strip, previews)
 * stay as they are. They can't be tapped: a tap on the pinned name doesn't reach the item under it.
 * <p>
 * In a grid of several columns each band starts in a new row (see GroupedGrid).
 */
public class BandHeaderDecoration extends RecyclerView.ItemDecoration {

    /** Each item's group name, null for items outside any group */
    public interface Groups {
        @Nullable String groupAt(int position);
    }

    private final RecyclerView list;
    private final TextView header;
    /** Of a name, depending on how big it is (see BandLook) */
    private int height;
    private Groups groups;
    private final Rect pinned = new Rect();
    private final int touchSlop;
    private boolean downOnPinned;
    private float downX, downY;
    private IntPredicate fullWidth = position -> false, newRow = position -> false;
    private GroupedGrid grid;

    /** Adds itself to the list; nothing shows until {@link #setGroups} */
    public BandHeaderDecoration(@NonNull RecyclerView list) {
        this.list = list;
        header = (TextView) LayoutInflater.from(list.getContext()).inflate(R.layout.list_band_header, list, false);
        BandLook.apply(header);
        height = BandLook.height(header);
        touchSlop = ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
        list.addItemDecoration(this);
        // Chosen anew while the list is there (it's behind the sheet for that, or under the settings)
        list.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(@NonNull View v) {
                PreferenceManager.getDefaultSharedPreferences(v.getContext()).registerOnSharedPreferenceChangeListener(lookListener);
            }

            @Override
            public void onViewDetachedFromWindow(@NonNull View v) {
                PreferenceManager.getDefaultSharedPreferences(v.getContext()).unregisterOnSharedPreferenceChangeListener(lookListener);
            }
        });
        if (list.getLayoutManager() instanceof GridLayoutManager) {
            ((GridLayoutManager) list.getLayoutManager()).setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
                @Override
                public int getSpanSize(int position) {
                    GroupedGrid g = grid();
                    return position < g.span.length ? g.span[position] : 1;
                }

                @Override
                public int getSpanIndex(int position, int spanCount) {
                    GroupedGrid g = grid();
                    return position < g.column.length ? g.column[position] : 0;
                }

                @Override
                public int getSpanGroupIndex(int position, int spanCount) {
                    GroupedGrid g = grid();
                    return position < g.row.length ? g.row[position] : g.rows();
                }
            });
        }
        list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            @Override
            public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent e) {
                // Let drags and flings work as usual, but a tap on the pinned name clicks nothing
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downOnPinned = !pinned.isEmpty() && pinned.contains((int) e.getX(), (int) e.getY());
                        downX = e.getX();
                        downY = e.getY();
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(e.getX() - downX) > touchSlop || Math.abs(e.getY() - downY) > touchSlop) {
                            downOnPinned = false;
                        }
                        return false;
                    case MotionEvent.ACTION_UP:
                        boolean tap = downOnPinned;
                        downOnPinned = false;
                        return tap;
                    case MotionEvent.ACTION_CANCEL:
                        downOnPinned = false;
                        return false;
                    default:
                        return false;
                }
            }
        });
    }

    /** Kept here, as the settings don't hold on to who listens */
    private final SharedPreferences.OnSharedPreferenceChangeListener lookListener = (prefs, key) -> {
        if (BandLook.isAbout(key)) lookChanged();
    };

    private void lookChanged() {
        BandLook.apply(header);
        int now = BandLook.height(header);
        if (now == height) {
            list.invalidate();
        } else if (list.isComputingLayout() || list.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) {
            list.post(this::lookChanged);
        } else {
            height = now;
            list.invalidateItemDecorations();
        }
    }

    /**
     * @param fullWidth The items that take a whole row ("..", in the wide view)
     * @param newRow The items that start a row, besides a band's first one (the first video after the folders)
     */
    public void setRows(@NonNull IntPredicate fullWidth, @NonNull IntPredicate newRow) {
        this.fullWidth = fullWidth;
        this.newRow = newRow;
        grid = null;
    }

    /** Not while the list has changed and hasn't been laid out again yet */
    private static IntPredicate safely(IntPredicate p) {
        return position -> {
            try {
                return p.test(position);
            } catch (IndexOutOfBoundsException e) {
                return false;
            }
        };
    }

    private int columns() {
        RecyclerView.LayoutManager lm = list.getLayoutManager();
        return lm instanceof GridLayoutManager ? ((GridLayoutManager) lm).getSpanCount() : 1;
    }

    /** Where everything goes, worked out again when the list or the number of columns changed */
    private GroupedGrid grid() {
        int count = list.getAdapter() == null ? 0 : list.getAdapter().getItemCount(), columns = columns();
        if (grid == null || grid.columns != columns || grid.span.length != count) {
            grid = new GroupedGrid(count, columns, this::groupAt, safely(fullWidth), safely(newRow));
        }
        return grid;
    }

    /** @param groups The groups to show, or null to show none; to be called whenever the list changes */
    public void setGroups(@Nullable Groups groups) {
        this.groups = groups;
        grid = null;
        if (groups == null) pinned.setEmpty();
        list.invalidateItemDecorations();
    }

    @Nullable
    private String groupAt(int position) {
        if (groups == null || position == RecyclerView.NO_POSITION) return null;
        try {
            return groups.groupAt(position);
        } catch (IndexOutOfBoundsException e) {
            // The list changed and hasn't been laid out again yet
            return null;
        }
    }

    /** Whether a group starts at this position (with a name above it) */
    private boolean startsGroup(int position) {
        String group = groupAt(position);
        return group != null && (position == 0 || !group.equals(groupAt(position - 1)));
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent,
                               @NonNull RecyclerView.State state) {
        outRect.setEmpty();
        int position = parent.getChildAdapterPosition(view);
        GroupedGrid g = grid();
        if (position < 0 || position >= g.span.length) return;
        if (groups != null && g.firstRow[position]) outRect.top = height;
        // The empty rest of the row stays empty
        if (g.rest[position] > 0) {
            int gap = (parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight()) * g.rest[position] / g.columns;
            if (parent.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) outRect.left = gap; else outRect.right = gap;
        }
    }

    @Override
    public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        if (groups == null) return;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int position = parent.getChildAdapterPosition(child);
            if (startsGroup(position)) {
                draw(c, parent, groupAt(position), child.getTop() + (int) child.getTranslationY() - height);
            }
        }
    }

    @Override
    public void onDrawOver(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        pinned.setEmpty();
        if (groups == null || parent.getChildCount() == 0) return;
        int top = parent.getPaddingTop();

        // The item at the top of the list decides the pinned name
        View topChild = null;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child.getBottom() > top) {
                topChild = child;
                break;
            }
        }
        if (topChild == null) return;
        int topPosition = parent.getChildAdapterPosition(topChild);
        String group = groupAt(topPosition);
        if (group == null) return;

        // The next group's name pushes the pinned one up as it arrives
        int y = top;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int position = parent.getChildAdapterPosition(child);
            if (position <= topPosition) continue;
            String next = groupAt(position);
            if (next != null && !next.equals(group)) {
                int nextTop = child.getTop() + (int) child.getTranslationY() - height;
                y = Math.min(top, nextTop - height);
                break;
            }
        }
        draw(c, parent, group, y);
        pinned.set(parent.getPaddingLeft(), Math.max(y, top), parent.getWidth() - parent.getPaddingRight(),
                   y + height);
        if (pinned.height() <= 0) pinned.setEmpty();
    }

    private void draw(Canvas c, RecyclerView parent, String text, int top) {
        int left = parent.getPaddingLeft();
        int width = parent.getWidth() - left - parent.getPaddingRight();
        if (width <= 0) return;
        header.setText(text);
        header.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                       View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        header.layout(0, 0, width, height);
        c.save();
        c.translate(left, top);
        header.draw(c);
        c.restore();
    }
}
