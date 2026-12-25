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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoder;
import androidx.media3.decoder.SimpleDecoderOutputBuffer;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DecoderAudioRenderer;

import java.nio.ByteBuffer;

/** Sound that the phone has no decoder for, such as DTS */
@OptIn(markerClass = UnstableApi.class)
final class SoftSound extends DecoderAudioRenderer<SoftSound.Sounds> {
    private static final int BUFFERS = 16, PACKET = 6144;

    SoftSound(Handler handler, AudioRendererEventListener listener, AudioSink sink) {
        super(handler, listener, sink);
    }

    @NonNull
    @Override
    public String getName() {
        return "SoftSound";
    }

    @Override
    protected int supportsFormatInternal(@NonNull Format f) {
        if (!MimeTypes.isAudio(f.sampleMimeType)) return C.FORMAT_UNSUPPORTED_TYPE;
        if (Soft.decoder(f.sampleMimeType) == null || !sinkSupportsFormat(pcm(f, C.ENCODING_PCM_16BIT))) return C.FORMAT_UNSUPPORTED_SUBTYPE;
        return f.cryptoType != C.CRYPTO_TYPE_NONE ? C.FORMAT_UNSUPPORTED_DRM : C.FORMAT_HANDLED;
    }

    private static Format pcm(Format f, int encoding) {
        return Util.getPcmFormat(encoding, Math.max(1, f.channelCount), f.sampleRate > 0 ? f.sampleRate : 48_000);
    }

    @NonNull
    @Override
    protected Sounds createDecoder(@NonNull Format f, @Nullable CryptoConfig crypto) throws Soft.Failed {
        // More than 16 bits where they get as far as the phone's output
        boolean asFloat = getSinkFormatSupport(pcm(f, C.ENCODING_PCM_FLOAT)) == AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY;
        return new Sounds(f, asFloat);
    }

    @NonNull
    @Override
    protected Format getOutputFormat(@NonNull Sounds d) {
        return Util.getPcmFormat(d.asFloat ? C.ENCODING_PCM_FLOAT : C.ENCODING_PCM_16BIT, d.channels, d.rate);
    }

    static final class Sounds extends SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, Soft.Failed> {
        private static final int ENOUGH_ERRORS = 200;
        private final String name;
        final boolean asFloat;
        volatile int channels, rate;
        private long decoder;
        private int errors;

        Sounds(Format f, boolean asFloat) throws Soft.Failed {
            super(new DecoderInputBuffer[BUFFERS], new SimpleDecoderOutputBuffer[BUFFERS]);
            this.asFloat = asFloat;
            name = Soft.decoder(f.sampleMimeType);
            decoder = name == null ? 0 : Soft.open(name, Soft.extra(f), 1, Math.max(0, f.channelCount), Math.max(0, f.sampleRate), asFloat);
            if (decoder == 0) throw new Soft.Failed("FFmpeg can't open its decoder for " + f.sampleMimeType);
            setInitialInputBufferSize(f.maxInputSize > 0 ? f.maxInputSize : PACKET);
        }

        @NonNull
        @Override
        public String getName() {
            return Soft.NAME + name;
        }

        @NonNull
        @Override
        protected DecoderInputBuffer createInputBuffer() {
            return new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT);
        }

        @NonNull
        @Override
        protected SimpleDecoderOutputBuffer createOutputBuffer() {
            return new SimpleDecoderOutputBuffer(this::releaseOutputBuffer);
        }

        @NonNull
        @Override
        protected Soft.Failed createUnexpectedDecodeException(@NonNull Throwable error) {
            return new Soft.Failed("Decoding the sound went wrong", error);
        }

        @Nullable
        @Override
        protected Soft.Failed decode(@NonNull DecoderInputBuffer in, @NonNull SimpleDecoderOutputBuffer out, boolean reset) {
            if (reset) Soft.flush(decoder);
            ByteBuffer data = in.data;
            int size = data == null ? 0 : Soft.decode(decoder, data, data.position(), data.remaining(), in.timeUs);
            if (size <= 0) {
                // One damaged packet isn't the end
                if (size < 0 && ++errors > ENOUGH_ERRORS) return new Soft.Failed("FFmpeg: " + Soft.error(size));
                out.shouldBeSkipped = true;
                return null;
            }
            errors = 0;
            channels = Soft.channels(decoder);
            rate = Soft.rate(decoder);
            Soft.take(decoder, out.init(in.timeUs, size));
            return null;
        }

        @Override
        public void release() {
            super.release();
            Soft.close(decoder);
            decoder = 0;
        }
    }
}
