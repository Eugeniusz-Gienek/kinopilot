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

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;

import androidx.preference.PreferenceManager;
import androidx.test.platform.app.InstrumentationRegistry;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.ui.generic.NavigationDrawerFragment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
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
                throw new AssertionError("Not within " + LONG_MS / 1000 + " s: " + what);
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
}
