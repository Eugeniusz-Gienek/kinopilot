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

/**
 * How big the picture is and which part of it is on the screen. Two fingers take it there in steps: from the whole
 * picture to one that fills the screen, and only from there on it follows the fingers. Back the same way. If the video has
 * black bars, the whole picture is what's between them, and there's one more step back, to the video as it is.
 */
final class Zoom {
    enum Step { BARS, WHOLE, FILLS, FREE }

    /** Times the whole picture */
    static final float MOST = 10;
    /** The fingers mean it: that much further apart or closer together for a step */
    private static final float OUT = 1.06f, IN = 0.94f;
    /** From a free zoom in one go past filling the screen, back to the whole picture */
    private static final float FAR_IN = 0.7f;
    /** The whole picture as good as fills the screen: that step would be one nobody sees */
    private static final float SAME = 1.02f;

    private Step step = Step.WHOLE;
    /** The whole picture's size on the screen, and the screen's */
    private int width, height, screenW, screenH;
    /** The video itself, and how big all of it is on the screen, bars and all */
    private int videoW, videoH, allW, allH;
    private Bars bars = Bars.NONE;
    /** The whole picture, times the size it has with its bars */
    private float bigger = 1;
    /** Of a free zoom, times the whole picture */
    private float free = 1;
    /** The point of the picture in the middle of the screen, 0 to 1 */
    private float x = 0.5f, y = 0.5f;

    private float wanted;
    private Step from;
    private boolean done;

    Step step() {
        return step;
    }

    /** The picture got its size, or the screen a different one: the same part of it stays where it was */
    void sizes(int videoW, int videoH, int screenW, int screenH) {
        this.videoW = videoW;
        this.videoH = videoH;
        this.screenW = screenW;
        this.screenH = screenH;
        Fit all = Fit.inside(videoW, videoH, screenW, screenH), f = Fit.inside(pictureW(), pictureH(), screenW, screenH);
        allW = all.width;
        allH = all.height;
        width = f.width;
        height = f.height;
        bigger = videoW <= 0 || videoH <= 0 ? 1 : (float) width / (all.width * bars.across());
        if (step == Step.BARS && !hasBars()) step = Step.WHOLE;
        keepInside();
    }

    /** The picture between these is all there is to see from now on. What the fingers did stays as it is */
    void cut(Bars bars) {
        float before = scale() * bigger, left = offsetX(), up = offsetY();
        this.bars = bars;
        sizes(videoW, videoH, screenW, screenH);
        if (step != Step.FREE || width <= 0) return;
        free = Math.max(filling(), before / bigger);
        x = 0.5f - (left + aside() * allW * free * bigger) / (width * free);
        y = 0.5f - (up + above() * allH * free * bigger) / (height * free);
        keepInside();
    }

    /** The middle of the picture, seen from the middle of the video, in parts of its size */
    private float aside() {
        return (bars.left - bars.right) / 2;
    }

    private float above() {
        return (bars.top - bars.bottom) / 2;
    }

    /** Without the bars, in the video's own pixels */
    int pictureW() {
        return Math.round(videoW * bars.across());
    }

    int pictureH() {
        return Math.round(videoH * bars.down());
    }

    /** There's something to gain without them */
    boolean hasBars() {
        return bars.any() && bigger > SAME;
    }

    /** With the button: one after the other, but none that looks like the one before */
    Step next() {
        switch (step) {
            case BARS: return Step.WHOLE;
            case WHOLE: return hasBars() && filling() < SAME ? Step.BARS : Step.FILLS;
            case FILLS: return hasBars() ? Step.BARS : Step.WHOLE;
            default: return Step.WHOLE;
        }
    }

    void go(Step to) {
        step = to;
        free = Math.max(free, filling());
        if (to != Step.FREE) x = y = 0.5f;
        keepInside();
    }

    /** What fills the screen, times the whole picture */
    float filling() {
        if (width <= 0 || height <= 0) return 1;
        return Math.max((float) screenW / width, (float) screenH / height);
    }

    float scale() {
        return step == Step.BARS ? 1 / bigger : step == Step.WHOLE ? 1 : step == Step.FILLS ? filling() : Math.max(free, filling());
    }

    /** The same for the video with its bars, times the size at which all of it would be visible */
    float all() {
        return step == Step.BARS ? 1 : scale() * bigger;
    }

    /** How far the video's middle is from the screen's, in pixels */
    float offsetX() {
        return step == Step.BARS ? 0 : (0.5f - x) * width * scale() - aside() * allW * all();
    }

    float offsetY() {
        return step == Step.BARS ? 0 : (0.5f - y) * height * scale() - above() * allH * all();
    }

    /** Where the picture is on the screen, without what's outside of it: left, top, right, bottom */
    int[] visible() {
        float w = width * scale(), h = height * scale(), midX = screenW / 2f + (0.5f - x) * w, midY = screenH / 2f + (0.5f - y) * h;
        if (step == Step.BARS) {
            midX += aside() * allW;
            midY += above() * allH;
        }
        return new int[]{Math.max(0, Math.round(midX - w / 2)), Math.max(0, Math.round(midY - h / 2)),
                         Math.min(screenW, Math.round(midX + w / 2)), Math.min(screenH, Math.round(midY + h / 2))};
    }

    // ---- Two fingers

    void start() {
        from = step;
        // Nothing to see in between: straight on to the free zoom
        if (from == Step.WHOLE && filling() < SAME) from = Step.FILLS;
        wanted = scale();
        done = false;
    }

    /**
     * The fingers moved apart or together (factor) around a point on the screen, and that point moved, too.
     * True if that took it a step up or down: something to move there smoothly instead of at once
     */
    boolean pinch(float factor, float atX, float atY, float dx, float dy) {
        if (done || width <= 0) return false;
        wanted = Math.min(MOST, wanted * factor);
        if (from == Step.BARS) {
            wanted = Math.max(1 / bigger, wanted);
            if (wanted < OUT / bigger) return false;
            go(Step.WHOLE);
            return done = true;
        }
        if (from == Step.WHOLE) {
            if (hasBars() && wanted < IN) {
                go(Step.BARS);
                return done = true;
            }
            wanted = Math.max(hasBars() ? 0 : 1, wanted);
            if (wanted < OUT) return false;
            go(Step.FILLS);
            return done = true;
        }
        float fills = filling();
        boolean wasFree = from == Step.FREE || step == Step.FREE;
        if (wanted < fills * (wasFree ? FAR_IN : IN)) {
            boolean seen = step != Step.WHOLE;
            go(seen || !hasBars() ? Step.WHOLE : Step.BARS);
            done = true;
            return seen || step == Step.BARS;
        }
        if (step != Step.FREE && wanted <= fills) return false;
        zoom(Math.max(fills, wanted), atX, atY);
        move(dx, dy);
        return false;
    }

    /** That size, with the picture's point at this place of the screen staying there */
    private void zoom(float to, float atX, float atY) {
        float before = scale();
        x += (atX - screenW / 2f) / width * (1 / before - 1 / to);
        y += (atY - screenH / 2f) / height * (1 / before - 1 / to);
        step = Step.FREE;
        free = to;
        keepInside();
    }

    void end() {
        if (step == Step.FREE && free <= filling() * 1.005f) step = filling() < SAME ? Step.WHOLE : Step.FILLS;
        if (step == Step.WHOLE || step == Step.BARS) x = y = 0.5f;
    }

    /** Moves the picture, as far as there's more of it on that side */
    void move(float dx, float dy) {
        if (step != Step.FREE || width <= 0) return;
        x -= dx / (width * scale());
        y -= dy / (height * scale());
        keepInside();
    }

    private void keepInside() {
        if (width <= 0 || height <= 0) return;
        x = inside(x, screenW / (width * scale()));
        y = inside(y, screenH / (height * scale()));
    }

    /** The part of it that's visible stays within the picture. All of it is: in the middle */
    private static float inside(float middle, float visible) {
        return visible >= 1 ? 0.5f : Math.max(visible / 2, Math.min(1 - visible / 2, middle));
    }
}
