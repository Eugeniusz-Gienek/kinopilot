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

import android.app.Activity;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import androidx.core.widget.ImageViewCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

/**
 * Kodi's sound on this phone, in one window that follows along: what it is and Start; each step while it starts;
 * what's missing and the button that fixes it (install the add-on on Kodi, restart Kodi...), carrying on by itself
 * once it's done; and while it plays, lip sync, the phone's buffer and Stop.
 */
public final class PhoneAudioDialog {
    private PhoneAudioDialog() { }

    @Nullable private static AlertDialog shown;

    /** Opens it (or leaves the open one) */
    public static void show(final Context context) {
        if (shown != null) {
            // Turning the phone makes a new screen: the old one's window is gone but still says it's showing
            Activity owner = activityOf(shown.getContext());
            if (shown.isShowing() && owner != null && owner == activityOf(context)
                && !owner.isFinishing() && !owner.isDestroyed()) {
                return;
            }
            AlertDialog old = shown;
            shown = null;
            try {
                old.dismiss();
            } catch (RuntimeException ignored) {
                // Its screen took the window with it
            }
        }
        final Window w = new Window(context);
        final AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.phone_audio_title)
                .setView(w.root)
                .setNegativeButton(R.string.phone_audio_close, null)
                .create();
        final PhoneAudio.Listener listener = s -> w.render();
        PhoneAudio.addListener(listener);
        dialog.setOnDismissListener(d -> {
            PhoneAudio.removeListener(listener);
            if (shown == dialog) shown = null;
        });
        w.dialog = dialog;
        w.render();
        shown = dialog;
        dialog.show();
    }

    @Nullable
    private static Activity activityOf(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    /**
     * For the remote screen, on every change: opens the window when there's something to see and it was closed
     * (a problem, or a wait ended and it's starting by itself)
     */
    public static void showIfNeeded(Context context) {
        boolean attention = PhoneAudio.takeAttention();
        if (attention || (PhoneAudio.state() == PhoneAudio.IDLE && PhoneAudio.problem() != PhoneAudio.NO_PROBLEM)) {
            show(context);
        }
    }

    /** The problem in words, for the window (and a note when the app isn't on screen) */
    static String problemText(Context c, int problem, @Nullable String detail) {
        switch (problem) {
            case PhoneAudio.NO_HOST:
                return c.getString(R.string.no_xbmc_configured);
            case PhoneAudio.NO_ADDON:
                return PhoneAudio.onLibreElec() ? c.getString(R.string.phone_audio_need_addon) :
                       c.getString(R.string.phone_audio_need_addon_other, PhoneAudio.kodiSystem());
            case PhoneAudio.ADDON_TIMEOUT:
                return c.getString(R.string.phone_audio_addon_timeout);
            case PhoneAudio.NO_OUTPUT:
                return c.getString(R.string.phone_audio_need_output);
            case PhoneAudio.NO_SOUND:
                return c.getString(R.string.phone_audio_no_sound);
            case PhoneAudio.NO_SOUND_LE:
                return c.getString(R.string.phone_audio_no_sound) + "\n\n" + c.getString(R.string.phone_audio_no_sound_le);
            case PhoneAudio.CODEC:
                return c.getString(R.string.phone_audio_codec, detail);
            case PhoneAudio.FOCUS_LOST:
                return c.getString(R.string.phone_audio_focus_lost);
            case PhoneAudio.SNAP_SILENT:
                return c.getString(R.string.phone_audio_snap_silent);
            case PhoneAudio.NO_OUTPUT_OWN:
                return c.getString(R.string.phone_audio_need_output_own);
            default:
                return c.getString(R.string.phone_audio_no_server, detail == null ? "?" : detail);
        }
    }

    /** Playing along: what it's doing, in words (full for the window, short for the notification) */
    static String playAlongText(Context c, boolean full) {
        String title = PhoneAudio.playAlongTitle();
        if (title == null || title.isEmpty()) title = c.getString(R.string.phone_audio_along_untitled);
        String detail = PhoneAudio.playAlongDetail();
        switch (PhoneAudio.playAlongStatus()) {
            case PlayAlong.LOADING:
                return c.getString(R.string.phone_audio_along_loading, title);
            case PlayAlong.ON:
                return c.getString(full ? R.string.phone_audio_along_on : R.string.phone_audio_along_on_short, title);
            case PlayAlong.PAUSED:
                return c.getString(R.string.phone_audio_along_paused, title);
            case PlayAlong.CANT_ADDON:
                return c.getString(R.string.phone_audio_along_cant_addon);
            case PlayAlong.CANT_DISC:
                return c.getString(R.string.phone_audio_along_cant_disc);
            case PlayAlong.CANT_CODEC:
                return c.getString(R.string.phone_audio_along_cant_codec, detail == null ? "?" : detail);
            case PlayAlong.CANT_ERROR:
                return c.getString(R.string.phone_audio_along_cant_error, detail == null ? "?" : detail);
            default:
                return c.getString(R.string.phone_audio_along_waiting);
        }
    }

    /** LibreELEC's Kodi hides Snapserver's output: one command to paste over SSH fixes it for good */
    static void showSshFix(Context c) {
        HostInfo host = HostManager.getInstance(c).getHostInfo();
        String address = host != null && host.getAddress() != null ? host.getAddress() : "…";
        int p = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24, c.getResources().getDisplayMetrics());
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(p, p / 3, p, 0);
        TextView hint = new TextView(c);
        hint.setText(c.getString(R.string.phone_audio_ssh_text, address));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        box.addView(hint);
        TextView command = new TextView(c);
        command.setText(LibreElecFix.COMMAND);
        command.setTypeface(Typeface.MONOSPACE);
        command.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        command.setTextIsSelectable(true);
        command.setPadding(p / 2, p / 2, p / 2, p / 2);
        command.setBackgroundColor(MaterialColors.getColor(c, com.google.android.material.R.attr.colorSurfaceVariant,
                                                           0x22888888));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                                     ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = p / 2;
        box.addView(command, lp);
        MaterialButton copy = new MaterialButton(c);
        copy.setText(R.string.phone_audio_copy_command);
        copy.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) return;
            clipboard.setPrimaryClip(ClipData.newPlainText(c.getString(R.string.phone_audio_ssh_title),
                                                           LibreElecFix.COMMAND));
            copy.setText(R.string.phone_audio_copied);
        });
        box.addView(copy);
        ScrollView scroll = new ScrollView(c);
        scroll.addView(box);
        new MaterialAlertDialogBuilder(c)
                .setTitle(R.string.phone_audio_ssh_title)
                .setView(scroll)
                .setPositiveButton(R.string.phone_audio_close, null)
                .show();
    }

    /** For tinkerers: a Snapserver of their own on Kodi's machine, which Kinopilot then uses by itself */
    static void showOwnSnapserver(Context c) {
        TextView t = new TextView(c);
        t.setText(R.string.phone_audio_own_text);
        t.setTextIsSelectable(true);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        int p = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24, c.getResources().getDisplayMetrics());
        t.setPadding(p, p / 3, p, 0);
        ScrollView scroll = new ScrollView(c);
        scroll.addView(t);
        new MaterialAlertDialogBuilder(c)
                .setTitle(R.string.phone_audio_own_title)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static final class Window {
        final Context context;
        final LinearLayout root;
        final TextView message;
        final ProgressBar progress;
        final LinearLayout actions;
        final LinearLayout listening;
        final TextView buffer;
        final TextView syncHint;
        final TextView offset;
        final LinearLayout bufferGroup;
        final TextView bufferExtra;
        final LinearLayout tvKeys;
        @Nullable AlertDialog dialog;

        Window(Context context) {
            this.context = context;
            int pad = dp(24);
            root = new LinearLayout(context);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(pad, dp(8), pad, 0);

            message = text(15);
            root.addView(message);
            progress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
            progress.setIndeterminate(true);
            root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                                 ViewGroup.LayoutParams.WRAP_CONTENT));
            // Arrows and OK for the TV, when something has to be done there: no going back to the remote for it
            tvKeys = dpad();
            root.addView(tvKeys, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                            ViewGroup.LayoutParams.WRAP_CONTENT));
            actions = new LinearLayout(context);
            actions.setOrientation(LinearLayout.VERTICAL);
            actions.setPadding(0, dp(12), 0, 0);
            root.addView(actions);

            // While it plays
            listening = new LinearLayout(context);
            listening.setOrientation(LinearLayout.VERTICAL);
            TextView syncTitle = text(16);
            syncTitle.setText(R.string.phone_audio_sync_title);
            syncTitle.setPadding(0, dp(16), 0, 0);
            listening.addView(syncTitle);
            syncHint = text(13);
            syncHint.setAlpha(0.75f);
            listening.addView(syncHint);
            listening.addView(row(outlined(R.string.phone_audio_earlier, () -> PhoneAudio.soundEarlier(context)),
                                  outlined(R.string.phone_audio_later, () -> PhoneAudio.soundLater(context))));
            offset = text(13);
            offset.setAlpha(0.75f);
            listening.addView(offset);
            // Snapserver only: playing along, the player keeps its own buffer
            bufferGroup = new LinearLayout(context);
            bufferGroup.setOrientation(LinearLayout.VERTICAL);
            buffer = text(16);
            buffer.setPadding(0, dp(16), 0, 0);
            bufferGroup.addView(buffer);
            TextView bufferHint = text(13);
            bufferHint.setAlpha(0.75f);
            bufferHint.setText(R.string.phone_audio_buffer_hint);
            bufferGroup.addView(bufferHint);
            bufferExtra = text(13);
            bufferExtra.setAlpha(0.75f);
            bufferGroup.addView(bufferExtra);
            bufferGroup.addView(row(outlined("−", () -> changeBuffer(-PhoneAudio.DELAY_STEP_MS)),
                                    outlined("+", () -> changeBuffer(PhoneAudio.DELAY_STEP_MS))));
            listening.addView(bufferGroup);
            root.addView(listening);
        }

        void render() {
            int state = PhoneAudio.state();
            int problem = PhoneAudio.problem();
            actions.removeAllViews();
            boolean busy = state == PhoneAudio.STARTING || state == PhoneAudio.WAITING;
            boolean tv = PhoneAudio.tvNeedsYou();
            progress.setVisibility(busy ? View.VISIBLE : View.GONE);
            tvKeys.setVisibility(tv ? View.VISIBLE : View.GONE);
            // A stray tap beside it mustn't look like giving up
            if (dialog != null) dialog.setCanceledOnTouchOutside(!busy && !tv);
            listening.setVisibility(state == PhoneAudio.LISTENING ? View.VISIBLE : View.GONE);
            buffer.setText(context.getString(R.string.phone_audio_buffer, PhoneAudio.delayMs(context)));

            boolean along = PhoneAudio.mode() == PhoneAudio.PLAY_ALONG;
            syncHint.setText(R.string.phone_audio_sync_hint_along);
            if (along) {
                offset.setText(context.getString(R.string.phone_audio_offset, PhoneAudio.playAlongOffsetMs(context)));
            } else if (PhoneAudio.lipSyncMs() >= 0) {
                offset.setText(context.getString(R.string.phone_audio_lipsync_auto, PhoneAudio.lipSyncMs()));
            } else {
                offset.setText(R.string.phone_audio_lipsync_none);
            }
            bufferGroup.setVisibility(along ? View.GONE : View.VISIBLE);
            int extra = PhoneAudio.outputExtraMs();
            bufferExtra.setVisibility(extra > 0 ? View.VISIBLE : View.GONE);
            bufferExtra.setText(context.getString(R.string.phone_audio_buffer_extra,
                                                  PhoneAudio.delayMs(context) + extra));

            if (state == PhoneAudio.LISTENING) {
                message.setText(along ? playAlongText(context, true) : context.getString(R.string.phone_audio_listening));
                actions.addView(filled(R.string.phone_audio_stop, () -> PhoneAudio.stop(context)));
                if (along) actions.addView(text(R.string.phone_audio_own, () -> showOwnSnapserver(context)));
            } else if (busy) {
                int step = PhoneAudio.step();
                message.setText(step != 0 ? step : R.string.phone_audio_starting);
                actions.addView(outlined(R.string.phone_audio_cancel, () -> {
                    if (state == PhoneAudio.WAITING) PhoneAudio.cancelWaiting(); else PhoneAudio.stop(context);
                }));
            } else if (problem == PhoneAudio.NO_PROBLEM) {
                message.setText(R.string.phone_audio_intro);
                actions.addView(filled(R.string.phone_audio_start_button, () -> PhoneAudio.start(context)));
                actions.addView(text(R.string.settings, () -> PhoneAudioSettings.show(context, null)));
            } else {
                message.setText(problemText(context, problem, PhoneAudio.detail()));
                // Snapserver stuck somewhere: playing along is offered as the way round
                Runnable along2 = () -> PhoneAudio.startPlayAlong(context);
                switch (problem) {
                    case PhoneAudio.NO_ADDON:
                        actions.addView(filled(PhoneAudio.onLibreElec() ? R.string.phone_audio_install :
                                               R.string.phone_audio_look, () -> PhoneAudio.installAddon(context)));
                        if (!PhoneAudio.onLibreElec()) actions.addView(outlined(R.string.phone_audio_along_instead, along2));
                        break;
                    case PhoneAudio.ADDON_TIMEOUT:
                        actions.addView(filled(R.string.phone_audio_install, () -> PhoneAudio.installAddon(context)));
                        actions.addView(outlined(R.string.phone_audio_along_instead, along2));
                        break;
                    case PhoneAudio.NO_SOUND_LE:
                        actions.addView(filled(R.string.phone_audio_ssh_button, () -> showSshFix(context)));
                        actions.addView(outlined(R.string.phone_audio_try_again, () -> PhoneAudio.start(context)));
                        actions.addView(text(R.string.phone_audio_along_instead, along2));
                        break;
                    case PhoneAudio.NO_SOUND:
                        actions.addView(filled(R.string.phone_audio_try_again, () -> PhoneAudio.start(context)));
                        actions.addView(outlined(R.string.phone_audio_along_instead, along2));
                        break;
                    case PhoneAudio.NO_OUTPUT:
                        actions.addView(filled(R.string.phone_audio_along_instead, along2));
                        actions.addView(outlined(R.string.phone_audio_try_again, () -> PhoneAudio.start(context)));
                        actions.addView(text(R.string.phone_audio_ssh_button, () -> showSshFix(context)));
                        break;
                    case PhoneAudio.NO_OUTPUT_OWN:
                        actions.addView(filled(R.string.phone_audio_along_instead, along2));
                        actions.addView(outlined(R.string.phone_audio_try_again, () -> PhoneAudio.start(context)));
                        actions.addView(text(R.string.phone_audio_own, () -> showOwnSnapserver(context)));
                        break;
                    case PhoneAudio.NO_HOST:
                        break;
                    case PhoneAudio.FAILED:
                    case PhoneAudio.CODEC:
                    case PhoneAudio.SNAP_SILENT:
                        actions.addView(filled(R.string.phone_audio_try_again, () -> PhoneAudio.start(context)));
                        actions.addView(outlined(R.string.phone_audio_along_instead, along2));
                        break;
                    default:
                        actions.addView(filled(R.string.phone_audio_try_again, () -> PhoneAudio.start(context)));
                        break;
                }
            }
        }

        /** Back ▲ · / ◀ OK ▶ / · ▼ · like the remote's pad */
        private LinearLayout dpad() {
            LinearLayout grid = new LinearLayout(context);
            grid.setOrientation(LinearLayout.VERTICAL);
            grid.setGravity(Gravity.CENTER_HORIZONTAL);
            grid.setPadding(0, dp(8), 0, 0);
            grid.addView(padRow(key(R.drawable.remote_back_white, R.string.back, "Input.Back"),
                                key(R.drawable.remote_up_white, R.string.up, "Input.Up"), gap()));
            grid.addView(padRow(key(R.drawable.remote_left_white, R.string.left, "Input.Left"),
                                key(R.drawable.remote_select_white, R.string.select, "Input.Select"),
                                key(R.drawable.remote_right_white, R.string.right, "Input.Right")));
            grid.addView(padRow(gap(), key(R.drawable.remote_down_white, R.string.down, "Input.Down"), gap()));
            return grid;
        }

        private LinearLayout padRow(View a, View b, View c) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            int size = dp(56);
            row.addView(a, new LinearLayout.LayoutParams(size, size));
            row.addView(b, new LinearLayout.LayoutParams(size, size));
            row.addView(c, new LinearLayout.LayoutParams(size, size));
            return row;
        }

        private View gap() {
            return new View(context);
        }

        private ImageView key(int icon, int label, String method) {
            ImageView k = new ImageView(context);
            k.setImageResource(icon);
            k.setContentDescription(context.getString(label));
            k.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int p = dp(12);
            k.setPadding(p, p, p, p);
            TypedValue ripple = new TypedValue();
            context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
            k.setBackgroundResource(ripple.resourceId);
            ImageViewCompat.setImageTintList(k, ColorStateList.valueOf(
                    MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurfaceVariant)));
            k.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                new GenericApiMethod(method).execute(HostManager.getInstance(context).getConnection(), null, null);
            });
            return k;
        }

        private void changeBuffer(int by) {
            PhoneAudio.setDelayMs(context, PhoneAudio.delayMs(context) + by);
            buffer.setText(context.getString(R.string.phone_audio_buffer, PhoneAudio.delayMs(context)));
        }

        private TextView text(int sp) {
            TextView t = new TextView(context);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            return t;
        }

        private LinearLayout row(MaterialButton a, MaterialButton b) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMarginEnd(dp(8));
            row.addView(a, lp);
            row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            return row;
        }

        private MaterialButton filled(int label, Runnable action) {
            MaterialButton b = new MaterialButton(context);
            b.setText(label);
            b.setOnClickListener(v -> action.run());
            return b;
        }

        /** A quiet one, for what most won't need */
        private MaterialButton text(int label, Runnable action) {
            MaterialButton b = new MaterialButton(context, null,
                                                  androidx.appcompat.R.attr.borderlessButtonStyle);
            b.setText(label);
            b.setOnClickListener(v -> action.run());
            return b;
        }

        private MaterialButton outlined(int label, Runnable action) {
            return outlined(context.getString(label), action);
        }

        private MaterialButton outlined(String label, Runnable action) {
            MaterialButton b = new MaterialButton(context, null,
                                                  com.google.android.material.R.attr.materialButtonOutlinedStyle);
            b.setText(label);
            b.setOnClickListener(v -> action.run());
            return b;
        }

        private int dp(int value) {
            return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                                                   context.getResources().getDisplayMetrics());
        }
    }
}
