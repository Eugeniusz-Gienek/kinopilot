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

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.media.AudioAttributesCompat;
import androidx.media.AudioFocusRequestCompat;
import androidx.media.AudioManagerCompat;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.ui.sections.remote.RemoteActivity;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Plays Kodi's sound on the phone while it runs, the way that suits this Kodi, without asking:
 * <ul>
 *     <li>a Snapserver answers on Kodi's machine (LibreELEC's add-on, or one set up by hand): connects to it (see
 *     SnapClient), gets our client onto the stream with Kodi's sound (see SnapControl), switches Kodi's output to
 *     Snapserver; when it ends, Kodi's output is set back to what it was</li>
 *     <li>LibreELEC without the add-on: says so, the window offers to install it</li>
 *     <li>anything else: the phone plays along (PlayAlong)</li>
 * </ul>
 */
public class PhoneAudioService extends Service {
    static final String ACTION_START = "org.xbmc.kore.phoneaudio.START";
    static final String ACTION_STOP = "org.xbmc.kore.phoneaudio.STOP";
    static final String EXTRA_PLAY_ALONG = "play_along";

    static final String ADDON = "service.snapserver";
    private static final int STREAM_PORT = 1704, CONTROL_PORT = 1705;
    private static final String CHANNEL = "phone_audio";
    private static final int NOTIFICATION_ID = 0x50a0d;

    @Nullable private static volatile PhoneAudioService running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    @Nullable private SnapClient client;
    @Nullable private HostInfo host;
    @Nullable private AudioFocusRequestCompat focus;
    @Nullable private PlayAlong along;
    @Nullable private LipSync lipSync;
    @Nullable private WifiManager.WifiLock wifi;
    private boolean noisyListened;
    /** Headphones unplugged (or Bluetooth gone): Kodi's sound back on the TV, not out of the phone's speaker */
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!PhoneAudio.isActive()) return;
            Toast.makeText(getApplicationContext(), R.string.phone_audio_noisy, Toast.LENGTH_LONG).show();
            finish(PhoneAudio.NO_PROBLEM, null, false);
        }
    };
    /** Each start gets a number: answers for an earlier one (stopped meanwhile) are ignored */
    private int attempt;

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    static void applyDelay(int ms) {
        PhoneAudioService s = running;
        if (s != null && s.client != null) s.client.setDelayUs(ms * 1000L);
    }

    /** The phone's delay or the fine-tuning changed: Kodi's picture waits as long (Snapserver) */
    static void lipSyncChanged() {
        final PhoneAudioService s = running;
        if (s == null) return;
        s.handler.post(() -> {
            if (s.lipSync != null) s.lipSync.changed();
        });
    }

    /** Playing along moved on (another file, paused...): the notification says so */
    static void playAlongChanged() {
        final PhoneAudioService s = running;
        if (s == null) return;
        s.handler.post(() -> {
            if (running == s && PhoneAudio.state() == PhoneAudio.LISTENING && PhoneAudio.mode() == PhoneAudio.PLAY_ALONG) {
                s.showNotification(PhoneAudioDialog.playAlongText(s, false));
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            finish(PhoneAudio.NO_PROBLEM, null);
            return START_NOT_STICKY;
        }
        showNotification(getString(R.string.phone_audio_starting));
        boolean alongOnly = intent != null && intent.getBooleanExtra(EXTRA_PLAY_ALONG, false);
        if (PhoneAudio.state() == PhoneAudio.IDLE) begin(alongOnly);
        return START_NOT_STICKY;
    }

    private void begin(boolean alongOnly) {
        running = this;
        PhoneAudio.setMode(PhoneAudio.SNAPSERVER);
        PhoneAudio.setState(PhoneAudio.STARTING);
        HostManager hostManager = HostManager.getInstance(this);
        host = hostManager.getHostInfo();
        if (host == null) {
            finish(PhoneAudio.NO_HOST, null);
            return;
        }
        final int my = ++attempt;
        final HostConnection connection = hostManager.getConnection();
        if (alongOnly) {
            playAlong(my);
            return;
        }
        PhoneAudio.setStep(R.string.phone_audio_step_check);
        probe(my, 0, connection);
    }

    /**
     * Is a Snapserver answering on Kodi's machine? The first look decides the way; after that (the add-on was just
     * turned on, or is starting) a few more looks
     */
    private void probe(final int my, final int look, final HostConnection connection) {
        final String address = host != null ? host.getAddress() : null;
        if (address == null) return;
        new Thread(() -> {
            boolean open;
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(address, CONTROL_PORT), 1500);
                open = true;
            } catch (Exception e) {
                open = false;
            }
            final boolean answers = open;
            handler.post(() -> {
                if (my != attempt) return;
                if (answers) findOutput(my, connection);
                else if (look == 0) checkAddon(my, connection);
                else if (look < 5) handler.postDelayed(() -> probe(my, look + 1, connection), 1500);
                else finish(PhoneAudio.SNAP_SILENT, null);
            });
        }, "PhoneAudioProbe").start();
    }

    /** No Snapserver answering: is the add-on there (turned off, starting), or what is this Kodi? */
    private void checkAddon(final int my, final HostConnection connection) {
        PhoneAudio.setStep(R.string.phone_audio_step_addon);
        new GenericApiMethod("Addons.GetAddonDetails").param("addonid", ADDON).params("properties", "enabled")
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        if (my != attempt) return;
                        if (result.path("addon").path("enabled").asBoolean(true)) {
                            // There, but not answering yet: starting, perhaps
                            handler.postDelayed(() -> probe(my, 1, connection), 1500);
                            return;
                        }
                        // Installed but turned off: turned on, it starts Snapserver
                        new GenericApiMethod("Addons.SetAddonEnabled").param("addonid", ADDON).param("enabled", true)
                                .execute(connection, new ApiCallback<JsonNode>() {
                                    @Override
                                    public void onSuccess(JsonNode r) {
                                        if (my == attempt) handler.postDelayed(() -> probe(my, 1, connection), 2500);
                                    }

                                    @Override
                                    public void onError(int errorCode, String description) {
                                        if (my == attempt) finish(PhoneAudio.FAILED, description);
                                    }
                                }, handler);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        if (my == attempt) whichSystem(my, connection);
                    }
                }, handler);
    }

    /** No Snapserver anywhere: LibreELEC has the add-on on offer (the window offers it); anything else plays along */
    private void whichSystem(final int my, HostConnection connection) {
        new GenericApiMethod("XBMC.GetInfoLabels").params("labels", "System.OSVersionInfo")
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        if (my != attempt) return;
                        String system = result.path("System.OSVersionInfo").asText("");
                        PhoneAudio.setKodiSystem(system);
                        if (system.contains("LibreELEC")) finish(PhoneAudio.NO_ADDON, null);
                        else playAlong(my);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        if (my == attempt) playAlong(my);
                    }
                }, handler);
    }

    private void playAlong(int my) {
        if (my != attempt || host == null) return;
        PhoneAudio.setMode(PhoneAudio.PLAY_ALONG);
        along = new PlayAlong(this, host);
        along.start();
        listening();
    }

    private void findOutput(final int my, final HostConnection connection) {
        if (my != attempt) return;
        PhoneAudio.setStep(R.string.phone_audio_step_output);
        KodiAudioOutput.find(connection, handler, new KodiAudioOutput.Found() {
            @Override
            public void onFound(@Nullable String snapserver, @Nullable String current,
                                @Nullable String loneDefault) {
                if (my != attempt) return;
                if (snapserver == null) {
                    // LibreELEC's add-on (its Kodi can leave the output out of the list), or a Snapserver set up by hand
                    new GenericApiMethod("Addons.GetAddonDetails").param("addonid", ADDON)
                            .param("properties", GenericApiMethod.array().add("enabled"))
                            .execute(connection, new ApiCallback<JsonNode>() {
                                @Override
                                public void onSuccess(JsonNode result) {
                                    if (my != attempt) return;
                                    boolean on = result.path("addon").path("enabled").asBoolean(false);
                                    if (on && loneDefault != null) connect(my, connection, loneDefault, current);
                                    else finish(PhoneAudio.NO_OUTPUT, null);
                                }

                                @Override
                                public void onError(int errorCode, String description) {
                                    if (my == attempt) finish(PhoneAudio.NO_OUTPUT_OWN, null);
                                }
                            }, handler);
                    return;
                }
                connect(my, connection, snapserver, current);
            }

            @Override
            public void onError(String description) {
                if (my == attempt) finish(PhoneAudio.FAILED, description);
            }
        });
    }

    private void connect(final int my, final HostConnection connection, final String snapserver,
                         @Nullable final String current) {
        final HostInfo h = host;
        if (h == null) return;
        final String clientId = PhoneAudio.clientId(this);
        PhoneAudio.setStep(R.string.phone_audio_step_connect);
        client = new SnapClient(h.getAddress(), STREAM_PORT, clientId, PhoneAudio.delayMs(this) * 1000L,
                                new SnapClient.Listener() {
            @Override
            public void onConnected() {
                // On the client's thread: the control port is a blocking talk
                try (SnapControl control = new SnapControl(h.getAddress(), CONTROL_PORT)) {
                    control.listenToKodi(clientId);
                    handler.post(() -> switchOutput(my, connection, snapserver, current));
                } catch (Exception e) {
                    final String why = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    handler.post(() -> {
                        if (my == attempt) finish(PhoneAudio.FAILED, why);
                    });
                }
            }

            @Override
            public void onFailed(String reason) {
                handler.post(() -> {
                    if (my == attempt) finish(PhoneAudio.FAILED, reason);
                });
            }

            @Override
            public void onUnsupportedCodec(String codec) {
                handler.post(() -> {
                    if (my == attempt) finish(PhoneAudio.CODEC, codec);
                });
            }
        });
        client.start();
    }

    private void switchOutput(final int my, HostConnection connection, String snapserver, @Nullable String current) {
        if (my != attempt || host == null) return;
        if (snapserver.equals(current)) {
            // Already on Snapserver (set by hand): left that way when it ends
            listening();
            return;
        }
        // Remembered first: if the app is gone before it ends, the next start sets it back (PhoneAudio)
        if (current != null) PhoneAudio.rememberOutput(this, host.getId(), current);
        KodiAudioOutput.set(connection, handler, snapserver, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                if (my == attempt) listening();
            }

            @Override
            public void onError(int errorCode, String description) {
                PhoneAudio.forgetOutput(PhoneAudioService.this);
                if (my == attempt) finish(PhoneAudio.FAILED, description);
            }
        });
    }

    private void listening() {
        PhoneAudio.setStep(0);
        PhoneAudio.setState(PhoneAudio.LISTENING);
        requestFocus();
        if (!noisyListened) {
            ContextCompat.registerReceiver(this, noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                                           ContextCompat.RECEIVER_NOT_EXPORTED);
            noisyListened = true;
        }
        if (PhoneAudio.mode() == PhoneAudio.PLAY_ALONG) {
            // The player keeps its own locks
            showNotification(PhoneAudioDialog.playAlongText(this, false));
        } else {
            // The stream mustn't stall when the screen goes off
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null && wifi == null) {
                wifi = wm.createWifiLock(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ?
                                         WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                                         "Kinopilot:phone-audio");
                wifi.setReferenceCounted(false);
                wifi.acquire();
            }
            if (lipSync == null && host != null) {
                lipSync = new LipSync(this, host, handler);
                lipSync.start();
            }
            showNotification(getString(R.string.phone_audio_listening));
            playingSince = -1;
            lastKodiMs = -1;
            final int my = attempt;
            handler.postDelayed(() -> checkSound(my), SOUND_CHECK_MS);
        }
    }

    private static final long SOUND_CHECK_MS = 2000, NO_SOUND_MS = 8000;
    /** Since when Kodi has been playing something with sound (elapsedRealtime), -1 while it isn't */
    private long playingSince = -1;
    /** Kodi's play time at the last look: when it doesn't move on, Kodi isn't really playing (buffering, stuck) */
    private long lastKodiMs = -1;

    /**
     * Kodi playing for a while and no sound at all from Snapserver: Kodi's sound doesn't get there (on LibreELEC
     * usually its Spotify add-on putting the output to sleep). It ends, so the sound is back on the TV, and says why.
     * Never for a video without sound (no audio track) or a silent one (Snapserver sends silence too), and only while
     * Kodi's play time moves on. Once: phone audio has ended then
     */
    private void checkSound(final int my) {
        if (my != attempt || PhoneAudio.state() != PhoneAudio.LISTENING || client == null) return;
        final HostConnection connection = HostManager.getInstance(this).getConnection();
        final Runnable again = () -> handler.postDelayed(() -> checkSound(my), SOUND_CHECK_MS);
        new GenericApiMethod("Player.GetActivePlayers").execute(connection, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode players) {
                if (my != attempt) return;
                JsonNode p = players.path(0);
                if (!p.has("playerid") || "picture".equals(p.path("type").asText())) {
                    playingSince = -1;
                    again.run();
                    return;
                }
                final boolean audio = "audio".equals(p.path("type").asText());
                new GenericApiMethod("Player.GetProperties").param("playerid", p.path("playerid").asInt())
                        .params("properties", "speed", "currentaudiostream", "time")
                        .execute(connection, new ApiCallback<JsonNode>() {
                            @Override
                            public void onSuccess(JsonNode props) {
                                if (my != attempt) return;
                                JsonNode stream = props.path("currentaudiostream");
                                boolean sound = audio || stream.path("index").isInt()
                                                || !stream.path("codec").asText("").isEmpty();
                                long kodiMs = millis(props.path("time"));
                                boolean moving = lastKodiMs >= 0 && kodiMs != lastKodiMs;
                                lastKodiMs = kodiMs;
                                if (props.path("speed").asInt(0) == 0 || !sound || !moving) {
                                    playingSince = -1;
                                } else {
                                    long now = android.os.SystemClock.elapsedRealtime();
                                    if (playingSince < 0) playingSince = now;
                                    SnapClient c = client;
                                    long last = Math.max(playingSince, c == null ? 0 : c.lastChunkAt());
                                    if (now - last >= NO_SOUND_MS) {
                                        noSound(my, connection);
                                        return;
                                    }
                                }
                                again.run();
                            }

                            @Override
                            public void onError(int errorCode, String description) {
                                if (my == attempt) again.run();
                            }
                        }, handler);
            }

            @Override
            public void onError(int errorCode, String description) {
                if (my == attempt) again.run();
            }
        }, handler);
    }

    private static long millis(JsonNode t) {
        return ((t.path("hours").asLong() * 60 + t.path("minutes").asLong()) * 60 + t.path("seconds").asLong()) * 1000
               + t.path("milliseconds").asLong();
    }

    /** Says so, with LibreELEC's fix where its Snapserver add-on is there */
    private void noSound(final int my, HostConnection connection) {
        GenericApiMethod details = new GenericApiMethod("Addons.GetAddonDetails").param("addonid", ADDON);
        details.execute(connection, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                if (my == attempt) finish(PhoneAudio.NO_SOUND_LE, null);
            }

            @Override
            public void onError(int errorCode, String description) {
                if (my == attempt) finish(PhoneAudio.NO_SOUND, null);
            }
        }, handler);
    }

    /**
     * Ends it: the stream stops, Kodi's output goes back to what it was
     * @param problem Why (PhoneAudio's problems), NO_PROBLEM when it was asked to stop
     */
    private void finish(int problem, @Nullable String detail) {
        finish(problem, detail, true);
    }

    /** @param note A note that the sound is back on the TV (not when another note says so already) */
    private void finish(int problem, @Nullable String detail, boolean note) {
        attempt++;
        SnapClient c = client;
        client = null;
        if (c != null) c.stop();
        boolean wasAlong = along != null;
        if (lipSync != null) {
            lipSync.stop();
            lipSync = null;
        }
        if (along != null) {
            along.release();
            along = null;
        }
        if (wifi != null) {
            wifi.release();
            wifi = null;
        }
        if (noisyListened) {
            unregisterReceiver(noisy);
            noisyListened = false;
        }
        abandonFocus();
        HostManager hostManager = HostManager.getInstance(this);
        HostInfo h = host != null ? host : hostManager.getHostInfo();
        String device = h != null ? PhoneAudio.outputToRestore(this, h.getId()) : null;
        final Context app = getApplicationContext();
        if (device != null) {
            KodiAudioOutput.set(hostManager.getConnection(), handler, device, new ApiCallback<JsonNode>() {
                @Override
                public void onSuccess(JsonNode result) {
                    PhoneAudio.forgetOutput(app);
                }

                @Override
                public void onError(int errorCode, String description) {
                    // Kept: set back when the remote is opened next (PhoneAudio.restoreIfLeftOver)
                }
            });
        }
        boolean wasListening = PhoneAudio.state() == PhoneAudio.LISTENING;
        PhoneAudio.setProblem(problem, detail);
        PhoneAudio.setStep(0);
        PhoneAudio.setState(PhoneAudio.IDLE);
        running = null;
        if (problem != PhoneAudio.NO_PROBLEM && !PhoneAudio.hasListeners()) {
            // No screen to show it in (the app is in the background): a note, the window says more later
            Toast.makeText(app, PhoneAudioDialog.problemText(app, problem, detail), Toast.LENGTH_LONG).show();
        } else if (note && problem == PhoneAudio.NO_PROBLEM && wasListening && (device != null || wasAlong)) {
            Toast.makeText(app, R.string.phone_audio_back_on_tv, Toast.LENGTH_SHORT).show();
        }
        androidx.core.app.ServiceCompat.stopForeground(this, androidx.core.app.ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (PhoneAudio.isActive() && running == this) finish(PhoneAudio.NO_PROBLEM, null);
        super.onDestroy();
    }

    /** Another app playing (or a call) takes the sound: listening ends, Kodi's sound goes back to the TV */
    private void requestFocus() {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        focus = new AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributesCompat.Builder()
                                            .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                                            .setContentType(AudioAttributesCompat.CONTENT_TYPE_MOVIE)
                                            .build())
                .setOnAudioFocusChangeListener(change -> {
                    if (change == AudioManager.AUDIOFOCUS_LOSS) {
                        finish(PhoneAudio.FOCUS_LOST, null);
                    }
                }, handler)
                .build();
        AudioManagerCompat.requestAudioFocus(am, focus);
    }

    private void abandonFocus() {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null && focus != null) AudioManagerCompat.abandonAudioFocusRequest(am, focus);
        focus = null;
    }

    private void showNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null &&
            nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.phone_audio_channel),
                                                                 NotificationManager.IMPORTANCE_LOW));
        }
        int immutable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, RemoteActivity.class),
                                                       PendingIntent.FLAG_UPDATE_CURRENT | immutable);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, PhoneAudioService.class)
                .setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT | immutable);
        Notification n = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_round_headphones_24)
                .setContentTitle(getString(R.string.phone_audio_title))
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setContentIntent(open)
                .addAction(R.drawable.ic_round_stop_24, getString(R.string.phone_audio_stop_short), stop)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
    }
}
