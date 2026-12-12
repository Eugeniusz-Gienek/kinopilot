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
package org.xbmc.kore.utils;

import android.app.Activity;
import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.BuildConfig;
import org.xbmc.kore.R;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Local crash catcher, so crashes can be reported straight from the phone without adb.
 * <p>
 * An uncaught exception is written to a file in the app's private storage, then handed to the system as usual
 * (so Android still shows its "app stopped" message). On the next launch the stack trace is shown in a dialog
 * with Copy and Share buttons. Nothing ever leaves the phone unless the user shares it.
 */
public final class CrashCatcher {
    private static final String CRASH_FILE = "last_crash.txt";

    private CrashCatcher() { }

    public static void install(Application app) {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        final File crashFile = new File(app.getFilesDir(), CRASH_FILE);

        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                writeCrash(crashFile, thread, throwable);
            } catch (Throwable ignored) {
                // Never let the crash catcher itself get in the way
            }
            if (previous != null) previous.uncaughtException(thread, throwable);
        });

        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            private boolean checked = false;

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                // Wait for a regular (AppCompat themed) screen, share/no-display activities can't show dialogs
                if (checked || !(activity instanceof AppCompatActivity)) return;
                checked = true;
                String report = read(crashFile);
                if (report != null && showReport(activity, report)) {
                    //noinspection ResultOfMethodCallIgnored
                    crashFile.delete();
                }
            }

            @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) { }
            @Override public void onActivityStarted(@NonNull Activity activity) { }
            @Override public void onActivityPaused(@NonNull Activity activity) { }
            @Override public void onActivityStopped(@NonNull Activity activity) { }
            @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) { }
            @Override public void onActivityDestroyed(@NonNull Activity activity) { }
        });
    }

    private static void writeCrash(File crashFile, Thread thread, Throwable throwable) throws IOException {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("Kinopilot " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")");
        pw.println("Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), " +
                   Build.MANUFACTURER + " " + Build.MODEL);
        pw.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()) +
                   ", thread " + thread.getName());
        pw.println();
        throwable.printStackTrace(pw);
        pw.flush();
        try (FileOutputStream out = new FileOutputStream(crashFile, false)) {
            out.write(sw.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    @Nullable
    private static String read(File crashFile) {
        if (!crashFile.exists()) return null;
        try (FileInputStream in = new FileInputStream(crashFile)) {
            byte[] data = new byte[(int) Math.min(crashFile.length(), 256 * 1024)];
            int read = 0;
            while (read < data.length) {
                int n = in.read(data, read, data.length - read);
                if (n < 0) break;
                read += n;
            }
            return new String(data, 0, read, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /** @return Whether the report could be shown */
    private static boolean showReport(final Activity activity, final String report) {
        try {
            TextView text = new TextView(activity);
            text.setText(report);
            text.setTypeface(Typeface.MONOSPACE);
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            text.setTextIsSelectable(true);
            int padding = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20,
                                                          activity.getResources().getDisplayMetrics());
            text.setPadding(padding, padding / 2, padding, 0);
            ScrollView scroll = new ScrollView(activity);
            scroll.addView(text);

            new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.crash_title)
                    .setView(scroll)
                    .setPositiveButton(R.string.crash_copy, (d, w) -> {
                        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(ClipData.newPlainText("Kinopilot crash", report));
                            Toast.makeText(activity, R.string.crash_copied, Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNeutralButton(R.string.crash_share, (d, w) -> {
                        Intent send = new Intent(Intent.ACTION_SEND)
                                .setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, "Kinopilot crash")
                                .putExtra(Intent.EXTRA_TEXT, report);
                        activity.startActivity(Intent.createChooser(send, null));
                    })
                    .setNegativeButton(R.string.close, null)
                    .show();
            return true;
        } catch (Throwable ignored) {
            // Showing the report must never crash the app again
            return false;
        }
    }
}
