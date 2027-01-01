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
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;

/** Jumps over what isn't to be played in the phone's player */
final class PhoneCuts implements Player.Listener, CutStore.Changed {
    private final Context context;
    private final Player player;
    private final Handler main;
    /** It's as if it had been played to its end */
    private final Runnable atItsEnd;
    private final CutWatch watch = new CutWatch();
    @Nullable private String file;
    /** Goes on with the video */
    private long time, timeAt;
    private final Runnable look = this::look;

    PhoneCuts(Context context, Player player, Handler main, Runnable atItsEnd) {
        this.context = context;
        this.player = player;
        this.main = main;
        this.atItsEnd = atItsEnd;
        player.addListener(this);
        CutStore.listen(this);
    }

    void release() {
        CutStore.leave(this);
        player.removeListener(this);
        main.removeCallbacks(look);
    }

    private long length() {
        long d = player.getDuration();
        return d == C.TIME_UNSET ? 0 : d;
    }

    private Cuts cuts() {
        return PlayerSettings.on(context, PlayerSettings.CUTS) ? CutStore.of(context, file).cuts(length()) : Cuts.NONE;
    }

    @Override
    public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
        PlayItem p = PlayItem.of(item);
        file = p == null ? null : p.file;
        watch.begins(cuts());
        look();
    }

    @Override
    public void onTimelineChanged(@NonNull Timeline timeline, int reason) {
        // Now its length is known, and that says whether they're for this one
        if (length() <= 0 || file == null) return;
        PlayItem p = PlayItem.of(player.getCurrentMediaItem());
        if (p != null && p.video) CutFinder.maybe(context, ResumePoints.host(context, PlayItem.hostOf(player.getCurrentMediaItem())), file, length());
        watch.set(cuts());
        look();
    }

    @Override
    public void changed(String which) {
        if (!CutStore.same(which, file)) return;
        watch.set(cuts());
        look();
    }

    @Override
    public void onIsPlayingChanged(boolean playing) {
        clock();
        look();
    }

    @Override
    public void onPlaybackParametersChanged(@NonNull PlaybackParameters p) {
        clock();
        look();
    }

    @Override
    public void onPositionDiscontinuity(@NonNull Player.PositionInfo from, @NonNull Player.PositionInfo to, int reason) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) look();
    }

    private float speed = 1;

    private long clock() {
        long now = SystemClock.elapsedRealtime();
        time += (long) ((now - timeAt) * speed);
        timeAt = now;
        speed = player.getPlaybackParameters().speed;
        return time;
    }

    private void look() {
        main.removeCallbacks(look);
        if (file == null || length() <= 0) return;
        // Somebody is just setting them, and has to hear what's there
        if (CutsSheet.isAbout(file)) {
            main.postDelayed(look, 1000);
            return;
        }
        switch (watch.at(player.getCurrentPosition(), clock(), length())) {
            case CutWatch.JUMP:
                player.seekTo(watch.value());
                break;
            case CutWatch.END:
                end();
                break;
            case CutWatch.LOOK:
                if (player.isPlaying()) main.postDelayed(look, Math.max(20, (long) (watch.value() / Math.max(0.1f, speed))));
                break;
            default:
        }
    }

    private void end() {
        if (player.getRepeatMode() == Player.REPEAT_MODE_ONE) {
            player.seekTo(0);
            return;
        }
        atItsEnd.run();
        if (player.hasNextMediaItem()) player.seekToNextMediaItem();
        else player.seekTo(length());
    }
}
