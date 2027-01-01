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
package org.xbmc.kore;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.preference.PreferenceManager;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.ui.generic.NavigationDrawerFragment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

/** What the tests on a phone have in common */
public abstract class OnPhone {
    protected static final int LONG_MS = 40_000;
    private static int pictures;

    protected final Instrumentation phone = InstrumentationRegistry.getInstrumentation();
    protected final UiAutomation fingers = phone.getUiAutomation();
    protected final Context app = phone.getTargetContext();

    /** To the thing that answers like Kodi (.github/player/kodi.py) */
    protected void connect() throws Exception {
        onMain(() -> {
            HostManager hosts = HostManager.getInstance(app);
            if (hosts.getHostInfo() == null)
                hosts.switchHost(hosts.addHost(new HostInfo("Kodi", "10.0.2.2", HostConnection.PROTOCOL_HTTP, 8080, 9090, null, null,
                                                            false, 9777, false, false)));
            // The side menu comes out by itself the first time
            PreferenceManager.getDefaultSharedPreferences(app).edit().remove(Settings.KEY_PREF_SELECTED_LANGUAGE)
                             .putBoolean(NavigationDrawerFragment.PREF_USER_LEARNED_DRAWER, true).commit();
            return null;
        });
        shell("settings put system accelerometer_rotation 0");
        shell("settings put system user_rotation 0");
    }

    protected <T> T onMain(Callable<T> what) throws Exception {
        AtomicReference<T> is = new AtomicReference<>();
        AtomicReference<Exception> failed = new AtomicReference<>();
        phone.runOnMainSync(() -> {
            try {
                is.set(what.call());
            } catch (Exception e) {
                failed.set(e);
            }
        });
        if (failed.get() != null) throw failed.get();
        return is.get();
    }

    /** What there's to know when something didn't happen */
    protected String state() {
        return "";
    }

    protected void until(String what, Callable<Boolean> is) {
        long end = SystemClock.uptimeMillis() + LONG_MS;
        while (true) {
            try {
                if (onMain(is)) return;
            } catch (Exception ignored) {
                // Not there yet, or being made again
            }
            if (SystemClock.uptimeMillis() > end) {
                take("NOT " + what);
                throw new AssertionError("Not within " + LONG_MS / 1000 + " s: " + what + state());
            }
            SystemClock.sleep(100);
        }
    }

    protected void shell(String command) throws IOException {
        ParcelFileDescriptor out = fingers.executeShellCommand(command);
        try (FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(out)) {
            while (in.read(new byte[1024]) >= 0) {
                // Until it's done
            }
        }
    }

    protected void take(String name) {
        // What was asked for just now has to be drawn first
        SystemClock.sleep(300);
        Bitmap all = fingers.takeScreenshot();
        // There's none while the screen changes its size
        for (int n = 0; all == null && n < 10; n++) {
            SystemClock.sleep(300);
            all = fingers.takeScreenshot();
        }
        assertNotNull(all);
        float by = 900f / Math.max(all.getWidth(), all.getHeight());
        Bitmap b = Bitmap.createScaledBitmap(all, Math.round(all.getWidth() * by), Math.round(all.getHeight() * by), true);
        File dir = new File(app.getExternalFilesDir(null), "pictures");
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, String.format("%02d %s.jpg", ++pictures, name)))) {
            b.compress(Bitmap.CompressFormat.JPEG, 70, o);
        } catch (IOException e) {
            Log.e("OnPhone", "no picture", e);
        }
    }

    /** Something Kodi is told by somebody else */
    protected void tellKodi(String method, String params) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://10.0.2.2:8080/jsonrpc").openConnection();
        c.setDoOutput(true);
        c.getOutputStream().write(("{\"id\":1,\"method\":\"" + method + "\",\"params\":" + params + "}").getBytes(StandardCharsets.UTF_8));
        assertTrue(c.getResponseCode() == 200);
        c.disconnect();
    }

    /** Leaves every screen */
    protected void closeAll() throws Exception {
        onMain(() -> {
            for (Stage s : new Stage[]{Stage.RESUMED, Stage.PAUSED, Stage.STOPPED})
                for (Activity a : new ArrayList<>(ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(s))) a.finish();
            return null;
        });
    }

    // ---- Looking and tapping

    protected void open(Class<? extends Activity> what) {
        app.startActivity(new Intent(app, what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        until(what.getSimpleName(), () -> what.isInstance(resumed()));
    }

    protected Activity resumed() {
        for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) return a;
        return null;
    }

    protected interface Wanted {
        boolean is(View v);
    }

    protected static View find(View from, Wanted wanted) {
        if (from == null || !from.isShown()) return null;
        if (wanted.is(from)) return from;
        if (!(from instanceof ViewGroup)) return null;
        for (int i = 0; i < ((ViewGroup) from).getChildCount(); i++) {
            View found = find(((ViewGroup) from).getChildAt(i), wanted);
            if (found != null) return found;
        }
        return null;
    }

    protected View shown(int id) {
        return find(resumed().getWindow().getDecorView(), v -> v.getId() == id);
    }

    protected View text(String is) {
        return find(resumed().getWindow().getDecorView(), v -> v instanceof TextView && is.contentEquals(((TextView) v).getText()));
    }

    /** The row in a list of files with this title */
    protected View row(String title) {
        View v = find(resumed().getWindow().getDecorView(),
                      t -> t.getId() == R.id.title && title.contentEquals(((TextView) t).getText()));
        while (v != null && v.findViewById(R.id.list_context_menu) == null) v = (View) v.getParent();
        return v;
    }

    protected void menuOf(String title) throws Exception {
        SystemClock.sleep(300);
        assertTrue(onMain(() -> row(title).findViewById(R.id.list_context_menu).performClick()));
    }

    /** Something with this text in whatever window is in front: menus and dialogs have their own */
    protected AccessibilityNodeInfo node(String text) {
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

    protected void tap(String text) {
        AccessibilityNodeInfo n = node(text);
        while (n != null && !n.isClickable()) n = n.getParent();
        assertTrue("can't tap " + text, n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        SystemClock.sleep(400);
    }

    protected void type(String text) {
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

    protected static AccessibilityNodeInfo field(AccessibilityNodeInfo from) {
        if (from == null) return null;
        if (EditText.class.getName().contentEquals(from.getClassName())) return from;
        for (int i = 0; i < from.getChildCount(); i++) {
            AccessibilityNodeInfo found = field(from.getChild(i));
            if (found != null) return found;
        }
        return null;
    }

    /** Something without a text, by what it says to those who can't see it */
    protected void tapDescribed(String description) {
        long end = SystemClock.uptimeMillis() + LONG_MS;
        while (SystemClock.uptimeMillis() < end) {
            AccessibilityNodeInfo n = described(fingers.getRootInActiveWindow(), description);
            if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                SystemClock.sleep(400);
                return;
            }
            SystemClock.sleep(100);
        }
        take("NOT there " + description);
        throw new AssertionError("Not on the screen: " + description);
    }

    private static AccessibilityNodeInfo described(AccessibilityNodeInfo from, String description) {
        if (from == null) return null;
        if (from.getContentDescription() != null && description.contentEquals(from.getContentDescription())) return from;
        for (int i = 0; i < from.getChildCount(); i++) {
            AccessibilityNodeInfo found = described(from.getChild(i), description);
            if (found != null) return found;
        }
        return null;
    }
}
