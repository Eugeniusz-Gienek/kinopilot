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
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * How hot the phone is. Every phone tells the battery's temperature, and Android 10 and newer has an opinion on whether
 * it's too much: that one knows the phone's own limits.
 */
final class Heat {
    /** In °C, or NaN: the phone doesn't say */
    static final class Reading {
        final float battery;
        /** PowerManager.THERMAL_STATUS_*, or -1: not known */
        final int status;

        Reading(float battery, int status) {
            this.battery = battery;
            this.status = status;
        }

        boolean isThere() {
            return !Float.isNaN(battery) || status >= 0;
        }
    }

    /** How bad it is */
    static final int FINE = 0, WARM = 1, HOT = 2;
    /** Of the battery, in °C. Most phones slow themselves down somewhere around the second one, and stop charging */
    static final int WARN = 42, ALERT = 46;
    /** It has to get cooler by that much before there's a new warning, or it would come again and again */
    private static final float BACK = 1.5f;

    private Heat() { }

    /** Not on the main thread: it asks another process */
    static Reading read(Context context) {
        Intent b = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int tenths = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        int status = -1;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            PowerManager p = context.getSystemService(PowerManager.class);
            if (p != null) status = p.getCurrentThermalStatus();
        }
        return new Reading(tenths == 0 ? Float.NaN : tenths / 10f, status);
    }

    // ---- Is it too much?

    /** The worse of what the battery says and what Android says */
    static int level(Reading r, int warn, int alert) {
        int byBattery = Float.isNaN(r.battery) ? FINE : r.battery >= alert ? HOT : r.battery >= warn ? WARM : FINE;
        // MODERATE: it slows down. SEVERE: it slows down a lot, and more than that is worse
        int byAndroid = r.status >= 3 ? HOT : r.status == 2 ? WARM : FINE;
        return Math.max(byBattery, byAndroid);
    }

    /** Says each thing once, and again only after it has been better in between */
    static final class Watch {
        private int said = FINE;

        /** WARM or HOT: tell them now. FINE: nothing new */
        int next(Reading r, int warn, int alert) {
            int now = level(r, warn, alert);
            if (now > said) return said = now;
            // Cooler by enough?
            int still = level(new Reading(r.battery + BACK, r.status), warn, alert);
            if (still < said) said = still;
            return FINE;
        }
    }

    /** Asks now and then while somebody wants to know, and answers on the main thread */
    static final class Meter {
        interface Then {
            void is(Reading r);
        }

        private static final int EACH_MS = 3000;
        private final Context app;
        private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        private final Then then;
        private boolean on;
        private long began;

        Meter(Context context, Then then) {
            app = context.getApplicationContext();
            this.then = then;
        }

        void start() {
            if (on) return;
            on = true;
            ask(began = SystemClock.elapsedRealtime());
        }

        void stop() {
            on = false;
        }

        private void ask(long of) {
            // Not from a time before somebody stopped it
            if (!on || of != began) return;
            Thread t = new Thread(() -> {
                Reading r = read(app);
                main.post(() -> {
                    if (!on || of != began) return;
                    then.is(r);
                    main.postDelayed(() -> ask(of), EACH_MS);
                });
            }, "heat");
            t.setDaemon(true);
            t.start();
        }
    }
}
