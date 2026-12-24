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

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What Kodi is busy with for us right now (a library update, a cast being saved), so every screen can show it
 * (see {@link JobLine}) instead of a note at the start and another one at the end. Main thread only.
 */
@MainThread
public final class KodiJobs {
    private KodiJobs() { }

    public static final String SAVE = "save";
    public static final String LIBRARY_VIDEO = "library-video";
    public static final String LIBRARY_MUSIC = "library-music";

    /** How long a result stays shown; one that went wrong a bit longer */
    static final long RESULT_MS = 8000, PROBLEM_MS = 15000;

    public static final class Job {
        public final String key;
        public final CharSequence text;
        /** 0-100, or -1 when Kodi can't tell how far it is */
        public final int percent;
        public final boolean finished, problem;
        final long at;

        Job(String key, CharSequence text, int percent, boolean finished, boolean problem) {
            this.key = key;
            this.text = text;
            this.percent = percent;
            this.finished = finished;
            this.problem = problem;
            this.at = SystemClock.elapsedRealtime();
        }
    }

    public interface Listener {
        void onJobsChanged();
    }

    private static final Map<String, Job> jobs = new LinkedHashMap<>();
    private static final List<Listener> listeners = new ArrayList<>();
    private static final Handler handler = new Handler(Looper.getMainLooper());

    /** The job is on its way: what it's doing, and how far (percent, or -1) */
    public static void running(@NonNull String key, @NonNull CharSequence text, int percent) {
        put(new Job(key, text, percent, false, false));
    }

    /** The job is done (problem: it went wrong, or needs a look); the result stays shown for a while */
    public static void finished(@NonNull String key, @NonNull CharSequence text, boolean problem) {
        final Job job = new Job(key, text, 100, true, problem);
        put(job);
        handler.postDelayed(() -> {
            if (jobs.get(key) == job) {
                jobs.remove(key);
                changed();
            }
        }, problem ? PROBLEM_MS : RESULT_MS);
    }

    public static void gone(@NonNull String key) {
        if (jobs.remove(key) != null) changed();
    }

    @Nullable
    public static Job get(@NonNull String key) {
        return jobs.get(key);
    }

    /** The one to show: the job on its way that changed last, else the latest result */
    @Nullable
    public static Job shown() {
        Job best = null;
        for (Job job : jobs.values()) {
            if (best == null || (best.finished && !job.finished) ||
                (best.finished == job.finished && job.at >= best.at)) {
                best = job;
            }
        }
        return best;
    }

    /** How many jobs are shown in all */
    public static int count() {
        return jobs.size();
    }

    public static void addListener(Listener listener) {
        if (!listeners.contains(listener)) listeners.add(listener);
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private static void put(Job job) {
        jobs.remove(job.key);  // to the end: the latest
        jobs.put(job.key, job);
        changed();
    }

    private static void changed() {
        for (Listener listener : new ArrayList<>(listeners)) listener.onJobsChanged();
    }
}
