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
package org.xbmc.kore.ui.sections.playlists;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xbmc.kore.OnPhone;
import org.xbmc.kore.R;
import org.xbmc.kore.ui.sections.file.FileActivity;

import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Playlists with videos that Kodi's library doesn't have, the way one gets there: from Files, through the menus. Run by
 * .github/workflows/player.yml
 */
@RunWith(AndroidJUnit4.class)
public class PlaylistsOnPhoneTest extends OnPhone {
    private static final String EVENING = "Evening", GONE = "/gone/Band - Gone.mp4";

    @Before
    public void aKodi() throws Exception {
        connect();
    }

    @After
    public void closed() throws Exception {
        onMain(() -> {
            for (Stage s : new Stage[]{Stage.RESUMED, Stage.PAUSED, Stage.STOPPED})
                for (Activity a : new ArrayList<>(ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(s))) a.finish();
            return null;
        });
    }

    @Test
    public void anyVideoGoesOnAPlaylist() throws Exception {
        // One song that's not in the library, on a new playlist
        open(FileActivity.class);
        tap("Own songs");
        until("the songs", () -> row("Band - One.mp4") != null);
        menuOf("Band - One.mp4");
        tap(app.getString(R.string.menu_add_to_playlist));
        type(EVENING);
        tap(app.getString(android.R.string.ok));
        node(app.getString(R.string.playlist_choose_title, "Band - One.mp4"));
        take("the first playlist");
        tap(app.getString(R.string.edit_save));
        until("it's on it", () -> kept().equals(Collections.singletonList("/songs/Band - One.mp4")));
        take("added");

        // The whole folder at once
        menuOf("Band - Two.mp4");
        tap(app.getString(R.string.menu_select));
        until("selecting", () -> shown(R.id.selection_all) != null);
        onMain(() -> shown(R.id.selection_all).performClick());
        SystemClock.sleep(500);
        take("selected");
        onMain(() -> shown(R.id.selection_more).performClick());
        node(app.getString(R.string.menu_add_to_playlist));
        take("more for them");
        tap(app.getString(R.string.menu_add_to_playlist));
        tap(EVENING);
        take("many");
        tap(app.getString(R.string.edit_save));
        until("all are on it", () -> kept().size() == 5);
        until("done selecting", () -> shown(R.id.selection_all) == null);

        // One that the library has: a tag, as always
        onMain(() -> { resumed().onBackPressed(); return null; });
        tap("Clips");
        until("the clip", () -> row("Known") != null);
        menuOf("Known");
        tap(app.getString(R.string.menu_add_to_playlist));
        tap(EVENING);
        tap(app.getString(R.string.edit_save));
        until("tagged", () -> tagsOf(7).equals(Arrays.asList("Live", "Playlist: Evening")));
        assertEquals("only the tag", 5, kept().size());

        // Both on one playlist, and one that Kodi can't find
        PlaylistFiles.add(app, Collections.singletonList(GONE), Collections.singletonList(EVENING));
        open(PlaylistsActivity.class);
        until("the playlist", () -> text(EVENING) != null);
        String counts = app.getResources().getQuantityString(R.plurals.music_video_count, 1, 1) + " · " +
                        app.getResources().getQuantityString(R.plurals.video_file_count, 6, 6);
        until("what's on it", () -> text(counts) != null);
        take("playlists");
        tap(EVENING);
        until("all of it", () -> row("Known") != null && row("Band - Five.mp4") != null && row("Band - Gone.mp4") != null);
        assertTrue(onMain(() -> text(app.getString(R.string.playlist_file_missing)) != null));
        take("the playlist");

        // Off it again
        menuOf("Band - Gone.mp4");
        tap(app.getString(R.string.menu_remove_from_playlist));
        until("gone from it", () -> row("Band - Gone.mp4") == null && row("Band - One.mp4") != null);
        assertEquals(5, kept().size());

        // To Kodi's queue, all of it
        menuOf("Known");
        tap(app.getString(R.string.menu_select));
        until("selecting there", () -> shown(R.id.selection_all) != null);
        onMain(() -> shown(R.id.selection_all).performClick());
        onMain(() -> shown(R.id.selection_more).performClick());
        node(app.getString(R.string.menu_remove_from_playlist));
        take("more for a playlist's");
        tap(app.getString(R.string.queue_file));
        long end = SystemClock.uptimeMillis() + LONG_MS;
        while (asked("Playlist.Add").size() < 6 && SystemClock.uptimeMillis() < end) SystemClock.sleep(200);
        List<String> queued = new ArrayList<>();
        for (JsonNode p : asked("Playlist.Add")) queued.add(p.path("item").path("file").asText());
        Collections.sort(queued);
        assertEquals(Arrays.asList("/clips/Singer - Known.mkv", "/songs/Band - Five.mp4", "/songs/Band - Four.mp4", "/songs/Band - One.mp4",
                                   "/songs/Band - Three.mp4", "/songs/Band - Two.mp4"), queued);

        // Kodi has the songs in its library now: they get the tag, and nothing changes for the list
        ask("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"VideoLibrary.Scan\",\"params\":{\"directory\":\"/songs/\"}}");
        closed();
        open(PlaylistsActivity.class);
        until("the playlist again", () -> text(EVENING) != null);
        tap(EVENING);
        until("nothing left to remember", () -> kept().isEmpty());
        until("the same list", () -> row("Known") != null && row("Five") != null && row("One") != null);
        take("in the library now");
        closed();

        // Another name, then away with it
        open(PlaylistsActivity.class);
        String six = app.getResources().getQuantityString(R.plurals.music_video_count, 6, 6);
        until("six music videos", () -> text(six) != null);
        PlaylistFiles.add(app, Collections.singletonList(GONE), Collections.singletonList(EVENING));
        onMain(() -> shown(R.id.playlist_menu).performClick());
        tap(app.getString(R.string.playlist_rename));
        type("Night");
        tap(app.getString(android.R.string.ok));
        until("renamed", () -> text("Night") != null && text(EVENING) == null);
        assertEquals(Collections.singletonList(GONE), PlaylistFiles.of(app, "Night"));
        assertEquals(Arrays.asList("Live", "Playlist: Night"), tagsOf(7));
        onMain(() -> shown(R.id.playlist_menu).performClick());
        tap(app.getString(R.string.playlist_delete));
        node(app.getString(R.string.playlist_delete_message));
        take("delete");
        tap(app.getString(R.string.playlist_delete));
        until("deleted", () -> text("Night") == null && PlaylistFiles.names(app).isEmpty());
        assertEquals(Collections.singletonList("Live"), tagsOf(7));
    }

    // ---- What Kodi was asked and what's kept

    private List<String> kept() {
        return PlaylistFiles.of(app, EVENING);
    }

    private List<String> tagsOf(int id) {
        List<String> last = new ArrayList<>();
        for (JsonNode p : asked("VideoLibrary.SetMusicVideoDetails")) {
            if (p.path("musicvideoid").asInt() != id) continue;
            last.clear();
            for (JsonNode t : p.path("tag")) last.add(t.asText());
        }
        return last;
    }

    private List<JsonNode> asked(String method) {
        List<JsonNode> found = new ArrayList<>();
        Thread t = new Thread(() -> {
            try {
                for (JsonNode a : new ObjectMapper().readTree(new URL("http://10.0.2.2:8080/asked")))
                    if (method.equals(a.path("method").asText())) found.add(a.path("params"));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        t.start();
        try {
            t.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        return found;
    }

    private void ask(String json) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new URL("http://10.0.2.2:8080/jsonrpc").openConnection();
        c.setDoOutput(true);
        c.getOutputStream().write(json.getBytes("UTF-8"));
        assertEquals(200, c.getResponseCode());
        c.disconnect();
    }

    // ---- Looking and tapping

    private void open(Class<? extends Activity> what) {
        app.startActivity(new Intent(app, what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        until(what.getSimpleName(), () -> what.isInstance(resumed()));
    }

    private Activity resumed() {
        for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) return a;
        return null;
    }

    private interface Wanted {
        boolean is(View v);
    }

    private static View find(View from, Wanted wanted) {
        if (from == null || !from.isShown()) return null;
        if (wanted.is(from)) return from;
        if (!(from instanceof ViewGroup)) return null;
        for (int i = 0; i < ((ViewGroup) from).getChildCount(); i++) {
            View found = find(((ViewGroup) from).getChildAt(i), wanted);
            if (found != null) return found;
        }
        return null;
    }

    private View shown(int id) {
        return find(resumed().getWindow().getDecorView(), v -> v.getId() == id);
    }

    private View text(String is) {
        return find(resumed().getWindow().getDecorView(), v -> v instanceof TextView && is.contentEquals(((TextView) v).getText()));
    }

    /** The row in a list of files with this title */
    private View row(String title) {
        View v = find(resumed().getWindow().getDecorView(),
                      t -> t.getId() == R.id.title && title.contentEquals(((TextView) t).getText()));
        while (v != null && v.findViewById(R.id.list_context_menu) == null) v = (View) v.getParent();
        return v;
    }

    private void menuOf(String title) throws Exception {
        SystemClock.sleep(300);
        assertTrue(onMain(() -> row(title).findViewById(R.id.list_context_menu).performClick()));
    }

    /** Something with this text in whatever window is in front: menus and dialogs have their own */
    private AccessibilityNodeInfo node(String text) {
        long end = SystemClock.uptimeMillis() + LONG_MS;
        while (true) {
            AccessibilityNodeInfo root = fingers.getRootInActiveWindow();
            if (root != null)
                for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text))
                    if (n.getText() != null && text.contentEquals(n.getText())) return n;
            if (SystemClock.uptimeMillis() > end) {
                take("NOT there " + text.replaceAll("[^A-Za-z ]", ""));
                throw new AssertionError("Not on the screen: " + text);
            }
            SystemClock.sleep(100);
        }
    }

    private void tap(String text) {
        AccessibilityNodeInfo n = node(text);
        while (n != null && !n.isClickable()) n = n.getParent();
        assertTrue("can't tap " + text, n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        SystemClock.sleep(400);
    }

    private void type(String text) {
        long end = SystemClock.uptimeMillis() + LONG_MS;
        while (SystemClock.uptimeMillis() < end) {
            AccessibilityNodeInfo n = field(fingers.getRootInActiveWindow());
            if (n != null) {
                Bundle b = new Bundle();
                b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
                assertTrue(n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b));
                return;
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("Nowhere to type");
    }

    private static AccessibilityNodeInfo field(AccessibilityNodeInfo from) {
        if (from == null) return null;
        if (EditText.class.getName().contentEquals(from.getClassName())) return from;
        for (int i = 0; i < from.getChildCount(); i++) {
            AccessibilityNodeInfo found = field(from.getChild(i));
            if (found != null) return found;
        }
        return null;
    }
}
