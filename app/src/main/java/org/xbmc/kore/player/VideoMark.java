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

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;

import org.xbmc.kore.R;

import java.util.Locale;

/**
 * The small mark on a video's picture in the lists: "4K", "HDR", as far as Kodi's library knows it. Where a tap plays on
 * this device, it's a warning if the device has no hardware for such a video.
 */
@OptIn(markerClass = UnstableApi.class)
public final class VideoMark {
    private VideoMark() { }

    /** "4K", "8K", "HDR", "4K HDR", or null for the ordinary ones. By the way: Kodi says 0 or -1 for what it doesn't know */
    @Nullable
    static String text(int width, int height, @Nullable String hdr) {
        int wide = Math.max(width, height), high = Math.min(width, height);
        // Without its black bars it still counts (3840×1600), and so does one that stands. Some converters leave out a few
        // lines, too
        String size = wide >= 7600 || high >= 4300 ? "8K" : wide >= 3800 || high >= 2140 ? "4K" : null;
        if (hdr == null || hdr.isEmpty()) return size;
        return size == null ? "HDR" : size + " HDR";
    }

    /** What Android calls the codecs Kodi names after FFmpeg's or after what's in the file. Null: no idea */
    @Nullable
    static String mime(@Nullable String codec) {
        if (codec == null) return null;
        switch (codec.toLowerCase(Locale.ROOT)) {
            case "h264": case "avc1": case "avc3": case "x264": return MimeTypes.VIDEO_H264;
            case "hevc": case "h265": case "hev1": case "hvc1": case "x265": case "dvhe": case "dvh1": return MimeTypes.VIDEO_H265;
            case "av1": case "av01": case "dav1": return MimeTypes.VIDEO_AV1;
            case "vp9": case "vp09": return MimeTypes.VIDEO_VP9;
            case "vp8": case "vp08": return MimeTypes.VIDEO_VP8;
            case "mpeg4": case "mp4v": case "xvid": case "divx": case "dx50": return MimeTypes.VIDEO_MP4V;
            case "mpeg2video": case "mpeg2": return MimeTypes.VIDEO_MPEG2;
            case "vc1": case "vc-1": case "wvc1": return MimeTypes.VIDEO_VC1;
            default: return null;
        }
    }

    /**
     * Whether this device plays it with its hardware. Null: nobody knows, because Kodi doesn't say what it is, or because
     * the device hasn't been asked yet (see follow)
     */
    @Nullable
    public static Boolean inHardware(int width, int height, @Nullable String codec, @Nullable String hdr) {
        String mime = mime(codec);
        return mime == null ? null : Decoders.takes(mime, width, height, hdr != null && !hdr.isEmpty());
    }

    /** Any device plays one of these in software, too: DVDs, the old AVIs. Nothing to warn about */
    static boolean isEasy(int width, int height) {
        return width > 0 && height > 0 && (long) width * height <= 1280 * 720;
    }

    /** The same in words, for the video's details. Null: nobody knows */
    @Nullable
    public static String here(Context context, int width, int height, @Nullable String codec, @Nullable String hdr) {
        Boolean hardware = inHardware(width, height, codec, hdr);
        return hardware == null ? null : context.getString(hardware ? R.string.video_here_hardware :
                                                           isEasy(width, height) ? R.string.video_here_software_easy : R.string.video_here_software);
    }

    /** So that there's an answer to that. Then: now there is, and there wasn't one before */
    public static void ask(Runnable then) {
        Decoders.ask(then);
    }

    public static void show(TextView mark, int width, int height, @Nullable String codec, @Nullable String hdr) {
        Context context = mark.getContext();
        String says = text(width, height, hdr);
        // What Kodi plays is none of this device's business
        boolean warn = PlayTarget.phone(context) && !isEasy(width, height) && Boolean.FALSE.equals(inHardware(width, height, codec, hdr));
        mark.setVisibility(says == null && !warn ? View.GONE : View.VISIBLE);
        if (says == null && !warn) return;
        mark.setText(says == null ? size(width, height, codec) : says);
        int text = warn ? 0xFF000000 : MaterialColors.getColor(mark, com.google.android.material.R.attr.colorOnPrimary);
        mark.setTextColor(text);
        mark.setBackgroundTintList(ColorStateList.valueOf(warn ? ContextCompat.getColor(context, R.color.player_software)
                                                               : MaterialColors.getColor(mark, androidx.appcompat.R.attr.colorPrimary)));
        mark.setCompoundDrawablesRelativeWithIntrinsicBounds(warn ? R.drawable.ic_round_warning_12 : 0, 0, 0, 0);
        mark.setContentDescription(warn ? mark.getText() + ", " + context.getString(R.string.video_here) + ": " + context.getString(R.string.video_here_software)
                                        : mark.getText());
    }

    /** An ordinary one that this device has no hardware for: then it's the codec, most likely */
    private static String size(int width, int height, @Nullable String codec) {
        return codec == null ? width + "×" + height : codec.toUpperCase(Locale.ROOT);
    }

    /** Keeps the marks of a list right: when the taps go somewhere else, and as soon as it's known what the device can do */
    public static void follow(LifecycleOwner owner, final RecyclerView list) {
        final Runnable again = () -> {
            RecyclerView.Adapter<?> a = list.getAdapter();
            if (a != null) a.notifyDataSetChanged();
        };
        final SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(list.getContext());
        final SharedPreferences.OnSharedPreferenceChangeListener listener = (p, key) -> {
            if (PlayTarget.PREF.equals(key)) again.run();
        };
        owner.getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override
            public void onStart(@NonNull LifecycleOwner o) {
                prefs.registerOnSharedPreferenceChangeListener(listener);
                Decoders.ask(() -> {
                    if (PlayTarget.phone(list.getContext())) again.run();
                });
            }

            @Override
            public void onStop(@NonNull LifecycleOwner o) {
                prefs.unregisterOnSharedPreferenceChangeListener(listener);
            }
        });
    }
}
