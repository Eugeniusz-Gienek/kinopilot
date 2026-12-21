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
package org.xbmc.kore.phoneaudio;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Kodi's sound on the phone: Kodi's output goes to LibreELEC's Snapserver add-on, and the phone plays its stream
 * (see PhoneAudioService). This is what the screens use: start, stop, the state, and the sync controls.
 */
public final class PhoneAudio {
    private PhoneAudio() { }

    /** WAITING: for the add-on to be installed, or Kodi to be back after a restart; then it starts by itself */
    public static final int IDLE = 0, STARTING = 1, LISTENING = 2, WAITING = 3;
    /** Why it isn't playing (shown in the window, with what can be done about it) */
    public static final int NO_PROBLEM = 0, NO_HOST = 1, NO_ADDON = 2, NO_OUTPUT = 3, FAILED = 4, CODEC = 5,
            FOCUS_LOST = 6, ADDON_TIMEOUT = 7, KODI_GONE = 8, SNAP_SILENT = 9, NO_OUTPUT_OWN = 10;
    /**
     * How the sound gets here: Snapserver on Kodi's machine sends Kodi's own sound (LibreELEC's add-on, or one
     * set up by hand); or, without one, the phone plays along (the same file, in step, Kodi muted; PlayAlong)
     */
    public static final int SNAPSERVER = 0, PLAY_ALONG = 1;
    public static final int PLAY_ALONG_STEP_MS = 40, PLAY_ALONG_MAX_MS = 1000;
    public static final int DEFAULT_DELAY_MS = 250, MIN_DELAY_MS = 100, MAX_DELAY_MS = 1500, DELAY_STEP_MS = 50;

    public interface Listener {
        void onPhoneAudioChanged(int state);
    }

    static final String PREFS = "phone_audio";
    static final String KEY_RESTORE_DEVICE = "restore_device", KEY_RESTORE_HOST = "restore_host",
            KEY_CLIENT_ID = "client_id", KEY_DELAY = "delay_ms", KEY_UNMUTE_HOST = "unmute_host",
            KEY_PLAY_ALONG_OFFSET = "play_along_offset_ms", KEY_LIP_TRIM = "lipsync_trim_ms";
    /** Kodi's audio offset steps */
    public static final int LIP_STEP_MS = 25;

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile int state = IDLE;
    private static volatile int problem = NO_PROBLEM;
    @Nullable private static volatile String detail;
    /** What it's doing while starting, a string resource; 0 for nothing */
    private static volatile int step;
    /** Kodi was restarted for the Snapserver output to show up (if it still doesn't, something else is missing) */
    private static volatile boolean restartedForOutput;
    /** Kodi's system, for when the add-on is missing ("LibreELEC (official): 12.0.1") */
    @Nullable private static volatile String kodiSystem;

    private static volatile int mode = SNAPSERVER;
    /** Playing along: what it's doing (PlayAlong's WAITING, ON...), what Kodi plays, the reason it can't */
    private static volatile int playAlong = -1;
    @Nullable private static volatile String playAlongTitle, playAlongDetail;

    public static int state() {
        return state;
    }

    /**
     * The sound is (or is about to be) on the phone, so the volume keys are the phone's: listening through
     * Snapserver, or playing along with something it can follow (not while its sound stays on the TV)
     */
    public static boolean soundOnPhone() {
        if (state == STARTING) return true;
        if (state != LISTENING) return false;
        if (mode == SNAPSERVER) return true;
        int s = playAlong;
        return s == PlayAlong.LOADING || s == PlayAlong.ON || s == PlayAlong.PAUSED;
    }

    /** What Snapserver's player added to the delay for a slow output (Bluetooth); 0 when it didn't have to */
    private static volatile int outputExtraMs;

    public static int outputExtraMs() {
        return outputExtraMs;
    }

    static void setOutputExtraMs(int ms) {
        outputExtraMs = ms;
        setState(state);
        PhoneAudioService.lipSyncChanged();
    }

    /** Through Snapserver: how long Kodi's picture waits for the phone's sound now (its offset), -1: no video */
    private static volatile int lipSyncMs = -1;

    public static int lipSyncMs() {
        return lipSyncMs;
    }

    static void setLipSyncMs(int ms) {
        lipSyncMs = ms;
        setState(state);
    }

    /** The person's own fine-tuning of that, on top of what's worked out, for this Kodi; kept */
    public static int lipTrimMs(Context context) {
        return settings(context).getInt(PREF_LIP_TRIM + hostId(context), 0);
    }

    public static void setLipTrimMs(Context context, int ms) {
        int t = Math.max(-2000, Math.min(2000, ms));
        settings(context).edit().putInt(PREF_LIP_TRIM + hostId(context), t).apply();
        PhoneAudioService.lipSyncChanged();
        setState(state);
    }

    /** Videos that kept the offset from listening, waiting for their own back (for this Kodi) */
    public static int videosWaitingForOffset(Context context) {
        return LipSync.ledgerSize(context, hostId(context));
    }

    /** Kodi plays something (as Kinopilot sees it): a video that kept the offset from listening gets its own back */
    public static void kodiPlays(Context context, int playerId, @Nullable String type, @Nullable String file) {
        LipSync.kodiPlays(context, playerId, type, file);
    }

    public static int mode() {
        return mode;
    }

    static void setMode(int m) {
        mode = m;
    }

    public static int playAlongStatus() {
        return playAlong;
    }

    @Nullable
    public static String playAlongTitle() {
        return playAlongTitle;
    }

    @Nullable
    public static String playAlongDetail() {
        return playAlongDetail;
    }

    static void setPlayAlong(int status, @Nullable String title, @Nullable String detail) {
        playAlong = status;
        playAlongTitle = title;
        playAlongDetail = detail;
        setState(state);
        PhoneAudioService.playAlongChanged();
    }

    /** Starting or listening: the phone has (or is getting) Kodi's sound */
    public static boolean isActive() {
        return state == STARTING || state == LISTENING;
    }

    public static int problem() {
        return problem;
    }

    @Nullable
    public static String detail() {
        return detail;
    }

    public static int step() {
        return step;
    }

    public static boolean restartedForOutput() {
        return restartedForOutput;
    }

    @Nullable
    public static String kodiSystem() {
        return kodiSystem;
    }

    public static boolean onLibreElec() {
        String s = kodiSystem;
        return s == null || s.contains("LibreELEC") || s.contains("CoreELEC");
    }

    static boolean hasListeners() {
        return !listeners.isEmpty();
    }

    static void setStep(int stringRes) {
        step = stringRes;
        setState(state);
    }

    static void setKodiSystem(@Nullable String system) {
        kodiSystem = system;
    }

    /** Ends with a problem (or none): the window shows it and what can be done */
    static void setProblem(int p, @Nullable String d) {
        problem = p;
        detail = d;
        if (p != NO_OUTPUT) restartedForOutput = false;
    }

    public static void addListener(Listener l) {
        listeners.addIfAbsent(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    static void setState(final int s) {
        state = s;
        main.post(() -> {
            for (Listener l : listeners) l.onPhoneAudioChanged(s);
        });
    }

    /** Starts it the way that suits this Kodi: Snapserver when there is one (or LibreELEC can have it), else along */
    public static void start(Context context) {
        start(context, false);
    }

    /** Starts playing along, Snapserver or not */
    public static void startPlayAlong(Context context) {
        start(context, true);
    }

    private static void start(Context context, boolean along) {
        if (isActive()) return;
        waitingFor++;
        problem = NO_PROBLEM;
        detail = null;
        playAlong = -1;
        outputExtraMs = 0;
        Intent i = new Intent(context, PhoneAudioService.class).setAction(PhoneAudioService.ACTION_START)
                .putExtra(PhoneAudioService.EXTRA_PLAY_ALONG, along);
        ContextCompat.startForegroundService(context, i);
    }

    // ---- Getting Kodi ready: the add-on installed, Kodi restarted; then it starts by itself

    private static final long POLL_MS = 3000;
    private static final long ADDON_WAIT_MS = 5 * 60 * 1000, RESTART_WAIT_MS = 3 * 60 * 1000;
    /** Which wait is on (a newer one, or a start, ends the older) */
    private static int waitingFor;

    /**
     * Opens Snapserver's page on the TV (or, failing that, Kodi's add-on browser with it in), so it's Install there,
     * and starts once Kodi has it
     */
    public static void installAddon(final Context context) {
        final Context app = context.getApplicationContext();
        final int my = ++waitingFor;
        final long until = System.currentTimeMillis() + ADDON_WAIT_MS;
        problem = NO_PROBLEM;
        step = R.string.phone_audio_finding_addon;
        setState(WAITING);
        AddonOnTv.show(HostManager.getInstance(app).getConnection(), main, PhoneAudioService.ADDON, "xbmc.service",
                       "snapserver", () -> my == waitingFor && step == R.string.phone_audio_finding_addon,
                       onItsPage -> {
                           if (my != waitingFor || step != R.string.phone_audio_finding_addon) return;
                           setStep(onItsPage ? R.string.phone_audio_on_its_page : R.string.phone_audio_waiting_addon);
                       });
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (my != waitingFor) return;
                new GenericApiMethod("Addons.GetAddonDetails").param("addonid", PhoneAudioService.ADDON)
                        .execute(HostManager.getInstance(app).getConnection(), new ApiCallback<JsonNode>() {
                            @Override
                            public void onSuccess(JsonNode result) {
                                if (my != waitingFor) return;
                                // In: a moment for its service to start, then on with it
                                waitingFor++;
                                attention = true;
                                setState(IDLE);
                                main.postDelayed(() -> start(app), 3000);
                            }

                            @Override
                            public void onError(int errorCode, String description) {
                                if (my != waitingFor) return;
                                if (System.currentTimeMillis() > until) {
                                    setProblem(ADDON_TIMEOUT, null);
                                    setState(IDLE);
                                } else {
                                    main.postDelayed(this::retry, POLL_MS);
                                }
                            }

                            void retry() {
                                if (my == waitingFor) run();
                            }
                        }, main);
            }
        }, POLL_MS);
    }

    /**
     * Restarts Kodi (on LibreELEC, quitting it starts it again), so it sees the Snapserver output; starts once Kodi
     * answers again
     */
    public static void restartKodi(final Context context) {
        final Context app = context.getApplicationContext();
        new GenericApiMethod("Application.Quit").execute(HostManager.getInstance(app).getConnection(), null, null);
        restartedForOutput = true;
        final int my = ++waitingFor;
        final long until = System.currentTimeMillis() + RESTART_WAIT_MS;
        problem = NO_PROBLEM;
        setStep(R.string.phone_audio_restarting);
        setState(WAITING);
        // Give it time to go down first, or the old Kodi answers
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (my != waitingFor) return;
                new GenericApiMethod("JSONRPC.Ping")
                        .execute(HostManager.getInstance(app).getConnection(), new ApiCallback<JsonNode>() {
                            @Override
                            public void onSuccess(JsonNode result) {
                                if (my != waitingFor) return;
                                waitingFor++;
                                attention = true;
                                setState(IDLE);
                                // Kodi answers before its add-ons are all up
                                main.postDelayed(() -> start(app), 5000);
                            }

                            @Override
                            public void onError(int errorCode, String description) {
                                if (my != waitingFor) return;
                                if (System.currentTimeMillis() > until) {
                                    setProblem(KODI_GONE, null);
                                    setState(IDLE);
                                } else {
                                    main.postDelayed(() -> run(), POLL_MS);
                                }
                            }
                        }, main);
            }
        }, 8000);
    }

    /** A wait ended and it's starting by itself: the window should be up (once) */
    private static volatile boolean attention;

    static boolean takeAttention() {
        boolean a = attention;
        attention = false;
        return a;
    }

    /**
     * Someone has to do something on the TV (install the add-on, LibreELEC's settings): the window carries arrows
     * and OK, so it can be done from there
     */
    public static boolean tvNeedsYou() {
        if (state == WAITING) return step != R.string.phone_audio_restarting;
        return state == IDLE && problem == NO_OUTPUT && restartedForOutput;
    }

    /** Stops waiting for the add-on or Kodi */
    public static void cancelWaiting() {
        waitingFor++;
        if (state == WAITING) setState(IDLE);
    }

    /** Opens LibreELEC's settings on the TV (Bluetooth, for its PulseAudio) */
    public static void openLibreElecSettings(Context context) {
        new GenericApiMethod("Addons.ExecuteAddon").param("addonid", "service.libreelec.settings")
                .execute(HostManager.getInstance(context).getConnection(), null, null);
    }

    public static void stop(Context context) {
        if (!isActive()) return;
        context.startService(new Intent(context, PhoneAudioService.class).setAction(PhoneAudioService.ACTION_STOP));
    }

    // ---- The person's settings: in the app's settings (so backups have them), lip sync per Kodi

    static final String PREF_BUFFER = "pref_phone_audio_buffer", PREF_LIP_TRIM = "pref_phone_audio_lip_trim_",
            PREF_ALONG_SHIFT = "pref_phone_audio_along_shift_", PREF_LEDGER = "pref_phone_audio_ledger_";
    private static volatile boolean moved;

    /** The app's settings, with what was kept elsewhere before moved there (once) */
    static SharedPreferences settings(Context context) {
        SharedPreferences s = PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
        if (moved) return s;
        moved = true;
        SharedPreferences old = prefs(context);
        SharedPreferences.Editor e = s.edit();
        SharedPreferences.Editor o = old.edit();
        if (old.contains(KEY_DELAY)) {
            if (!s.contains(PREF_BUFFER)) e.putInt(PREF_BUFFER, old.getInt(KEY_DELAY, DEFAULT_DELAY_MS));
            o.remove(KEY_DELAY);
        }
        int host = hostId(context);
        if (old.contains(KEY_PLAY_ALONG_OFFSET)) {
            if (host >= 0 && !s.contains(PREF_ALONG_SHIFT + host)) {
                e.putInt(PREF_ALONG_SHIFT + host, old.getInt(KEY_PLAY_ALONG_OFFSET, 0));
            }
            o.remove(KEY_PLAY_ALONG_OFFSET);
        }
        if (old.contains(KEY_LIP_TRIM)) {
            if (host >= 0 && !s.contains(PREF_LIP_TRIM + host)) e.putInt(PREF_LIP_TRIM + host, old.getInt(KEY_LIP_TRIM, 0));
            o.remove(KEY_LIP_TRIM);
        }
        for (String k : old.getAll().keySet()) {
            if (k.startsWith("lipsync_ledger_")) {
                String id = k.substring("lipsync_ledger_".length());
                if (!s.contains(PREF_LEDGER + id)) e.putString(PREF_LEDGER + id, old.getString(k, "[]"));
                o.remove(k);
            }
        }
        e.apply();
        o.apply();
        return s;
    }

    private static int hostId(Context context) {
        HostInfo h = HostManager.getInstance(context).getHostInfo();
        return h != null ? h.getId() : -1;
    }

    public static int delayMs(Context context) {
        return settings(context).getInt(PREF_BUFFER, DEFAULT_DELAY_MS);
    }

    /** The phone's own buffer: how long after Kodi a sound is heard here (at the least) */
    public static void setDelayMs(Context context, int ms) {
        int d = Math.max(MIN_DELAY_MS, Math.min(MAX_DELAY_MS, ms));
        settings(context).edit().putInt(PREF_BUFFER, d).apply();
        PhoneAudioService.applyDelay(d);
        PhoneAudioService.lipSyncChanged();
    }

    /**
     * Sound a step earlier, for sound that comes after the picture: Kodi's audio offset for what's playing
     * (Snapserver), or the phone's own (playing along: Kodi's sound is muted then)
     */
    public static void soundEarlier(Context context) {
        if (mode == PLAY_ALONG) setPlayAlongOffsetMs(context, playAlongOffsetMs(context) + PLAY_ALONG_STEP_MS);
        else trimLipSync(context, LIP_STEP_MS);
    }

    public static void soundLater(Context context) {
        if (mode == PLAY_ALONG) setPlayAlongOffsetMs(context, playAlongOffsetMs(context) - PLAY_ALONG_STEP_MS);
        else trimLipSync(context, -LIP_STEP_MS);
    }

    /** Through Snapserver: the picture waits a step longer (sound earlier) or shorter, and it's kept */
    private static void trimLipSync(Context context, int by) {
        setLipTrimMs(context, lipTrimMs(context) + by);
    }

    /** Playing along: how far ahead of Kodi's time the phone plays (lip sync), for this Kodi; kept */
    public static int playAlongOffsetMs(Context context) {
        return settings(context).getInt(PREF_ALONG_SHIFT + hostId(context), 0);
    }

    public static void setPlayAlongOffsetMs(Context context, int ms) {
        int v = Math.max(-PLAY_ALONG_MAX_MS, Math.min(PLAY_ALONG_MAX_MS, ms));
        settings(context).edit().putInt(PREF_ALONG_SHIFT + hostId(context), v).apply();
        setState(state);
    }

    /** Playing along muted Kodi: to be unmuted when it's over (kept in case the app is gone by then) */
    static void rememberMuted(Context context, int hostId) {
        prefs(context).edit().putInt(KEY_UNMUTE_HOST, hostId).apply();
    }

    static void forgetMuted(Context context) {
        prefs(context).edit().remove(KEY_UNMUTE_HOST).apply();
    }


    /** Who the phone is for Snapserver: made once, so it's the same client each time */
    static String clientId(Context context) {
        SharedPreferences p = prefs(context);
        String id = p.getString(KEY_CLIENT_ID, null);
        if (id == null) {
            id = "kinopilot-" + UUID.randomUUID();
            p.edit().putString(KEY_CLIENT_ID, id).apply();
        }
        return id;
    }

    /** Kodi's output from before, to set back when it's over (kept in case the app is gone by then) */
    static void rememberOutput(Context context, int hostId, String device) {
        prefs(context).edit().putString(KEY_RESTORE_DEVICE, device).putInt(KEY_RESTORE_HOST, hostId).apply();
    }

    @Nullable
    static String outputToRestore(Context context, int hostId) {
        SharedPreferences p = prefs(context);
        return p.getInt(KEY_RESTORE_HOST, Integer.MIN_VALUE) == hostId ? p.getString(KEY_RESTORE_DEVICE, null) : null;
    }

    static void forgetOutput(Context context) {
        prefs(context).edit().remove(KEY_RESTORE_DEVICE).remove(KEY_RESTORE_HOST).apply();
    }

    /**
     * Listening ended without Kodi's output set back (the app was stopped meanwhile): sets it back now, so the TV
     * isn't left quiet
     */
    public static void restoreIfLeftOver(final Context context) {
        if (isActive()) return;
        HostInfo host = HostManager.getInstance(context).getHostInfo();
        if (host == null) return;
        final Context app0 = context.getApplicationContext();
        if (prefs(context).getInt(KEY_UNMUTE_HOST, Integer.MIN_VALUE) == host.getId()) {
            new GenericApiMethod("Application.SetMute").param("mute", false)
                    .execute(HostManager.getInstance(context).getConnection(), new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode result) {
                            forgetMuted(app0);
                        }

                        @Override
                        public void onError(int errorCode, String description) {
                        }
                    }, main);
        }
        String device = outputToRestore(context, host.getId());
        if (device == null) return;
        final Context app = context.getApplicationContext();
        KodiAudioOutput.set(HostManager.getInstance(context).getConnection(), main, device,
                            new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                forgetOutput(app);
                Toast.makeText(app, R.string.phone_audio_restored, Toast.LENGTH_LONG).show();
            }

            @Override
            public void onError(int errorCode, String description) {
                // Kodi not reachable now: next time
            }
        });
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
