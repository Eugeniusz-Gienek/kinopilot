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
package org.xbmc.kore.ui.generic;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.Settings;

/**
 * "Always ask before playing": a tap that would start something right away asks first, so a slip of the finger
 * can't blast a heavy song into a quiet evening. Only for taps that play straight away: where Kinopilot already
 * asks (replace the playlist or not), or a Play button or menu item was chosen, there's nothing more to ask.
 */
public final class PlayConfirm {
    private PlayConfirm() { }

    /**
     * Runs play right away, or once confirmed when the setting is on
     * @param context A themed (activity) context, for the dialog
     * @param what What's about to play, as the list shows it
     */
    public static void thenPlay(@NonNull Context context, @Nullable CharSequence what, @NonNull Runnable play) {
        if (!Settings.alwaysAskBeforePlaying(context)) {
            play.run();
            return;
        }
        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.play_confirm_title)
                .setMessage(TextUtils.isEmpty(what) ? null : context.getString(R.string.play_confirm_message, what))
                .setPositiveButton(R.string.play, (dialog, which) -> play.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
