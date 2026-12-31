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

import android.content.Context;
import android.util.AttributeSet;
import android.widget.SeekBar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.TimeBar;

import java.util.concurrent.CopyOnWriteArraySet;

/** The same slider for music: PlayerView's buttons take it as theirs (see player_music_controls.xml) */
@OptIn(markerClass = UnstableApi.class)
public class WaveTimeBar extends WaveBar implements TimeBar {
    private static final int SOONEST_MS = 40, LATEST_MS = 1000, STEPS = 20;

    private final CopyOnWriteArraySet<OnScrubListener> listeners = new CopyOnWriteArraySet<>();
    private boolean held;

    public WaveTimeBar(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean byHand) {
                if (!byHand) return;
                if (held) for (OnScrubListener l : listeners) l.onScrubMove(WaveTimeBar.this, progress);
                // By a key or a screen reader: nobody lets go of it afterwards
                else for (OnScrubListener l : listeners) {
                    l.onScrubStart(WaveTimeBar.this, progress);
                    l.onScrubStop(WaveTimeBar.this, progress, false);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                held = true;
                for (OnScrubListener l : listeners) l.onScrubStart(WaveTimeBar.this, getProgress());
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                held = false;
                for (OnScrubListener l : listeners) l.onScrubStop(WaveTimeBar.this, getProgress(), false);
            }
        });
    }

    @Override
    public void addListener(@NonNull OnScrubListener l) {
        listeners.add(l);
    }

    @Override
    public void removeListener(@NonNull OnScrubListener l) {
        listeners.remove(l);
    }

    @Override
    public void setKeyTimeIncrement(long time) {
        setKeyProgressIncrement((int) time);
    }

    @Override
    public void setKeyCountIncrement(int count) {
        setKeyProgressIncrement(Math.max(1, getMax() / Math.max(1, count)));
    }

    @Override
    public void setPosition(long position) {
        if (!held) setProgress((int) position);
    }

    @Override
    public void setBufferedPosition(long position) {
        setSecondaryProgress((int) position);
    }

    @Override
    public void setDuration(long duration) {
        if (held) return;
        setMax((int) Math.max(1, duration == C.TIME_UNSET ? 1 : duration));
        setKeyCountIncrement(STEPS);
    }

    /** As often as it moves by a pixel */
    @Override
    public long getPreferredUpdateDelay() {
        return Math.max(SOONEST_MS, Math.min(LATEST_MS, getMax() / Math.max(1, getWidth())));
    }

    @Override
    public void setAdGroupTimesMs(@Nullable long[] times, @Nullable boolean[] played, int count) { }
}
