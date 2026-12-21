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
package org.xbmc.kore.phoneaudio;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** Finding Kodi's stream and our group in Snapserver's status, and Kodi's Snapserver output */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class SnapControlTest {
    private static final String STATUS = "{\"server\":{\"groups\":["
            + "{\"id\":\"g1\",\"stream_id\":\"AirPlay\",\"clients\":[{\"id\":\"kinopilot-abc\"}]},"
            + "{\"id\":\"g2\",\"stream_id\":\"Kodi\",\"clients\":[{\"id\":\"other\"}]}],"
            + "\"streams\":["
            + "{\"id\":\"AirPlay\",\"uri\":{\"path\":\"/shairport-sync\",\"raw\":\"airplay:///shairport-sync?name=AirPlay\"}},"
            + "{\"id\":\"Kodi\",\"uri\":{\"path\":\"/tmp/snapkodi\",\"raw\":\"pipe:///tmp/snapkodi?name=Kodi\"}}]}}";

    @Test
    public void kodiStreamAndGroup() throws Exception {
        JSONObject status = new JSONObject(STATUS);
        assertEquals("Kodi", SnapControl.kodiStream(status));
        assertArrayEquals(new String[] {"g1", "AirPlay"}, SnapControl.groupOf(status, "kinopilot-abc"));
        assertNull(SnapControl.groupOf(status, "nobody"));
        assertNull(SnapControl.kodiStream(new JSONObject("{\"server\":{\"streams\":[]}}")));
    }

    @Test
    public void kodiOffersTheSnapserverOutput() throws Exception {
        ObjectMapper m = new ObjectMapper();
        assertEquals("PULSE:Snapserver",
                     KodiAudioOutput.snapserverOption(m.readTree("[{\"label\":\"HDMI\",\"value\":\"ALSA:hdmi\"},"
                             + "{\"label\":\"Snapserver (PULSEAUDIO)\",\"value\":\"PULSE:Snapserver\"}]")));
        assertNull(KodiAudioOutput.snapserverOption(m.readTree("[{\"label\":\"HDMI\",\"value\":\"ALSA:hdmi\"}]")));
    }
}
