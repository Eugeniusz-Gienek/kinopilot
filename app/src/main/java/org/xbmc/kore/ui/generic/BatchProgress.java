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

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;

/**
 * Shows how a job over many files goes: "37 of 120", a bar, what came of them so far and the file being done, with
 * Stop and Hide. At the end it says how it went; hidden (or with its screen gone), it says so in a toast instead.
 * Call it on the main thread.
 */
public final class BatchProgress {
    /** Something more to do from the finished window (e.g. list what didn't work), on its screen */
    public interface Action {
        void run(Context screen);
    }

    private final Context app;
    private final Context screen;
    @Nullable private final Activity activity;
    private final int total;
    @Nullable private AlertDialog dialog;
    private TextView countView, resultView, currentView;
    private ProgressBar bar;
    private volatile boolean stopped;
    private boolean finished;

    /** A window for the job, or null when there's no screen to show it on (the job then just runs) */
    @Nullable
    public static BatchProgress show(Context context, String title, int total) {
        if (activityOf(context) == null) return null;
        BatchProgress progress = new BatchProgress(context, title, total);
        return progress.dialog != null ? progress : null;
    }

    @Nullable
    private static Activity activityOf(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) {
                Activity a = (Activity) context;
                return a.isFinishing() || a.isDestroyed() ? null : a;
            }
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private BatchProgress(Context context, String title, int total) {
        this.app = context.getApplicationContext();
        this.screen = context;
        this.activity = activityOf(context);
        this.total = total;
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 24);
        root.setPadding(pad, dp(context, 8), pad, 0);
        countView = new TextView(context);
        countView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        root.addView(countView);
        bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(false);
        bar.setMax(Math.max(1, total));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                                                                      LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(context, 8);
        blp.bottomMargin = dp(context, 8);
        root.addView(bar, blp);
        resultView = new TextView(context);
        resultView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        root.addView(resultView);
        currentView = new TextView(context);
        currentView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        // The whole path: with subfolders, a cut one doesn't say where it is
        currentView.setMaxLines(4);
        currentView.setAlpha(0.7f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                                                                      LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(context, 4);
        root.addView(currentView, clp);

        try {
            dialog = new MaterialAlertDialogBuilder(context)
                    .setTitle(title)
                    .setView(root)
                    .setCancelable(false)
                    // Hides the window, the job goes on
                    .setPositiveButton(R.string.batch_hide, null)
                    .setNegativeButton(R.string.batch_stop, null)
                    // Set at the end, if there's something more to do
                    .setNeutralButton(" ", null)
                    .create();
            dialog.show();
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(View.GONE);
            // Stop waits for the file being done, then shows how far it got: the window stays
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
                stopped = true;
                v.setEnabled(false);
            });
            update(0, null, null);
        } catch (RuntimeException e) {
            // The screen went away meanwhile
            dialog = null;
        }
    }

    /** Whether Stop was pressed: the job should end (calling finish) */
    public boolean isStopped() {
        return stopped;
    }

    /**
     * While one step takes long with nothing to count (Kodi updating its library), the bar moves on its own, so the
     * window doesn't look stuck
     */
    public void working(boolean working) {
        if (isShowing()) bar.setIndeterminate(working);
    }

    /**
     * @param done How many are done
     * @param result What came of them so far ("Set: 20 · Failed: 1")
     * @param current The one being done now
     */
    public void update(int done, @Nullable CharSequence result, @Nullable String current) {
        if (!isShowing()) return;
        countView.setText(app.getString(R.string.batch_progress_count, done, total));
        bar.setProgress(done);
        resultView.setText(result);
        resultView.setVisibility(TextUtils.isEmpty(result) ? View.GONE : View.VISIBLE);
        currentView.setText(current);
        currentView.setVisibility(TextUtils.isEmpty(current) ? View.GONE : View.VISIBLE);
    }

    /**
     * The job ended (all done, or stopped)
     * @param done How many were done
     * @param result What came of them
     * @param note One more line (where they went, Kodi's error), or null
     */
    public void finish(int done, CharSequence result, @Nullable String note) {
        finish(done, result, note, null, null);
    }

    /**
     * @param actionLabel A button for more, e.g. "Show them", or null
     * @param action What it does (the window closes first)
     */
    public void finish(int done, CharSequence result, @Nullable String note, @Nullable String actionLabel,
                       @Nullable final Action action) {
        if (finished) return;
        finished = true;
        if (!isShowing()) {
            Toast.makeText(app, note == null ? result : result + "\n" + note, Toast.LENGTH_LONG).show();
            return;
        }
        dialog.setTitle(stopped ? R.string.batch_stopped : R.string.batch_done);
        bar.setIndeterminate(false);
        update(done, result, null);
        currentView.setText(note);
        currentView.setVisibility(TextUtils.isEmpty(note) ? View.GONE : View.VISIBLE);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setVisibility(View.GONE);
        Button ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        ok.setText(android.R.string.ok);
        if (actionLabel != null && action != null) {
            Button more = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            more.setText(actionLabel);
            more.setVisibility(View.VISIBLE);
            more.setOnClickListener(v -> {
                dialog.dismiss();
                action.run(screen);
            });
        }
    }

    /** Closes the window without a summary (e.g. as the next step opens its own) */
    public void close() {
        finished = true;
        try {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        } catch (RuntimeException ignored) {
        }
    }

    /** Shown, and its screen still there (right after show() its window isn't attached yet, so that's no test) */
    private boolean isShowing() {
        try {
            return dialog != null && dialog.isShowing() && activity != null && !activity.isFinishing() &&
                   !activity.isDestroyed();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static int dp(Context context, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                                               context.getResources().getDisplayMetrics());
    }
}
