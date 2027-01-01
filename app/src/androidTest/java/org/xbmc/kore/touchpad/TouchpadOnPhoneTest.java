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
package org.xbmc.kore.touchpad;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import androidx.preference.PreferenceManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xbmc.kore.OnPhone;
import org.xbmc.kore.R;
import org.xbmc.kore.ui.sections.remote.RemoteActivity;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** The phone as a touchpad, with real touches, for something that answers like Kodi (.github/player/kodi.py) */
@RunWith(AndroidJUnit4.class)
public class TouchpadOnPhoneTest extends OnPhone {
    private static final String ON = "{\"input.enablemouse\":true,\"services.esenabled\":true,\"services.esallinterfaces\":true}";

    @Before
    public void connected() throws Exception {
        connect();
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean("pref_touchpad_known", true).commit();
        tellKodi("Test.Pad", "{\"new\":true,\"real\":false,\"blind\":false,\"settings\":" + ON + "}");
    }

    @After
    public void asItWas() throws Exception {
        tellKodi("Test.Pad", "{\"new\":true,\"real\":false,\"blind\":false,\"settings\":" + ON + "}");
        closeAll();
    }

    /** Kodi's own pointer */
    @Test
    public void movesAndClicks() throws Exception {
        PreferenceManager.getDefaultSharedPreferences(app).edit().remove("pref_touchpad_known").commit();
        open(RemoteActivity.class);
        toggle();
        take("touchpad for the first time");
        assertTrue(onMain(() -> resumed().findViewById(R.id.touchpad_hint).isShown()));
        assertTrue(onMain(() -> resumed().findViewById(R.id.touchpad_hint_done).performClick()));
        assertFalse(onMain(() -> resumed().findViewById(R.id.pager).isShown()));
        SystemClock.sleep(1000);
        take("touchpad");

        swipe(1, 0, 300);
        untilKodi("the pointer is on the right", p -> last(p, 0) > 40000 && Math.abs(last(p, 1) - 32768) < 3000);
        swipe(1, -300, 0);
        untilKodi("and now further up", p -> last(p, 1) < 20000);
        until("it's seen", () -> pad().isSeen() && !pad().isReal());
        assertFalse(onMain(() -> resumed().findViewById(R.id.touchpad_problem).isShown()));

        tap(1);
        untilKodi("a click", p -> "Select".equals(did(p)));
        tap(2);
        untilKodi("the right button", p -> "ContextMenu".equals(did(p)));
        tap(3);
        untilKodi("back", p -> "Input.Back".equals(did(p)));
        int before = kodi().path("did").size();
        swipe(2, -400, 0);
        untilKodi("down the list", p -> "ScrollDown".equals(did(p)) && p.path("did").size() > before + 1);
        SystemClock.sleep(1500);

        button(R.id.touchpad_left);
        untilKodi("the left button", p -> "Select".equals(did(p)));
        button(R.id.touchpad_right);
        untilKodi("the right button, too", p -> "ContextMenu".equals(did(p)));

        int home = kodi().path("did").size();
        button(R.id.touchpad_home);
        untilKodi("home", p -> "Input.Home".equals(did(p)) && p.path("did").size() == home + 1);
        button(R.id.touchpad_back);
        untilKodi("back with its button", p -> "Input.Back".equals(did(p)));

        // Twice as fast, and it's tried while the sliders are there
        int from = last(kodi(), 0);
        swipe(1, 0, -150);
        SystemClock.sleep(500);
        int slowly = from - last(kodi(), 0);
        button(R.id.touchpad_speed);
        until("sliders", () -> resumed().findViewById(R.id.touchpad_speeds).isShown());
        take("touchpad speed");
        onMain(() -> {
            ((com.google.android.material.slider.Slider) resumed().findViewById(R.id.touchpad_pointer)).setValue(85);
            return null;
        });
        from = last(kodi(), 0);
        swipe(1, 0, -150);
        SystemClock.sleep(500);
        int quickly = from - last(kodi(), 0);
        assertTrue(slowly + " " + quickly, slowly > 1000 && quickly > 1.5 * slowly);
        assertTrue(onMain(() -> resumed().findViewById(R.id.touchpad_speeds_reset).performClick()));
        assertEquals(50, PreferenceManager.getDefaultSharedPreferences(app).getInt("pref_touchpad_pointer", 0));
        button(R.id.touchpad_speeds_done);
        until("no sliders", () -> !resumed().findViewById(R.id.touchpad_speeds).isShown());

        onMain(() -> resumed().findViewById(R.id.touchpad_help).performClick());
        node(app.getString(R.string.live_view_got_it));
        take("touchpad help");
        tap(app.getString(R.string.live_view_got_it));

        // It lies, and it's still there
        shell("settings put system user_rotation 1");
        until("it lies", () -> resumed().getWindow().getDecorView().getWidth() > resumed().getWindow().getDecorView().getHeight() && pad() != null);
        SystemClock.sleep(1500);
        take("touchpad on the side");
        int there = kodi().path("places").size();
        swipe(1, 0, -300);
        untilKodi("it moves there, too", p -> p.path("places").size() > there + 3);
        shell("settings put system user_rotation 0");
        until("it stands", () -> resumed().getWindow().getDecorView().getWidth() < resumed().getWindow().getDecorView().getHeight() && pad() != null);

        // Back leads to the remote, and not out of the app
        SystemClock.sleep(1000);
        shell("input keyevent 4");
        until("the remote", () -> pad() == null && resumed().findViewById(R.id.pager).isShown());
        take("back to the remote");
    }

    /** It says why, and switches it on */
    @Test
    public void whenItIsOffInKodi() throws Exception {
        tellKodi("Test.Pad", "{\"settings\":{\"services.esallinterfaces\":false,\"input.enablemouse\":false}}");
        open(RemoteActivity.class);
        toggle();
        swipe(1, 0, 300);
        until("it says why", () -> resumed().findViewById(R.id.touchpad_problem).isShown());
        take("touchpad is off in Kodi");
        tap(app.getString(R.string.touchpad_turn_on));
        node(app.getString(R.string.touchpad_turn_on_title));
        take("what gets switched on");
        tap(app.getString(R.string.touchpad_turn_on_yes));
        untilKodi("both are on", p -> p.path("settings").path("services.esallinterfaces").asBoolean() && p.path("settings").path("input.enablemouse").asBoolean());
        until("it's gone", () -> !resumed().findViewById(R.id.touchpad_problem).isShown());
        SystemClock.sleep(2500);
        swipe(1, 0, 300);
        until("it's seen", () -> pad().isSeen());
    }

    /** With Live view's connection: a mouse with real buttons and a wheel, and nobody asks for a picture */
    @Test
    public void aRealMouse() throws Exception {
        tellKodi("Test.Pad", "{\"real\":true}");
        open(RemoteActivity.class);
        toggle();
        until("a real one", () -> pad().isReal());
        swipe(1, 0, 300);
        untilKodi("it moves", p -> p.path("mouse").size() > 3);
        tap(1);
        untilKodi("down and up", p -> pressed(p, 2) == 1 && pressed(p, 1) == 0);
        tap(2);
        untilKodi("the right one", p -> pressed(p, 2) == 4 && pressed(p, 1) == 0);
        swipe(2, -400, 0);
        untilKodi("the wheel", p -> pressed(p, 2) == 16 && pressed(p, 1) == 0);
        assertFalse(kodi().path("mouse").toString().contains("picture"));
        assertEquals(0, kodi().path("did").size());
    }

    /** Live view shows another screen than Kodi's: then it's Kodi's own pointer after all */
    @Test
    public void aMouseForSomethingElse() throws Exception {
        tellKodi("Test.Pad", "{\"real\":true,\"blind\":true}");
        open(RemoteActivity.class);
        toggle();
        until("a real one", () -> pad().isReal());
        swipe(1, 0, 300);
        until("Kodi's own", () -> !pad().isReal());
        SystemClock.sleep(1000);
        swipe(1, 0, -300);
        untilKodi("it moves", p -> p.path("places").size() > 3);
        until("it's seen", () -> pad().isSeen());
        assertFalse(onMain(() -> resumed().findViewById(R.id.touchpad_problem).isShown()));
    }

    // ---- Helpers

    private interface Kodis {
        boolean is(JsonNode pad);
    }

    private static int last(JsonNode pad, int which) {
        JsonNode p = pad.path("places");
        return p.path(p.size() - 1).path(which).asInt();
    }

    private static String did(JsonNode pad) {
        JsonNode p = pad.path("did");
        return p.path(p.size() - 1).asText();
    }

    /** The buttons, the last time or the one before */
    private static int pressed(JsonNode pad, int before) {
        JsonNode p = pad.path("mouse");
        return p.path(p.size() - before).path(0).asInt(-1);
    }

    private static JsonNode kodi() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://10.0.2.2:8080/jsonrpc").openConnection();
        c.setDoOutput(true);
        c.getOutputStream().write("{\"id\":1,\"method\":\"Test.Pad\",\"params\":{}}".getBytes(StandardCharsets.UTF_8));
        return new ObjectMapper().readTree(c.getInputStream()).path("result");
    }

    private void untilKodi(String what, Kodis is) throws Exception {
        long end = SystemClock.uptimeMillis() + LONG_MS;
        while (!is.is(kodi())) {
            if (SystemClock.uptimeMillis() > end) {
                take("NOT " + what);
                throw new AssertionError("Not: " + what + ", but " + kodi());
            }
            SystemClock.sleep(150);
        }
    }

    private TouchpadFragment pad() {
        return (TouchpadFragment) ((RemoteActivity) resumed()).getSupportFragmentManager().findFragmentById(R.id.touchpad);
    }

    private void toggle() throws Exception {
        until("the switch", () -> resumed().findViewById(R.id.action_touchpad) != null);
        assertTrue(onMain(() -> resumed().findViewById(R.id.action_touchpad).performClick()));
        until("the pad", () -> pad() != null && resumed().findViewById(R.id.touchpad_pad).isShown());
        // Connected, and laid out
        SystemClock.sleep(1000);
    }

    private void button(int id) throws Exception {
        int[] at = onMain(() -> {
            View v = resumed().findViewById(id);
            int[] p = new int[2];
            v.getLocationOnScreen(p);
            return new int[]{p[0] + v.getWidth() / 2, p[1] + v.getHeight() / 2};
        });
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, 1, at[0], at[1]);
        SystemClock.sleep(60);
        send(down, MotionEvent.ACTION_UP, 1, at[0], at[1]);
        SystemClock.sleep(200);
    }

    private int[] middle() throws Exception {
        return onMain(() -> {
            View v = resumed().findViewById(R.id.touchpad_pad);
            int[] p = new int[2];
            v.getLocationOnScreen(p);
            return new int[]{p[0] + v.getWidth() / 2, p[1] + v.getHeight() / 2};
        });
    }

    private void send(long down, int action, int fingers, float x, float y) {
        MotionEvent.PointerProperties[] who = new MotionEvent.PointerProperties[fingers];
        MotionEvent.PointerCoords[] where = new MotionEvent.PointerCoords[fingers];
        for (int i = 0; i < fingers; i++) {
            who[i] = new MotionEvent.PointerProperties();
            who[i].id = i;
            who[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            where[i] = new MotionEvent.PointerCoords();
            where[i].x = x + 120 * i;
            where[i].y = y;
            where[i].pressure = where[i].size = 1;
        }
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, fingers, who, where, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        fingers().injectInputEvent(e, true);
        e.recycle();
    }

    private android.app.UiAutomation fingers() {
        return fingers;
    }

    private void fingersDown(long down, int count, float x, float y) {
        send(down, MotionEvent.ACTION_DOWN, 1, x, y);
        for (int n = 2; n <= count; n++) send(down, MotionEvent.ACTION_POINTER_DOWN | (n - 1) << MotionEvent.ACTION_POINTER_INDEX_SHIFT, n, x, y);
    }

    private void fingersUp(long down, int count, float x, float y) {
        for (int n = count; n >= 2; n--) send(down, MotionEvent.ACTION_POINTER_UP | (n - 1) << MotionEvent.ACTION_POINTER_INDEX_SHIFT, n, x, y);
        send(down, MotionEvent.ACTION_UP, 1, x, y);
    }

    private void tap(int count) throws Exception {
        SystemClock.sleep(500);
        int[] m = middle();
        long down = SystemClock.uptimeMillis();
        fingersDown(down, count, m[0] - 100, m[1]);
        SystemClock.sleep(50);
        fingersUp(down, count, m[0] - 100, m[1]);
    }

    /** By so many pixels down and to the right */
    private void swipe(int count, int by, int right) throws Exception {
        SystemClock.sleep(500);
        int[] m = middle();
        float x = m[0] - 100 - right / 2f, y = m[1] - by / 2f;
        long down = SystemClock.uptimeMillis();
        fingersDown(down, count, x, y);
        for (int n = 1; n <= 20; n++) {
            SystemClock.sleep(12);
            send(down, MotionEvent.ACTION_MOVE, count, x + right * n / 20f, y + by * n / 20f);
        }
        fingersUp(down, count, x + right, y + by);
    }
}
