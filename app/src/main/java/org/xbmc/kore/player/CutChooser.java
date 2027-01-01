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

import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.ui.sections.file.FileListView;

import java.util.List;
import java.util.Locale;

/** Somebody knows which video on YouTube it is: from a list of what it could be, or by its link */
final class CutChooser {
    interface Chosen {
        /** @param on What's known about it. Null for a link */
        void is(String video, @Nullable YouTube.Found on);
    }

    private CutChooser() { }

    /** @param shown It's there, and whoever has called needn't wait any more */
    static void show(Context c, HostInfo host, String file, long length, Runnable shown, Chosen chosen) {
        CutFinder.choice(host, file, length, all -> {
            shown.run();
            if (isGone(c)) return;
            if (all == null || all.isEmpty()) link(c, file, chosen);
            else list(c, file, length, all, chosen);
        });
    }

    private static boolean isGone(Context c) {
        while (!(c instanceof LifecycleOwner) && c instanceof android.content.ContextWrapper) c = ((android.content.ContextWrapper) c).getBaseContext();
        return c instanceof LifecycleOwner && !((LifecycleOwner) c).getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED);
    }

    private static void list(Context c, String file, long length, List<YouTube.Found> all, Chosen chosen) {
        ArrayAdapter<YouTube.Found> rows = new ArrayAdapter<YouTube.Found>(c, R.layout.item_cuts_video, android.R.id.text1, all) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View v, @NonNull ViewGroup parent) {
                View row = super.getView(position, v, parent);
                YouTube.Found f = all.get(position);
                boolean same = Math.abs(f.lengthMs - length) <= CutStore.SAME_LENGTH_MS;
                ((TextView) row.findViewById(android.R.id.text1)).setText(f.title);
                ((TextView) row.findViewById(android.R.id.text2)).setText(f.by + " · " + seconds(f.lengthMs) + (same ? " · " + c.getString(R.string.cuts_as_long) : ""));
                return row;
            }
        };
        new MaterialAlertDialogBuilder(c).setTitle(c.getString(R.string.cuts_choose_title, seconds(length)))
                .setAdapter(rows, (d, n) -> chosen.is(all.get(n).id, all.get(n)))
                .setNegativeButton(android.R.string.cancel, null).setNeutralButton(R.string.cuts_enter_link, (d, n) -> link(c, file, chosen)).show();
    }

    static String seconds(long ms) {
        long s = Math.round(ms / 1000.);
        return String.format(Locale.getDefault(), "%d:%02d", s / 60, s % 60);
    }

    private static void link(Context c, String file, Chosen chosen) {
        EditText link = new EditText(c);
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        link.setHint("https://youtu.be/…");
        link.setSingleLine(true);
        FrameLayout room = new FrameLayout(c);
        int side = Math.round(24 * c.getResources().getDisplayMetrics().density);
        room.setPadding(side, side / 3, side, 0);
        room.addView(link);
        AlertDialog d = new MaterialAlertDialogBuilder(c).setTitle(R.string.cuts_link_title).setMessage(R.string.cuts_link_about).setView(room)
                .setPositiveButton(R.string.cuts_link_use, null).setNegativeButton(android.R.string.cancel, null).setNeutralButton(R.string.cuts_link_look, null).create();
        d.setOnShowListener(x -> {
            d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
                String id = YouTube.idOfLink(link.getText().toString());
                if (id == null) {
                    link.setError(c.getString(R.string.cuts_link_wrong));
                    return;
                }
                d.dismiss();
                chosen.is(id, null);
            });
            // It stays open for when somebody comes back with the link
            d.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v -> lookOnYouTube(c, file));
        });
        d.show();
    }

    private static void lookOnYouTube(Context c, String file) {
        String name = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1).replaceFirst("\\.[A-Za-z0-9]{2,5}$", "");
        String[] parts = FileListView.artistTitleFromFileName(name + ".x");
        String what = parts == null ? name : parts[0] + " " + parts[1];
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results").buildUpon().appendQueryParameter("search_query", what).build()));
        } catch (ActivityNotFoundException e) {
            try {
                c.startActivity(new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, what));
            } catch (ActivityNotFoundException none) {
                Toast.makeText(c, R.string.cuts_no_browser, Toast.LENGTH_LONG).show();
            }
        }
    }
}
