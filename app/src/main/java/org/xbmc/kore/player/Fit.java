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

/** How big a picture gets in a box. Always touches the box's edges, whatever the picture's own size */
final class Fit {
    final int width, height;

    private Fit(int width, int height) {
        this.width = width;
        this.height = height;
    }

    /** All of the picture visible */
    static Fit inside(int videoW, int videoH, int boxW, int boxH) {
        return scaled(videoW, videoH, boxW, boxH, false);
    }

    /** All of the box covered, the picture's edges cut off */
    static Fit covering(int videoW, int videoH, int boxW, int boxH) {
        return scaled(videoW, videoH, boxW, boxH, true);
    }

    private static Fit scaled(int videoW, int videoH, int boxW, int boxH, boolean cover) {
        if (videoW <= 0 || videoH <= 0 || boxW <= 0 || boxH <= 0) return new Fit(boxW, boxH);
        // Wider than the box (compared crosswise, no rounding)
        boolean wider = (long) videoW * boxH > (long) boxW * videoH;
        if (wider != cover) return new Fit(boxW, (int) Math.round((double) boxW * videoH / videoW));
        return new Fit((int) Math.round((double) boxH * videoW / videoH), boxH);
    }

    /** How much of the picture is lost, in percent */
    static int lost(int videoW, int videoH, int boxW, int boxH) {
        Fit f = covering(videoW, videoH, boxW, boxH);
        return (int) Math.round(100 - 100.0 * boxW * boxH / ((double) f.width * f.height));
    }
}
