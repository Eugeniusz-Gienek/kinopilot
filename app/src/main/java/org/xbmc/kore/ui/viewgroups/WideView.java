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

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;

import androidx.annotation.VisibleForTesting;
import androidx.preference.PreferenceManager;

import org.xbmc.kore.R;

/**
 * The wide view of video lists: big pictures over the whole width, title and the rest below. One per row when the phone
 * stands, two or (a setting, for the very tall phones) three when it lies. One choice for all video lists.
 */
public final class WideView {
    private WideView() { }

    private static final String KEY_WIDE = "pref_videos_wide", KEY_THREE = "pref_videos_wide_three";
    /** From here on it's a tablet, with room for one more */
    private static final int TABLET_DP = 600;
    /** No picture needs to be loaded wider than this */
    private static final int MAX_PICTURE = 1280;

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    public static boolean isOn(Context context) {
        return prefs(context).getBoolean(KEY_WIDE, false);
    }

    private static boolean three(Context context) {
        return prefs(context).getBoolean(KEY_THREE, false);
    }

    /** Videos per row on this screen, as it's held now */
    public static int columns(Context context) {
        Configuration c = context.getResources().getConfiguration();
        return columns(c.screenWidthDp, c.screenHeightDp, three(context));
    }

    @VisibleForTesting
    static int columns(int widthDp, int heightDp, boolean three) {
        boolean lies = widthDp > heightDp, tablet = Math.min(widthDp, heightDp) >= TABLET_DP;
        if (!lies) return tablet ? 2 : 1;
        return three || tablet ? 3 : 2;
    }

    /**
     * How wide to load the pictures, in pixels: as for a standing phone. The same when it lies, so that turning it finds
     * them loaded already
     */
    public static int pictureWidth(Context context) {
        int shortDp = context.getResources().getConfiguration().smallestScreenWidthDp;
        float density = context.getResources().getDisplayMetrics().density;
        return Math.min(MAX_PICTURE, Math.round(shortDp * density) / columns(shortDp, shortDp + 1, false));
    }

    public static int pictureHeight(Context context) {
        return pictureWidth(context) * 9 / 16;
    }

    // ---- Menu

    public static void onCreateOptionsMenu(Context context, Menu menu, MenuInflater inflater) {
        inflater.inflate(R.menu.video_view, menu);
        boolean wide = isOn(context);
        menu.findItem(wide ? R.id.view_wide : R.id.view_normal).setChecked(true);
        MenuItem three = menu.findItem(R.id.view_wide_three);
        three.setChecked(three(context));
        three.setEnabled(wide);
    }

    /**
     * @param onChanged Called when another view was chosen
     * @return Whether the item was one of these
     */
    public static boolean onOptionsItemSelected(Context context, MenuItem item, Runnable onChanged) {
        int id = item.getItemId();
        if (id == R.id.view_normal || id == R.id.view_wide) {
            prefs(context).edit().putBoolean(KEY_WIDE, id == R.id.view_wide).apply();
        } else if (id == R.id.view_wide_three) {
            prefs(context).edit().putBoolean(KEY_THREE, !three(context)).apply();
        } else {
            return false;
        }
        onChanged.run();
        return true;
    }
}
