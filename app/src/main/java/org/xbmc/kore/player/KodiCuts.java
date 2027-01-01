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
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.ui.sections.playlists.PlaylistFiles;

/**
 * Jumps over what isn't to be played on Kodi, as anybody could with a remote: it goes to another place, or on to the next
 * one. So it works with any Kodi and needs nothing there, as long as the app is connected to it.
 */
public final class KodiCuts implements CutStore.Changed {
    /** Over HTTP Kodi doesn't say when somebody has moved it */
    private static final long NOT_TOLD_MS = 3000;
    /** Kodi writes down where it was left a moment after it has left it */
    private static final long LEFT_MS = 2500;
    /** And it needs a moment to go on to the next one. Told twice, it would leave one out */
    private static final long CHANGES_MS = 4000;
    private static final long LONGEST_MS = 30 * 60_000;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CutWatch watch = new CutWatch();
    private final PowerManager.WakeLock awake;
    @Nullable private HostConnection kodi;
    private int player;
    @Nullable private String file;
    private long length;
    /** What Kodi leaves out itself. Null: not known yet */
    @Nullable private Edl edl;
    /** Kodi's length when that was asked */
    private long edlFor;
    private final Runnable look = this::look;
    private long changesUntil;
    /** What's answered late doesn't count */
    private int round;

    public KodiCuts(Context context) {
        this.context = context.getApplicationContext();
        PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kinopilot:cuts");
        awake.setReferenceCounted(false);
        CutStore.listen(this);
    }

    public void release() {
        stops();
        CutStore.leave(this);
    }

    /** A video plays there (again) */
    public void plays(HostConnection kodi, int player, @Nullable String file) {
        this.kodi = kodi;
        this.player = player;
        if (file == null || !PlaylistFiles.canKeep(file)) {
            stops();
            return;
        }
        if (!file.equals(this.file)) {
            this.file = file;
            changesUntil = 0;
            length = 0;
            watch.begins(Cuts.NONE);
            findOut(kodi, 0);
        }
        look();
    }

    /** Somebody has moved it */
    public void moved() {
        if (file != null) look();
    }

    public void paused() {
        round++;
        main.removeCallbacks(look);
        if (awake.isHeld()) awake.release();
    }

    public void stops() {
        paused();
        file = null;
    }

    @Override
    public void changed(String which) {
        if (CutStore.same(which, file)) look();
    }

    /** In Kodi's time, and without what Kodi does itself */
    private Cuts cuts(Edl itself) {
        return PlayerSettings.on(context, PlayerSettings.CUTS) ? itself.left(CutStore.of(context, file).cuts(length)) : Cuts.NONE;
    }

    /** Kodi reads it when it starts a video. So that's the time to read it here, too */
    private void findOut(HostConnection k, long total) {
        String f = file;
        edl = null;
        edlFor = total;
        KodiEdl.of(context, k.getHostInfo(), f, main, is -> {
            if (k != kodi || f == null || !f.equals(file) || edlFor != total) return;
            edl = is != null ? is : Edl.NONE;
            unsure = is == null;
            look();
        });
    }

    /** Kodi didn't say. Then its length tells */
    private boolean unsure;

    private Edl guess(String f, long total) {
        CutStore.Known k = CutStore.of(context, f);
        Edl itself = Edl.like(k.cuts(), k.lengthMs);
        boolean whole = Math.abs(total - k.lengthMs) <= CutStore.SAME_LENGTH_MS, less = Math.abs(itself.length(total) - k.lengthMs) <= CutStore.SAME_LENGTH_MS;
        return !whole && less ? itself : Edl.NONE;
    }

    private void look() {
        main.removeCallbacks(look);
        HostConnection k = kodi;
        String f = file;
        if (k == null || f == null) return;
        int my = ++round;
        new GenericApiMethod("Player.GetProperties").param("playerid", player).params("properties", "time", "totaltime", "speed").execute(k, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode p) {
                if (my == round) at(k, f, Handoff.millis(p.path("time")), Handoff.millis(p.path("totaltime")), p.path("speed").asInt());
            }

            @Override
            public void onError(int errorCode, String description) {
                // It's between two videos or gone, and whoever has started this says so then. Or the network was away
                if (my == round) main.postDelayed(look, NOT_TOLD_MS);
            }
        }, main);
    }

    private void at(HostConnection k, String f, long ms, long total, int speed) {
        // It hasn't got that far yet
        if (total <= 0) {
            main.postDelayed(look, 300);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now < changesUntil && ms > NOT_TOLD_MS) {
            main.postDelayed(look, 500);
            return;
        }
        changesUntil = 0;
        // It's on its way, and looks again then
        if (edl == null) return;
        if (edlFor == 0) edlFor = total;
        if (edlFor != total) {
            // The same video once more, and somebody has changed something meanwhile
            findOut(k, total);
            return;
        }
        if (unsure) {
            edl = guess(f, total);
            unsure = false;
        }
        Edl itself = edl;
        long all = itself.length(total);
        if (length != all) {
            length = all;
            CutFinder.maybe(context, k.getHostInfo(), f, all);
            KodiSkips.plays(context, k.getHostInfo(), f);
        }
        if (speed != 1 || CutsSheet.isAbout(f)) {
            if (speed != 0) main.postDelayed(look, 1000);
            return;
        }
        Cuts cuts = cuts(itself);
        watch.set(cuts);
        switch (watch.at(ms, now, total)) {
            case CutWatch.JUMP:
                Now.INSTANCE.note("Kodi goes from " + ms + " to " + watch.value());
                seek(k, player, watch.value());
                later(1500, cuts, ms);
                break;
            case CutWatch.END:
                Now.INSTANCE.note("Kodi goes on to the next one at " + ms);
                changesUntil = now + CHANGES_MS;
                end(k, cuts.begins());
                main.postDelayed(look, 500);
                main.postDelayed(() -> playedToItsEnd(k, f), LEFT_MS);
                break;
            case CutWatch.LOOK:
                boolean told = k.getProtocol() == HostConnection.PROTOCOL_TCP;
                later(told ? watch.value() : Math.min(NOT_TOLD_MS, watch.value()), cuts, ms);
                break;
            default:
        }
    }

    private interface Then {
        void then(JsonNode r);
    }

    private void ask(HostConnection k, GenericApiMethod what, Then then) {
        what.execute(k, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode r) {
                then.then(r);
            }

            @Override
            public void onError(int errorCode, String description) {
                // Then it isn't there any more, or it's tried again in a moment
            }
        }, main);
    }

    /** On to the next one. For the last one Kodi has no next one, and with only one in the queue it just plays on then */
    private void end(HostConnection k, long begins) {
        int p = player;
        ask(k, new GenericApiMethod("Player.GetProperties").param("playerid", p).params("properties", "playlistid", "position", "repeat"), r -> {
            String repeat = r.path("repeat").asText("off");
            int list = r.path("playlistid").asInt(-1), at = r.path("position").asInt(-1);
            if ("one".equals(repeat)) {
                seek(k, p, begins);
            } else if (list < 0) {
                ask(k, new GenericApiMethod("Player.Stop").param("playerid", p), x -> { });
            } else {
                ask(k, new GenericApiMethod("Playlist.GetProperties").param("playlistid", list).params("properties", "size"), q -> {
                    int size = q.path("size").asInt(1);
                    if (size > 1 && (at < size - 1 || "all".equals(repeat))) {
                        ask(k, new GenericApiMethod("Player.GoTo").param("playerid", p).param("to", "next"), x -> { });
                    } else if ("all".equals(repeat)) {
                        seek(k, p, begins);
                    } else {
                        ask(k, new GenericApiMethod("Player.Stop").param("playerid", p), x -> { });
                    }
                });
            }
        });
    }

    private static void seek(HostConnection k, int player, long to) {
        new GenericApiMethod("Player.Seek").param("playerid", player).param("value", GenericApiMethod.object().set("time", Handoff.time(to))).execute(k, null, null);
    }

    /** The phone may be in somebody's pocket: it stays awake as long as there's something to come */
    private void later(long in, Cuts cuts, long ms) {
        main.postDelayed(look, in);
        int next = cuts.after(ms);
        if (next >= 0) awake.acquire(Math.min(LONGEST_MS, cuts.from(next) - ms + 10_000));
        else if (awake.isHeld()) awake.release();
    }

    /** Kodi has seen it being left before its end. Without this it would ask on the TV whether to go on with the credits */
    private void playedToItsEnd(HostConnection k, String f) {
        new GenericApiMethod("Files.GetFileDetails").param("file", f).param("media", "video").params("properties", "playcount", "resume").execute(k, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode r) {
                JsonNode d = r.path("filedetails");
                if (d.path("resume").path("position").asDouble(0) <= 0) return;
                new GenericApiMethod("Files.SetFileDetails").param("file", f).param("media", "video").param("playcount", d.path("playcount").asInt(0) + 1)
                        .param("resume", GenericApiMethod.object().put("position", 0)).execute(k, null, null);
            }

            @Override
            public void onError(int errorCode, String description) { }
        }, main);
    }
}
