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

import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Sample rate, channels and bits of a stream, from its codec header (a RIFF WAVE header, or FLAC's STREAMINFO) */
final class AudioFormatInfo {
    final int rate, channels, bits;

    AudioFormatInfo(int rate, int channels, int bits) {
        this.rate = rate;
        this.channels = channels;
        this.bits = bits;
    }

    /** From a RIFF WAVE header (Snapcast's PCM codec header), null if it isn't one */
    @Nullable
    static AudioFormatInfo fromWave(byte[] h) {
        if (h.length < 12 || !ascii(h, 0, "RIFF") || !ascii(h, 8, "WAVE")) return null;
        ByteBuffer bb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12;
        while (pos + 8 <= h.length) {
            int size = bb.getInt(pos + 4);
            if (ascii(h, pos, "fmt ") && pos + 24 <= h.length) {
                int channels = bb.getShort(pos + 10) & 0xffff;
                int rate = bb.getInt(pos + 12);
                int bits = bb.getShort(pos + 22) & 0xffff;
                return new AudioFormatInfo(rate, channels, bits);
            }
            if (size < 0) return null;
            pos += 8 + size + (size & 1);
        }
        return null;
    }

    /** From a FLAC stream header ("fLaC" and its STREAMINFO block, Snapcast's FLAC codec header) */
    @Nullable
    static AudioFormatInfo fromFlac(byte[] h) {
        // "fLaC", a 4-byte block header (type 0: STREAMINFO), then 34 bytes of it
        if (h.length < 8 + 18 || !ascii(h, 0, "fLaC") || (h[4] & 0x7f) != 0) return null;
        int s = 8;
        int b10 = h[s + 10] & 0xff, b11 = h[s + 11] & 0xff, b12 = h[s + 12] & 0xff, b13 = h[s + 13] & 0xff;
        int rate = (b10 << 12) | (b11 << 4) | (b12 >> 4);
        int channels = ((b12 >> 1) & 0x07) + 1;
        int bits = (((b12 & 0x01) << 4) | (b13 >> 4)) + 1;
        return new AudioFormatInfo(rate, channels, bits);
    }

    private static boolean ascii(byte[] b, int at, String text) {
        byte[] t = text.getBytes(StandardCharsets.US_ASCII);
        if (at + t.length > b.length) return false;
        for (int i = 0; i < t.length; i++) if (b[at + i] != t[i]) return false;
        return true;
    }
}
