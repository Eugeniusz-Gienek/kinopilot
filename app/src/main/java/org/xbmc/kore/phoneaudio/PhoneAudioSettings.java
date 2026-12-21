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

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;

/**
 * The settings of Kodi's sound on the phone, to see and change any time, nothing playing included: lip sync for
 * this Kodi (through Snapserver, and playing along), the phone's buffer, and what's waiting to be put back in Kodi.
 * They're in the app's settings, so a settings backup has them.
 */
public final class PhoneAudioSettings {
    private PhoneAudioSettings() { }

    public interface Changed {
        void changed();
    }

    /** One line for the settings screen: what's set for this Kodi */
    public static String summary(Context c) {
        HostInfo host = HostManager.getInstance(c).getHostInfo();
        return c.getString(R.string.pref_phone_audio_summary, host != null ? host.getName() : "?",
                           ms(c, PhoneAudio.lipTrimMs(c)), ms(c, PhoneAudio.playAlongOffsetMs(c)),
                           PhoneAudio.delayMs(c));
    }

    private static String ms(Context c, int v) {
        return c.getString(R.string.phone_audio_ms_signed, v);
    }

    public static void show(final Context context, @Nullable final Changed changed) {
        HostInfo host = HostManager.getInstance(context).getHostInfo();
        int pad = dp(context, 24);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, dp(context, 8), pad, 0);

        TextView about = text(context, 14);
        about.setText(R.string.phone_audio_settings_about);
        root.addView(about);

        // Lip sync through Snapserver, for this Kodi
        final TextView lip = value(context);
        section(context, root, R.string.phone_audio_settings_lip, R.string.phone_audio_settings_lip_hint, lip,
                () -> PhoneAudio.setLipTrimMs(context, PhoneAudio.lipTrimMs(context) + PhoneAudio.LIP_STEP_MS),
                () -> PhoneAudio.setLipTrimMs(context, PhoneAudio.lipTrimMs(context) - PhoneAudio.LIP_STEP_MS),
                () -> lip.setText(ms(context, PhoneAudio.lipTrimMs(context))), changed);

        // Playing along, for this Kodi
        final TextView along = value(context);
        section(context, root, R.string.phone_audio_settings_along, R.string.phone_audio_settings_along_hint, along,
                () -> PhoneAudio.setPlayAlongOffsetMs(context, PhoneAudio.playAlongOffsetMs(context) +
                                                               PhoneAudio.PLAY_ALONG_STEP_MS),
                () -> PhoneAudio.setPlayAlongOffsetMs(context, PhoneAudio.playAlongOffsetMs(context) -
                                                               PhoneAudio.PLAY_ALONG_STEP_MS),
                () -> along.setText(ms(context, PhoneAudio.playAlongOffsetMs(context))), changed);

        // The phone's buffer, all of them
        final TextView buffer = value(context);
        section(context, root, R.string.phone_audio_settings_buffer, R.string.phone_audio_buffer_hint, buffer,
                () -> PhoneAudio.setDelayMs(context, PhoneAudio.delayMs(context) + PhoneAudio.DELAY_STEP_MS),
                () -> PhoneAudio.setDelayMs(context, PhoneAudio.delayMs(context) - PhoneAudio.DELAY_STEP_MS),
                () -> buffer.setText(context.getString(R.string.phone_audio_ms, PhoneAudio.delayMs(context))),
                changed);

        int waiting = PhoneAudio.videosWaitingForOffset(context);
        if (waiting > 0 && !(PhoneAudio.state() == PhoneAudio.LISTENING && PhoneAudio.mode() == PhoneAudio.SNAPSERVER)) {
            TextView w = text(context, 13);
            w.setAlpha(0.75f);
            w.setPadding(0, dp(context, 16), 0, 0);
            w.setText(context.getString(R.string.phone_audio_settings_waiting, waiting));
            root.addView(w);
        }

        ScrollView scroll = new ScrollView(context);
        scroll.addView(root);
        new MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.phone_audio_settings_title, host != null ? host.getName() : "?"))
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static void section(Context c, LinearLayout root, int title, int hint, TextView value, Runnable more,
                                Runnable less, Runnable show, @Nullable Changed changed) {
        TextView t = text(c, 16);
        t.setText(title);
        t.setPadding(0, dp(c, 16), 0, 0);
        root.addView(t);
        TextView h = text(c, 13);
        h.setAlpha(0.75f);
        h.setText(hint);
        root.addView(h);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        MaterialButton minus = button(c, "−");
        MaterialButton plus = button(c, "+");
        row.addView(minus, new LinearLayout.LayoutParams(dp(c, 56), LinearLayout.LayoutParams.WRAP_CONTENT));
        value.setGravity(Gravity.CENTER);
        row.addView(value, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(plus, new LinearLayout.LayoutParams(dp(c, 56), LinearLayout.LayoutParams.WRAP_CONTENT));
        minus.setOnClickListener(v -> {
            less.run();
            show.run();
            if (changed != null) changed.changed();
        });
        plus.setOnClickListener(v -> {
            more.run();
            show.run();
            if (changed != null) changed.changed();
        });
        show.run();
        root.addView(row);
    }

    private static TextView value(Context c) {
        TextView v = text(c, 18);
        v.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        return v;
    }

    private static MaterialButton button(Context c, String label) {
        MaterialButton b = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(label);
        return b;
    }

    private static TextView text(Context c, int sp) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    private static int dp(Context c, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }
}
