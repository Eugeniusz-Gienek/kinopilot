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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Looper;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.concurrent.TimeUnit;

/** Which job the toolbars show, and how long a result stays */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class KodiJobsTest {
    @After
    public void tearDown() {
        KodiJobs.gone(KodiJobs.SAVE);
        KodiJobs.gone(KodiJobs.LIBRARY_VIDEO);
    }

    @Test
    public void runningComesFirst() {
        int[] told = {0};
        KodiJobs.Listener listener = () -> told[0]++;
        KodiJobs.addListener(listener);
        KodiJobs.running(KodiJobs.SAVE, "Saving", 10);
        KodiJobs.finished(KodiJobs.LIBRARY_VIDEO, "Video library updated: nothing new", false);
        assertEquals("Saving", KodiJobs.shown().text.toString());  // the one on its way, not the newer result
        assertEquals(2, KodiJobs.count());
        KodiJobs.finished(KodiJobs.SAVE, "Saved", false);
        assertEquals("Saved", KodiJobs.shown().text.toString());  // both done: the latest
        KodiJobs.removeListener(listener);
        assertEquals(3, told[0]);
    }

    @Test
    public void resultsGoAway() {
        KodiJobs.finished(KodiJobs.SAVE, "Saved", false);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(KodiJobs.RESULT_MS - 100, TimeUnit.MILLISECONDS);
        assertTrue(KodiJobs.get(KodiJobs.SAVE) != null);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS);
        assertNull(KodiJobs.get(KodiJobs.SAVE));
        KodiJobs.finished(KodiJobs.SAVE, "Couldn't save", true);  // a problem stays longer
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(KodiJobs.RESULT_MS + 100, TimeUnit.MILLISECONDS);
        assertTrue(KodiJobs.get(KodiJobs.SAVE) != null);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(KodiJobs.PROBLEM_MS, TimeUnit.MILLISECONDS);
        assertNull(KodiJobs.shown());
    }
}
