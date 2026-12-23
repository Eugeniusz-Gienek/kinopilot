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
package org.xbmc.kore.about;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import org.xbmc.kore.Settings;
import org.xbmc.kore.ui.generic.NavigationDrawerFragment;

import java.util.HashSet;
import java.util.Set;

/** "About this Kodi" in the side menu: one of the entries to tick (on by default) */
public final class AboutKodi {
    private AboutKodi() { }

    public static final String MENU_ID = String.valueOf(NavigationDrawerFragment.ACTIVITY_ABOUT_KODI);
    /** Per Kodi: the entry was added to its side menu entries once (in the settings backup, like the entries) */
    public static final String PREF_OFFERED = "pref_about_kodi_offered_";

    /**
     * A Kodi whose side menu entries were set up before this entry existed gets it ticked, once, like the entries it
     * started with (afterwards it stays as the person leaves it)
     */
    public static void offerInMenu(Context context, int hostId) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (prefs.getBoolean(PREF_OFFERED + hostId, false)) return;
        String key = Settings.getNavDrawerItemsPrefKey(hostId);
        Set<String> entries = prefs.getStringSet(key, null);
        SharedPreferences.Editor e = prefs.edit().putBoolean(PREF_OFFERED + hostId, true);
        if (entries != null && !entries.contains(MENU_ID)) {
            Set<String> more = new HashSet<>(entries);
            more.add(MENU_ID);
            e.putStringSet(key, more);
        }
        e.apply();
    }
}
