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

import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.xbmc.kore.R;

/**
 * Band names between the groups of a list sorted by artist, with the current one pinned at the top while
 * scrolling. They're drawn around the items, not added as items, so positions (clicks, the A–Z strip, previews)
 * stay as they are. They can't be tapped: a tap on the pinned name doesn't reach the item under it.
 * <p>
 * In a multi-column grid a band can start in the middle of a row, so there only the pinned name is shown.
 */
public class BandHeaderDecoration extends RecyclerView.ItemDecoration {

    /** Each item's group name, null for items outside any group */
    public interface Groups {
        @Nullable String groupAt(int position);
    }

    private final RecyclerView list;
    private final TextView header;
    private final int height;
    private Groups groups;
    private final Rect pinned = new Rect();
    private final int touchSlop;
    private boolean downOnPinned;
    private float downX, downY;

    /** Adds itself to the list; nothing shows until {@link #setGroups} */
    public BandHeaderDecoration(@NonNull RecyclerView list) {
        this.list = list;
        header = (TextView) LayoutInflater.from(list.getContext()).inflate(R.layout.list_band_header, list, false);
        height = list.getResources().getDimensionPixelSize(R.dimen.band_header_height);
        touchSlop = ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
        list.addItemDecoration(this);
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

    /** @param groups The groups to show, or null to show none */
    public void setGroups(@Nullable Groups groups) {
        this.groups = groups;
        if (groups == null) pinned.setEmpty();
        list.invalidateItemDecorations();
    }

    private boolean singleColumn(RecyclerView parent) {
        RecyclerView.LayoutManager lm = parent.getLayoutManager();
        return !(lm instanceof GridLayoutManager) || ((GridLayoutManager) lm).getSpanCount() == 1;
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
        if (groups == null || !singleColumn(parent)) return;
        if (startsGroup(parent.getChildAdapterPosition(view))) outRect.top = height;
    }

    @Override
    public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        if (groups == null || !singleColumn(parent)) return;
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
                int nextTop = child.getTop() + (int) child.getTranslationY() - (singleColumn(parent) ? height : 0);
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
