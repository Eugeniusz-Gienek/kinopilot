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
package org.xbmc.kore.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class SettingsBackupTest {

    @Test
    public void hostKeys() {
        assertEquals(3, SettingsBackup.hostIdOf("pref_nav_drawer_items3"));
        assertEquals(12, SettingsBackup.hostIdOf("pref_remote_bar_items12"));
        assertEquals(2, SettingsBackup.hostIdOf("bookmarked2"));
        assertEquals(2, SettingsBackup.hostIdOf("name_2_plugin://plugin.video.youtube/"));
        assertEquals(5, SettingsBackup.hostIdOf("pending_5"));
        assertEquals(5, SettingsBackup.hostIdOf("files_5"));
        assertEquals("files_2", SettingsBackup.withHostId("files_5", 2));
        assertEquals(4, SettingsBackup.hostIdOf("pref_phone_audio_lip_trim_4"));
        assertEquals(7, SettingsBackup.hostIdOf("pref_phone_audio_ledger_7"));
        assertEquals("pref_phone_audio_along_shift_9", SettingsBackup.withHostId("pref_phone_audio_along_shift_2", 9));
        assertEquals(-1, SettingsBackup.hostIdOf("pref_phone_audio_buffer"));
        assertEquals(6, SettingsBackup.hostIdOf("pref_live_view_offered_6"));
        assertEquals(1, SettingsBackup.hostIdOf("1|smb://nas/Music videos/"));
        assertEquals(-1, SettingsBackup.hostIdOf("pref_theme_color"));
        assertEquals(-1, SettingsBackup.hostIdOf("pref_show_filter_music"));
        assertEquals(-1, SettingsBackup.hostIdOf("movies_sort_order"));

        assertEquals("pref_nav_drawer_items7", SettingsBackup.withHostId("pref_nav_drawer_items3", 7));
        assertEquals("name_7_plugin://x/", SettingsBackup.withHostId("name_2_plugin://x/", 7));
        assertEquals("7|/storage/a|b", SettingsBackup.withHostId("1|/storage/a|b", 7));
        assertEquals("pref_theme_color", SettingsBackup.withHostId("pref_theme_color", 7));
    }

    @Test
    public void settingsMoveToTheNewHostIds() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("pref_theme_color", "green");
        values.put("pref_nav_drawer_items1", new HashSet<>(Arrays.asList("6", "11")));
        values.put("bookmarked4", new HashSet<>(Collections.singletonList("plugin.video.x")));
        values.put("pending_9", new HashSet<>(Collections.singletonList("Kitchen")));
        Map<Integer, Integer> hostIds = new HashMap<>();
        hostIds.put(1, 3);
        hostIds.put(4, 4);

        Map<String, Object> moved = SettingsBackup.moveToHosts(values, hostIds);
        assertEquals("green", moved.get("pref_theme_color"));
        assertEquals(new HashSet<>(Arrays.asList("6", "11")), moved.get("pref_nav_drawer_items3"));
        assertTrue(moved.containsKey("bookmarked4"));
        assertFalse(moved.containsKey("pref_nav_drawer_items1"));
        // Host 9 isn't in the file any more
        assertFalse(moved.containsKey("pending_9"));
        assertEquals(3, moved.size());
    }

    @Test
    public void currentHostStaysOnThePhone() {
        Map<String, Object> values = new HashMap<>();
        values.put("current_host_id", 3);
        values.put("pref_local_folders", "content://com.android.externalstorage.documents/tree/primary%3AMusic");
        values.put("pref_keep_screen_on", true);
        Map<String, Object> exported = SettingsBackup.withoutDeviceOnly(values);
        assertFalse(exported.containsKey("current_host_id"));
        assertFalse(exported.containsKey("pref_local_folders"));
        assertTrue(exported.containsKey("pref_keep_screen_on"));
    }

    @Test
    public void typesSurviveTheRoundTrip() throws Exception {
        Map<String, Object> values = new HashMap<>();
        values.put("a_boolean", true);
        values.put("an_int", 42);
        values.put("a_long", 1L << 40);
        values.put("a_float", 1.5f);
        values.put("a_string", "Symfoniczny \"metal\"");
        values.put("a_set", new HashSet<>(Arrays.asList("1", "2", "13")));

        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(SettingsBackup.typedToJson(values));
        Map<String, Object> back = SettingsBackup.typedFromJson(mapper.readTree(json));
        assertEquals(values, back);
        assertTrue(back.get("an_int") instanceof Integer);
        assertTrue(back.get("a_long") instanceof Long);
        assertTrue(back.get("a_float") instanceof Float);
    }

    @Test
    public void unknownTypesAreSkipped() throws Exception {
        String json = "{\"x\":{\"type\":\"colour\",\"value\":\"#fff\"},\"y\":{\"type\":\"int\",\"value\":\"7\"}," +
                      "\"z\":{\"type\":\"boolean\",\"value\":false}}";
        Map<String, Object> back = SettingsBackup.typedFromJson(new ObjectMapper().readTree(json));
        assertEquals(Collections.singletonMap("z", false), back);
    }

    @Test
    public void importReplacesAppSettingsAndImportedHostsOnly() {
        Context context = ApplicationProvider.getApplicationContext();
        SharedPreferences prefs = context.getSharedPreferences("backup_test", Context.MODE_PRIVATE);
        prefs.edit().clear()
             .putString("pref_theme_color", "kore")
             .putBoolean("pref_keep_screen_on", true)          // not in the file: back to the default
             .putInt("current_host_id", 8)                       // this phone's own
             .putStringSet("pref_nav_drawer_items3", new HashSet<>(Collections.singletonList("1")))
             .putStringSet("bookmarked3", new HashSet<>(Collections.singletonList("old")))  // host 3 is imported
             .putStringSet("bookmarked8", new HashSet<>(Collections.singletonList("other"))) // host 8 isn't
             .commit();

        Map<String, Object> values = new HashMap<>();
        values.put("pref_theme_color", "green");
        values.put("pref_nav_drawer_items3", new HashSet<>(Arrays.asList("6", "11")));
        SettingsBackup.write(prefs, values, Collections.singleton(3));

        assertEquals("green", prefs.getString("pref_theme_color", null));
        assertFalse(prefs.contains("pref_keep_screen_on"));
        assertEquals(8, prefs.getInt("current_host_id", -1));
        assertEquals(new HashSet<>(Arrays.asList("6", "11")), prefs.getStringSet("pref_nav_drawer_items3", null));
        assertFalse(prefs.contains("bookmarked3"));
        assertTrue(prefs.contains("bookmarked8"));
    }
}
