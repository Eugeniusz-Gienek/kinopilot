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
package org.xbmc.kore.ui.widgets;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.xbmc.kore.R;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A–Z strip on the right of a long list, plus the big letter shown while dragging over it. Used by the Files
 * list and the Music lists.
 */
public final class LetterIndex {
    /** Shorter lists scroll fine without it */
    public static final int MIN_ITEMS = 25;

    private final LetterIndexBar bar;
    private final TextView bubble;
    private final RecyclerView list;
    private final List<String> letters = new ArrayList<>();
    private final List<Integer> positions = new ArrayList<>();
    private int listPaddingEnd = -1;

    /**
     * Adds the strip to the list's screen
     * @param root The list's root view; nothing is added unless it's a FrameLayout
     * @return The strip, or null when it can't be added
     */
    @Nullable
    public static LetterIndex attach(@NonNull View root, @NonNull RecyclerView list) {
        if (!(root instanceof FrameLayout)) return null;
        return new LetterIndex((FrameLayout) root, list);
    }

    private LetterIndex(FrameLayout root, RecyclerView list) {
        this.list = list;
        Context context = root.getContext();
        int barWidth = dp(context, 24);
        int bubbleSize = dp(context, 88);

        bar = new LetterIndexBar(context);
        bar.setVisibility(View.GONE);
        root.addView(bar, new FrameLayout.LayoutParams(barWidth, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));

        bubble = new TextView(context);
        bubble.setGravity(Gravity.CENTER);
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        bubble.setBackgroundResource(R.drawable.background_round);
        TypedValue tv = new TypedValue();
        if (context.getTheme().resolveAttribute(R.attr.colorPrimaryContainer, tv, true)) {
            bubble.setBackgroundTintList(ColorStateList.valueOf(
                    tv.resourceId != 0 ? context.getColor(tv.resourceId) : tv.data));
        }
        if (context.getTheme().resolveAttribute(R.attr.colorOnPrimaryContainer, tv, true)) {
            bubble.setTextColor(tv.resourceId != 0 ? context.getColor(tv.resourceId) : tv.data);
        }
        bubble.setCompoundDrawableTintList(bubble.getTextColors());
        bubble.setPaddingRelative(bubbleSize / 8, 0, bubbleSize / 8, 0);
        bubble.setVisibility(View.GONE);
        root.addView(bubble, new FrameLayout.LayoutParams(bubbleSize * 5 / 4, bubbleSize, Gravity.CENTER));

        bar.setListener((index, touching) -> {
            if (index < 0 || index >= positions.size()) return;
            RecyclerView.LayoutManager lm = this.list.getLayoutManager();
            if (lm instanceof LinearLayoutManager) {
                ((LinearLayoutManager) lm).scrollToPositionWithOffset(positions.get(index), 0);
            }
            if (touching) {
                bubble.setText(index < letters.size() ? letters.get(index) : "");
                // Folder letters get a folder icon in the bubble, so it's clear which group you're in
                bubble.setCompoundDrawablesRelativeWithIntrinsicBounds(
                        0, bar.isFolderLetter(index) ? R.drawable.ic_round_folder_24 : 0, 0, 0);
                bubble.setVisibility(View.VISIBLE);
            } else {
                bubble.postDelayed(() -> bubble.setVisibility(View.GONE), 250);
            }
        });
    }

    private static int dp(Context context, int dp) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp,
                                               context.getResources().getDisplayMetrics());
    }

    /**
     * Shows the strip with these letters, or hides it
     * @param newLetters The letters, in list order
     * @param newPositions For each letter, the position of its first item
     * @param folderLetters For each letter, whether it belongs to the folders group; may be null
     * @param show Whether to show the strip at all (setting on, list long enough...)
     */
    public void show(List<String> newLetters, List<Integer> newPositions, @Nullable List<Boolean> folderLetters,
                     boolean show) {
        letters.clear();
        letters.addAll(newLetters);
        positions.clear();
        positions.addAll(newPositions);
        show = show && letters.size() >= 2;
        if (folderLetters != null) bar.setLetters(letters, folderLetters); else bar.setLetters(letters);
        bar.setVisibility(show ? View.VISIBLE : View.GONE);
        // Keep the list (and its ⋮ buttons) clear of the strip
        if (listPaddingEnd < 0) listPaddingEnd = list.getPaddingEnd();
        int end = listPaddingEnd + (show ? bar.getLayoutParams().width : 0);
        list.setPaddingRelative(list.getPaddingStart(), list.getPaddingTop(), end, list.getPaddingBottom());
    }

    /** Hides the strip */
    public void hide() {
        show(new ArrayList<>(), new ArrayList<>(), null, false);
    }

    /**
     * Letters of a list, in list order, each once, with the position of its first item
     * @param keys What each item is sorted by; null for items that take no part (a ".." entry...)
     */
    public static void lettersOf(List<String> keys, List<String> outLetters, List<Integer> outPositions) {
        outLetters.clear();
        outPositions.clear();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < keys.size(); i++) {
            if (keys.get(i) == null) continue;
            String letter = letterOf(keys.get(i));
            if (seen.add(letter)) {
                outLetters.add(letter);
                outPositions.add(i);
            }
        }
    }

    /** First letter, upper case and without diacritics; "#" for digits, symbols and empty keys */
    public static String letterOf(@Nullable String key) {
        String n = normalize(key).trim();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c >= 'a' && c <= 'z') return String.valueOf(Character.toUpperCase(c));
            if (Character.isLetter(c)) return String.valueOf(c).toUpperCase(Locale.ROOT);
            if (Character.isLetterOrDigit(c)) return "#";
        }
        return "#";
    }

    /** Lower case, diacritics removed (also ł/Ł, which Unicode doesn't decompose) */
    public static String normalize(@Nullable String s) {
        if (s == null || s.isEmpty()) return "";
        String lower = s.toLowerCase(Locale.ROOT).replace('ł', 'l').replace('ß', 's');
        return ACCENTS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD)).replaceAll("");
    }

    private static final java.util.regex.Pattern ACCENTS = java.util.regex.Pattern.compile("\\p{M}+");
}
