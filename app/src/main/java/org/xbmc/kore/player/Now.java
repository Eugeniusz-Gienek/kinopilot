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
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.Format;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.analytics.AnalyticsListener;

import org.xbmc.kore.utils.LogUtils;

/**
 * What the player is doing right now: which decoders really work on it, and how that goes. For the technical details.
 * In a queue the next one's format comes a moment before its turn, so nothing is cleared when that begins. Main thread only.
 */
@OptIn(markerClass = UnstableApi.class)
final class Now implements AnalyticsListener {
    private static final String TAG = LogUtils.makeLogTag(Now.class);
    static final Now INSTANCE = new Now();

    private Now() { }

    @Nullable String videoDecoder, audioDecoder;
    @Nullable Format videoFormat, audioFormat;
    int dropped;

    void newItem() {
        dropped = 0;
        note("the next one");
    }

    /** From another thread */
    void later(String what) {
        new Handler(Looper.getMainLooper()).post(() -> note(what));
    }

    void note(String what) {
        LogUtils.LOGD(TAG, what);
    }

    @Override
    public void onVideoDecoderInitialized(@NonNull EventTime t, @NonNull String name, long at, long took) {
        videoDecoder = name;
        note("video decoder " + name + ", ready in " + took + " ms");
    }

    @Override
    public void onVideoDecoderReleased(@NonNull EventTime t, @NonNull String name) {
        if (name.equals(videoDecoder)) videoDecoder = null;
    }

    @Override
    public void onAudioDecoderInitialized(@NonNull EventTime t, @NonNull String name, long at, long took) {
        audioDecoder = name;
        note("sound decoder " + name + ", ready in " + took + " ms");
    }

    @Override
    public void onAudioDecoderReleased(@NonNull EventTime t, @NonNull String name) {
        if (name.equals(audioDecoder)) audioDecoder = null;
    }

    @Override
    public void onVideoInputFormatChanged(@NonNull EventTime t, @NonNull Format format, @Nullable DecoderReuseEvaluation reuse) {
        videoFormat = format;
        note("video format " + Format.toLogString(format));
    }

    @Override
    public void onAudioInputFormatChanged(@NonNull EventTime t, @NonNull Format format, @Nullable DecoderReuseEvaluation reuse) {
        audioFormat = format;
        note("sound format " + Format.toLogString(format));
    }

    @Override
    public void onVideoDisabled(@NonNull EventTime t, @NonNull DecoderCounters counters) {
        // Its decoder can stay for the next one, and nobody says so then. When it goes, that's said
        videoFormat = null;
    }

    @Override
    public void onAudioDisabled(@NonNull EventTime t, @NonNull DecoderCounters counters) {
        audioFormat = null;
    }

    @Override
    public void onDroppedVideoFrames(@NonNull EventTime t, int count, long tookMs) {
        dropped += count;
        note(count + " pictures dropped within " + tookMs + " ms");
    }

    @Override
    public void onPlayerError(@NonNull EventTime t, @NonNull PlaybackException e) {
        note("ERROR " + e.getErrorCodeName() + ": " + e.getCause());
    }
}
