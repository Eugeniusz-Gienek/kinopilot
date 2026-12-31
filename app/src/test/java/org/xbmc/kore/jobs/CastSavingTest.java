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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** YouTube Cast Receiver's saving queue (Window(Home).Property(ytcast.save.queue)) and how it reads here */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class CastSavingTest {
    private final Context context = ApplicationProvider.getApplicationContext();

    private static final String QUEUE = "{\"jobs\":["
            + "{\"id\":3,\"video_id\":\"H46CY5RgVCU\",\"title\":\"TARJA - Last Christmas\",\"state\":\"saving\","
            + "\"where\":\"box\",\"step\":\"video\",\"percent\":45},"
            + "{\"id\":4,\"video_id\":\"aaaaaaaaaaa\",\"title\":\"Nemo\",\"state\":\"waiting\",\"where\":\"box\"},"
            + "{\"id\":5,\"video_id\":\"bbbbbbbbbbb\",\"title\":\"Élan\",\"state\":\"waiting\",\"where\":\"box\"}],"
            + "\"done\":["
            + "{\"id\":2,\"video_id\":\"dlrQFzLneY4\",\"title\":\"TARJA - Dark Christmas\",\"state\":\"done\","
            + "\"where\":\"box\",\"file\":\"TARJA - Dark Christmas\",\"sure\":true,\"in_library\":true,\"at\":1766600000},"
            + "{\"id\":1,\"video_id\":\"ccccccccccc\",\"title\":\"X\",\"state\":\"failed\",\"where\":\"box\","
            + "\"kind\":\"space\",\"message\":\"Not enough free space\",\"at\":1766500000}]}";

    @Test
    public void queue() {
        CastSaving.Queue queue = CastSaving.Queue.parse(QUEUE);
        assertEquals(3, queue.jobs.size());
        CastSaving.Item running = queue.running();
        assertEquals(3, running.id);
        assertTrue(running.saving());
        assertEquals(45, running.shownPercent());
        assertEquals(2, queue.waitingCount());
        assertEquals(2, queue.ahead(queue.find("bbbbbbbbbbb")));
        assertNull(queue.find("dlrQFzLneY4"));  // finished: not in the queue any more
        assertTrue(queue.worthShowing(System.currentTimeMillis()));
        CastSaving.Queue idle = CastSaving.Queue.parse(QUEUE.replaceAll("\\{\"jobs\":\\[.*\\],\"done\"", "{\"jobs\":[],\"done\""));
        assertTrue(idle.jobs.isEmpty());
        assertTrue(idle.worthShowing(1766600000L * 1000 + 60000));  // a minute after the last one finished
        assertFalse(idle.worthShowing(1766600000L * 1000 + CastSaving.RECENT_MS + 1000));
        assertNull(CastSaving.Queue.parse("not json"));
    }

    @Test
    public void texts() {
        CastSaving.Queue queue = CastSaving.Queue.parse(QUEUE);
        assertEquals("Saving “TARJA - Last Christmas”: downloading the video 45% · 2 waiting",
                     CastSaving.runningText(context, queue.running(), queue.waitingCount()));
        CastSaving.Item done = queue.done.get(0);
        assertFalse(done.problem());
        assertEquals("Saved to the library: TARJA - Dark Christmas", CastSaving.resultText(context, done));
        CastSaving.Item failed = queue.done.get(1);
        assertTrue(failed.problem());
        assertEquals("Couldn't save the video: Not enough free space", CastSaving.resultText(context, failed));
        CastSaving.Item mvget = CastSaving.Queue.parse("{\"jobs\":[{\"id\":9,\"title\":\"X\",\"state\":\"saving\","
                + "\"where\":\"mvget\",\"step\":\"converting\",\"percent\":40}],\"done\":[]}").running();
        assertEquals(-1, mvget.shownPercent());
        assertEquals("Saving “X”: mvget: converting", CastSaving.runningText(context, mvget, 0));
        CastSaving.Item outside = CastSaving.Queue.parse("{\"jobs\":[],\"done\":[{\"id\":7,\"title\":\"X\","
                + "\"state\":\"done\",\"file\":\"TARJA - Last Christmas\",\"sure\":true,\"in_library\":false}]}").done.get(0);
        assertEquals(Boolean.FALSE, outside.inLibrary);
        assertTrue(outside.problem());
        assertTrue(CastSaving.resultText(context, outside).startsWith("Saved as TARJA - Last Christmas, but Kodi"));
    }

    /** YouTube wants to see somebody: shown for as long as it lasts, also when nothing is being saved */
    @Test
    public void loginTrouble() {
        CastSaving.Queue fine = CastSaving.Queue.parse("{\"jobs\":[],\"done\":[]}");
        assertEquals("", fine.trouble);
        assertFalse(fine.worthShowing(0));
        CastSaving.Queue trouble = CastSaving.Queue.parse("{\"jobs\":[],\"done\":[],\"login\":{\"trouble\":\"check\",\"since\":1798719810,"
                                                                  + "\"message\":\"YouTube wants to check\"}}");
        assertEquals("YouTube wants to check", trouble.trouble);
        assertEquals(1798719810L, trouble.troubleSince);
        assertTrue(trouble.worthShowing(0));
    }
}
