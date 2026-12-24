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
package org.xbmc.kore.ui.widgets;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.widget.ImageViewCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;

import org.xbmc.kore.R;
import org.xbmc.kore.phoneaudio.PhoneAudio;
import org.xbmc.kore.phoneaudio.PhoneAudioDialog;
import org.xbmc.kore.utils.UIUtils;

/**
 * Kodi's sound on the phone, in the now playing panel, wherever something was started from: a tap opens its
 * window (to start it, or everything about it); while it plays, the lip sync is right here, earlier or later.
 */
public class PhoneAudioBar extends LinearLayout {
    private ImageView icon;
    private TextView label;
    private MaterialButton earlier, later;
    private final PhoneAudio.Listener listener = state -> {
        update();
        // Something to see (a problem, or it starts after a wait) and this is the screen in front
        if (hasWindowFocus()) PhoneAudioDialog.showIfNeeded(getContext());
    };

    public PhoneAudioBar(Context context) {
        super(context);
        init(context);
    }

    public PhoneAudioBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public PhoneAudioBar(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init(context);
    }

    private void init(Context context) {
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(16);
        setPadding(pad, 0, dp(8), 0);

        icon = new ImageView(context);
        icon.setImageResource(R.drawable.ic_round_headphones_24);
        icon.setContentDescription(context.getString(R.string.phone_audio_title));
        ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant)));
        addView(icon, new LayoutParams(dp(24), dp(24)));

        label = new TextView(context);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        label.setMaxLines(2);
        label.setPadding(dp(12), 0, dp(8), 0);
        addView(label, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        earlier = button(context, R.string.phone_audio_earlier_short, () -> PhoneAudio.soundEarlier(getContext()));
        later = button(context, R.string.phone_audio_later_short, () -> PhoneAudio.soundLater(getContext()));
        addView(earlier, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        addView(later, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        OnClickListener open = v -> PhoneAudioDialog.show(getContext());
        icon.setOnClickListener(open);
        label.setOnClickListener(open);
        update();
    }

    private MaterialButton button(Context context, int text, Runnable action) {
        MaterialButton b = new MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle);
        b.setText(text);
        UIUtils.hapticOnPress(b);
        b.setOnClickListener(v -> {
            action.run();
            update();
        });
        return b;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        PhoneAudio.addListener(listener);
        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        PhoneAudio.removeListener(listener);
        super.onDetachedFromWindow();
    }

    private void update() {
        Context c = getContext();
        int state = PhoneAudio.state();
        boolean listening = state == PhoneAudio.LISTENING;
        boolean along = PhoneAudio.mode() == PhoneAudio.PLAY_ALONG;
        earlier.setVisibility(listening ? View.VISIBLE : View.GONE);
        later.setVisibility(listening ? View.VISIBLE : View.GONE);
        icon.setAlpha(state == PhoneAudio.IDLE ? 0.6f : 1f);
        if (state == PhoneAudio.STARTING || state == PhoneAudio.WAITING) {
            label.setText(R.string.phone_audio_bar_starting);
        } else if (!listening) {
            label.setText(R.string.phone_audio_bar_off);
        } else if (along) {
            label.setText(c.getString(R.string.phone_audio_bar_on_along, PhoneAudio.playAlongOffsetMs(c)));
        } else if (PhoneAudio.lipSyncMs() >= 0) {
            label.setText(c.getString(R.string.phone_audio_bar_on_wait, PhoneAudio.lipSyncMs()));
        } else {
            label.setText(R.string.phone_audio_bar_on);
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
