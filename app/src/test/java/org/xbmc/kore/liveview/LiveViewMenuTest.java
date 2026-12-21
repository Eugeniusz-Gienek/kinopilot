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
package org.xbmc.kore.liveview;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.xbmc.kore.Settings;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Live view among the side menu's ticked entries */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class LiveViewMenuTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().clear().commit();
        context.getSharedPreferences("live_view", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private Set<String> entries(int hostId) {
        return prefs.getStringSet(Settings.getNavDrawerItemsPrefKey(hostId), null);
    }

    @Test
    public void addedOnceToAMenuSetUpBeforeIt() {
        prefs.edit().putStringSet(Settings.getNavDrawerItemsPrefKey(1), new HashSet<>(Arrays.asList("2", "4")))
             .commit();
        LiveView.offerInMenu(context, 1);
        assertTrue(entries(1).contains(LiveView.MENU_ID));
        assertTrue(entries(1).contains("2"));

        // Unticked afterwards: stays so
        prefs.edit().putStringSet(Settings.getNavDrawerItemsPrefKey(1), new HashSet<>(Arrays.asList("2", "4")))
             .commit();
        LiveView.offerInMenu(context, 1);
        assertFalse(entries(1).contains(LiveView.MENU_ID));
    }

    @Test
    public void shownWhenTickedAndKodiSharesItsScreen() {
        assertFalse(LiveView.inMenu(context, 2)); // never seen sharing
        LiveView.setSeen(context, 2, true);
        assertTrue(LiveView.inMenu(context, 2)); // nothing set up: all entries ticked
        prefs.edit().putStringSet(Settings.getNavDrawerItemsPrefKey(2), new HashSet<>(Arrays.asList("2")))
             .commit();
        assertFalse(LiveView.inMenu(context, 2)); // offered already, then unticked
    }
}
