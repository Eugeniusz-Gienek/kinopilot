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

import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.DecoderException;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.List;

/**
 * The player's own software decoders, made of FFmpeg (see native/). For what the phone can't decode itself: they're never
 * preferred to the phone's own.
 */
@OptIn(markerClass = UnstableApi.class)
final class Soft {
    private Soft() { }

    static final String NAME = "FFmpeg ";
    /** What the calls answer, the same numbers are in soft.c and screen.c. Below 0 it's an error */
    static final int DONE = 0, AGAIN = 1, END = 2, NO_SURFACE = -2;

    static final class Failed extends DecoderException {
        Failed(String message) {
            super(message);
        }

        Failed(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** False when they weren't built in (they're optional), or there are none for this kind of processor */
    static final boolean THERE = load();

    private static boolean load() {
        try {
            System.loadLibrary("decoders");
            return true;
        } catch (UnsatisfiedLinkError | SecurityException e) {
            return false;
        }
    }

    /** FFmpeg's name for the decoder, or null */
    @Nullable
    static String decoder(@Nullable String mime) {
        String name = named(mime);
        return THERE && name != null && has(name) ? name : null;
    }

    @Nullable
    private static String named(@Nullable String mime) {
        if (mime == null) return null;
        switch (mime) {
            case MimeTypes.VIDEO_H264: return "h264";
            case MimeTypes.VIDEO_H265: return "hevc";
            case MimeTypes.VIDEO_MP4V: case MimeTypes.VIDEO_DIVX: return "mpeg4";
            case MimeTypes.VIDEO_MP42: return "msmpeg4v2";
            case MimeTypes.VIDEO_MP43: return "msmpeg4";
            case MimeTypes.VIDEO_H263: return "h263";
            case MimeTypes.VIDEO_MPEG: return "mpeg1video";
            case MimeTypes.VIDEO_MPEG2: return "mpeg2video";
            case MimeTypes.VIDEO_VC1: return "vc1";
            case MimeTypes.VIDEO_VP8: return "vp8";
            case MimeTypes.VIDEO_VP9: return "vp9";
            case MimeTypes.VIDEO_MJPEG: return "mjpeg";
            case MimeTypes.AUDIO_AAC: return "aac";
            case MimeTypes.AUDIO_AC3: return "ac3";
            case MimeTypes.AUDIO_E_AC3: case MimeTypes.AUDIO_E_AC3_JOC: return "eac3";
            case MimeTypes.AUDIO_TRUEHD: return "truehd";
            case MimeTypes.AUDIO_DTS: case MimeTypes.AUDIO_DTS_HD: case MimeTypes.AUDIO_DTS_EXPRESS: return "dca";
            case MimeTypes.AUDIO_ALAC: return "alac";
            case MimeTypes.AUDIO_MPEG: case MimeTypes.AUDIO_MPEG_L1: return "mp3float";
            case MimeTypes.AUDIO_MPEG_L2: return "mp2float";
            case MimeTypes.AUDIO_MLAW: return "pcm_mulaw";
            case MimeTypes.AUDIO_ALAW: return "pcm_alaw";
            default: return null;
        }
    }

    /** What the decoder has to know before the first packet */
    @Nullable
    static byte[] extra(@NonNull Format f) {
        List<byte[]> parts = f.initializationData;
        if (parts.isEmpty()) return null;
        if (MimeTypes.AUDIO_ALAC.equals(f.sampleMimeType)) {
            // FFmpeg wants it in its box
            byte[] cookie = parts.get(0);
            return ByteBuffer.allocate(12 + cookie.length).putInt(12 + cookie.length).putInt(0x616c6163).putInt(0).put(cookie).array();
        }
        if (MimeTypes.AUDIO_AAC.equals(f.sampleMimeType)) return parts.get(0);
        if (!MimeTypes.isVideo(f.sampleMimeType)) return null;
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (byte[] p : parts) all.write(p, 0, p.length);
        return all.toByteArray();
    }

    static native String version();

    private static native boolean has(String name);

    static native String error(int code);

    /** a and b: width and height of a picture, channels and sample rate of a sound. 0 if it doesn't work */
    static native long open(String name, @Nullable byte[] extra, int threads, int a, int b, boolean asFloat);

    static native void close(long decoder);

    static native void flush(long decoder);

    /** Without data: that was all */
    static native int send(long decoder, @Nullable ByteBuffer data, int offset, int size, long timeUs, int hurry);

    /** Into about: the picture, its time, width, height, and the shape of its pixels (width and height) */
    static native int receive(long decoder, long[] about);

    static native void forget(long picture);

    static native String pixels(long picture);

    /** The number of bytes that came out of it, for take */
    static native int decode(long decoder, ByteBuffer data, int offset, int size, long timeUs);

    static native void take(long decoder, ByteBuffer into);

    static native int channels(long decoder);

    static native int rate(long decoder);

    /** To be used on one thread only, as everything with a screen */
    static native long screen();

    /** At the time in the first one, or right away with 0. The second one is when it's due, for late */
    static native int show(long screen, Surface surface, long picture, int turned, long timeNs, long dueNs);

    /** That's all for now, and: the phone never says it. The same numbers are in screen.c */
    static final long NOT_YET = Long.MIN_VALUE, NEVER = Long.MIN_VALUE + 1;

    /** How late the next one of them was on the screen, in nanoseconds */
    static native long late(long screen);

    static native void leave(long screen);

    static native void closeScreen(long screen);
}
