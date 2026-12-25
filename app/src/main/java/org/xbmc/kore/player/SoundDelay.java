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
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import java.util.List;

/**
 * Sound that comes out later (or earlier) than the phone believes, mostly over Bluetooth: how long the picture has to
 * wait for it. A matter of the headphones or the speaker, so it's kept for them and never for a video: one value for
 * everything on Bluetooth, and one for a single device where that has its own. A screen can need longer in its full size,
 * whatever the sound goes to: that comes on top.
 */
final class SoundDelay {
    static final int MAX = 1000, STEP = 10, SMALL_STEP = 5;
    /**
     * What a screen in its full size needs to start with. It tells the system it's on time, and it is, but the panel takes
     * a little longer after that. No program can see that part, so this comes from watching a Sony Xperia 1 V
     */
    static final int USUAL_IN_FULL_SIZE = -10;
    private static final String PREFIX = "pref_player_delay_", BLUETOOTH = PREFIX + "bluetooth", DEVICE = PREFIX + "device:", FULL_SIZE = PREFIX + "full_size";

    private SoundDelay() { }

    /** Where the sound goes */
    static final class Output {
        /** The device's own name; empty for what's built into the phone */
        final String name;
        final boolean bluetooth;
        final int type;

        Output(String name, int type) {
            this.name = name;
            this.type = type;
            this.bluetooth = isBluetooth(type);
        }

        /** Names can be the same for a cable and for Bluetooth: they're different outputs all the same */
        String key() {
            return DEVICE + (bluetooth ? "bluetooth:" : type + ":") + name;
        }
    }

    /** In milliseconds: read by the player's own thread while it plays */
    private static volatile int now;
    /** The screen runs in its full size. For the main thread */
    private static boolean fullSize;
    /** What plays has a picture that could wait. Music has none */
    private static volatile boolean picture = true;

    static int now() {
        return picture ? now : 0;
    }

    static void hasPicture(boolean has) {
        picture = has;
    }

    static boolean isBluetooth(int type) {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLE_HEADSET
               || type == AudioDeviceInfo.TYPE_BLE_SPEAKER || type == AudioDeviceInfo.TYPE_BLE_BROADCAST
               || type == AudioDeviceInfo.TYPE_HEARING_AID;
    }

    /** What a video's sound goes to at the moment */
    @NonNull
    static Output output(Context context) {
        AudioManager am = context.getSystemService(AudioManager.class);
        AudioDeviceInfo best = null;
        if (am != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                List<AudioDeviceInfo> to = am.getAudioDevicesForAttributes(
                        new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
                if (!to.isEmpty()) best = to.get(0);
            }
            if (best == null) {
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
                    if (best == null || rank(d.getType()) > rank(best.getType())) best = d;
            }
        }
        if (best == null) return new Output("", AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
        // Built in: the "product name" is the phone's
        String name = rank(best.getType()) == 0 || best.getProductName() == null ? "" : best.getProductName().toString();
        return new Output(name, best.getType());
    }

    /** Older phones don't say which one is in use: it's the one that was plugged in or connected on top */
    private static int rank(int type) {
        if (isBluetooth(type)) return 3;
        switch (type) {
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                return 2;
            case AudioDeviceInfo.TYPE_HDMI:
            case AudioDeviceInfo.TYPE_DOCK:
                return 1;
            default:
                return 0;
        }
    }

    // ---- The values

    private static SharedPreferences values(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    static boolean hasOwn(Context context, Output output) {
        return values(context).contains(output.key());
    }

    static int of(Context context, Output output) {
        SharedPreferences v = values(context);
        return choose(v.contains(output.key()) ? v.getInt(output.key(), 0) : null, v.getInt(BLUETOOTH, 0), output.bluetooth);
    }

    static int choose(@Nullable Integer own, int allBluetooth, boolean bluetooth) {
        if (own != null) return own;
        return bluetooth ? allBluetooth : 0;
    }

    static int clamp(int ms) {
        return Math.max(-MAX, Math.min(MAX, ms));
    }

    /** For this device alone, or for everything on Bluetooth that has no value of its own */
    static void set(Context context, Output output, int ms, boolean forThisOne) {
        SharedPreferences.Editor e = values(context).edit();
        if (forThisOne) e.putInt(output.key(), clamp(ms));
        else e.remove(output.key()).putInt(BLUETOOTH, clamp(ms));
        e.apply();
        refresh(context);
    }

    /** A device gets its own value (the one it has now), or goes back to the common one */
    static void setOwn(Context context, Output output, boolean own) {
        SharedPreferences.Editor e = values(context).edit();
        if (own) e.putInt(output.key(), of(context, output));
        else e.remove(output.key());
        e.apply();
        refresh(context);
    }

    /** What's added while the screen runs in its full size */
    static int inFullSize(Context context) {
        return values(context).getInt(FULL_SIZE, USUAL_IN_FULL_SIZE);
    }

    static void setInFullSize(Context context, int ms) {
        values(context).edit().putInt(FULL_SIZE, clamp(ms)).apply();
        refresh(context);
    }

    /** Which size the screen runs in now */
    static void screen(Context context, boolean full) {
        if (full == fullSize) return;
        fullSize = full;
        refresh(context);
    }

    /** Headphones came or went, or a value changed */
    static void refresh(Context context) {
        now = of(context, output(context)) + (fullSize ? inFullSize(context) : 0);
    }

    /**
     * Where the picture should be, from how far the sound got. The delay is in real time, so at double speed it's
     * worth twice as much of the video.
     */
    static long picture(long soundUs, int delayMs, float speed) {
        return soundUs - (long) (delayMs * 1000L * speed);
    }
}
