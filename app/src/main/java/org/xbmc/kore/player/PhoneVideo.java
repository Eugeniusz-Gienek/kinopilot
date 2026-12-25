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
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;

import java.util.Arrays;

/** Shows what the phone's decoders make, and watches that it's on time */
@OptIn(markerClass = UnstableApi.class)
final class PhoneVideo extends MediaCodecVideoRenderer {
    private static final int KEPT = 64;
    /** One that's sent later than that before its time would be late through no fault of the screen */
    private static final long LEAST_NS = 5_000_000;
    private static final int SILENT_AFTER = 30;

    private final OnTime onTime;
    /** The player's position, and when it was there */
    private long positionUs, atUs;
    /** The last pictures: which one, when it's due, and what the screen was told */
    private final long[] times = new long[KEPT], due = new long[KEPT], told = new long[KEPT];
    private int next, echoes;

    PhoneVideo(Context context, Builder builder) {
        super(builder);
        onTime = new OnTime(context);
    }

    @Override
    protected void onCodecInitialized(@NonNull String name, @NonNull MediaCodecAdapter.Configuration c, long at, long took) {
        super.onCodecInitialized(name, c, at, took);
        onTime.video(name + " " + c.format.width + "×" + c.format.height);
        echoes = 0;
        MediaCodecAdapter codec = getCodec();
        // Before Android 14 the time is a guess
        if (codec == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            OnTime.silent = true;
            return;
        }
        Handler here = Util.createHandlerForCurrentLooper();
        codec.setOnFrameRenderedListener((of, timeUs, shownNs) -> {
            if (of == getCodec()) shown(timeUs, shownNs);
        }, here);
    }

    @Override
    public void render(long positionUs, long elapsedRealtimeUs) throws ExoPlaybackException {
        this.positionUs = positionUs;
        atUs = elapsedRealtimeUs;
        super.render(positionUs + (long) (onTime.soonerNs() / 1000 * getPlaybackSpeed()), elapsedRealtimeUs);
    }

    @Override
    protected void renderOutputBufferV21(@NonNull MediaCodecAdapter codec, int index, long presentationTimeUs, long releaseTimeNs) {
        if (getState() == STATE_STARTED) {
            long timeUs = presentationTimeUs + getOutputStreamOffsetUs();
            long earlyUs = (long) ((timeUs - positionUs) / getPlaybackSpeed()) - (SystemClock.elapsedRealtime() * 1000 - atUs);
            if (earlyUs * 1000 - onTime.soonerNs() > LEAST_NS) {
                times[next] = timeUs;
                due[next] = System.nanoTime() + earlyUs * 1000;
                told[next] = releaseTimeNs;
                next = (next + 1) % KEPT;
            }
        }
        super.renderOutputBufferV21(codec, index, presentationTimeUs, releaseTimeNs);
    }

    private void shown(long timeUs, long shownNs) {
        for (int n = 0; n < KEPT; n++) {
            if (times[n] != timeUs || told[n] == 0) continue;
            // Many phones just repeat what they were told
            if (Math.abs(shownNs - told[n]) < 1000) {
                if (++echoes >= SILENT_AFTER) OnTime.silent = true;
            } else {
                echoes = 0;
                onTime.shown(shownNs - due[n]);
            }
            told[n] = 0;
            return;
        }
    }

    @Override
    protected void onPositionReset(long positionUs, boolean joining, boolean toKeyFrame) throws ExoPlaybackException {
        super.onPositionReset(positionUs, joining, toKeyFrame);
        again();
    }

    @Override
    protected void onStarted() {
        super.onStarted();
        again();
    }

    @Override
    public void handleMessage(int type, @Nullable Object message) throws ExoPlaybackException {
        super.handleMessage(type, message);
        if (type == MSG_SET_VIDEO_OUTPUT) again();
    }

    private void again() {
        Arrays.fill(told, 0);
        onTime.again();
    }
}
