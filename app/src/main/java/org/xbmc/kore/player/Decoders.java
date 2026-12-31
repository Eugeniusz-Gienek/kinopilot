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

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The phone's video decoders, and whether they're made of hardware or of software: as the phone itself says */
@OptIn(markerClass = UnstableApi.class)
final class Decoders {
    private Decoders() { }

    /** The phone has a hardware decoder for this kind of video */
    static boolean hasHardware(String mime) {
        for (MediaCodecInfo c : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (c.isEncoder() || !hardware(c)) continue;
            for (String m : c.getSupportedTypes()) if (m.equalsIgnoreCase(mime)) return true;
        }
        return false;
    }

    // ---- What it takes, for whoever wants to know before a video is opened

    /** The hardware's video decoders. Null: nobody has asked for them yet. That takes a moment, but only once */
    @Nullable private static volatile Map<String, List<MediaCodecInfo.CodecCapabilities>> hardware;
    private static final ExecutorService ASKS = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "decoders");
        t.setDaemon(true);
        return t;
    });

    /** From the main thread. Then is called there, too, but not if it was known already */
    static void ask(Runnable then) {
        if (hardware != null) return;
        ASKS.execute(() -> {
            Map<String, List<MediaCodecInfo.CodecCapabilities>> all = new HashMap<>();
            if (hardware == null) for (MediaCodecInfo c : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (c.isEncoder() || !hardware(c)) continue;
                for (String m : c.getSupportedTypes()) {
                    String mime = m.toLowerCase(Locale.ROOT);
                    if (mime.startsWith("video/")) all.computeIfAbsent(mime, k -> new ArrayList<>()).add(c.getCapabilitiesForType(m));
                }
            }
            if (hardware == null) hardware = all;
            new Handler(Looper.getMainLooper()).post(then);
        });
    }

    /**
     * Whether the hardware can play a video like that. Null: it isn't known yet
     *
     * @param deep More than 8 bits, as in HDR
     */
    @Nullable
    static Boolean takes(String mime, int width, int height, boolean deep) {
        Map<String, List<MediaCodecInfo.CodecCapabilities>> all = hardware;
        if (all == null) return null;
        List<MediaCodecInfo.CodecCapabilities> these = all.get(mime);
        if (these != null) for (MediaCodecInfo.CodecCapabilities c : these) {
            try {
                if (fits(c.getVideoCapabilities(), width, height) && (!deep || isDeep(mime, c))) return true;
            } catch (RuntimeException e) {
                // It has the type, but doesn't say what it can do with it
                return null;
            }
        }
        return false;
    }

    private static boolean fits(@Nullable MediaCodecInfo.VideoCapabilities v, int width, int height) {
        if (v == null || width <= 0 || height <= 0) return true;
        // They only take sizes that are a multiple of something. The player makes the picture fit that by itself
        int a = Math.max(1, v.getWidthAlignment()), b = Math.max(1, v.getHeightAlignment());
        return v.isSizeSupported((width + a - 1) / a * a, (height + b - 1) / b * b)
               || v.isSizeSupported((height + a - 1) / a * a, (width + b - 1) / b * b);
    }

    private static boolean isDeep(String mime, MediaCodecInfo.CodecCapabilities c) {
        for (MediaCodecInfo.CodecProfileLevel p : c.profileLevels) {
            switch (mime) {
                case MimeTypes.VIDEO_H265:
                    if ((p.profile & (MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 | HDR10 | HDR10_PLUS)) != 0) return true;
                    break;
                case MimeTypes.VIDEO_VP9:
                    if (p.profile >= MediaCodecInfo.CodecProfileLevel.VP9Profile2) return true;
                    break;
                case MimeTypes.VIDEO_AV1:
                    // Main 10, and the same with HDR10 or HDR10+
                    if ((p.profile & (2 | HDR10 | HDR10_PLUS)) != 0) return true;
                    break;
                default:
                    return true;
            }
        }
        return false;
    }

    private static final int HDR10 = 0x1000, HDR10_PLUS = 0x2000;

    // ---- The one that's at work

    /** The last one somebody asked about: that's a few times a second */
    private static String askedFor;
    private static Boolean answer;

    /** Null: no decoder of that name. For the main thread */
    @Nullable
    static Boolean hardware(@Nullable String name) {
        if (name == null) return null;
        if (name.startsWith(Soft.NAME)) return false;
        if (name.equals(askedFor)) return answer;
        answer = null;
        askedFor = name;
        for (MediaCodecInfo c : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos())
            if (c.getName().equalsIgnoreCase(name)) answer = hardware(c);
        return answer;
    }

    static boolean hardware(MediaCodecInfo c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return c.isHardwareAccelerated();
        String n = c.getName().toLowerCase(Locale.ROOT);
        return !(n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.startsWith("omx.ffmpeg.")
                 || n.contains(".sw.") || n.contains("software"));
    }
}
