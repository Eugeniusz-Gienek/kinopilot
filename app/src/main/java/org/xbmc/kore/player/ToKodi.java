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

import android.app.Activity;
import android.content.Context;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;

import java.util.ArrayList;
import java.util.List;

/** What the phone plays carries on in Kodi: asked for with its own button, or offered when taps are to play there from now on */
final class ToKodi {
    private ToKodi() { }

    /** The screen it was asked for on */
    interface Screen {
        /** Kodi is being asked */
        void busy(boolean is);

        /** Kodi plays it, and the phone has nothing left to play */
        void gone();
    }

    /** It comes from the Kodi the app talks to now: another one wouldn't know it */
    static boolean can(Context context, @Nullable Player player) {
        MediaItem item = player == null ? null : player.getCurrentMediaItem();
        HostInfo now = HostManager.getInstance(context).getHostInfo();
        return PlayItem.of(item) != null && now != null && PlayItem.hostOf(item) == now.getId();
    }

    /**
     * Asks whether it should go there.
     *
     * @param next For those who only want what they tap next to play there. Null: that's how it is already
     */
    static void ask(Activity activity, Player player, Screen screen, @Nullable Runnable next) {
        PlayItem item = PlayItem.of(player.getCurrentMediaItem());
        if (item == null) return;
        String about = activity.getString(R.string.to_kodi_about, item.title);
        boolean[] told = {false};
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.to_kodi_title)
                .setMessage(about)
                .setPositiveButton(R.string.to_kodi_yes, (d, w) -> move(activity, player, told[0], screen))
                .setNegativeButton(android.R.string.cancel, null);
        if (next != null) b.setNeutralButton(R.string.to_kodi_next, (d, w) -> next.run());
        AlertDialog dialog = b.show();
        // Said here, it isn't another question later
        Handoff.whatKodiPlays(activity, (file, title) -> {
            if (!dialog.isShowing() || file.equals(item.file)) return;
            told[0] = true;
            dialog.setMessage(about + "\n\n" + activity.getString(R.string.to_kodi_instead, title));
        });
    }

    /**
     * Kodi carries on from here and the phone stops. If Kodi doesn't take it, the phone can play on.
     *
     * @param sure Whatever Kodi plays right now may stop. Otherwise it asks about that first (cancelled, the phone plays on)
     */
    static void move(Activity activity, Player player, boolean sure, Screen screen) {
        List<PlayItem> queue = new ArrayList<>();
        int index = 0, current = player.getCurrentMediaItemIndex();
        for (int n = 0; n < player.getMediaItemCount(); n++) {
            PlayItem p = PlayItem.of(player.getMediaItemAt(n));
            if (p == null) continue;
            if (n == current) index = queue.size();
            queue.add(p);
        }
        if (queue.isEmpty()) return;
        boolean played = player.getPlayWhenReady();
        player.pause();
        screen.busy(true);
        Handoff.toKodi(activity, queue, index, Math.max(0, player.getCurrentPosition()), sure, trouble -> {
            screen.busy(false);
            if (trouble == null) {
                player.stop();
                player.clearMediaItems();
                screen.gone();
                return;
            }
            Runnable here = () -> {
                if (played) player.play();
            };
            if (trouble.isEmpty() || activity.isFinishing() || activity.isDestroyed()) {
                here.run();
                return;
            }
            new MaterialAlertDialogBuilder(activity)
                    .setMessage(activity.getString(R.string.player_kodi_failed, trouble))
                    .setPositiveButton(R.string.player_try_again, (d, w) -> {
                        here.run();
                        move(activity, player, sure, screen);
                    })
                    .setNegativeButton(R.string.to_kodi_stay, (d, w) -> here.run())
                    .setOnCancelListener(d -> here.run())
                    .show();
        });
    }
}
