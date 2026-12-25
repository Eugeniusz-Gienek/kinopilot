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

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What the phone's player plays, in a few words: "H.264 · 1920×1080 · 23.976 fps", "AAC · 5.1 · 48 kHz · Polish" */
@OptIn(markerClass = UnstableApi.class)
final class PlayerTech {
    private PlayerTech() { }

    private static final String DOT = " · ";

    static String video(Format f) {
        List<String> parts = new ArrayList<>();
        add(parts, kind(f));
        if (f.width > 0 && f.height > 0) parts.add(f.width + "×" + f.height);
        if (f.frameRate > 0) parts.add(rate(f.frameRate) + " fps");
        add(parts, hdr(f));
        add(parts, bitrate(f.bitrate));
        return String.join(DOT, parts);
    }

    /** The codec, and what's special about it: that's often why the phone's decoders don't take one */
    @Nullable
    private static String kind(Format f) {
        String codec = codec(f.sampleMimeType);
        return codec == null ? null : codec + special(f.sampleMimeType, f.codecs, f.colorInfo == null ? 0 : f.colorInfo.lumaBitdepth);
    }

    /** From the profile in "avc1.F40034" and the like */
    static String special(@Nullable String mime, @Nullable String codecs, int bits) {
        String colours = "";
        if (MimeTypes.VIDEO_H264.equals(mime) && codecs != null && codecs.matches("avc[1-4]\\.[0-9a-fA-F]{6}")) {
            int profile = Integer.parseInt(codecs.substring(5, 7), 16);
            if (profile == 244 || profile == 44) colours = " 4:4:4";
            if (profile == 122) colours = " 4:2:2";
            if (profile == 110 && bits <= 0) bits = 10;
        }
        return colours + (bits > 8 ? " " + bits + " bit" : "");
    }

    private static final double[] USUAL = {24000 / 1001.0, 24, 25, 30000 / 1001.0, 30, 48, 50, 60000 / 1001.0, 60, 100, 120000 / 1001.0, 120};

    /** Counted from a file's length it's often off by a hair: 50.003 is 50 */
    static String rate(float fps) {
        double best = fps;
        for (double u : USUAL) if (Math.abs(fps - u) < u * 0.0004 && (best == fps || Math.abs(fps - u) < Math.abs(fps - best))) best = u;
        return number(best == fps ? Math.round(fps * 100) / 100f : (float) best);
    }

    /** The kind of HDR, or null for a normal picture */
    @Nullable
    static String hdr(Format f) {
        if (MimeTypes.VIDEO_DOLBY_VISION.equals(f.sampleMimeType) || f.colorInfo == null) return null;
        if (f.colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084) return "HDR10";
        if (f.colorInfo.colorTransfer == C.COLOR_TRANSFER_HLG) return "HLG";
        return null;
    }

    @Nullable
    private static String bitrate(int bits) {
        if (bits <= 0) return null;
        return bits >= 1_000_000 ? String.format(Locale.ROOT, "%.1f Mb/s", bits / 1e6) : Math.round(bits / 1000f) + " kb/s";
    }

    static String audio(Format f) {
        List<String> parts = new ArrayList<>();
        add(parts, codec(f.sampleMimeType));
        if (f.channelCount > 0) parts.add(channels(f.channelCount));
        if (f.sampleRate > 0) parts.add(number(f.sampleRate / 1000f) + " kHz");
        add(parts, bitrate(f.bitrate));
        add(parts, language(f.language));
        return String.join(DOT, parts);
    }

    /** The codec's usual name */
    @Nullable
    static String codec(@Nullable String mime) {
        if (mime == null) return null;
        switch (mime) {
            case MimeTypes.VIDEO_H264: return "H.264";
            case MimeTypes.VIDEO_H265: return "HEVC";
            case MimeTypes.VIDEO_AV1: return "AV1";
            case MimeTypes.VIDEO_VP9: return "VP9";
            case MimeTypes.VIDEO_VP8: return "VP8";
            case MimeTypes.VIDEO_MPEG2: return "MPEG-2";
            case MimeTypes.VIDEO_MP4V: return "MPEG-4";
            case MimeTypes.VIDEO_MJPEG: return "Motion JPEG";
            case MimeTypes.VIDEO_VC1: return "VC-1";
            case MimeTypes.VIDEO_DOLBY_VISION: return "Dolby Vision";
            case MimeTypes.AUDIO_AAC: return "AAC";
            case MimeTypes.AUDIO_AC3: return "AC-3";
            case MimeTypes.AUDIO_E_AC3: case MimeTypes.AUDIO_E_AC3_JOC: return "E-AC-3";
            case MimeTypes.AUDIO_TRUEHD: return "TrueHD";
            case MimeTypes.AUDIO_DTS: return "DTS";
            case MimeTypes.AUDIO_DTS_HD: return "DTS-HD";
            case MimeTypes.AUDIO_MPEG: return "MP3";
            case MimeTypes.AUDIO_MPEG_L2: return "MP2";
            case MimeTypes.AUDIO_FLAC: return "FLAC";
            case MimeTypes.AUDIO_OPUS: return "Opus";
            case MimeTypes.AUDIO_VORBIS: return "Vorbis";
            case MimeTypes.AUDIO_ALAC: return "ALAC";
            case MimeTypes.AUDIO_RAW: return "PCM";
            default:
                int slash = mime.indexOf('/');
                if (mime.endsWith("/x-unknown")) return null;
                String name = slash >= 0 ? mime.substring(slash + 1) : mime;
                if (name.startsWith("x-")) name = name.substring(2);
                return name.toUpperCase(Locale.ROOT);
        }
    }

    /** The language's name in the phone's language ("pl" → "Polish"), or the code when there's no name for it */
    @Nullable
    static String language(@Nullable String code) {
        // Some files have rubbish there
        if (code == null || !code.matches("[a-zA-Z]{2,3}([-_].*)?") || "und".equals(code)) return null;
        String name = Locale.forLanguageTag(code).getDisplayLanguage();
        return name.isEmpty() ? code : name;
    }

    /** 2 → 2.0, 6 → 5.1, 8 → 7.1 */
    static String channels(int count) {
        if (count == 6) return "5.1";
        if (count == 8) return "7.1";
        if (count == 3) return "2.1";
        return count + ".0";
    }

    private static void add(List<String> parts, @Nullable String part) {
        if (part != null && !part.isEmpty()) parts.add(part);
    }

    /** 23.976, 25, 44.1 */
    private static String number(float value) {
        float rounded = Math.round(value * 1000) / 1000f;
        if (rounded == (long) rounded) return String.valueOf((long) rounded);
        String s = String.format(Locale.ROOT, "%.3f", rounded);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return s;
    }
}
