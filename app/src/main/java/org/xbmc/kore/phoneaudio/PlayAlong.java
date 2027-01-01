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
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Base64;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.player.SoundRenderers;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.jsonrpc.type.FilesType;
import org.xbmc.kore.player.Edl;
import org.xbmc.kore.player.KodiEdl;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Kodi's sound on the phone without anything on Kodi's side: the phone plays the same file as Kodi (from Kodi's web
 * server), only its sound, kept in step with Kodi, while Kodi is muted.
 * <p>
 * In step: Kodi is asked for its playing time a few times a second (KodiClock). To start, the phone seeks a little
 * ahead of Kodi, waits until loaded, and starts at the moment Kodi gets there; from then on it plays a touch
 * faster or slower (pitch kept) to stay on Kodi, and jumps again if far off. Paused, sought or the next file on
 * Kodi: the phone follows.
 * <p>
 * Only what Kodi plays from files (its sources, the library): add-on streams and live TV can't be played along
 * with. Then Kodi's sound stays on (or comes back to) the TV, and the window says why.
 * <p>
 * Everything here runs on its own thread; Kodi is asked over HTTP (its own connection: nothing on Kodi's port 9090).
 */
@OptIn(markerClass = UnstableApi.class)
final class PlayAlong {
    /** What the window shows */
    static final int WAITING = 0, LOADING = 1, ON = 2, PAUSED = 3, CANT_ADDON = 4, CANT_DISC = 5, CANT_CODEC = 6,
            CANT_ERROR = 7;

    private static final long POLL_MS = 300, POLL_FAST_MS = 120, TICK_MS = 200, ITEM_EVERY_MS = 2500;
    /** Off by more than this (twice in a row): jump instead of catching up */
    private static final long JUMP_MS = 300;
    /**
     * Just started: the sound takes a while to come out (Bluetooth: 150 to 300 ms), and the position stands still
     * till then. Left alone this long, then measured
     */
    private static final long SETTLE_MS = 1500;
    /** Close enough: normal speed */
    private static final long CLOSE_MS = 12;
    private static final float MAX_CORRECTION = 0.04f;
    /** Answers from Kodi before jumping to it: fewer and its time can be 200 ms off */
    private static final int ANSWERS_TO_JUMP = 4;

    private final Context context;
    private final HostInfo host;
    private final HostConnection kodi;
    private final HandlerThread thread;
    private final Handler h;
    private final KodiClock clock = new KodiClock();
    private ExoPlayer exo;

    private int playerId = -1;
    private boolean video;
    @Nullable private String file;
    @Nullable private String title;
    /** What Kodi leaves out of it: its time is without that. Null: not known yet */
    @Nullable private Edl edl;
    private int kodiAudio = -1;
    private long lastItemCheck;
    /** Kodi's length and list position of what it plays: when they change, it's another file */
    @Nullable private String lastWhich;
    private boolean polling;
    private boolean released;

    /** Seeking ahead and waiting to be loaded */
    private boolean seeking;
    private long seekStarted;
    /** How far ahead to seek: how long loading after a seek takes here, learnt */
    private long leadMs = 900;
    private boolean running;
    @Nullable private Runnable scheduledStart;
    private float speed = 1f;
    /** How long the sound takes to come out here once started: started that much early (learnt; Bluetooth more) */
    private long startEarlyMs = 60;
    private long startedAt;
    private boolean settled;
    private int farOff;
    private int status = -1;
    private boolean following;

    /** Kodi muted by us (to be unmuted when it ends or can't be followed) */
    private boolean mutedByUs;

    PlayAlong(Context context, HostInfo host) {
        this.context = context.getApplicationContext();
        this.host = host;
        kodi = new HostConnection(host);
        kodi.setProtocol(HostConnection.PROTOCOL_HTTP);
        thread = new HandlerThread("PlayAlong");
        thread.start();
        h = new Handler(thread.getLooper());
    }

    void start() {
        h.post(() -> {
            DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(8000)
                    .setReadTimeoutMs(15000);
            if (host.getUsername() != null && !host.getUsername().isEmpty()) {
                Map<String, String> headers = new HashMap<>();
                String token = Base64.encodeToString((host.getUsername() + ":" + host.getPassword())
                                                             .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                headers.put("Authorization", "Basic " + token);
                http.setDefaultRequestProperties(headers);
            }
            exo = new ExoPlayer.Builder(context, new SoundRenderers(context))
                    .setLooper(thread.getLooper())
                    .setMediaSourceFactory(new DefaultMediaSourceFactory(context).setDataSourceFactory(http))
                    .setAudioAttributes(new AudioAttributes.Builder()
                                                .setUsage(C.USAGE_MEDIA)
                                                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                                                .build(), false)
                    .setHandleAudioBecomingNoisy(false)
                    .setWakeMode(C.WAKE_MODE_NETWORK)
                    .build();
            exo.setTrackSelectionParameters(exo.getTrackSelectionParameters().buildUpon()
                                                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                                    .setTrackTypeDisabled(C.TRACK_TYPE_IMAGE, true)
                                                    .build());
            exo.addListener(listener);
            setStatus(WAITING, null);
            polling = true;
            poll();
            h.postDelayed(tick, TICK_MS);
        });
    }

    /** Stops playing, gives Kodi its sound back */
    void release() {
        h.post(() -> {
            released = true;
            polling = false;
            h.removeCallbacksAndMessages(null);
            if (exo != null) {
                exo.removeListener(listener);
                exo.release();
                exo = null;
            }
            unmuteKodi();
            // A moment for the unmute to go out
            h.postDelayed(() -> {
                kodi.disconnect();
                thread.quitSafely();
            }, 2000);
        });
    }

    // ---- Asking Kodi

    private void poll() {
        if (!polling || released) return;
        long now = SystemClock.elapsedRealtime();
        if (playerId < 0 || now - lastItemCheck > ITEM_EVERY_MS) {
            lastItemCheck = now;
            checkItem();
            return;
        }
        final long sent = SystemClock.elapsedRealtime();
        GenericApiMethod props = new GenericApiMethod("Player.GetProperties").param("playerid", playerId);
        if (video) props.params("properties", "time", "speed", "totaltime", "position", "currentaudiostream");
        else props.params("properties", "time", "speed", "totaltime", "position");
        props.execute(kodi, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode r) {
                if (released) return;
                long received = SystemClock.elapsedRealtime();
                JsonNode t = r.path("time");
                long ms = ((t.path("hours").asLong() * 60 + t.path("minutes").asLong()) * 60 +
                           t.path("seconds").asLong()) * 1000 + t.path("milliseconds").asLong();
                // Another file (the next in the list, say): found out now, not at the next item check
                String which = r.path("totaltime").toString() + r.path("position").asInt(-1);
                if (lastWhich != null && !which.equals(lastWhich)) {
                    lastWhich = which;
                    lastItemCheck = 0;
                    again();
                    return;
                }
                lastWhich = which;
                if (edl != null) clock.add(sent, received, edl.real(ms), r.path("speed").asDouble(0));
                if (video) {
                    int audio = r.path("currentaudiostream").path("index").asInt(-1);
                    if (audio != kodiAudio) {
                        kodiAudio = audio;
                        if (exo != null) pickAudioTrack(exo.getCurrentTracks());
                    }
                }
                again();
            }

            @Override
            public void onError(int errorCode, String description) {
                // Kodi stopped (the player is gone) or didn't answer: the item check finds out
                playerId = -1;
                again();
            }
        }, h);
    }

    private void again() {
        if (!polling || released) return;
        boolean fast = seeking || (clock.playing() && clock.answers() < ANSWERS_TO_JUMP);
        h.postDelayed(this::poll, fast ? POLL_FAST_MS : POLL_MS);
    }

    /** What Kodi plays (a video or music player), and the file */
    private void checkItem() {
        new GenericApiMethod("Player.GetActivePlayers").execute(kodi, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode r) {
                if (released) return;
                int id = -1;
                boolean isVideo = false;
                for (JsonNode p : r) {
                    String type = p.path("type").asText("");
                    if ("video".equals(type) || "audio".equals(type)) {
                        id = p.path("playerid").asInt(-1);
                        isVideo = "video".equals(type);
                        break;
                    }
                }
                if (id < 0) {
                    nothingPlaying();
                    again();
                    return;
                }
                playerId = id;
                video = isVideo;
                new GenericApiMethod("Player.GetItem").param("playerid", id)
                        .params("properties", "file", "title", "artist", "showtitle")
                        .execute(kodi, new ApiCallback<JsonNode>() {
                            @Override
                            public void onSuccess(JsonNode result) {
                                if (released) return;
                                JsonNode item = result.path("item");
                                String f = item.path("file").asText("");
                                if (!f.equals(file)) load(f, titleOf(item));
                                again();
                            }

                            @Override
                            public void onError(int errorCode, String description) {
                                again();
                            }
                        }, h);
            }

            @Override
            public void onError(int errorCode, String description) {
                again();
            }
        }, h);
    }

    private static String titleOf(JsonNode item) {
        String t = item.path("title").asText("");
        if (t.isEmpty()) t = item.path("label").asText("");
        JsonNode artist = item.path("artist");
        if (artist.isArray() && artist.size() > 0 && !artist.get(0).asText("").isEmpty()) {
            t = artist.get(0).asText() + " – " + t;
        } else if (!item.path("showtitle").asText("").isEmpty()) {
            t = item.path("showtitle").asText() + " – " + t;
        }
        return t;
    }

    private void nothingPlaying() {
        playerId = -1;
        if (file != null) {
            file = null;
            title = null;
            clock.reset();
            stopPhone();
        }
        setStatus(WAITING, null);
    }

    // ---- The file

    /** What Kodi plays from that path can't be played along with: why (one of the CANT_), or -1 when it can */
    static int whyNot(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.startsWith("plugin://") || p.startsWith("pvr://") || p.startsWith("addons://") ||
            p.startsWith("upnp://")) {
            return CANT_ADDON;
        }
        if (p.startsWith("stack://") || p.endsWith(".iso") || p.endsWith(".ifo") || p.endsWith(".bdmv") ||
            p.contains("/video_ts/") || p.startsWith("dvd://") || p.startsWith("bluray://")) {
            return CANT_DISC;
        }
        return -1;
    }

    private void load(final String path, String name) {
        file = path;
        lastWhich = null;
        title = name;
        clock.reset();
        stopPhone();
        int why = whyNot(path);
        if (why >= 0) {
            cant(why, null);
            return;
        }
        setStatus(LOADING, null);
        edl = video ? null : Edl.NONE;
        if (video) KodiEdl.of(context, host, path, h, is -> {
            if (!released && path.equals(file)) edl = is == null ? Edl.NONE : is;
        });
        muteKodi();
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            play(path);
            return;
        }
        new Files.PrepareDownload(path).execute(kodi, new ApiCallback<FilesType.PrepareDownloadReturnType>() {
            @Override
            public void onSuccess(FilesType.PrepareDownloadReturnType result) {
                if (released || !path.equals(file)) return;
                play(host.getHttpURL() + "/" + result.path);
            }

            @Override
            public void onError(int errorCode, String description) {
                if (!released && path.equals(file)) cant(CANT_ERROR, description);
            }
        }, h);
    }

    private void play(String url) {
        if (exo == null) return;
        exo.setMediaItem(MediaItem.fromUri(url));
        exo.setPlayWhenReady(false);
        exo.prepare();
        seeking = false;
        running = false;
    }

    private void stopPhone() {
        cancelStart();
        seeking = false;
        running = false;
        following = false;
        if (exo != null) {
            exo.stop();
            exo.clearMediaItems();
        }
        setSpeed(1f);
    }

    /** Can't be followed: Kodi's sound back on the TV until something that can be */
    private void cant(int why, @Nullable String detail) {
        stopPhone();
        unmuteKodi();
        setStatus(why, detail);
    }

    // ---- Keeping in step

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (released) return;
            step();
            h.postDelayed(this, TICK_MS);
        }
    };

    /** Where the phone should be now: Kodi's time, plus the lip sync offset */
    private long target(long now) {
        return clock.kodiAt(now) + PhoneAudio.playAlongOffsetMs(context);
    }

    private void step() {
        if (exo == null || file == null || status >= CANT_ADDON) return;
        if (exo.getPlaybackState() == Player.STATE_IDLE || exo.getCurrentMediaItem() == null) return;
        boolean jumped = clock.takeJump();
        if (!clock.playing()) {
            // Paused, fast forward or rewind: the phone waits where Kodi stands
            cancelStart();
            seeking = false;
            running = false;
            following = false;
            if (exo.getPlayWhenReady()) exo.setPlayWhenReady(false);
            long still = clock.stillAt();
            if (still >= 0 && exo.getPlaybackState() != Player.STATE_BUFFERING) {
                long at = still + PhoneAudio.playAlongOffsetMs(context);
                if (Math.abs(exo.getCurrentPosition() - at) > 100) exo.seekTo(Math.max(0, at));
                setStatus(PAUSED, null);
            }
            return;
        }
        if (clock.answers() < ANSWERS_TO_JUMP) return;
        long now = SystemClock.elapsedRealtime();
        if (jumped && (running || seeking)) {
            jumpAhead(now);
            return;
        }
        if (seeking) {
            if (exo.getPlaybackState() == Player.STATE_READY && scheduledStart == null) loaded(now);
            return;
        }
        if (!running) {
            jumpAhead(now);
            return;
        }
        if (now - startedAt < SETTLE_MS) return;
        long error = exo.getCurrentPosition() - target(now);
        if (!settled) {
            // How late the sound really started: next time it starts that much earlier
            settled = true;
            if (Math.abs(error) > 40) startEarlyMs = Math.max(0, Math.min(800, startEarlyMs - error));
            if (Math.abs(error) > JUMP_MS) {
                jumpAhead(now);
                return;
            }
        }
        if (Math.abs(error) > JUMP_MS) {
            if (++farOff >= 2) {
                farOff = 0;
                jumpAhead(now);
            }
            return;
        }
        farOff = 0;
        setSpeed(correction(error));
        if (!following) {
            following = true;
            setStatus(ON, null);
        }
    }

    /** The speed that brings the phone back on Kodi in about two seconds (phone ahead: error > 0, slower) */
    static float correction(long errorMs) {
        if (Math.abs(errorMs) <= CLOSE_MS) return 1f;
        float c = -errorMs / 2000f;
        c = Math.max(-MAX_CORRECTION, Math.min(MAX_CORRECTION, c));
        return Math.round((1f + c) * 200f) / 200f;
    }

    private void jumpAhead(long now) {
        if (exo == null) return;
        cancelStart();
        running = false;
        seeking = true;
        following = false;
        seekStarted = now;
        setSpeed(1f);
        exo.setPlayWhenReady(false);
        exo.seekTo(Math.max(0, target(now) + leadMs));
    }

    /** Loaded after the jump: starts when Kodi gets there, or jumps further if it already has */
    private void loaded(long now) {
        long took = now - seekStarted;
        long wait = exo.getCurrentPosition() - target(now);
        if (wait < startEarlyMs + 20) {
            leadMs = Math.min(5000, Math.max(leadMs * 3 / 2, took + 400));
            jumpAhead(now);
            return;
        }
        // Next time: what it took, and a margin
        leadMs = Math.max(400, Math.min(5000, (leadMs + took + 300) / 2));
        scheduledStart = () -> {
            scheduledStart = null;
            if (exo == null || !seeking) return;
            seeking = false;
            running = true;
            settled = false;
            farOff = 0;
            startedAt = SystemClock.elapsedRealtime();
            exo.setPlayWhenReady(true);
        };
        h.postDelayed(scheduledStart, wait - startEarlyMs);
    }

    private void cancelStart() {
        if (scheduledStart != null) {
            h.removeCallbacks(scheduledStart);
            scheduledStart = null;
        }
    }

    private void setSpeed(float s) {
        if (s == speed || exo == null) return;
        speed = s;
        exo.setPlaybackParameters(new PlaybackParameters(s));
    }

    // ---- The sound track

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onTracksChanged(Tracks tracks) {
            pickAudioTrack(tracks);
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            switch (error.errorCode) {
                case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
                case PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED:
                case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED:
                case PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES:
                    cant(CANT_CODEC, currentCodec());
                    break;
                default:
                    cant(CANT_ERROR, error.getErrorCodeName());
                    break;
            }
        }
    };

    @Nullable
    private String currentCodec() {
        if (exo == null) return null;
        Format f = exo.getAudioFormat();
        return f != null ? codecName(f) : null;
    }

    private static String codecName(Format f) {
        String m = f.sampleMimeType != null ? f.sampleMimeType : f.codecs;
        if (m == null) return "?";
        int slash = m.indexOf('/');
        String n = slash >= 0 ? m.substring(slash + 1) : m;
        if (n.startsWith("vnd.dts")) return "DTS";
        if (n.equals("true-hd")) return "TrueHD";
        if (n.equals("ac3")) return "AC3";
        if (n.equals("eac3") || n.equals("eac3-joc")) return "E-AC3";
        return n.toUpperCase(Locale.ROOT);
    }

    /**
     * The sound track Kodi plays (its index among the file's sound tracks); if the phone can't play that one,
     * another in the same language, or any it can
     */
    private void pickAudioTrack(Tracks tracks) {
        if (exo == null || status >= CANT_ADDON) return;
        List<Tracks.Group> audio = new ArrayList<>();
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() == C.TRACK_TYPE_AUDIO) audio.add(g);
        }
        if (audio.isEmpty()) return;
        Tracks.Group wanted = kodiAudio >= 0 && kodiAudio < audio.size() ? audio.get(kodiAudio) : audio.get(0);
        Tracks.Group pick = null;
        if (wanted.isSupported()) {
            pick = wanted;
        } else {
            String lang = wanted.getTrackFormat(0).language;
            for (Tracks.Group g : audio) {
                if (g.isSupported() && lang != null && lang.equals(g.getTrackFormat(0).language)) {
                    pick = g;
                    break;
                }
            }
            if (pick == null) {
                for (Tracks.Group g : audio) {
                    if (g.isSupported()) {
                        pick = g;
                        break;
                    }
                }
            }
        }
        if (pick == null) {
            cant(CANT_CODEC, codecName(wanted.getTrackFormat(0)));
            return;
        }
        if (pick.isSelected()) return;
        TrackSelectionParameters p = exo.getTrackSelectionParameters().buildUpon()
                .setOverrideForType(new TrackSelectionOverride(pick.getMediaTrackGroup(), 0))
                .build();
        exo.setTrackSelectionParameters(p);
        // Another track loads from where it is: back in step from there
        if (running) jumpAhead(SystemClock.elapsedRealtime());
    }

    // ---- Kodi quiet meanwhile

    private void muteKodi() {
        if (mutedByUs) return;
        new GenericApiMethod("Application.GetProperties").params("properties", "muted")
                .execute(kodi, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        if (released || mutedByUs || r.path("muted").asBoolean(false)) return;
                        mutedByUs = true;
                        PhoneAudio.rememberMuted(context, host.getId());
                        new GenericApiMethod("Application.SetMute").param("mute", true).execute(kodi, null, null);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                    }
                }, h);
    }

    private void unmuteKodi() {
        if (!mutedByUs) return;
        mutedByUs = false;
        new GenericApiMethod("Application.SetMute").param("mute", false)
                .execute(kodi, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        PhoneAudio.forgetMuted(context);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        // Kept: unmuted when the remote is opened next (PhoneAudio.restoreIfLeftOver)
                    }
                }, h);
    }

    private void setStatus(int s, @Nullable String detail) {
        if (s == status && s != CANT_ERROR && s != CANT_CODEC) return;
        status = s;
        PhoneAudio.setPlayAlong(s, title, detail);
    }
}
