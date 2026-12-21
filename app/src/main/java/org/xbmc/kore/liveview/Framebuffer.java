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

/**
 * Kodi's screen as the VNC server sends it: ARGB pixels, row by row. The client writes into it while an update comes
 * in, the screen copies out of it to draw; both hold its lock.
 */
public final class Framebuffer {
    private int width, height;
    private int[] pixels;

    Framebuffer(int width, int height) {
        resize(width, height);
    }

    synchronized void resize(int w, int h) {
        width = Math.max(1, w);
        height = Math.max(1, h);
        pixels = new int[width * height];
        java.util.Arrays.fill(pixels, 0xFF000000);
    }

    public synchronized int width() {
        return width;
    }

    public synchronized int height() {
        return height;
    }

    /** The pixels themselves (hold the lock while reading them) */
    public int[] pixels() {
        return pixels;
    }

    void fill(int x, int y, int w, int h, int argb) {
        for (int row = 0; row < h; row++) {
            int o = (y + row) * width + x;
            java.util.Arrays.fill(pixels, o, o + w, argb);
        }
    }

    void copy(int srcX, int srcY, int x, int y, int w, int h) {
        int[] tmp = new int[w * h];
        for (int row = 0; row < h; row++) System.arraycopy(pixels, (srcY + row) * width + srcX, tmp, row * w, w);
        for (int row = 0; row < h; row++) System.arraycopy(tmp, row * w, pixels, (y + row) * width + x, w);
    }

    /** A rectangle fits inside (a broken server could say otherwise) */
    boolean fits(int x, int y, int w, int h) {
        return x >= 0 && y >= 0 && w >= 0 && h >= 0 && x + w <= width && y + h <= height;
    }
}
