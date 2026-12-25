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

import android.graphics.Rect;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.OptIn;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;

/**
 * The video's picture in its frame: PlayerView makes it as big as fits, and from there it's zoomed and moved as two
 * fingers want it (see Zoom), or without the black bars that are a part of it (see BlackBars).
 */
@OptIn(markerClass = UnstableApi.class)
final class VideoPicture {
    interface Does {
        /** Black bars were found, and are cut off now */
        void barsCut();
    }

    private static final int STEP_MS = 220;

    private final PlayerView view;
    private final SurfaceView stage;
    private final Does does;
    /** In the small window it's always the whole picture, whatever it is on the screen */
    final Zoom zoom = new Zoom();
    private final Zoom inSmall = new Zoom();
    final BlackBars bars;
    private boolean small;
    private int width, height;

    VideoPicture(PlayerView view, Does does) {
        this.view = view;
        this.does = does;
        stage = (SurfaceView) view.getVideoSurfaceView();
        bars = new BlackBars(view.getContext(), stage, this::cut);
        // Zoomed, it's bigger than what it's in. The frame around all of it is where it ends
        view.setClipChildren(false);
        ViewGroup content = view.findViewById(androidx.media3.ui.R.id.exo_content_frame);
        if (content != null) content.setClipChildren(false);
    }

    /** As the video says, with its pixels made square (0: not known yet) */
    int width() {
        return width;
    }

    int height() {
        return height;
    }

    boolean isThere() {
        return width > 0 && height > 0;
    }

    void forget() {
        width = height = 0;
        zoom.go(Zoom.Step.WHOLE);
        bars.forget();
        zoom.cut(Bars.NONE);
        inSmall.cut(Bars.NONE);
        stage.animate().cancel();
        put(stage, 1, 0, 0);
    }

    void size(VideoSize size) {
        if (size.width <= 0 || size.height <= 0) return;
        width = Math.round(size.width * size.pixelWidthHeightRatio);
        height = size.height;
        place(false);
    }

    void small(boolean small) {
        this.small = small;
        place(false);
    }

    /** For the frame's size as it is now */
    void place(boolean smoothly) {
        int w = view.getWidth(), h = view.getHeight();
        if (w <= 0 || h <= 0 || !isThere()) return;
        if (small) {
            inSmall.sizes(width, height, w, h);
            inSmall.cut(shownBars());
        } else {
            zoom.sizes(width, height, w, h);
            if (bars.wanted() && zoom.step() == Zoom.Step.WHOLE && zoom.hasBars()) zoom.go(Zoom.Step.BARS);
        }
        show(smoothly);
    }

    void show(boolean smoothly) {
        Zoom z = small ? inSmall : zoom;
        stage.animate().cancel();
        if (smoothly) stage.animate().scaleX(z.all()).scaleY(z.all()).translationX(z.offsetX()).translationY(z.offsetY())
                           .setDuration(STEP_MS).start();
        else put(stage, z.all(), z.offsetX(), z.offsetY());
    }

    private static void put(View v, float scale, float x, float y) {
        v.setScaleX(scale);
        v.setScaleY(scale);
        v.setTranslationX(x);
        v.setTranslationY(y);
    }

    // ---- Black bars

    private void cut(Bars now, boolean known) {
        zoom.cut(now);
        place(!known);
        if (!known && now.any() && zoom.hasBars() && zoom.step() != Zoom.Step.BARS && !small) does.barsCut();
    }

    /** What the small window doesn't show either */
    private Bars shownBars() {
        return zoom.step() == Zoom.Step.BARS ? Bars.NONE : bars.now();
    }

    void go(Zoom.Step to) {
        zoom.go(to);
        rememberBars();
        show(true);
    }

    /** With the bars or without them: what the fingers chose is right for this video the next time, too */
    void rememberBars() {
        if (zoom.hasBars()) bars.want(zoom.step() == Zoom.Step.BARS);
    }

    // ---- What there is to see of it

    /** Wide or tall, without the bars */
    float ratio() {
        return width * shownBars().across() / (height * shownBars().down());
    }

    boolean isWide() {
        return width >= height;
    }

    /** On the screen, in its pixels */
    int shownWidth() {
        return Math.round(stage.getWidth() * zoom.all() * shownBars().across());
    }

    int shownHeight() {
        return Math.round(stage.getHeight() * zoom.all() * shownBars().down());
    }

    /** Where it is in the window: false when it isn't */
    boolean where(Rect out) {
        if (!isThere() || !view.getGlobalVisibleRect(out)) return false;
        int[] p = zoom.visible();
        out.set(out.left + p[0], out.top + p[1], out.left + p[2], out.top + p[3]);
        return !out.isEmpty();
    }
}
