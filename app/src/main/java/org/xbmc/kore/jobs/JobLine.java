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

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.progressindicator.CircularProgressIndicatorSpec;
import com.google.android.material.progressindicator.DeterminateDrawable;
import com.google.android.material.progressindicator.IndeterminateDrawable;

import org.xbmc.kore.R;

/**
 * Shows what Kodi is busy with for us ({@link KodiJobs}) in a screen's toolbar: the job's words as the subtitle
 * and a small progress circle before the title, the result for a few seconds once it's done. Nothing is covered.
 */
public final class JobLine implements KodiJobs.Listener {
    private final Activity activity;
    private final Drawable[] circles = new Drawable[2];
    private boolean showing;

    public JobLine(@NonNull Activity activity) {
        this.activity = activity;
    }

    public void start() {
        KodiJobs.addListener(this);
        onJobsChanged();
    }

    public void stop() {
        KodiJobs.removeListener(this);
    }

    @Override
    public void onJobsChanged() {
        View view = activity.findViewById(R.id.default_toolbar);
        if (!(view instanceof Toolbar)) return;
        Toolbar toolbar = (Toolbar) view;
        KodiJobs.Job job = KodiJobs.shown();
        if (job == null) {
            if (showing) {
                toolbar.setSubtitle(null);
                toolbar.setLogo(null);
                showing = false;
            }
            return;
        }
        showing = true;
        CharSequence text = job.text;
        int others = KodiJobs.count() - 1;
        if (others > 0) text = TextUtils.concat(text, " (+", String.valueOf(others), ")");
        toolbar.setSubtitle(text);
        toolbar.setLogo(job.finished ? null : progress(activity, job.percent, 18, circles));
    }

    static CircularProgressIndicatorSpec spec(Context context, int sizeDp) {
        CircularProgressIndicatorSpec spec = new CircularProgressIndicatorSpec(
                context, null, 0, com.google.android.material.R.style.Widget_Material3_CircularProgressIndicator_ExtraSmall);
        // sizeDp in all, like an icon of that size: the circle and the room around it
        spec.indicatorInset = dp(context, 3);
        spec.indicatorSize = dp(context, sizeDp - 6);
        spec.trackThickness = dp(context, 2);
        return spec;
    }

    @NonNull
    public static Drawable spinner(@NonNull Context context, int sizeDp) {
        IndeterminateDrawable<CircularProgressIndicatorSpec> d =
                IndeterminateDrawable.createCircularDrawable(context, spec(context, sizeDp));
        d.setVisible(true, true, true);
        return d;
    }

    @NonNull
    public static DeterminateDrawable<CircularProgressIndicatorSpec> circle(@NonNull Context context, int sizeDp) {
        return DeterminateDrawable.createCircularDrawable(context, spec(context, sizeDp));
    }

    /** The small circle: filling up for percent (0-100), going round for -1 (Kodi can't say how far it is) */
    @NonNull
    public static Drawable progress(@NonNull Context context, int percent, int sizeDp,
                                    @Nullable Drawable[] cache) {
        if (percent < 0) {
            if (cache != null && cache[0] != null) return cache[0];
            Drawable d = spinner(context, sizeDp);
            if (cache != null) cache[0] = d;
            return d;
        }
        Drawable d = cache != null && cache[1] != null ? cache[1] : circle(context, sizeDp);
        if (cache != null) cache[1] = d;
        d.setLevel(percent * 100);
        return d;
    }

    private static int dp(Context context, int dp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp,
                                                    context.getResources().getDisplayMetrics()));
    }
}
