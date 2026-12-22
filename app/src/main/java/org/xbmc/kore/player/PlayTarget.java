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
package org.xbmc.kore.player;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.view.MenuItemCompat;
import androidx.preference.PreferenceManager;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;

import org.xbmc.kore.R;

/**
 * Where a tap plays: on Kodi (as always), or on this phone. Switched with the button in the media screens' top bar;
 * a tap on a file, the play button of a film, episode, music video, album or artist and a tap on an album's song
 * follow it. The menus' own "Play" and "Play on this phone" entries stay as they are
 */
public final class PlayTarget {
    private PlayTarget() { }

    public static final String PREF = "pref_play_on_phone";

    public static boolean phone(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF, false);
    }

    public static void set(Context context, boolean phone) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF, phone).apply();
    }

    /** The top bar's button as things are: TV for Kodi, a phone (in the accent colour, taps don't go to Kodi then) */
    public static void show(Activity activity, @Nullable MenuItem item, boolean offered) {
        if (item == null) return;
        item.setVisible(offered);
        boolean phone = phone(activity);
        item.setIcon(phone ? R.drawable.ic_round_smartphone_24 : R.drawable.ic_round_tv_24);
        item.setTitle(phone ? R.string.play_target_phone : R.string.play_target_kodi);
        int tint = MaterialColors.getColor(activity, phone ? androidx.appcompat.R.attr.colorPrimary
                                                           : com.google.android.material.R.attr.colorOnSurfaceVariant,
                                           0xFF888888);
        MenuItemCompat.setIconTintList(item, ColorStateList.valueOf(tint));
    }

    /** The button pressed: the other way, with a short message */
    public static void toggle(Activity activity, MenuItem item, View messageIn) {
        boolean phone = !phone(activity);
        set(activity, phone);
        show(activity, item, true);
        Snackbar.make(messageIn, phone ? R.string.play_target_now_phone : R.string.play_target_now_kodi,
                      Snackbar.LENGTH_SHORT).show();
    }
}
