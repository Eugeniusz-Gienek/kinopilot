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
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.video.DecoderVideoRenderer;
import androidx.media3.exoplayer.video.VideoFrameReleaseHelper;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

/** Shows what SoftPictures decodes, each picture at its time */
@OptIn(markerClass = UnstableApi.class)
final class SoftVideo extends DecoderVideoRenderer {
    private static final int MOST_THREADS = 8;
    /** Back to doing everything after that long without a late one */
    private static final long HURRY_MS = 2000;
    private static final int ENOUGH_FAILURES = 30;
    /**
     * Big pictures need a while from here to the screen (4K in full colour is 25 MB each). They're only handed over 30 ms
     * before their time, so the time is told to be that much later
     */
    private static final long AHEAD_US = 20_000;

    @Nullable private SoftPictures decoder;
    private long screen;
    private int turned, failures;
    private float speed = 1;
    /** The player's position, and when it was there */
    private long positionUs, atUs;
    private long lateAt;
    private final OnTime onTime;
    /** Finds the refresh of the screen that's closest, as for the phone's decoders */
    private final VideoFrameReleaseHelper refreshes;
    private long number;

    SoftVideo(Context context, long joiningMs, Handler handler, VideoRendererEventListener listener, int droppedToNotify) {
        super(joiningMs, handler, listener, droppedToNotify);
        onTime = new OnTime(context);
        refreshes = new VideoFrameReleaseHelper(context.getApplicationContext());
    }

    @NonNull
    @Override
    public String getName() {
        return "SoftVideo";
    }

    @Override
    public int supportsFormat(@NonNull Format f) {
        if (!MimeTypes.isVideo(f.sampleMimeType)) return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE);
        if (Soft.decoder(f.sampleMimeType) == null) return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE);
        if (f.cryptoType != C.CRYPTO_TYPE_NONE) return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_DRM);
        return RendererCapabilities.create(C.FORMAT_HANDLED, ADAPTIVE_NOT_SEAMLESS, TUNNELING_NOT_SUPPORTED);
    }

    @NonNull
    @Override
    protected SoftPictures createDecoder(@NonNull Format f, @Nullable CryptoConfig crypto) throws Soft.Failed {
        turned = f.rotationDegrees;
        lateAt = 0;
        onTime.video("FFmpeg " + f.width + "×" + f.height);
        refreshes.setSurfaceMediaFrameRate(f.frameRate);
        return decoder = new SoftPictures(f, Math.min(MOST_THREADS, Runtime.getRuntime().availableProcessors()));
    }

    @Override
    protected void setDecoderOutputMode(int mode) {
        // There's just the surface
    }

    @Override
    public void setPlaybackSpeed(float now, float wanted) throws ExoPlaybackException {
        super.setPlaybackSpeed(now, wanted);
        speed = now;
        refreshes.onPlaybackSpeed(now);
    }

    @Override
    public void render(long positionUs, long elapsedRealtimeUs) throws ExoPlaybackException {
        this.positionUs = positionUs;
        atUs = elapsedRealtimeUs;
        super.render(positionUs + (long) ((AHEAD_US + onTime.soonerNs() / 1000) * speed), elapsedRealtimeUs);
    }

    @Override
    protected boolean shouldDropOutputBuffer(long earlyUs, long elapsedRealtimeUs) {
        return super.shouldDropOutputBuffer(earlyUs + (long) (AHEAD_US * speed), elapsedRealtimeUs);
    }

    /** When it should be on the screen (in the time of System.nanoTime), or 0: now */
    private long due(long timeUs) {
        if (getState() != STATE_STARTED) return 0;
        long early = (long) ((timeUs - positionUs) / speed) - (SystemClock.elapsedRealtime() * 1000 - atUs);
        return early * 1000 <= onTime.soonerNs() ? 0 : System.nanoTime() + early * 1000;
    }

    @Override
    protected void onStarted() {
        super.onStarted();
        refreshes.onStarted();
        onTime.again();
    }

    @Override
    protected void onStopped() {
        super.onStopped();
        refreshes.onStopped();
    }

    @Override
    protected void onPositionReset(long positionUs, boolean joining, boolean toKeyFrame) throws ExoPlaybackException {
        super.onPositionReset(positionUs, joining, toKeyFrame);
        refreshes.onPositionReset();
        onTime.again();
    }

    @Override
    protected void renderOutputBufferToSurface(@NonNull VideoDecoderOutputBuffer buffer, @NonNull Surface surface) throws Soft.Failed {
        try {
            if (screen == 0) screen = Soft.screen();
            long due = due(buffer.timeUs);
            // The screen can wait with it until then
            long when = due == 0 ? 0 : refreshes.adjustReleaseTime(due - onTime.soonerNs(), buffer.timeUs, C.TIME_UNSET, number++);
            int answer = screen == 0 ? -1 : Soft.show(screen, surface, ((SoftPictures.Picture) buffer).frame, turned, when, due);
            for (long late; screen != 0 && (late = Soft.late(screen)) != Soft.NOT_YET; )
                if (late == Soft.NEVER) OnTime.silent = true;
                else onTime.shown(late);
            if (answer == Soft.DONE) failures = 0;
            // A surface may be on its way out
            else if (answer != Soft.NO_SURFACE || ++failures > ENOUGH_FAILURES)
                throw new Soft.Failed("The picture can't be shown (" + answer + ")");
        } finally {
            buffer.release();
        }
        if (decoder != null && lateAt > 0 && SystemClock.elapsedRealtime() - lateAt > HURRY_MS) {
            lateAt = 0;
            decoder.hurry(false);
        }
    }

    @Override
    protected void dropOutputBuffer(@NonNull VideoDecoderOutputBuffer buffer) {
        super.dropOutputBuffer(buffer);
        lateAt = SystemClock.elapsedRealtime();
        if (decoder != null) decoder.hurry(true);
    }

    @Override
    public void handleMessage(int type, @Nullable Object message) throws ExoPlaybackException {
        // Somebody else's turn, or there's another one: never two on the same surface
        if (type == MSG_SET_VIDEO_OUTPUT && screen != 0) Soft.leave(screen);
        super.handleMessage(type, message);
        if (type != MSG_SET_VIDEO_OUTPUT) return;
        refreshes.onSurfaceChanged(message instanceof Surface ? (Surface) message : null);
        onTime.again();
    }

    @Override
    protected void onDisabled() {
        super.onDisabled();
        decoder = null;
        if (screen != 0) Soft.closeScreen(screen);
        screen = 0;
    }
}
