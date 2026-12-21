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

import android.media.MediaCodec;
import android.media.MediaFormat;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Turns Snapcast's audio chunks into 16-bit PCM, each piece with the server time it starts at */
abstract class Decoder {
    interface Sink {
        void pcm(long serverUs, byte[] pcm16);
    }

    final AudioFormatInfo format;

    Decoder(AudioFormatInfo format) {
        this.format = format;
    }

    abstract void decode(byte[] data, long serverUs, Sink sink);

    void release() { }

    /**
     * @param codec The codec Snapserver named in its codec header
     * @throws IOException For a codec (or header) it can't play, with the codec's name as the message
     */
    static Decoder create(String codec, byte[] header) throws IOException {
        if ("pcm".equals(codec)) {
            AudioFormatInfo f = AudioFormatInfo.fromWave(header);
            if (f == null || (f.bits != 16 && f.bits != 24 && f.bits != 32)) throw new IOException(codec);
            return new Pcm(f);
        }
        if ("flac".equals(codec)) {
            AudioFormatInfo f = AudioFormatInfo.fromFlac(header);
            if (f == null) throw new IOException(codec);
            return new Flac(f, header);
        }
        throw new IOException(codec);
    }

    /** Raw PCM: 16-bit as it is, 24 and 32-bit cut down to 16 */
    static final class Pcm extends Decoder {
        Pcm(AudioFormatInfo format) {
            super(format);
        }

        @Override
        void decode(byte[] data, long serverUs, Sink sink) {
            if (format.bits == 16) {
                sink.pcm(serverUs, data);
                return;
            }
            int in = format.bits / 8;
            int samples = data.length / in;
            byte[] out = new byte[samples * 2];
            for (int i = 0; i < samples; i++) {
                // Little endian: the two highest bytes of each sample
                out[i * 2] = data[i * in + in - 2];
                out[i * 2 + 1] = data[i * in + in - 1];
            }
            sink.pcm(serverUs, out);
        }
    }

    /** FLAC, by Android's own decoder, fed the stream header first */
    static final class Flac extends Decoder {
        private final MediaCodec codec;
        private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

        Flac(AudioFormatInfo format, byte[] header) throws IOException {
            super(format);
            MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC, format.rate,
                                                          format.channels);
            f.setByteBuffer("csd-0", ByteBuffer.wrap(header));
            try {
                codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_FLAC);
                codec.configure(f, null, null, 0);
                codec.start();
            } catch (RuntimeException e) {
                throw new IOException("flac", e);
            }
        }

        @Override
        void decode(byte[] data, long serverUs, Sink sink) {
            try {
                int in = codec.dequeueInputBuffer(20_000);
                if (in >= 0) {
                    ByteBuffer b = codec.getInputBuffer(in);
                    if (b != null && b.capacity() >= data.length) {
                        b.clear();
                        b.put(data);
                        codec.queueInputBuffer(in, 0, data.length, serverUs, 0);
                    } else {
                        codec.queueInputBuffer(in, 0, 0, serverUs, 0);
                    }
                }
                drain(sink);
            } catch (RuntimeException ignored) {
                // A broken chunk: skipped, the next one plays
            }
        }

        private void drain(Sink sink) {
            while (true) {
                int out = codec.dequeueOutputBuffer(info, 0);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue;
                if (out < 0) return;
                ByteBuffer b = codec.getOutputBuffer(out);
                if (b != null && info.size > 0) {
                    byte[] pcm = new byte[info.size];
                    b.position(info.offset);
                    b.get(pcm);
                    sink.pcm(info.presentationTimeUs, pcm);
                }
                codec.releaseOutputBuffer(out, false);
            }
        }

        @Override
        void release() {
            try {
                codec.stop();
            } catch (RuntimeException ignored) {
            }
            codec.release();
        }
    }
}
