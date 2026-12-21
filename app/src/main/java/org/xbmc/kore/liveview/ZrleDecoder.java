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
package org.xbmc.kore.liveview;

import java.io.IOException;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * ZRLE rectangles: one zlib stream for the whole connection, each rectangle 64x64 tiles of raw, solid, palette or
 * run-length pixels. Pixels come as 3 bytes, blue, green, red (the pixel format the client asks for).
 */
final class ZrleDecoder {
    private static final int TILE = 64;
    private final Inflater inflater = new Inflater();
    private byte[] data = new byte[1 << 16];
    private int len, pos;
    private final int[] palette = new int[128];

    void decode(byte[] compressed, int compressedLength, Framebuffer fb, int rx, int ry, int rw, int rh)
            throws IOException {
        inflate(compressed, compressedLength);
        pos = 0;
        int[] px = fb.pixels();
        int stride = fb.width();
        for (int ty = 0; ty < rh; ty += TILE) {
            int th = Math.min(TILE, rh - ty);
            for (int tx = 0; tx < rw; tx += TILE) {
                int tw = Math.min(TILE, rw - tx);
                tile(px, stride, rx + tx, ry + ty, tw, th);
            }
        }
    }

    private void inflate(byte[] in, int n) throws IOException {
        inflater.setInput(in, 0, n);
        len = 0;
        try {
            while (true) {
                if (len == data.length) data = java.util.Arrays.copyOf(data, data.length * 2);
                int got = inflater.inflate(data, len, data.length - len);
                len += got;
                if (got == 0 && (inflater.needsInput() || inflater.finished())) break;
            }
        } catch (DataFormatException e) {
            throw new IOException("ZRLE: " + e.getMessage());
        }
    }

    private int u8() throws IOException {
        if (pos >= len) throw new IOException("ZRLE: data ends early");
        return data[pos++] & 0xFF;
    }

    private int cpixel() throws IOException {
        if (pos + 3 > len) throw new IOException("ZRLE: data ends early");
        int b = data[pos] & 0xFF, g = data[pos + 1] & 0xFF, r = data[pos + 2] & 0xFF;
        pos += 3;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private int run() throws IOException {
        int n = 1, b;
        do {
            b = u8();
            n += b;
        } while (b == 255);
        return n;
    }

    private void tile(int[] px, int stride, int x, int y, int w, int h) throws IOException {
        int sub = u8();
        if (sub == 0) {
            for (int row = 0; row < h; row++) {
                int o = (y + row) * stride + x;
                for (int col = 0; col < w; col++) px[o + col] = cpixel();
            }
        } else if (sub == 1) {
            int c = cpixel();
            for (int row = 0; row < h; row++) {
                int o = (y + row) * stride + x;
                java.util.Arrays.fill(px, o, o + w, c);
            }
        } else if (sub <= 16) {
            for (int i = 0; i < sub; i++) palette[i] = cpixel();
            int bits = sub == 2 ? 1 : sub <= 4 ? 2 : 4;
            int mask = (1 << bits) - 1;
            for (int row = 0; row < h; row++) {
                int o = (y + row) * stride + x;
                int shift = 8, b = 0;
                for (int col = 0; col < w; col++) {
                    if (shift == 0 || shift == 8) {
                        b = u8();
                        shift = 8;
                    }
                    shift -= bits;
                    px[o + col] = palette[(b >> shift) & mask];
                }
            }
        } else if (sub == 128) {
            int i = 0, total = w * h;
            while (i < total) {
                int c = cpixel(), n = run();
                for (int k = 0; k < n && i < total; k++, i++) px[(y + i / w) * stride + x + i % w] = c;
            }
        } else if (sub >= 130) {
            int size = sub - 128;
            for (int i = 0; i < size; i++) palette[i] = cpixel();
            int i = 0, total = w * h;
            while (i < total) {
                int idx = u8();
                int n = (idx & 0x80) != 0 ? run() : 1;
                int c = palette[idx & 0x7F];
                for (int k = 0; k < n && i < total; k++, i++) px[(y + i / w) * stride + x + i % w] = c;
            }
        } else {
            throw new IOException("ZRLE: unknown tile type " + sub);
        }
    }
}
