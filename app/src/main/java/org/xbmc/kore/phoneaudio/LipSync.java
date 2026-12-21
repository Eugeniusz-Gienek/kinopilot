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
import android.content.SharedPreferences;
import android.os.Handler;

import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import org.json.JSONArray;
import org.json.JSONException;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lip sync through Snapserver, by itself: the phone plays Kodi's sound a while after Kodi (its buffer, and more
 * for a slow output like Bluetooth), so Kodi's picture is made to wait as long: each video's audio offset is set
 * to what it was, plus that (a positive offset makes Kodi's picture later; plus the person's own fine-tuning,
 * kept). When listening ends, or the video is about
 * to end, the offset goes back.
 * <p>
 * Kodi keeps a video's offset when it stops with one that isn't the default. For a video that stops while
 * listening, the offset it had before is kept here, and put back the next time Kinopilot sees it play.
 */
final class LipSync {
    private static final long POLL_MS = 1500;
    /** This close to the end, the offset goes back, so Kodi doesn't keep ours */
    private static final long END_MS = 3000;
    private static final double STEP = 0.025, RANGE = 10;
    private static final int LEDGER_MAX = 300;

    private final Context context;
    private final HostInfo host;
    private final HostConnection kodi;
    private final Handler h;
    private boolean running;

    private int playerId = -1;
    /** The video it's set for, its offset from before, and what was set */
    @Nullable private String file;
    private double original;
    private double applied = Double.NaN;
    private boolean ending;
    private final Runnable poll = this::poll;

    LipSync(Context context, HostInfo host, Handler h) {
        this.context = context.getApplicationContext();
        this.host = host;
        this.h = h;
        kodi = new HostConnection(host);
        kodi.setProtocol(HostConnection.PROTOCOL_HTTP);
    }

    void start() {
        running = true;
        poll();
    }

    /** Puts the offset back for what plays (if it's still the video it was set for) */
    void stop() {
        running = false;
        h.removeCallbacks(poll);
        PhoneAudio.setLipSyncMs(-1);
        final String f = file;
        final int id = playerId;
        file = null;
        if (f != null && id >= 0 && !Double.isNaN(applied)) {
            final double back = original;
            new GenericApiMethod("Player.GetItem").param("playerid", id).params("properties", "file")
                    .execute(kodi, new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode result) {
                            if (f.equals(result.path("item").path("file").asText(""))) {
                                setBack(context, kodi, host.getId(), id, f, back);
                            }
                        }

                        @Override
                        public void onError(int errorCode, String description) {
                        }
                    }, h);
        }
        h.postDelayed(kodi::disconnect, 5000);
    }

    /** The phone's delay or the fine-tuning changed: set again */
    void changed() {
        if (running && file != null && !ending) apply();
    }

    /** How long the picture should wait, in ms: the phone's buffer, what a slow output added, the fine-tuning */
    private int waitMs() {
        return PhoneAudio.delayMs(context) + PhoneAudio.outputExtraMs() + PhoneAudio.lipTrimMs(context);
    }

    private void poll() {
        if (!running) return;
        new GenericApiMethod("Player.GetActivePlayers").execute(kodi, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode r) {
                if (!running) return;
                int id = -1;
                for (JsonNode p : r) {
                    if ("video".equals(p.path("type").asText(""))) id = p.path("playerid").asInt(-1);
                }
                if (id < 0) {
                    // Nothing (or music) playing: what ended with our offset is in the ledger
                    file = null;
                    PhoneAudio.setLipSyncMs(-1);
                    next();
                    return;
                }
                final int player = id;
                new GenericApiMethod("Player.GetItem").param("playerid", id).params("properties", "file")
                        .execute(kodi, new ApiCallback<JsonNode>() {
                            @Override
                            public void onSuccess(JsonNode item) {
                                if (!running) return;
                                String f = item.path("item").path("file").asText("");
                                if (f.isEmpty()) {
                                    next();
                                } else if (!f.equals(file)) {
                                    newVideo(player, f);
                                } else {
                                    checkEnd();
                                }
                            }

                            @Override
                            public void onError(int errorCode, String description) {
                                next();
                            }
                        }, h);
            }

            @Override
            public void onError(int errorCode, String description) {
                next();
            }
        }, h);
    }

    private void next() {
        if (running) h.postDelayed(poll, POLL_MS);
    }

    private void newVideo(final int id, final String f) {
        playerId = id;
        file = f;
        ending = false;
        applied = Double.NaN;
        new GenericApiMethod("Player.GetAudioDelay").execute(kodi, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode r) {
                if (!running || !f.equals(file)) return;
                // Ours from an earlier time, kept by Kodi: what it was before that counts
                Double before = ledgerGet(context, host.getId(), f);
                original = before != null ? before : r.path("offset").asDouble(0);
                ledgerPut(context, host.getId(), f, original);
                apply();
                next();
            }

            @Override
            public void onError(int errorCode, String description) {
                next();
            }
        }, h);
    }

    private void apply() {
        final String f = file;
        if (f == null) return;
        // Kodi's offset moves the picture only: positive, the picture comes later (waits for the sound)
        double target = Math.round((original + waitMs() / 1000.0) / STEP) * STEP;
        target = Math.max(-RANGE, Math.min(RANGE, target));
        if (target == applied) return;
        final double t = target;
        new GenericApiMethod("Player.SetAudioDelay").param("playerid", playerId)
                .param("offset", JsonNodeFactory.instance.numberNode(t))
                .execute(kodi, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        if (!f.equals(file)) return;
                        applied = r.path("offset").asDouble(t);
                        PhoneAudio.setLipSyncMs((int) Math.round((applied - original) * 1000));
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                    }
                }, h);
    }

    /** Near the end: the offset back before Kodi keeps it (and on again if it's sought back from there) */
    private void checkEnd() {
        new GenericApiMethod("Player.GetProperties").param("playerid", playerId)
                .params("properties", "time", "totaltime")
                .execute(kodi, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        if (!running || file == null) return;
                        long left = ms(r.path("totaltime")) - ms(r.path("time"));
                        if (ms(r.path("totaltime")) > 0 && left < END_MS && !ending) {
                            ending = true;
                            applied = Double.NaN;
                            PhoneAudio.setLipSyncMs(-1);
                            setBack(context, kodi, host.getId(), playerId, file, original);
                        } else if (ending && left > END_MS + 5000) {
                            ending = false;
                            ledgerPut(context, host.getId(), file, original);
                            apply();
                        }
                        next();
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        next();
                    }
                }, h);
    }

    private static long ms(JsonNode t) {
        return ((t.path("hours").asLong() * 60 + t.path("minutes").asLong()) * 60 + t.path("seconds").asLong()) *
               1000 + t.path("milliseconds").asLong();
    }

    private static void setBack(final Context context, HostConnection kodi, final int hostId, int playerId,
                                final String file, double offset) {
        new GenericApiMethod("Player.SetAudioDelay").param("playerid", playerId)
                .param("offset", JsonNodeFactory.instance.numberNode(offset))
                .execute(kodi, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        ledgerRemove(context, hostId, file);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                    }
                }, null);
    }

    // ---- Videos that ended with our offset: put back the next time they play

    private static final Set<String> fixing = ConcurrentHashMap.newKeySet();

    /** Kodi plays something (seen by Kinopilot, not listening): one that kept our offset gets its own back */
    static void kodiPlays(Context context, int playerId, @Nullable String type, @Nullable String file) {
        if (file == null || !"video".equals(type)) return;
        if (PhoneAudio.state() == PhoneAudio.LISTENING && PhoneAudio.mode() == PhoneAudio.SNAPSERVER) return;
        HostInfo host = HostManager.getInstance(context).getHostInfo();
        if (host == null) return;
        Double before = ledgerGet(context, host.getId(), file);
        if (before == null || !fixing.add(file)) return;
        final Context app = context.getApplicationContext();
        final int hostId = host.getId();
        new GenericApiMethod("Player.SetAudioDelay").param("playerid", playerId)
                .param("offset", JsonNodeFactory.instance.numberNode(before))
                .execute(HostManager.getInstance(context).getConnection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        fixing.remove(file);
                        ledgerRemove(app, hostId, file);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        fixing.remove(file);
                    }
                }, null);
    }

    /** In the app's settings, so a backup has it: a new phone puts those offsets back too */
    private static SharedPreferences prefs(Context context) {
        return PhoneAudio.settings(context);
    }

    static synchronized int ledgerSize(Context context, int hostId) {
        int n = 0;
        JSONArray l = ledger(context, hostId);
        for (int i = 0; i < l.length(); i++) if (l.optJSONArray(i) != null) n++;
        return n;
    }

    private static synchronized JSONArray ledger(Context context, int hostId) {
        try {
            return new JSONArray(prefs(context).getString(PhoneAudio.PREF_LEDGER + hostId, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    @Nullable
    static synchronized Double ledgerGet(Context context, int hostId, String file) {
        JSONArray l = ledger(context, hostId);
        for (int i = 0; i < l.length(); i++) {
            JSONArray e = l.optJSONArray(i);
            if (e != null && file.equals(e.optString(0))) return e.optDouble(1, 0);
        }
        return null;
    }

    static synchronized void ledgerPut(Context context, int hostId, String file, double offset) {
        JSONArray l = ledger(context, hostId), out = new JSONArray();
        for (int i = 0; i < l.length(); i++) {
            JSONArray e = l.optJSONArray(i);
            if (e != null && !file.equals(e.optString(0))) out.put(e);
        }
        try {
            out.put(new JSONArray().put(file).put(offset));
        } catch (JSONException ignored) {
        }
        // The oldest go first when it's long
        while (out.length() > LEDGER_MAX) out.remove(0);
        prefs(context).edit().putString(PhoneAudio.PREF_LEDGER + hostId, out.toString()).apply();
    }

    static synchronized void ledgerRemove(Context context, int hostId, String file) {
        JSONArray l = ledger(context, hostId), out = new JSONArray();
        for (int i = 0; i < l.length(); i++) {
            JSONArray e = l.optJSONArray(i);
            if (e != null && !file.equals(e.optString(0))) out.put(e);
        }
        prefs(context).edit().putString(PhoneAudio.PREF_LEDGER + hostId, out.toString()).apply();
    }
}
