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

import android.content.Context;

import androidx.preference.PreferenceManager;

/** The switches of the phone's player: those in the app's settings, and what's switched in the player itself */
final class PlayerSettings {
    private PlayerSettings() { }

    /** The screen runs in 4K for a 4K video in full screen */
    static final String IN_4K = "pref_player_4k";
    static final String CUT_BARS = "pref_player_cut_bars";
    /** The slider shows how loud it is where */
    static final String WAVE = "pref_player_wave";
    /** Says when the phone gets too hot */
    static final String HEAT = "pref_player_heat";
    /** The temperature stays on the screen when the buttons go */
    static final String HEAT_PINNED = "pref_player_heat_pinned";

    /** What isn't music at the beginning and the end is left out, if somebody has marked it */
    static final String CUTS = "pref_cuts";
    /** And SponsorBlock is asked for it. Whether YouTube may be, too, to find out which video it is */
    static final String SPONSORBLOCK = "pref_cuts_sponsorblock", CUTS_SEARCH = "pref_cuts_search";

    static boolean on(Context context, String what) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(what, !what.equals(HEAT_PINNED) && !what.equals(SPONSORBLOCK));
    }

    static void set(Context context, String what, boolean on) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(what, on).apply();
    }
}
