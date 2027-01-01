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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.media3.common.Player;
import androidx.preference.PreferenceManager;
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
import org.xbmc.kore.Settings;
import org.xbmc.kore.ui.sections.file.FileActivity;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * The phone's player with real videos, from something that answers like Kodi's web server (.github/player). It leaves
 * pictures of what it looked like. Run by .github/workflows/player.yml
 */
@RunWith(AndroidJUnit4.class)
public class PlayerOnPhoneTest extends OnPhone {
    private static final String WIDE = "/videos/Band - Wide.mp4", TALL = "/videos/Band - Tall.mp4", SONG = "/music/Band - Song.mp3";

    @Before
    public void aKodi() throws Exception {
        connect();
    }

    @After
    public void asItWas() throws Exception {
        shell("wm size reset");
        shell("wm density reset");
        shell("input keyevent 224");
        settings().edit().remove(PlayerActivity.PREF_LEAVING).commit();
        onMain(() -> {
            for (Stage s : new Stage[]{Stage.RESUMED, Stage.PAUSED, Stage.STOPPED})
                for (Activity a : new ArrayList<>(ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(s))) a.finish();
            return null;
        });
        SystemClock.sleep(1000);
    }

    // ---- What it should do

    @Test
    public void aVideoUprightAndInFullScreen() throws Exception {
        play(WIDE, TALL);
        until("it plays", () -> it().player() != null && it().player().isPlaying() && it().picture.isThere());
        assertFalse("music's buttons", onMain(() -> view().getUseController()));
        assertEquals(View.VISIBLE, seen(R.id.over_controls));
        SystemClock.sleep(1500);
        take("upright");

        press(R.id.over_settings);
        SystemClock.sleep(800);
        take("upright settings");
        onMain(() -> { controls().sheet.close(); return null; });

        press(R.id.over_full);
        until("it lies", () -> lies() && it().picture.isThere());
        SystemClock.sleep(1000);
        onMain(() -> { controls().show(true); return null; });
        take("full screen");
        // The test before this one had a video, too, and its decoder may be kept
        until("which decoder", () -> controls().roomy() && it().findViewById(R.id.over_decoder).isShown());
        assertEquals(View.VISIBLE, seen(R.id.over_fill));
        assertEquals(View.VISIBLE, seen(R.id.over_turn));

        press(R.id.over_settings);
        SystemClock.sleep(400);
        take("settings on the side");
        onMain(() -> { controls().sheet.open(controls().sheet::details); return null; });
        take("details");
        onMain(() -> { controls().sheet.open(controls().sheet::soundDelay); return null; });
        take("sound delay");
        onMain(() -> { controls().sheet.close(); return null; });

        // The clip has black bars of its own
        until("the bars are cut off", () -> it().picture.bars.now().any());
        onMain(() -> { controls().show(false); return null; });
        SystemClock.sleep(1500);
        take("without its black bars");

        // Two fingers: out to fill the screen, on to a free zoom, and back with the button
        pinch(300, 700);
        assertEquals(Zoom.Step.FILLS, onMain(() -> it().picture.zoom.step()));
        pinch(300, 800);
        assertEquals(Zoom.Step.FREE, onMain(() -> it().picture.zoom.step()));
        take("zoomed");
        onMain(() -> { it().picture.go(Zoom.Step.WHOLE); return null; });

        // A double tap on the right half, and holding
        long at = onMain(() -> it().player().getCurrentPosition());
        int[] size = size();
        tap(size[0] * 0.8f, size[1] * 0.5f);
        SystemClock.sleep(80);
        tap(size[0] * 0.8f, size[1] * 0.5f);
        until("it jumped ahead", () -> it().player().getCurrentPosition() > at + 10_000);
        long down = touch(MotionEvent.ACTION_DOWN, 0, size[0] * 0.5f, size[1] * 0.5f);
        until("twice as fast", () -> it().player().getPlaybackParameters().speed == 2);
        touch(MotionEvent.ACTION_UP, down, size[0] * 0.5f, size[1] * 0.5f);
        until("normal again", () -> it().player().getPlaybackParameters().speed == 1);

        // The next one is a tall one: it stands
        onMain(() -> { it().player().seekToNext(); return null; });
        until("the tall one stands", () -> !lies() && it().picture.isThere() && !it().picture.isWide() && it().player().isPlaying());
        SystemClock.sleep(1000);
        onMain(() -> { controls().show(true); return null; });
        take("a tall one");
        press(R.id.over_full);
        until("the details are back", () -> it().findViewById(R.id.player_details).isShown());
        SystemClock.sleep(500);
        int[] now = size();
        assertEquals("16:9", now[0] * 9 / 16, now[1]);
        take("a tall one with details");
    }

    @Test
    public void leavingFullScreenStandsUp() throws Exception {
        play(WIDE);
        until("it plays", () -> it().player() != null && it().player().isPlaying() && it().picture.isThere());
        press(R.id.over_full);
        until("it lies", this::lies);
        SystemClock.sleep(800);
        press(R.id.over_turn);
        until("it stands in full screen", () -> !lies() && !it().findViewById(R.id.player_details).isShown());
        SystemClock.sleep(800);
        onMain(() -> { controls().show(true); return null; });
        take("a wide one standing");
        assertTrue("the time can be read", onMain(() -> ((android.widget.TextView) it().findViewById(R.id.over_time)).getTextSize()
                                                        > 12 * it().getResources().getDisplayMetrics().density));
        press(R.id.over_turn);
        until("it lies again", this::lies);
        press(R.id.over_full);
        until("upright with details", () -> !lies() && it().findViewById(R.id.player_details).isShown());
        assertTrue(onMain(() -> it().player().isPlaying()));
        SystemClock.sleep(800);
        int[] now = size();
        assertEquals("16:9", now[0] * 9 / 16, now[1]);
    }

    @Test
    public void theSmallWindow() throws Exception {
        play(WIDE);
        until("it plays", () -> it().player() != null && it().player().isPlaying() && it().picture.isThere());
        PlayerActivity a = onMain(this::it);
        press(R.id.over_full);
        until("it lies", this::lies);
        SystemClock.sleep(1000);
        // Dragged down, as a finger does it
        int[] size = size();
        long down = touch(MotionEvent.ACTION_DOWN, 0, size[0] * 0.5f, size[1] * 0.3f);
        for (int n = 1; n <= 10; n++) {
            SystemClock.sleep(16);
            touch(MotionEvent.ACTION_MOVE, down, size[0] * 0.5f, size[1] * (0.3f + n * 0.05f));
        }
        touch(MotionEvent.ACTION_UP, down, size[0] * 0.5f, size[1] * 0.8f);
        until("the small window", a::isInPictureInPictureMode);
        SystemClock.sleep(2000);
        take("small window");
        assertTrue("it plays on", onMain(() -> a.player().isPlaying()));
        assertEquals(View.GONE, (int) onMain(() -> a.findViewById(R.id.player_over).getVisibility()));
        app.startActivity(new Intent(app, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        until("it's back", () -> !a.isInPictureInPictureMode() && a.findViewById(R.id.player_over).isShown());
        SystemClock.sleep(1500);
        onMain(() -> { controls().show(true); return null; });
        take("back from the small window");
        assertTrue(onMain(() -> a.player().isPlaying()));
    }

    /** To another app: as set, with and without a small window */
    @Test
    public void toAnotherApp() throws Exception {
        String kinopilot = app.getPackageName();
        // Without one (switched off in the phone's settings here): a pause at first, the sound when that's set
        shell("appops set " + kinopilot + " PICTURE_IN_PICTURE ignore");
        try {
            assertEquals("paused", false, goneAndBack(null, false));
            assertEquals("its sound", true, goneAndBack(PlayerActivity.LEAVING_SMALL_SOUND, false));
            // Chosen for the locked screen when that was a setting of its own
            settings().edit().putString("pref_player_screen_lock", "sound").commit();
            assertEquals("as chosen before", true, goneAndBack(null, false));
            assertEquals(PlayerActivity.LEAVING_SMALL_SOUND, settings().getString(PlayerActivity.PREF_LEAVING, null));
        } finally {
            shell("appops set " + kinopilot + " PICTURE_IN_PICTURE allow");
        }
        // With one
        assertEquals("small", true, goneAndBack(null, true));
        assertEquals("small, too", true, goneAndBack(PlayerActivity.LEAVING_SMALL_SOUND, true));
        assertEquals("only its sound", true, goneAndBack(PlayerActivity.LEAVING_SOUND, false));
    }

    private android.content.SharedPreferences settings() {
        return androidx.preference.PreferenceManager.getDefaultSharedPreferences(app);
    }

    /** With the screen off, too */
    @Test
    public void theScreenOff() throws Exception {
        assertEquals("paused", false, offAndOn(null));
        assertEquals("its sound", true, offAndOn(PlayerActivity.LEAVING_SMALL_SOUND));
        assertEquals("also without a small window", true, offAndOn(PlayerActivity.LEAVING_SOUND));
    }

    /** @return Whether the video went on while the screen was off */
    private boolean offAndOn(String setting) throws Exception {
        (setting == null ? settings().edit().remove(PlayerActivity.PREF_LEAVING) : settings().edit().putString(PlayerActivity.PREF_LEAVING, setting)).commit();
        play(WIDE);
        until("it plays", () -> it().player() != null && it().player().isPlaying() && it().picture.isThere());
        SystemClock.sleep(1000);
        shell("input keyevent 223");
        SystemClock.sleep(4000);
        shell("input keyevent 224");
        shell("wm dismiss-keyguard");
        until("it's back", () -> it() != null && it().player() != null && it().player().getCurrentPosition() > 0);
        boolean plays = onMain(() -> it().player().isPlaying());
        long at = onMain(() -> it().player().getCurrentPosition());
        if (plays) assertTrue("all the time", at > 4000);
        onMain(() -> { it().finish(); return null; });
        until("closed", () -> it() == null);
        SystemClock.sleep(500);
        return plays;
    }

    /** @return Whether the video went on while the home screen was there */
    private boolean goneAndBack(String setting, boolean small) throws Exception {
        android.content.SharedPreferences.Editor e = settings().edit();
        (setting == null ? e.remove(PlayerActivity.PREF_LEAVING) : e.putString(PlayerActivity.PREF_LEAVING, setting)).commit();
        play(WIDE);
        until("it plays", () -> it().player() != null && it().player().isPlaying() && it().picture.isThere());
        SystemClock.sleep(1000);
        PlayerActivity a = onMain(this::it);
        shell("input keyevent 3");
        SystemClock.sleep(1500);
        long was = SystemClock.uptimeMillis();
        assertEquals("a small window with " + setting, small, onMain(a::isInPictureInPictureMode));
        take("gone with " + setting + (small ? ", small" : ""));
        SystemClock.sleep(3000);
        app.startActivity(new Intent(app, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        until("it's back", () -> it() != null && it().player() != null && !it().isInPictureInPictureMode() && it().player().getCurrentPosition() > 0);
        boolean plays = onMain(() -> it().player().isPlaying());
        long at = onMain(() -> it().player().getCurrentPosition());
        android.util.Log.i("Player", "gone with " + setting + ": plays " + plays + " at " + at + " after " + (SystemClock.uptimeMillis() - was));
        if (plays) assertTrue("all the time", at > 4000);
        onMain(() -> { it().finish(); return null; });
        until("closed", () -> it() == null);
        SystemClock.sleep(500);
        return plays;
    }

    /** As the screen's switch to 4K does it: twice as many pixels, and everything twice as big */
    @Test
    public void moreAndSmallerPixels() throws Exception {
        play(WIDE);
        until("it plays", () -> it().player() != null && it().player().isPlaying() && it().picture.isThere());
        press(R.id.over_full);
        until("it lies", this::lies);
        SystemClock.sleep(1000);
        onMain(() -> { controls().show(true); return null; });
        take("before more pixels");
        int density = onMain(() -> it().getResources().getConfiguration().densityDpi);
        Player before = onMain(() -> it().player());
        int[] size = size();
        shell("wm size " + Math.min(size[0], size[1]) * 2 + "x" + Math.max(size[0], size[1]) * 2);
        shell("wm density " + density * 2);
        until("made of more pixels", () -> it().getResources().getConfiguration().densityDpi == density * 2 && view().getWidth() >= size[0] * 2 * 0.9f);
        // At once: soon it's made again, see below
        assertTrue("it plays on", onMain(() -> it().player() != before || before.isPlaying()));
        SystemClock.sleep(600);
        onMain(() -> { controls().show(true); return null; });
        take("with more pixels");
        // This wasn't the screen's own 4K, so the player takes it for a change of the phone's settings, and starts over
        until("made again", () -> it().player() != null && it().player() != before && it().player().isPlaying());
        // Before the picture: until that's saved, they may have gone again
        until("its buttons are there at first", () -> it().findViewById(R.id.over_controls).isShown());
        SystemClock.sleep(500);
        take("made again");
        // Also when it comes back from somewhere else and has been playing all the time
        until("they go", () -> !it().findViewById(R.id.over_controls).isShown());
        tap(size()[0] * 0.5f, size()[1] * 0.3f);
        until("a tap brings them back", () -> it().findViewById(R.id.over_controls).isShown());
        take("made again and tapped");
    }

    /** The language from the app's settings, also after the phone has turned. And what's said when something's wrong */
    @Test
    public void inPolish() throws Exception {
        onMain(() -> PreferenceManager.getDefaultSharedPreferences(app).edit().putString(Settings.KEY_PREF_SELECTED_LANGUAGE, "pl").commit());
        play(WIDE);
        until("it plays", () -> it().player() != null && it().player().isPlaying() && it().picture.isThere());
        press(R.id.over_settings);
        SystemClock.sleep(500);
        take("po polsku upright");
        onMain(() -> { controls().sheet.close(); return null; });
        press(R.id.over_full);
        until("it lies", this::lies);
        SystemClock.sleep(1000);
        press(R.id.over_settings);
        assertEquals("Ustawienia", onMain(() -> ((android.widget.TextView) it().findViewById(R.id.over_sheet).findViewById(R.id.sheet_title)).getText().toString()));
        onMain(() -> { controls().sheet.open(controls().sheet::details); return null; });
        take("po polsku details");
        onMain(() -> { controls().sheet.close(); controls().showHeat(new Heat.Reading(47, 0)); return null; });
        take("too hot");
        onMain(() -> {
            controls().showHeat(new Heat.Reading(30, 0));
            controls().say(it().getString(R.string.player_no_sound, "DTS"));
            return null;
        });
        take("no decoder");
        onMain(() -> { controls().say((String) null); return null; });
        press(R.id.over_full);
        until("upright", () -> !lies());
        onMain(() -> { controls().say(it().getString(R.string.player_no_sound, "DTS")); return null; });
        take("no decoder upright");
    }

    @Test
    public void somethingThatIsNotThere() throws Exception {
        play("/videos/Band - Gone.mp4", WIDE);
        until("it says so", () -> it().hasProblem());
        take("a problem");
        assertEquals(View.VISIBLE, seen(R.id.player_problem_skip));
        assertTrue(onMain(() -> it().findViewById(R.id.player_problem_skip).performClick()));
        until("the next one plays", () -> it().player().isPlaying() && !it().hasProblem() && it().picture.isThere());
    }

    /** What the emulated phone has no decoder for, with the player's own. One after the other, as in a queue */
    @Test
    public void itsOwnDecoders() throws Exception {
        assertTrue("built in", Soft.THERE);
        play("/videos/Band - 444.mkv", "/videos/Band - DTS.mkv", "/videos/Band - Old.mkv", WIDE);
        until("a picture in 4:4:4", () -> it().player() != null && it().player().isPlaying() && it().player().getCurrentPosition() > 2000);
        assertEquals("FFmpeg h264", onMain(() -> Now.INSTANCE.videoDecoder));
        press(R.id.over_full);
        until("it lies", this::lies);
        SystemClock.sleep(1000);
        onMain(() -> { controls().sheet.open(controls().sheet::details); return null; });
        take("in software");
        onMain(() -> { controls().sheet.close(); it().player().seekToNextMediaItem(); return null; });

        until("DTS", () -> it().player().getCurrentMediaItemIndex() == 1 && it().player().isPlaying() && it().player().getCurrentPosition() > 2000);
        assertEquals("FFmpeg dca", onMain(() -> Now.INSTANCE.audioDecoder));
        assertFalse("nothing to complain about", onMain(() -> it().findViewById(R.id.over_banner).isShown()));
        assertFalse("the phone's decoder", onMain(() -> Now.INSTANCE.videoDecoder.startsWith(Soft.NAME)));
        // Only this video in software, because somebody wants it
        onMain(() -> { PlayerService.decodeOwn("video/avc", true); return null; });
        until("the other decoder", () -> "FFmpeg h264".equals(Now.INSTANCE.videoDecoder) && it().player().isPlaying());
        onMain(() -> { controls().sheet.open(controls().sheet::details); return null; });
        take("DTS and in software on demand");
        onMain(() -> { controls().sheet.close(); it().player().seekToNextMediaItem(); return null; });

        until("MPEG-2 and AC-3", () -> it().player().getCurrentMediaItemIndex() == 2 && it().player().isPlaying() && it().player().getCurrentPosition() > 2000);
        take("MPEG-2");
        assertFalse(onMain(() -> PlayerService.decodesOwn("video/avc")));
        onMain(() -> { it().player().seekToNextMediaItem(); return null; });
        until("the phone's own again", () -> it().player().getCurrentMediaItemIndex() == 3 && it().player().isPlaying()
                                             && Now.INSTANCE.videoDecoder != null && !Now.INSTANCE.videoDecoder.startsWith(Soft.NAME));
    }

    @Test
    public void musicHasItsOwnButtons() throws Exception {
        play(SONG, WIDE);
        until("it plays", () -> it().player() != null && it().player().isPlaying());
        SystemClock.sleep(1000);
        assertTrue(onMain(() -> view().getUseController()));
        assertFalse(onMain(() -> it().findViewById(R.id.player_over).isShown()));
        take("music");
        onMain(() -> { it().player().seekToNext(); return null; });
        until("a video after it", () -> it().findViewById(R.id.player_over).isShown() && !view().getUseController() && it().picture.isThere());
        assertEquals(View.GONE, seen(R.id.player_top_bar));
        onMain(() -> { it().player().seekToPrevious(); it().player().seekToPreviousMediaItem(); return null; });
        until("music again", () -> view().getUseController() && !it().findViewById(R.id.player_over).isShown());
    }

    /** The switch on top, while the phone plays something: it asks, and then Kodi goes on with it */
    @Test
    public void theSwitchTakesItToKodi() throws Exception {
        PlayTarget.set(app, true);
        try {
            play(WIDE);
            until("it plays", () -> it().player() != null && it().player().isPlaying() && it().picture.isThere());
            until("it's further on", () -> it().player().getCurrentPosition() > 2500);
            pressSwitch();
            node(app.getString(R.string.to_kodi_title));
            take("switch to Kodi");
            tap(app.getString(android.R.string.cancel));
            until("it plays on", () -> it().player().isPlaying());
            assertTrue(PlayTarget.phone(app));

            // Only what comes next: this one stays, and the button still says where it plays
            pressSwitch();
            tap(app.getString(R.string.to_kodi_next));
            until("taps go to Kodi", () -> !PlayTarget.phone(app));
            assertTrue(onMain(() -> it().player().isPlaying()));
            take("only what's next");

            // Kodi can't open it: here it goes on
            tellKodi("Test.Refuse", "{\"on\":true}");
            pressSwitch();
            node(app.getString(R.string.to_kodi_title));
            assertNull("that's how it is already", onScreen(app.getString(R.string.to_kodi_next)));
            tap(app.getString(R.string.to_kodi_yes));
            node(app.getString(R.string.to_kodi_stay));
            take("Kodi didn't take it");
            tap(app.getString(R.string.to_kodi_stay));
            until("it plays on here", () -> it().player().isPlaying());
            tellKodi("Test.Refuse", "{\"on\":false}");

            // Kodi plays something else: that's said in the same question
            tellKodi("Test.Play", "{\"on\":true}");
            int before = opened().size();
            pressSwitch();
            node(app.getString(R.string.to_kodi_about, "Wide") + "\n\n" + app.getString(R.string.to_kodi_instead, "Known"));
            take("switch to a busy Kodi");
            tap(app.getString(R.string.to_kodi_yes));
            until("the remote", () -> resumed() instanceof org.xbmc.kore.ui.sections.remote.RemoteActivity);
            List<JsonNode> opened = opened();
            assertEquals(before + 1, opened.size());
            JsonNode last = opened.get(before);
            assertEquals(WIDE, last.path("item").path("file").asText());
            assertTrue(String.valueOf(last), last.path("options").path("resume").path("seconds").asInt() >= 2);
            assertNull(onMain(PlayerService::playing));
        } finally {
            tellKodi("Test.Play", "{\"on\":false}");
            tellKodi("Test.Refuse", "{\"on\":false}");
            PlayTarget.set(app, false);
        }
    }

    /** The same from a list, for music that plays on without its screen and for a video in the small window */
    @Test
    public void theSwitchInAListToo() throws Exception {
        PlayTarget.set(app, true);
        try {
            play(SONG);
            until("it plays", () -> it().player() != null && it().player().isPlaying());
            onMain(() -> { it().finish(); return null; });
            until("closed", () -> it() == null);
            open(FileActivity.class);
            assertNotNull(onMain(PlayerService::playing));
            int before = opened().size();
            pressSwitch();
            take("switch in a list");
            tap(app.getString(R.string.to_kodi_yes));
            until("it's on Kodi", () -> PlayerService.playing() == null && !PlayTarget.phone(app));
            assertEquals(SONG, opened().get(before).path("item").path("file").asText());
            assertTrue(onMain(() -> resumed() instanceof FileActivity));

            // Nothing plays here: no question
            pressSwitch();
            until("here again", () -> PlayTarget.phone(app));
            pressSwitch();
            until("and back", () -> !PlayTarget.phone(app));
            assertEquals(before + 1, opened().size());

            // The small window in front of a list: it's gone with what it showed
            PlayTarget.set(app, true);
            play(WIDE);
            until("it plays", () -> it().player() != null && it().player().isPlaying() && it().picture.isThere());
            PlayerActivity a = onMain(this::it);
            press(R.id.over_pip);
            until("the small window", a::isInPictureInPictureMode);
            SystemClock.sleep(2000);
            app.startActivity(new Intent(app, FileActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            until("a list behind it", () -> resumed() instanceof FileActivity);
            SystemClock.sleep(1000);
            pressSwitch();
            node(app.getString(R.string.to_kodi_title));
            take("switch with the small window");
            tap(app.getString(R.string.to_kodi_yes));
            until("the small window is gone", () -> a.isDestroyed() && PlayerService.playing() == null);
            assertEquals(WIDE, opened().get(before + 1).path("item").path("file").asText());
        } finally {
            PlayTarget.set(app, false);
        }
    }

    private void pressSwitch() throws Exception {
        until("the switch", () -> resumed().findViewById(R.id.action_play_target).isEnabled());
        assertTrue(onMain(() -> resumed().findViewById(R.id.action_play_target).performClick()));
        SystemClock.sleep(500);
    }

    /** What Kodi was asked to play so far */
    private static List<JsonNode> opened() throws Exception {
        List<JsonNode> all = new ArrayList<>();
        for (JsonNode a : new ObjectMapper().readTree(new URL("http://10.0.2.2:8080/asked")))
            if ("Player.Open".equals(a.path("method").asText())) all.add(a.path("params"));
        return all;
    }

    /** Without waiting for it */
    private AccessibilityNodeInfo onScreen(String text) {
        List<AccessibilityNodeInfo> n = fingers.getRootInActiveWindow().findAccessibilityNodeInfosByText(text);
        return n.isEmpty() ? null : n.get(0);
    }

    /** Quiet, loud and in between (see clips.sh): in each kind of file, also with sound only the player's own decoders know */
    @Test
    public void howLoudItIsWhere() throws Exception {
        Waves.clear(app);
        play(WIDE, "/videos/Band - 444.mkv", "/videos/Band - DTS.mkv", "/videos/Band - Old.mkv", SONG, "/videos/Band - Film.mkv");
        Wave[] before = new Wave[1];
        for (String what : new String[]{"AAC", "FLAC", "DTS", "AC-3", "MP3"}) {
            long begin = SystemClock.elapsedRealtime();
            until("the wave of " + what, () -> isNew(before[0]) && it().player().isPlaying());
            before[0] = onMain(() -> bar().wave());
            android.util.Log.i("Player", what + ": a wave after " + (SystemClock.elapsedRealtime() - begin) + " ms");
            assertEquals(what, Wave.State.DONE, before[0].state());
            float[] b = onMain(() -> bar().wave().bars((int) Math.round(it().player().getDuration() / 10000.0)));
            for (int n = 0; n + 2 < b.length; n += 3)
                assertTrue(what + " " + java.util.Arrays.toString(b), b[n] < 0.3f && b[n + 1] > 0.9f && b[n + 2] > b[n] + 0.1f && b[n + 2] < 0.7f);
            if (what.equals("AAC")) {
                SystemClock.sleep(1500);
                onMain(() -> { controls().show(true); return null; });
                take("a wave");
                press(R.id.over_full);
                until("it lies", this::lies);
                SystemClock.sleep(1000);
                onMain(() -> { controls().show(true); return null; });
                take("a wave in full screen");
                press(R.id.over_full);
                until("upright", () -> !lies());
            }
            if (what.equals("MP3")) {
                SystemClock.sleep(1000);
                onMain(() -> { view().showController(); return null; });
                take("music's wave");
                // A finger on its middle
                int[] at = new int[2], wide = onMain(() -> { bar().getLocationOnScreen(at); return new int[]{bar().getWidth(), bar().getHeight()}; });
                tap(at[0] + wide[0] / 2f, at[1] + wide[1] / 2f);
                until("the middle of the song", () -> it().player().getCurrentPosition() > 40_000 && it().player().getCurrentPosition() < 55_000);
            }
            onMain(() -> { it().player().seekToNextMediaItem(); return null; });
        }
        // Long ones aren't read from beginning to end
        until("a film", () -> bar().wave() != null && bar().wave() != before[0]);
        // Its shape first, and then the rest
        until("the shape of a film", () -> {
            for (float v : bar().wave().bars(40)) if (v < 0) return false;
            return true;
        });
        float[] b = onMain(() -> bar().wave().bars(4));
        assertTrue(java.util.Arrays.toString(b), b[0] < 0.3f && b[1] > 0.9f && b[2] < 0.3f && b[3] > 0.9f);
        for (int n = 0; n < 180 && !onMain(() -> isNew(before[0])); n++) SystemClock.sleep(1000);
        until("all of its wave", () -> isNew(before[0]));
        assertEquals("kept", 6, new java.io.File(app.getCacheDir(), "waves").list().length);

        // And without it
        settings().edit().putBoolean(PlayerSettings.WAVE, false).commit();
        try {
            until("just a line", () -> !bar().isWave());
            onMain(() -> { controls().show(true); return null; });
            take("no wave");
        } finally {
            settings().edit().remove(PlayerSettings.WAVE).commit();
        }
        until("the wave again", () -> bar().isWave());
    }

    // ---- Helpers

    private boolean isNew(Wave before) {
        Wave w = bar().wave();
        return w != null && w != before && w.state() != Wave.State.LISTENING;
    }

    private WaveBar bar() {
        PlayItem i = it() == null || it().player() == null ? null : PlayItem.of(it().player().getCurrentMediaItem());
        return it().findViewById(i == null || i.video ? R.id.over_bar : androidx.media3.ui.R.id.exo_progress);
    }

    @Override
    protected String state() {
        try {
            return onMain(() -> {
                androidx.media3.session.MediaController p = it().player();
                android.view.SurfaceView stage = (android.view.SurfaceView) view().getVideoSurfaceView();
                return " (state " + p.getPlaybackState() + (p.isPlaying() ? " playing" : " not playing, wanted " + p.getPlayWhenReady()
                       + ", held back by " + p.getPlaybackSuppressionReason()) + " item " + p.getCurrentMediaItemIndex() + " at " + p.getCurrentPosition()
                       + " of " + p.getDuration() + ", loaded to " + p.getBufferedPosition() + ", size " + p.getVideoSize().width + "x" + p.getVideoSize().height
                       + ", there " + it().picture.isThere() + ", decoders " + Now.INSTANCE.videoDecoder + " and " + Now.INSTANCE.audioDecoder
                       + ", format " + Now.INSTANCE.videoFormat + ", surface " + stage.getHolder().getSurface().isValid() + " " + stage.getWidth() + "x"
                       + stage.getHeight() + (stage.isShown() ? "" : " hidden") + ", error " + p.getPlayerError() + ", language "
                       + it().getResources().getConfiguration().locale + ")";
            });
        } catch (Exception e) {
            return " (" + e + ")";
        }
    }

    private void play(String... files) {
        ArrayList<Bundle> list = new ArrayList<>();
        for (String f : files) list.add(new PlayItem(f, f.replaceAll(".* - |\\.[^.]*$", ""), !f.endsWith(".mp3")).subtitle("Band").toBundle());
        app.startActivity(new Intent(app, PlayerActivity.class).putParcelableArrayListExtra(PlayerActivity.EXTRA_ITEMS, list)
                                  .putExtra(PlayerActivity.EXTRA_START, 0).putExtra(PlayerActivity.EXTRA_POSITION, 0L)
                                  .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        until("the player's screen", () -> it() != null);
    }

    private PlayerActivity it() {
        for (Stage s : new Stage[]{Stage.RESUMED, Stage.PAUSED})
            for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(s))
                if (a instanceof PlayerActivity) return (PlayerActivity) a;
        return null;
    }

    private androidx.media3.ui.PlayerView view() {
        return it().findViewById(R.id.player_view);
    }

    private VideoControls controls() {
        return it().controls;
    }

    private boolean lies() {
        return it().getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private int seen(int id) throws Exception {
        return onMain(() -> it().findViewById(id).getVisibility());
    }

    private void press(int id) throws Exception {
        assertTrue(onMain(() -> {
            controls().show(true);
            return it().findViewById(id).performClick();
        }));
    }

    private int[] size() throws Exception {
        return onMain(() -> new int[]{view().getWidth(), view().getHeight()});
    }

    private void tap(float x, float y) {
        touch(MotionEvent.ACTION_UP, touch(MotionEvent.ACTION_DOWN, 0, x, y), x, y);
    }

    private long touch(int action, long down, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(down == 0 ? now : down, now, action, x, y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        fingers.injectInputEvent(e, true);
        return down == 0 ? now : down;
    }

    /** Two fingers next to each other, moving apart */
    private void pinch(float from, float to) throws Exception {
        int[] size = size();
        long down = SystemClock.uptimeMillis();
        int steps = 20;
        for (int n = -2; n <= steps + 2; n++) {
            float apart = from + (to - from) * Math.max(0, Math.min(steps, n)) / steps;
            boolean two = n > -2 && n < steps + 2;
            int action = n == -2 ? MotionEvent.ACTION_DOWN : n == -1 ? MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT
                         : n == steps + 1 ? MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT
                         : n == steps + 2 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
            MotionEvent.PointerProperties[] who = {new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()};
            MotionEvent.PointerCoords[] where = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()};
            for (int f = 0; f < 2; f++) {
                who[f].id = f;
                who[f].toolType = MotionEvent.TOOL_TYPE_FINGER;
                where[f].x = size[0] / 2f + (f == 0 ? -apart : apart) / 2;
                where[f].y = size[1] / 2f;
                where[f].pressure = where[f].size = 1;
            }
            MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, two ? 2 : 1, who, where, 0, 0, 1, 1, 0, 0,
                                               InputDevice.SOURCE_TOUCHSCREEN, 0);
            fingers.injectInputEvent(e, true);
            SystemClock.sleep(16);
        }
        SystemClock.sleep(400);
    }
}
