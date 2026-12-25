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

import androidx.annotation.Nullable;

import java.util.Locale;

/** The phone's video decoders, and whether they're made of hardware or of software: as the phone itself says */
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
