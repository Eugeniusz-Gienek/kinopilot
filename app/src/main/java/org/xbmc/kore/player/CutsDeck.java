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

import android.os.Handler;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Player;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

/** Where a video plays while somebody sets its beginning and end: on the phone or on Kodi */
abstract class CutsDeck {
    /** Where it is, or -1 if something else plays by now, or nothing */
    abstract long at();

    /** 0: not known yet */
    abstract long length();

    /** From there on, also if it was paused */
    abstract void playFrom(long ms);

    void close() { }

    static final class OnPhone extends CutsDeck {
        private final String file;

        OnPhone(String file) {
            this.file = file;
        }

        @Nullable
        private Player player() {
            Player p = PlayerService.player();
            PlayItem i = p == null ? null : PlayItem.of(p.getCurrentMediaItem());
            return i != null && CutStore.same(i.file, file) ? p : null;
        }

        @Override
        long at() {
            Player p = player();
            return p == null ? -1 : p.getCurrentPosition();
        }

        @Override
        long length() {
            Player p = player();
            return p == null || p.getDuration() == C.TIME_UNSET ? 0 : p.getDuration();
        }

        @Override
        void playFrom(long ms) {
            Player p = player();
            if (p == null) return;
            p.seekTo(ms);
            p.play();
        }
    }

    static final class OnKodi extends CutsDeck {
        private static final long ASK_MS = 1000;
        private final HostConnection kodi;
        private final Handler main;
        private final String file;
        private int player = -1, speed;
        private long ms = -1, askedAt, length;
        private final Runnable ask = this::ask;
        private boolean closed;

        OnKodi(HostConnection kodi, Handler main, String file) {
            this.kodi = kodi;
            this.main = main;
            this.file = file;
            ask();
        }

        private interface Then {
            void then(JsonNode r);
        }

        private void call(GenericApiMethod what, Then then) {
            what.execute(kodi, new ApiCallback<JsonNode>() {
                @Override
                public void onSuccess(JsonNode r) {
                    if (!closed) then.then(r);
                }

                @Override
                public void onError(int errorCode, String description) {
                    ms = -1;
                }
            }, main);
        }

        /** Once a second. In between it's reckoned */
        private void ask() {
            main.removeCallbacks(ask);
            if (closed) return;
            main.postDelayed(ask, ASK_MS);
            call(new GenericApiMethod("Player.GetActivePlayers"), players -> {
                int is = -1;
                for (JsonNode p : players) if ("video".equals(p.path("type").asText())) is = p.path("playerid").asInt();
                player = is;
                if (is < 0) {
                    ms = -1;
                    return;
                }
                call(new GenericApiMethod("Player.GetItem").param("playerid", is).params("properties", "file"), i -> {
                    if (!CutStore.same(i.path("item").path("file").asText(""), file)) {
                        ms = -1;
                        return;
                    }
                    call(new GenericApiMethod("Player.GetProperties").param("playerid", player).params("properties", "time", "totaltime", "speed"), p -> {
                        ms = Handoff.millis(p.path("time"));
                        speed = p.path("speed").asInt();
                        askedAt = SystemClock.elapsedRealtime();
                        long total = Handoff.millis(p.path("totaltime"));
                        if (total > 0) length = total;
                    });
                });
            });
        }

        @Override
        long at() {
            return ms < 0 ? -1 : Math.min(length, ms + (speed == 1 ? SystemClock.elapsedRealtime() - askedAt : 0));
        }

        @Override
        long length() {
            return length;
        }

        @Override
        void playFrom(long to) {
            if (ms < 0 || player < 0) return;
            boolean stood = speed == 0;
            call(new GenericApiMethod("Player.Seek").param("playerid", player).param("value", GenericApiMethod.object().set("time", Handoff.time(to))), r -> {
                if (stood) call(new GenericApiMethod("Player.PlayPause").param("playerid", player).param("play", true), x -> ask());
                else ask();
            });
        }

        @Override
        void close() {
            closed = true;
            main.removeCallbacks(ask);
        }
    }
}
