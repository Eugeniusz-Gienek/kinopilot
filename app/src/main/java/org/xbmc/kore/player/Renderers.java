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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The phone's decoders first, hardware before software, and the player's own ones for the rest (see Soft). And the
 * picture in step with the sound that's really heard
 */
@OptIn(markerClass = UnstableApi.class)
final class Renderers extends SoundRenderers {
    Renderers(Context context) {
        super(context);
        setMediaCodecSelector(this::hardwareFirst);
        // A decoder that gives up at the start isn't the end: the next one gets its turn
        setEnableDecoderFallback(true);
    }

    /** Not with the phone's decoders: they said yes to these and failed, or somebody wants it that way */
    private final Set<String> failed = ConcurrentHashMap.newKeySet(), unwanted = ConcurrentHashMap.newKeySet();

    /** That was about one video only. True if there was something */
    boolean newItem() {
        boolean some = !failed.isEmpty() || !unwanted.isEmpty();
        failed.clear();
        unwanted.clear();
        return some;
    }

    /** True: there's another decoder to try for it */
    boolean failed(@Nullable Format f) {
        return f != null && f.sampleMimeType != null && Soft.decoder(f.sampleMimeType) != null && failed.add(f.sampleMimeType);
    }

    /** The player's own decoder for these from now on, or the phone's again */
    void own(String mime, boolean on) {
        if (on) unwanted.add(mime);
        else unwanted.remove(mime);
    }

    boolean isOwn(@Nullable String mime) {
        return mime != null && unwanted.contains(mime);
    }

    private List<MediaCodecInfo> hardwareFirst(String mimeType, boolean secure, boolean tunneling) throws MediaCodecUtil.DecoderQueryException {
        if (failed.contains(mimeType) || unwanted.contains(mimeType)) return new ArrayList<>();
        List<MediaCodecInfo> all = new ArrayList<>(MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling));
        // The phone's own order otherwise (sorting keeps it)
        if (MimeTypes.isVideo(mimeType)) all.sort((a, b) -> Boolean.compare(b.hardwareAccelerated, a.hardwareAccelerated));
        return all;
    }

    @Override
    protected void buildVideoRenderers(@NonNull Context context, int mode, @NonNull MediaCodecSelector selector, boolean fallback,
                                       @NonNull Handler handler, @NonNull VideoRendererEventListener listener, long joiningMs,
                                       @NonNull ArrayList<Renderer> out) {
        // As the original one makes it, but this one watches the time
        out.add(new PhoneVideo(context, new MediaCodecVideoRenderer.Builder(context)
                .setCodecAdapterFactory(getCodecAdapterFactory())
                .setMediaCodecSelector(selector)
                .setAllowedJoiningTimeMs(joiningMs)
                .setEnableDecoderFallback(fallback)
                .setEventHandler(handler)
                .setEventListener(listener)
                .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)));
        // The first one that can do it gets it
        if (Soft.THERE) out.add(new SoftVideo(context, joiningMs, handler, listener, MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY));
    }

    @NonNull
    @Override
    protected AudioSink buildAudioSink(@NonNull Context context, boolean floatOutput, boolean outputPlaybackParams) {
        AudioSink sink = super.buildAudioSink(context, floatOutput, outputPlaybackParams);
        // The picture follows the sound's position: telling it a different one moves the picture
        return new ForwardingAudioSink(sink) {
            @Override
            public long getCurrentPositionUs(boolean sourceEnded) {
                long at = super.getCurrentPositionUs(sourceEnded);
                return at == CURRENT_POSITION_NOT_SET ? at
                        : SoundDelay.picture(at, SoundDelay.now(), getPlaybackParameters().speed);
            }
        };
    }
}
