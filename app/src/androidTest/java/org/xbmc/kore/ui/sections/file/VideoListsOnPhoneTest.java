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
package org.xbmc.kore.ui.sections.file;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.viewpager2.widget.ViewPager2;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xbmc.kore.OnPhone;
import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.player.PlayTarget;
import org.xbmc.kore.provider.MediaDatabase;
import org.xbmc.kore.service.library.LibrarySyncService;
import org.xbmc.kore.ui.sections.audio.MusicActivity;
import org.xbmc.kore.ui.sections.musicvideos.MusicVideosActivity;
import org.xbmc.kore.ui.sections.settings.SettingsActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * Lists of videos: the wide view standing and lying, what's not in the library, and songs under every artist. Run by
 * .github/workflows/player.yml
 */
@RunWith(AndroidJUnit4.class)
public class VideoListsOnPhoneTest extends OnPhone {
    private SharedPreferences settings() {
        return PreferenceManager.getDefaultSharedPreferences(app);
    }

    @Before
    public void aKodi() throws Exception {
        connect();
    }

    @After
    public void asItWas() throws Exception {
        shell("settings put system user_rotation 0");
        shell("wm size reset");
        settings().edit().remove("pref_videos_wide").remove("pref_videos_wide_three").remove(Settings.KEY_PREF_FILE_SORT)
                  .remove(Settings.KEY_PREF_EVERY_ARTIST).remove("pref_music_sort_music_videos").remove(Settings.KEY_PREF_FOLDER_CACHE)
                  .remove(Settings.KEY_PREF_BAND_NAMES_SIZE).remove(Settings.KEY_PREF_BAND_NAMES_COLOR).commit();
        closeAll();
    }

    @Test
    public void wideAndUnderEveryArtist() throws Exception {
        // As tall as the phones that have room for three
        shell("wm size 1080x2520");
        open(FileActivity.class);
        tapRow("Duets");
        until("the duets", () -> row("Mara - Until Silence.mp4") != null);
        assertEquals("marked", View.VISIBLE, (int) onMain(() -> row("Mara - Until Silence.mp4").findViewById(R.id.mark).getVisibility()));
        SystemClock.sleep(1000);
        take("normal");

        // Wide, standing: each as wide as the screen
        menu(R.string.view_wide);
        until("wide", () -> pictures().size() > 0 && pictures().get(0).getWidth() > 900);
        View first = onMain(() -> pictures().get(0));
        assertEquals("16:9", first.getWidth() * 9f / 16, first.getHeight(), 2);
        assertEquals("folders, too", first.getWidth(), (int) onMain(() -> row("A folder").findViewById(R.id.art).getWidth()));
        assertTrue("not the way back", onMain(() -> row("..") == null || row("..").getHeight() < 400));
        SystemClock.sleep(1500);
        take("wide");

        shell("settings put system user_rotation 1");
        until("it lies", () -> lies() && inARow() == 2);
        SystemClock.sleep(1500);
        take("wide lying");
        menu(R.string.view_wide_three);
        until("three", () -> inARow() == 3);
        SystemClock.sleep(1500);
        take("three");

        // By artist, and a song under each of them
        settings().edit().putBoolean(Settings.KEY_PREF_EVERY_ARTIST, true).putString(Settings.KEY_PREF_FILE_SORT, FileListView.SORT_ARTIST).commit();
        closeAll();
        shell("settings put system user_rotation 0");
        open(FileActivity.class);
        until("it stands again", () -> !lies());
        tapRow("Duets");
        until("by artist", () -> pictures().size() > 0);
        shell("settings put system user_rotation 1");
        until("by artist, lying", () -> lies() && pictures().size() > 0);
        // To the videos, below the folders
        onMain(() -> { list().scrollToPosition(4); return null; });
        until("Mara's three in one row", () -> inARow() == 3);
        SystemClock.sleep(1500);
        take("by artist lying");
        shell("settings put system user_rotation 0");
        until("it stands", () -> !lies() && inARow() == 1);
        menu(R.string.view_normal);
        until("normal again", () -> pictures().size() > 6 && pictures().get(0).getWidth() < 400);
        SystemClock.sleep(1000);
        take("by artist");
        List<String> titles = onMain(this::titles);
        // Mara's own, with Dora, and as Violet's guest; Dora's; Violet's two. The pepper stays with the salt
        assertEquals(2, java.util.Collections.frequency(titles, "Violet - Paradise (feat. Mara).mp4"));
        assertEquals(2, java.util.Collections.frequency(titles, "Mara & Dora - Walking With the Angels of a Rather Long Title.mp4"));
        assertEquals(1, java.util.Collections.frequency(titles, "Salt & Pepper - The Boxer.mp4"));
        assertEquals(1, java.util.Collections.frequency(titles, "Mara - Until Silence.mp4"));
    }

    /** What the library knows about their pictures, and which of them are too much for the hardware of the phone */
    @Test
    public void markedAsWhatTheyAre() throws Exception {
        tellKodi("VideoLibrary.Scan", "{\"directory\":\"/sizes/\"}");
        tellKodi("VideoLibrary.Scan", "{\"directory\":\"/singles/\"}");
        PlayTarget.set(app, false);
        try {
            open(FileActivity.class);
            tapRow("Sizes");
            until("the videos", () -> row("Big") != null && row("Unusual") != null);
            assertEquals("4K HDR", videoMark("Big"));
            assertEquals("without its black bars", "4K", videoMark("Odd"));
            assertEquals("", videoMark("Small"));
            assertEquals("", videoMark("Unusual"));
            int usual = onMain(() -> tint("Odd"));
            SystemClock.sleep(1000);
            take("marks");

            // From now on they'd play here. The emulated phone has no hardware for AV1
            onMain(() -> { PlayTarget.set(app, true); return null; });
            until("a warning", () -> tint("Odd") == app.getColor(R.color.player_software));
            assertTrue(usual != app.getColor(R.color.player_software));
            assertEquals("4K", videoMark("Odd"));
            assertEquals("AV1", videoMark("Unusual"));
            assertEquals("", videoMark("Small"));
            assertEquals("a DVD is no trouble", "", videoMark("Disc"));
            assertTrue(onMain(() -> String.valueOf(row("Odd").findViewById(R.id.video_mark).getContentDescription()).contains(app.getString(R.string.video_here_software))));
            SystemClock.sleep(1000);
            take("marks for here");
            // In words, too
            menuOf("Odd");
            tap(app.getString(R.string.menu_file_details));
            node(app.getString(R.string.video_here_software));
            SystemClock.sleep(500);
            take("marks in words");
            tap(app.getString(R.string.close));
            menu(R.string.view_wide);
            until("wide", () -> pictures().size() > 0 && pictures().get(0).getWidth() > 900);
            SystemClock.sleep(1500);
            take("marks wide");
            onMain(() -> { PlayTarget.set(app, false); return null; });
            until("nothing to worry about", () -> row("Big") != null && tint("Big") == usual);
            closeAll();

            // The same from the phone's own copy of the library
            settings().edit().remove("pref_videos_wide").commit();
            musicVideos("Big");
            assertEquals("4K HDR", videoMark("Big"));
            take("marks in Music videos");
        } finally {
            PlayTarget.set(app, false);
        }
    }

    private String videoMark(String title) throws Exception {
        return onMain(() -> {
            android.widget.TextView m = row(title).findViewById(R.id.video_mark);
            return m.getVisibility() == View.VISIBLE ? m.getText().toString() : "";
        });
    }

    /** On the main thread */
    private int tint(String title) {
        android.content.res.ColorStateList t = row(title).findViewById(R.id.video_mark).getBackgroundTintList();
        return t == null ? 0 : t.getDefaultColor();
    }

    /** The phone's copy of the library, as version 1.5 made it */
    @Test
    public void anOlderLibrary() {
        try (android.database.sqlite.SQLiteDatabase db = android.database.sqlite.SQLiteDatabase.create(null);
             MediaDatabase now = new MediaDatabase(app)) {
            now.onCreate(db);
            String[] tables = {MediaDatabase.Tables.MOVIES, MediaDatabase.Tables.EPISODES, MediaDatabase.Tables.MUSIC_VIDEOS};
            for (String table : tables) db.execSQL("ALTER TABLE " + table + " DROP COLUMN video_hdr");
            now.onUpgrade(db, 14, 15);
            for (String table : tables) db.rawQuery("SELECT video_width, video_height, video_codec, video_hdr FROM " + table, null).close();
        }
    }

    /** Switched in the settings, it shows as soon as one is back */
    @Test
    public void everyArtistRightAway() throws Exception {
        settings().edit().putString(Settings.KEY_PREF_FILE_SORT, FileListView.SORT_ARTIST).putString(Settings.KEY_PREF_FOLDER_CACHE, Settings.FOLDER_CACHE_MANUAL).commit();
        open(FileActivity.class);
        tapRow("Duets");
        until("by artist", () -> row("Mara - Until Silence.mp4") != null);
        int before = onMain(() -> list().getAdapter().getItemCount());
        inTheSettings(() -> settings().edit().putBoolean(Settings.KEY_PREF_EVERY_ARTIST, true).commit());
        until("back", () -> resumed() instanceof FileActivity);
        until("more of them", () -> list().getAdapter().getItemCount() == before + 2);
        closeAll();

        // The Music section has a list of its own
        tellKodi("VideoLibrary.Scan", "{\"directory\":\"/singles/\"}");
        settings().edit().putString("pref_music_sort_music_videos", "artist").putBoolean(Settings.KEY_PREF_EVERY_ARTIST, false).commit();
        musicVideos();
        int fewer = onMain(() -> list().getAdapter().getItemCount());
        inTheSettings(() -> settings().edit().putBoolean(Settings.KEY_PREF_EVERY_ARTIST, true).commit());
        until("back in Music", () -> resumed() instanceof MusicActivity);
        until("more of those, too", () -> list().getAdapter().getItemCount() > fewer);
        inTheSettings(() -> settings().edit().putBoolean(Settings.KEY_PREF_EVERY_ARTIST, false).commit());
        until("as before", () -> resumed() instanceof MusicActivity && list().getAdapter().getItemCount() == fewer);
    }

    /** A video saved from a browser, say: it's in the folder without refreshing that, also for those who only do it by hand */
    @Test
    public void savedFromElsewhere() throws Exception {
        settings().edit().putString(Settings.KEY_PREF_FOLDER_CACHE, Settings.FOLDER_CACHE_MANUAL).commit();
        open(FileActivity.class);
        tapRow("Saved ones");
        until("as it was", () -> row("Zoo - Last.mp4") != null && row("First New") == null);
        tellKodi("Test.Save", "{\"file\":\"/saved/Hall - First New.mp4\"}");
        until("the new one, by itself", () -> row("First New") != null);
        SystemClock.sleep(500);
        take("saved from elsewhere");

        // Saved while another folder is open: there when one comes back
        tap("..");
        until("the folders", () -> row("Saved ones") != null);
        tellKodi("Test.Save", "{\"file\":\"/saved/Hall - Second New.mp4\"}");
        SystemClock.sleep(6000);
        tapRow("Saved ones");
        until("the second one", () -> row("Second New") != null);

        // And while the app isn't there at all
        closeAll();
        tellKodi("Test.Save", "{\"file\":\"/saved/Hall - Third New.mp4\"}");
        open(FileActivity.class);
        tapRow("Saved ones");
        until("the third one", () -> row("Third New") != null);
        assertEquals("all of them once", 6, (int) onMain(() -> list().getAdapter().getItemCount()));
    }

    /** Bigger band names in another colour: the list follows while they're chosen */
    @Test
    public void bandNamesLook() throws Exception {
        open(FileActivity.class);
        tapRow("Duets");
        until("the duets", () -> row("Mara - Until Silence.mp4") != null);
        // Only offered where there are some
        assertTrue("no names, nothing to choose", onMain(() -> !((androidx.appcompat.widget.Toolbar) find(resumed().getWindow().getDecorView(),
                v -> v instanceof androidx.appcompat.widget.Toolbar)).getMenu().findItem(R.id.action_band_look).isVisible()));
        closeAll();
        settings().edit().putString(Settings.KEY_PREF_FILE_SORT, FileListView.SORT_ARTIST).commit();
        open(FileActivity.class);
        tapRow("Duets");
        until("by artist", () -> nameHeight() > 0);
        SystemClock.sleep(1000);
        take("band names as always");
        int before = onMain(this::nameHeight);
        assertEquals("as high as always", app.getResources().getDimensionPixelSize(R.dimen.band_header_height), before);
        tapDescribed("More options");
        tap(app.getString(R.string.action_band_look));
        until("the sheet", () -> sheet() != null && sheet().isShown());
        SystemClock.sleep(600);
        take("band names sheet");
        tapDescribed(app.getString(R.string.color_orange));
        onMain(() -> { ((com.google.android.material.slider.Slider) sheet().findViewById(R.id.band_look_size)).setValue(28); return null; });
        until("more room for them", () -> nameHeight() > before);
        SystemClock.sleep(600);
        take("band names big and orange");
        assertTrue("orange behind the sheet", orange() > 200);
        tapDescribed(app.getString(R.string.band_look_color_own));
        onMain(() -> { ((com.google.android.material.slider.Slider) sheet().findViewById(R.id.band_look_hue)).setValue(300); return null; });
        SystemClock.sleep(600);
        take("band names in an own colour");
        // Turned, it's still there
        shell("settings put system user_rotation 1");
        until("it lies", () -> lies() && sheet() != null && sheet().isShown());
        SystemClock.sleep(1000);
        take("band names sheet lying");
        shell("settings put system user_rotation 0");
        until("it stands", () -> !lies() && sheet() != null && sheet().isShown());
        tap(app.getString(R.string.band_look_reset));
        until("as before", () -> nameHeight() == before);
        shell("input keyevent 4");
        until("closed", () -> sheet() == null);

        // In the settings, with a sample instead of a list
        settings().edit().putInt(Settings.KEY_PREF_BAND_NAMES_SIZE, 22).putInt(Settings.KEY_PREF_BAND_NAMES_COLOR, 0xFF43A047).commit();
        until("changed from elsewhere", () -> nameHeight() > before);
        closeAll();
        open(SettingsActivity.class);
        String title = app.getString(R.string.pref_band_look_title);
        RecyclerView settings = onMain(() -> (RecyclerView) find(resumed().getWindow().getDecorView(), v -> v instanceof RecyclerView));
        for (int i = 0; i < 60 && onMain(() -> text(title) == null); i++) {
            onMain(() -> { settings.scrollBy(0, 400); return null; });
            SystemClock.sleep(100);
        }
        onMain(() -> { settings.scrollBy(0, 200); return null; });
        SystemClock.sleep(300);
        take("band names in the settings");
        tap(title);
        until("the sheet there", () -> sheet() != null && sheet().isShown());
        SystemClock.sleep(600);
        take("band names sheet in the settings");
    }

    /** How much room the first band name in the list has, 0 without one */
    private int nameHeight() {
        RecyclerView list = list();
        for (int i = 0; i < list.getChildCount(); i++) {
            int height = list.getLayoutManager().getTopDecorationHeight(list.getChildAt(i));
            if (height > 0) return height;
        }
        return 0;
    }

    private View sheet() {
        androidx.fragment.app.Fragment f = ((androidx.fragment.app.FragmentActivity) resumed()).getSupportFragmentManager().findFragmentByTag("band_look");
        return f == null ? null : f.getView();
    }

    /** How many orange dots there are above the sheet, light or dark ones */
    private int orange() {
        android.graphics.Bitmap all = fingers.takeScreenshot().copy(android.graphics.Bitmap.Config.ARGB_8888, false);
        int dots = 0;
        float[] hsv = new float[3];
        for (int y = 0; y < all.getHeight() * 0.48f; y++) {
            for (int x = 0; x < all.getWidth(); x++) {
                android.graphics.Color.colorToHSV(all.getPixel(x, y), hsv);
                if (hsv[0] > 25 && hsv[0] < 42 && hsv[1] > 0.8f && hsv[2] > 0.5f) dots++;
            }
        }
        return dots;
    }

    /** Hundreds of videos: turned quickly, at the same place, and Kodi isn't asked for all of them again */
    @Test
    public void aLongOneTurns() throws Exception {
        tellKodi("VideoLibrary.Scan", "{\"directory\":\"/many/\"}");
        settings().edit().putBoolean("pref_videos_wide", true).putString(Settings.KEY_PREF_FILE_SORT, FileListView.SORT_ARTIST)
                  .putBoolean(Settings.KEY_PREF_EVERY_ARTIST, true).commit();
        open(FileActivity.class);
        tapRow("Many");
        until("all of them", () -> list().getAdapter().getItemCount() > 500
                && !((androidx.swiperefreshlayout.widget.SwipeRefreshLayout) shown(R.id.swipe_refresh_layout)).isRefreshing());
        for (int i = 1; i <= 30; i++) {
            final int to = i * 7;
            onMain(() -> { list().scrollToPosition(to); return null; });
            SystemClock.sleep(200);
        }
        int asked = askedFor("/many/");
        String top = onMain(this::top);
        long start = SystemClock.uptimeMillis();
        shell("settings put system user_rotation 1");
        until("it lies", () -> lies() && list().getAdapter().getItemCount() > 500 && list().getChildCount() > 1);
        Log.i("VideoLists", "turned within " + (SystemClock.uptimeMillis() - start) + " ms");
        assertTrue("not a matter of seconds", SystemClock.uptimeMillis() - start < 5000);
        SystemClock.sleep(1000);
        List<String> shown = onMain(this::titles);
        assertTrue(top + " is still there: " + shown, shown.contains(top));
        assertEquals("Kodi was asked once", asked, askedFor("/many/"));

        // In the background others need the memory more
        int before = HostManager.picturesTake();
        shell("input keyevent 3");
        until("fewer pictures", () -> HostManager.picturesTake() <= 16 * 1024 * 1024);
        Log.i("VideoLists", "pictures: " + before / 1024 + " kB, then " + HostManager.picturesTake() / 1024 + " kB");
    }

    /** The video at the top of the list */
    private String top() {
        RecyclerView list = list();
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            if (row.getTop() >= 0) return ((TextView) row.findViewById(R.id.title)).getText().toString();
        }
        return null;
    }

    private int askedFor(String folder) throws Exception {
        java.util.Scanner all = new java.util.Scanner(new java.net.URL("http://10.0.2.2:8080/asked").openStream(), "UTF-8").useDelimiter("\\A");
        return all.next().split("\"directory\": \"" + folder + "\", \"media\"", -1).length - 1;
    }

    private void inTheSettings(Runnable change) throws Exception {
        app.startActivity(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        until("the settings", () -> resumed() instanceof SettingsActivity);
        change.run();
        onMain(() -> { resumed().finish(); return null; });
    }

    /** The Music section's list, from the phone's copy of the library */
    private void musicVideos() throws Exception {
        musicVideos("Until Silence");
    }

    /** @param first One that's among the first of them */
    private void musicVideos(String first) throws Exception {
        open(MusicActivity.class);
        app.startService(new Intent(app, LibrarySyncService.class).putExtra(LibrarySyncService.SYNC_ALL_MUSIC_VIDEOS, true));
        onMain(() -> { ((ViewPager2) find(resumed().getWindow().getDecorView(), v -> v instanceof ViewPager2)).setCurrentItem(4, false); return null; });
        until("the phone's", () -> text(first) != null);
        SystemClock.sleep(1500);
    }

    /** Taps a row, wherever in the list */
    private void tapRow(String title) throws Exception {
        until("the list", () -> list() != null && list().getAdapter() != null && list().getAdapter().getItemCount() > 0);
        for (int i = 0; i < 30 && onMain(() -> row(title) == null); i++) {
            onMain(() -> { list().scrollBy(0, 300); return null; });
            SystemClock.sleep(100);
        }
        tap(title);
    }

    @Test
    public void musicVideosToo() throws Exception {
        tellKodi("VideoLibrary.Scan", "{\"directory\":\"/singles/\"}");

        // The section with Kodi's own views of them
        settings().edit().putString("pref_music_sort_music_videos", "artist").putString(Settings.KEY_PREF_FILE_SORT, FileListView.SORT_ARTIST)
                  .putBoolean(Settings.KEY_PREF_EVERY_ARTIST, true).commit();
        open(MusicVideosActivity.class);
        until("Kodi's", () -> row("Until Silence") != null);
        assertEquals("in the library", View.GONE, (int) onMain(() -> row("Until Silence").findViewById(R.id.mark).getVisibility()));
        SystemClock.sleep(1000);
        take("music videos section");
        int listed = onMain(() -> list().getAdapter().getItemCount());
        closeAll();

        musicVideos();
        take("music videos by artist");
        assertEquals("the same as Kodi's", listed, (int) onMain(() -> list().getAdapter().getItemCount()));
        menu(R.string.view_wide);
        until("wide, too", () -> pictures().get(0).getWidth() > 900);
        SystemClock.sleep(1500);
        take("music videos wide");
    }

    private boolean lies() {
        return resumed().getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private void menu(int what) {
        tapDescribed("More options");
        tap(app.getString(R.string.action_video_view));
        tap(app.getString(what));
    }

    private RecyclerView list() {
        return (RecyclerView) find(resumed().getWindow().getDecorView(), v -> v.getId() == R.id.list);
    }

    /** The videos' pictures in the list, from the top; not the folders' */
    private List<View> pictures() {
        List<View> found = new ArrayList<>();
        for (View v : all(R.id.art, resumed().getWindow().getDecorView(), new ArrayList<>())) {
            View row = (View) v.getParent();
            CharSequence title = ((TextView) row.findViewById(R.id.title)).getText();
            if (!"..".contentEquals(title) && !"A folder".contentEquals(title)) found.add(v);
        }
        return found;
    }

    private int inARow() {
        List<View> pictures = pictures();
        int top = -1, most = 0, now = 0;
        for (View v : pictures) {
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            now = at[1] == top ? now + 1 : 1;
            top = at[1];
            most = Math.max(most, now);
        }
        return most;
    }

    private List<String> titles() {
        List<String> titles = new ArrayList<>();
        for (View v : all(R.id.title, resumed().getWindow().getDecorView(), new ArrayList<>())) titles.add(((TextView) v).getText().toString());
        return titles;
    }

    private static List<View> all(int id, View from, List<View> found) {
        if (!from.isShown()) return found;
        if (from.getId() == id && ((View) from.getParent()).findViewById(R.id.list_context_menu) != null) found.add(from);
        if (from instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) from).getChildCount(); i++) all(id, ((ViewGroup) from).getChildAt(i), found);
        return found;
    }
}
