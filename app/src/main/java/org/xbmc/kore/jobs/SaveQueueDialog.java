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
package org.xbmc.kore.jobs;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.ui.generic.LibraryEditor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The saves of YouTube Cast Receiver's queue, kept up to date while open: the running one (with Stop), the waiting
 * ones (earlier, later, off the queue) and the finished ones of the last while. The queue itself lives on Kodi.
 */
public final class SaveQueueDialog implements CastSaving.Listener {
    private final Context context;
    private final LinearLayout rows;
    private final Map<Integer, Row> shown = new HashMap<>();
    private String shape;

    private static final class Row {
        final View view;
        final TextView detail;
        final LinearProgressIndicator progress;

        Row(View view) {
            this.view = view;
            this.detail = view.findViewById(R.id.save_detail);
            this.progress = view.findViewById(R.id.save_progress);
        }
    }

    public static void show(@NonNull Context context) {
        new SaveQueueDialog(context);
    }

    private SaveQueueDialog(Context context) {
        this.context = context;
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_save_queue, null);
        rows = view.findViewById(R.id.save_queue_rows);
        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.cast_queue_title)
                .setView(view)
                .setPositiveButton(R.string.close, null)
                .create();
        dialog.setOnDismissListener(d -> CastSaving.removeListener(this));
        dialog.show();
        CastSaving.addListener(context, this);
    }

    @Override
    public void onCastChanged(@Nullable CastSaving.Cast cast, @Nullable CastSaving.Queue queue) {
        long now = System.currentTimeMillis();
        StringBuilder s = new StringBuilder();
        if (queue != null) {
            s.append(queue.trouble);
            for (CastSaving.Item i : queue.jobs) {
                s.append(i.id).append(i.state).append(i.saving() && i.shownPercent() < 0 ? "?" : "").append(',');
            }
            for (CastSaving.Item i : recent(queue, now)) s.append(i.id).append(i.state).append(';');
        }
        if (!s.toString().equals(shape)) {
            shape = s.toString();
            rebuild(queue, now);
        } else if (queue != null) {
            CastSaving.Item running = queue.running();
            Row row = running == null ? null : shown.get(running.id);
            if (row != null) {  // only how far it is changed
                row.detail.setText(CastSaving.stepText(context, running));
                if (running.shownPercent() >= 0) row.progress.setProgressCompat(running.shownPercent(), true);
            }
        }
    }

    private static List<CastSaving.Item> recent(CastSaving.Queue queue, long now) {
        ArrayList<CastSaving.Item> recent = new ArrayList<>();
        for (CastSaving.Item i : queue.done) {
            if (i.at == 0 || now - i.at * 1000L < CastSaving.RECENT_MS) recent.add(i);
        }
        return recent;
    }

    private void rebuild(@Nullable CastSaving.Queue queue, long now) {
        rows.removeAllViews();
        shown.clear();
        if (queue != null && !queue.trouble.isEmpty()) {
            TextView trouble = new TextView(context);
            trouble.setText(queue.trouble);
            trouble.setTextIsSelectable(true);
            trouble.setTextColor(MaterialColors.getColor(rows, R.attr.colorError));
            trouble.setPadding(0, dp(8), 0, dp(8));
            rows.addView(trouble);
        }
        if (queue == null || (queue.jobs.isEmpty() && recent(queue, now).isEmpty())) {
            TextView empty = new TextView(context);
            empty.setText(R.string.cast_queue_empty);
            empty.setPadding(0, dp(8), 0, dp(8));
            rows.addView(empty);
            return;
        }
        CastSaving.Item running = queue.running();
        if (running != null) {
            header(R.string.cast_queue_now);
            Row row = row(running);
            row.detail.setText(CastSaving.stepText(context, running));
            row.detail.setVisibility(View.VISIBLE);
            row.progress.setIndeterminate(running.shownPercent() < 0);  // still hidden: allowed to switch
            if (running.shownPercent() >= 0) row.progress.setProgressCompat(running.shownPercent(), false);
            row.progress.setVisibility(View.VISIBLE);
            ImageButton stop = row.view.findViewById(R.id.save_remove);
            stop.setImageResource(R.drawable.ic_round_stop_24);
            stop.setContentDescription(context.getString(R.string.cast_queue_stop));
            stop.setVisibility(View.VISIBLE);
            stop.setOnClickListener(v -> new MaterialAlertDialogBuilder(context)
                    .setMessage(context.getString(R.string.cast_queue_stop_question, running.title))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.cast_queue_stop, (d, w) -> CastSaving.cancel(context, running.id))
                    .show());
            icon(row, R.drawable.ic_round_download_24, R.attr.colorPrimary);
        }
        ArrayList<CastSaving.Item> waiting = new ArrayList<>();
        for (CastSaving.Item i : queue.jobs) if (i.waiting()) waiting.add(i);
        if (!waiting.isEmpty()) header(R.string.cast_queue_waiting);
        for (int n = 0; n < waiting.size(); n++) {
            final CastSaving.Item item = waiting.get(n);
            final int position = n;
            Row row = row(item);
            icon(row, R.drawable.ic_round_queue_24, R.attr.colorOnSurfaceVariant);
            ImageButton up = row.view.findViewById(R.id.save_up), down = row.view.findViewById(R.id.save_down),
                    remove = row.view.findViewById(R.id.save_remove);
            up.setVisibility(View.VISIBLE);
            down.setVisibility(View.VISIBLE);
            remove.setVisibility(View.VISIBLE);
            enable(up, n > 0);
            enable(down, n < waiting.size() - 1);
            up.setOnClickListener(v -> CastSaving.move(context, item.id, position - 1));
            down.setOnClickListener(v -> CastSaving.move(context, item.id, position + 1));
            remove.setOnClickListener(v -> CastSaving.cancel(context, item.id));
        }
        List<CastSaving.Item> done = recent(queue, now);
        if (!done.isEmpty()) header(R.string.cast_queue_done);
        for (CastSaving.Item item : done) {
            Row row = row(item);
            row.detail.setText(CastSaving.resultText(context, item));
            row.detail.setVisibility(View.VISIBLE);
            if ("done".equals(item.state)) {
                icon(row, item.problem() ? R.drawable.ic_round_info_24 : R.drawable.ic_round_check_24,
                     item.problem() ? R.attr.colorTertiary : R.attr.colorPrimary);
                if (!item.file.isEmpty() && !Boolean.FALSE.equals(item.inLibrary)) {
                    // Straight to its title, artist and pictures, to check or to correct them
                    ImageButton edit = row.view.findViewById(R.id.save_remove);
                    edit.setImageResource(R.drawable.ic_round_edit_24);
                    edit.setContentDescription(context.getString(R.string.menu_library_edit));
                    edit.setVisibility(View.VISIBLE);
                    edit.setOnClickListener(v -> edit(item));
                    row.view.setOnClickListener(v -> edit(item));
                }
            } else {
                icon(row, R.drawable.ic_round_close_24,
                     "failed".equals(item.state) ? R.attr.colorError : R.attr.colorOnSurfaceVariant);
            }
        }
    }

    /** The receiver tells the file's name, and Kodi knows what it is in its library */
    private void edit(CastSaving.Item item) {
        new GenericApiMethod("VideoLibrary.GetMusicVideos")
                .param("filter", GenericApiMethod.object().put("field", "filename").put("operator", "startswith")
                                                 .put("value", item.file + "."))
                .execute(HostManager.getInstance(context).getConnection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        int id = result.path("musicvideos").path(0).path("musicvideoid").asInt(-1);
                        if (id > 0) LibraryEditor.editItem(context, "musicvideo", id, null);
                        else Toast.makeText(context, R.string.edit_not_in_library, Toast.LENGTH_LONG).show();
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        Toast.makeText(context, description, Toast.LENGTH_LONG).show();
                    }
                }, new Handler(Looper.getMainLooper()));
    }

    private void header(int text) {
        TextView header = new TextView(context);
        header.setText(text);
        header.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall);
        header.setTextColor(MaterialColors.getColor(rows, R.attr.colorPrimary));
        header.setPadding(0, rows.getChildCount() == 0 ? 0 : dp(12), 0, dp(4));
        rows.addView(header);
    }

    private Row row(CastSaving.Item item) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_save_queue, rows, false);
        ((TextView) view.findViewById(R.id.save_title)).setText(item.title);
        Row row = new Row(view);
        rows.addView(view);
        shown.put(item.id, row);
        return row;
    }

    private void icon(Row row, int drawable, int colorAttr) {
        ImageView icon = row.view.findViewById(R.id.save_state);
        icon.setImageResource(drawable);
        icon.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(icon, colorAttr)));
    }

    private static void enable(ImageButton button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.3f);
    }

    private int dp(int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }
}
