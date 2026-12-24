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

import java.util.HashMap;
import java.util.Map;

/** How a save reported by YouTube Cast Receiver (Window(Home).Property(ytcast.save.*)) reads in the toolbar */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class CastSavingTest {
    private final Context context = ApplicationProvider.getApplicationContext();

    private static CastSaving.Save save(String... pairs) {
        Map<String, String> values = new HashMap<>();
        for (String name : CastSaving.SAVE_NAMES) values.put(name, "");
        for (int i = 0; i < pairs.length; i += 2) values.put(pairs[i], pairs[i + 1]);
        return new CastSaving.Save(values);
    }

    @Test
    public void steps() {
        CastSaving.Save video = save("serial", "3", "state", "progress", "step", "video", "where", "box",
                                     "percent", "45", "title", "TARJA - Last Christmas");
        assertTrue(video.running());
        assertEquals(3, video.serial);
        assertEquals("Saving “TARJA - Last Christmas”: downloading the video 45%",
                     CastSaving.runningText(context, video));
        CastSaving.Save library = save("state", "progress", "step", "library", "where", "box",
                                       "title", "TARJA - Last Christmas");
        assertEquals(-1, library.percent);
        assertEquals("Saving “TARJA - Last Christmas”: adding it to Kodi's library",
                     CastSaving.runningText(context, library));
        CastSaving.Save mvget = save("state", "progress", "step", "converting 40%", "where", "mvget",
                                     "percent", "", "title", "X");
        assertEquals("Saving “X”: mvget: converting 40%", CastSaving.runningText(context, mvget));
    }

    @Test
    public void results() {
        assertEquals("Saved to the library: TARJA - Last Christmas", CastSaving.resultText(context,
                save("state", "done", "result", "TARJA - Last Christmas", "sure", "true", "in_library", "true")));
        assertEquals("Saved, have a look at its details: TARJA - Last Christmas", CastSaving.resultText(context,
                save("state", "done", "result", "TARJA - Last Christmas", "sure", "false", "in_library", "true")));
        CastSaving.Save outside = save("state", "done", "result", "TARJA - Last Christmas", "sure", "true",
                                       "in_library", "false");
        assertEquals(Boolean.FALSE, outside.inLibrary);
        assertTrue(CastSaving.resultText(context, outside).startsWith("Saved as TARJA - Last Christmas, but Kodi"));
        assertNull(save("state", "done").inLibrary);
        assertEquals("Have a look at the TV: needs the add-on", CastSaving.resultText(context,
                save("state", "failed", "kind", "engine", "message", "needs the add-on")));
        assertEquals("Couldn't save the video: Not enough free space", CastSaving.resultText(context,
                save("state", "failed", "kind", "space", "message", "Not enough free space")));
        assertEquals("Nothing cast is playing on Kodi right now", CastSaving.resultText(context,
                save("state", "failed", "kind", "nothing")));
        assertFalse(save("state", "cancelled").running());
    }
}
