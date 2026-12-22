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

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSourceBitmapLoader;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.session.CacheBitmapLoader;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import org.xbmc.kore.host.HostInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

/**
 * Plays Kodi's files on the phone, also with the screen off: the notification, the lock screen, headphones and
 * Bluetooth buttons control it. Notes where things were left (see {@link ResumePoints}).
 */
@OptIn(markerClass = UnstableApi.class)
public class PlayerService extends MediaSessionService {
    private static final long NOTE_EVERY_MS = 5000;

    private ExoPlayer player;
    private MediaSession session;
    private final Handler main = new Handler(Looper.getMainLooper());

    /** The item playing and where it was, last time looked: saved when it changes or stops */
    private MediaItem noted;
    private long notedPosition, notedDuration;

    @Override
    public void onCreate() {
        super.onCreate();
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(this)
                                               .setDataSourceFactory(KodiStream.dataSources(this)))
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                                                                 .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                                                                 .build(), true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .setSeekBackIncrementMs(10_000)
                .setSeekForwardIncrementMs(30_000)
                .build();
        player.addListener(listener);

        Intent open = new Intent(this, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent activity = PendingIntent.getActivity(this, 0, open,
                                                           PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        session = new MediaSession.Builder(this, player)
                .setSessionActivity(activity)
                .setCallback(new Callback())
                .setBitmapLoader(new CacheBitmapLoader(new DataSourceBitmapLoader(
                        MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor()),
                        KodiStream.dataSources(this))))
                .build();
    }

    @Nullable
    @Override
    public MediaSession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
        return session;
    }

    /** Swiped away from the recent apps: music carries on, anything else stops */
    @Override
    public void onTaskRemoved(@Nullable Intent rootIntent) {
        PlayItem item = PlayItem.of(player.getCurrentMediaItem());
        if (!player.getPlayWhenReady() || player.getMediaItemCount() == 0 || (item != null && item.video)) {
            note();
            save();
            player.stop();
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        note();
        save();
        if (session != null) session.release();
        if (player != null) player.release();
        session = null;
        player = null;
        super.onDestroy();
    }

    // ---- Where things were left

    private final Runnable noteLater = new Runnable() {
        @Override
        public void run() {
            note();
            if (player != null && player.isPlaying()) main.postDelayed(this, NOTE_EVERY_MS);
        }
    };

    private void note() {
        if (player == null) return;
        MediaItem item = player.getCurrentMediaItem();
        long duration = player.getDuration();
        if (item == null || duration == C.TIME_UNSET) return;
        noted = item;
        notedPosition = player.getCurrentPosition();
        notedDuration = duration;
    }

    private void save() {
        save(noted, notedPosition, notedDuration);
    }

    private void save(MediaItem item, long position, long duration) {
        PlayItem p = PlayItem.of(item);
        if (p == null || !p.video) return;
        ResumePoints.save(this, PlayItem.hostOf(item), p, position, duration, main);
    }

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            main.removeCallbacks(noteLater);
            if (isPlaying) {
                main.post(noteLater);
            } else {
                note();
                save();
            }
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            if (noted != null && noted != mediaItem) {
                // Played to its end, or left for another one
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) save(noted, notedDuration, notedDuration);
                else save();
            }
            noted = null;
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_ENDED && noted != null) {
                save(noted, notedDuration, notedDuration);
                noted = null;
            }
        }
    };

    /**
     * What a controller hands over comes without its address (sessions don't pass that on): built again here from
     * what it carries
     */
    private final class Callback implements MediaSession.Callback {
        @NonNull
        @Override
        public ListenableFuture<List<MediaItem>> onAddMediaItems(@NonNull MediaSession mediaSession,
                                                                 @NonNull MediaSession.ControllerInfo controller,
                                                                 @NonNull List<MediaItem> mediaItems) {
            List<MediaItem> ready = new ArrayList<>(mediaItems.size());
            // Only Kinopilot hands things to play (other apps may control what plays, not fetch with Kodi's login)
            if (!getPackageName().equals(controller.getPackageName())) return Futures.immediateFuture(ready);
            for (MediaItem m : mediaItems) {
                PlayItem p = PlayItem.fromBundle(m.requestMetadata.extras);
                int hostId = m.requestMetadata.extras == null ? -1 : m.requestMetadata.extras.getInt("host", -1);
                HostInfo host = ResumePoints.host(PlayerService.this, hostId);
                if (p != null && host != null) ready.add(p.toMediaItem(host, hostId));
                else if (m.requestMetadata.mediaUri != null)
                    ready.add(m.buildUpon().setUri(m.requestMetadata.mediaUri).build());
                else if (m.localConfiguration != null) ready.add(m);
            }
            return Futures.immediateFuture(ready);
        }
    }
}
