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

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;
import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jobs.KodiJobs;
import org.xbmc.kore.jobs.LibraryCounts;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.jsonrpc.method.XBMC;
import org.xbmc.kore.service.library.LibrarySyncService;

import java.util.Map;

/**
 * Asks Kodi to update (scan) or clean its video/music library, for everything or for one folder, and follows it
 * until Kodi is done.
 * <p>
 * Careful: Kodi's update command is a toggle. Sent while an update is still running (a music update that looks
 * things up online can take a long while), it stops that update instead of starting one. So Kore asks Kodi
 * whether it's busy first.
 * <p>
 * When Kodi is done, Kore refreshes its own copy of the library (what the Movies / TV shows / Music / Music
 * videos sections show), which otherwise only updates on a pull to refresh there.
 * <p>
 * While Kodi works, every screen's toolbar says so ({@link KodiJobs}), with what came in so far, and then what
 * the update found or the cleaning removed.
 */
public final class LibraryUpdater {
    private LibraryUpdater() { }

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final long POLL_MS = 3000;
    /** How long to wait for Kodi to report the job as started (a quick job may be done before we look) */
    private static final long START_GRACE_MS = 10000;
    private static final long MAX_WATCH_MS = 3 * 60 * 60 * 1000L;

    /** Only the video and music tabs have a library behind them */
    public static boolean supports(String mediaType) {
        return Files.Media.VIDEO.equalsIgnoreCase(mediaType) || Files.Media.MUSIC.equalsIgnoreCase(mediaType);
    }

    private static boolean isMusic(String mediaType) {
        return Files.Media.MUSIC.equalsIgnoreCase(mediaType);
    }

    private static String library(String mediaType) {
        return isMusic(mediaType) ? "AudioLibrary" : "VideoLibrary";
    }

    private static String busyInfo(String mediaType) {
        return isMusic(mediaType) ? "Library.IsScanningMusic" : "Library.IsScanningVideo";
    }

    private interface Busy {
        void onResult(@Nullable Boolean busy);
    }

    /** Asks Kodi whether it's updating / cleaning that library right now; null if it couldn't tell */
    private static void isBusy(Context context, String mediaType, Busy callback) {
        final String info = busyInfo(mediaType);
        new XBMC.GetInfoBooleans(info)
                .execute(HostManager.getInstance(context).getConnection(), new ApiCallback<Map<String, Boolean>>() {
                    @Override
                    public void onSuccess(Map<String, Boolean> result) {
                        Boolean busy = result.get(info);
                        callback.onResult(busy == null ? Boolean.FALSE : busy);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        callback.onResult(null);
                    }
                }, handler);
    }

    /**
     * Scans for new/changed items. Kodi only reads files that are new or changed since the last update, and only in
     * sources that have a content type (scraper) set, so this never undoes edits made in the library.
     * @param directory Just this folder (and below), or null for the whole library
     */
    public static void scan(final Context context, final String mediaType, @Nullable final String directory) {
        scan(context, mediaType, directory, null);
    }

    /** @param whenDone Called once Kodi is finished; not when it was busy with something else */
    public static void scan(final Context context, final String mediaType, @Nullable final String directory,
                            @Nullable final Runnable whenDone) {
        isBusy(context, mediaType, busy -> {
            if (Boolean.TRUE.equals(busy)) {
                askToStop(context, mediaType);
            } else {
                sendScan(context, mediaType, directory, whenDone);
            }
        });
    }

    /**
     * Updates the library from a folder, then calls whenDone once Kodi is finished. If Kodi is already busy with
     * that library, says so and does nothing (sending the update would stop the running one)
     */
    public static void scanThen(final Context context, final String mediaType, final String directory,
                                final Runnable whenDone) {
        isBusy(context, mediaType, busy -> {
            if (Boolean.TRUE.equals(busy)) {
                Toast.makeText(context, R.string.library_busy_wait, Toast.LENGTH_LONG).show();
            } else {
                sendScan(context, mediaType, directory, whenDone);
            }
        });
    }

    private static void sendScan(final Context context, final String mediaType, @Nullable final String directory,
                                 @Nullable final Runnable whenDone) {
        final Context app = context.getApplicationContext();
        LibraryCounts.count(app, isMusic(mediaType), before -> sendScan(app, mediaType, directory, whenDone, before));
    }

    private static void sendScan(final Context app, final String mediaType, @Nullable final String directory,
                                 @Nullable final Runnable whenDone, @Nullable final LibraryCounts before) {
        GenericApiMethod scan = new GenericApiMethod(library(mediaType) + ".Scan").param("showdialogs", true);
        if (directory != null) scan.param("directory", directory);
        scan.execute(HostManager.getInstance(app).getConnection(), new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                showRunning(app, mediaType, false, before, null);
                watch(app, mediaType, false, before, whenDone);
            }

            @Override
            public void onError(int errorCode, String description) {
                Toast.makeText(app, app.getString(R.string.library_error, description), Toast.LENGTH_LONG).show();
            }
        }, handler);
    }

    public interface Scanned {
        /** @param error What went wrong, null when Kodi is done */
        void onScanned(@Nullable String error);
    }

    /**
     * Updates the library from a folder without notes of its own (for a job over several folders, which shows its
     * progress itself); calls back once Kodi is done, or why it couldn't. Kodi busy with that library already:
     * nothing is sent, as that would stop the running update
     */
    public static void scanQuietly(Context context, final String mediaType, final String directory,
                                   final Scanned done) {
        final Context app = context.getApplicationContext();
        isBusy(app, mediaType, busy -> {
            if (busy == null) {
                done.onScanned(app.getString(R.string.library_error, "?"));
                return;
            }
            if (busy) {
                done.onScanned(app.getString(R.string.library_busy_wait));
                return;
            }
            new GenericApiMethod(library(mediaType) + ".Scan").param("showdialogs", true).param("directory", directory)
                    .execute(HostManager.getInstance(app).getConnection(), new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode result) {
                            watchQuietly(app, mediaType, done);
                        }

                        @Override
                        public void onError(int errorCode, String description) {
                            done.onScanned(app.getString(R.string.library_error, description));
                        }
                    }, handler);
        });
    }

    /** As watch, without notes or a refresh, always calling back */
    private static void watchQuietly(final Context app, final String mediaType, final Scanned done) {
        final long start = SystemClock.elapsedRealtime();
        final boolean[] seenBusy = {false};
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                isBusy(app, mediaType, busy -> {
                    long elapsed = SystemClock.elapsedRealtime() - start;
                    if (busy == null) {
                        done.onScanned(app.getString(R.string.library_error, "?"));
                        return;
                    }
                    if (busy) {
                        seenBusy[0] = true;
                        if (elapsed < MAX_WATCH_MS) handler.postDelayed(this, POLL_MS);
                        else done.onScanned(null);
                        return;
                    }
                    if (!seenBusy[0] && elapsed < START_GRACE_MS) {
                        handler.postDelayed(this, POLL_MS);
                        return;
                    }
                    done.onScanned(null);
                });
            }
        }, POLL_MS);
    }

    /** Kodi is busy with that library: sending "update" again would stop it, so ask what's wanted */
    private static void askToStop(final Context context, final String mediaType) {
        final Context app = context.getApplicationContext();
        new MaterialAlertDialogBuilder(context)
                .setTitle(isMusic(mediaType) ? R.string.library_busy_music : R.string.library_busy_video)
                .setMessage(R.string.library_busy_message)
                .setNegativeButton(R.string.library_busy_keep, (d, w) -> {
                    // Let it run, and say when it's done
                    showRunning(app, mediaType, false, null, null);
                    watch(app, mediaType, false, null, null);
                })
                .setPositiveButton(R.string.library_busy_stop, (d, w) ->
                        // Kodi's update command stops a running update
                        new GenericApiMethod(library(mediaType) + ".Scan").param("showdialogs", true)
                                .execute(HostManager.getInstance(app).getConnection(), new ApiCallback<JsonNode>() {
                                    @Override
                                    public void onSuccess(JsonNode result) {
                                        Toast.makeText(app, R.string.library_stopped, Toast.LENGTH_SHORT).show();
                                    }

                                    @Override
                                    public void onError(int errorCode, String description) {
                                        Toast.makeText(app, app.getString(R.string.library_error, description),
                                                       Toast.LENGTH_LONG).show();
                                    }
                                }, handler))
                .show();
    }

    /**
     * Removes library entries for files Kodi can't find anymore. Asks first: an offline share's items would go too.
     */
    public static void clean(final Context context, final String mediaType) {
        isBusy(context, mediaType, busy -> {
            if (Boolean.TRUE.equals(busy)) {
                Toast.makeText(context, R.string.library_busy_wait, Toast.LENGTH_LONG).show();
                return;
            }
            new MaterialAlertDialogBuilder(context)
                    .setTitle(isMusic(mediaType) ? R.string.library_clean_music : R.string.library_clean_video)
                    .setMessage(R.string.library_clean_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.library_clean_action, (d, w) -> {
                        final Context app = context.getApplicationContext();
                        LibraryCounts.count(app, isMusic(mediaType), before ->
                            new GenericApiMethod(library(mediaType) + ".Clean").param("showdialogs", true)
                                .execute(HostManager.getInstance(app).getConnection(), new ApiCallback<JsonNode>() {
                                    @Override
                                    public void onSuccess(JsonNode result) {
                                        showRunning(app, mediaType, true, before, null);
                                        watch(app, mediaType, true, before, null);
                                    }

                                    @Override
                                    public void onError(int errorCode, String description) {
                                        Toast.makeText(app, app.getString(R.string.library_error, description),
                                                       Toast.LENGTH_LONG).show();
                                    }
                                }, handler));
                    })
                    .show();
        });
    }

    private static String jobKey(String mediaType) {
        return isMusic(mediaType) ? KodiJobs.LIBRARY_MUSIC : KodiJobs.LIBRARY_VIDEO;
    }

    /** In the toolbars: Kodi is updating (or cleaning) that library, with what changed so far when it's known */
    private static void showRunning(Context app, String mediaType, boolean clean, @Nullable LibraryCounts before,
                                    @Nullable LibraryCounts now) {
        boolean music = isMusic(mediaType);
        String text = app.getString(clean ? (music ? R.string.job_library_cleaning_music : R.string.job_library_cleaning_video)
                                          : (music ? R.string.job_library_updating_music : R.string.job_library_updating_video));
        int change = before != null && now != null ? now.change(before) : 0;
        if (!clean && change > 0) {
            text += " · " + app.getResources().getQuantityString(R.plurals.job_library_new_so_far, change, change);
        } else if (clean && change < 0) {
            text += " · " + app.getResources().getQuantityString(R.plurals.job_library_removed_so_far, -change, -change);
        }
        KodiJobs.running(jobKey(mediaType), text, -1);
    }

    /** In the toolbars for a while: what the update found, or what the cleaning removed */
    private static void showResult(Context app, String mediaType, boolean clean, @Nullable LibraryCounts before,
                                   @Nullable LibraryCounts now) {
        boolean music = isMusic(mediaType);
        String text;
        if (before == null || now == null) {
            text = app.getString(clean ? R.string.library_clean_finished : R.string.library_scan_finished);
        } else if (clean) {
            int removed = -now.change(before);
            text = app.getString(music ? R.string.job_library_cleaned_music : R.string.job_library_cleaned_video,
                                 removed > 0 ? app.getResources().getQuantityString(R.plurals.job_library_removed,
                                                                                     removed, removed)
                                             : app.getString(R.string.job_library_nothing_removed));
        } else {
            String added = now.added(app, before);
            text = app.getString(music ? R.string.job_library_updated_music : R.string.job_library_updated_video,
                                 added.isEmpty() ? app.getString(R.string.job_library_nothing_new) : added);
        }
        KodiJobs.finished(jobKey(mediaType), text, false);
    }

    /**
     * Polls Kodi until the library job is done, showing it in the toolbars meanwhile, then says what changed and
     * refreshes Kore's copy of the library
     */
    private static void watch(final Context app, final String mediaType, final boolean clean,
                              @Nullable final LibraryCounts before, @Nullable final Runnable after) {
        final long start = SystemClock.elapsedRealtime();
        final boolean[] seenBusy = {false};
        final boolean music = isMusic(mediaType);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                isBusy(app, mediaType, busy -> {
                    long elapsed = SystemClock.elapsedRealtime() - start;
                    if (busy == null) {
                        // Lost the connection: give up quietly
                        KodiJobs.gone(jobKey(mediaType));
                        return;
                    }
                    if (busy) {
                        seenBusy[0] = true;
                        if (elapsed < MAX_WATCH_MS) {
                            if (before != null) {
                                LibraryCounts.count(app, music, now -> showRunning(app, mediaType, clean, before, now));
                            }
                            handler.postDelayed(this, POLL_MS);
                        } else {
                            KodiJobs.gone(jobKey(mediaType));
                        }
                        return;
                    }
                    if (!seenBusy[0] && elapsed < START_GRACE_MS) {
                        handler.postDelayed(this, POLL_MS);
                        return;
                    }
                    if (before != null) {
                        LibraryCounts.count(app, music, now -> showResult(app, mediaType, clean, before, now));
                    } else {
                        showResult(app, mediaType, clean, null, null);
                    }
                    syncLocalCopy(app, mediaType);
                    if (after != null) after.run();
                });
            }
        }, POLL_MS);
    }

    /**
     * Refreshes Kore's own copy of the library (the Movies, TV shows, Music, Music videos sections) from Kodi
     * @param mediaType "video" (movies, TV shows, music videos) or "music"
     */
    public static void syncLocalCopy(Context context, String mediaType) {
        Intent sync = new Intent(context, LibrarySyncService.class);
        if (isMusic(mediaType)) {
            sync.putExtra(LibrarySyncService.SYNC_ALL_MUSIC, true);
        } else {
            sync.putExtra(LibrarySyncService.SYNC_ALL_MOVIES, true);
            sync.putExtra(LibrarySyncService.SYNC_ALL_TVSHOWS, true);
            sync.putExtra(LibrarySyncService.SYNC_ALL_MUSIC_VIDEOS, true);
        }
        startSync(context, sync);
    }

    /** Refreshes just one part of Kore's copy of the library, e.g. LibrarySyncService.SYNC_ALL_MUSIC_VIDEOS */
    public static void syncLocalCopyOf(Context context, String syncType) {
        Intent sync = new Intent(context, LibrarySyncService.class);
        sync.putExtra(syncType, true);
        startSync(context, sync);
    }

    private static void startSync(Context context, Intent sync) {
        Bundle params = new Bundle();
        params.putBoolean(LibrarySyncService.SILENT_SYNC, true);
        sync.putExtra(LibrarySyncService.SYNC_ITEM_PARAMS, params);
        try {
            context.startService(sync);
        } catch (IllegalStateException e) {
            // App in the background: Android doesn't allow starting the service now, the sections refresh later
        }
    }
}
