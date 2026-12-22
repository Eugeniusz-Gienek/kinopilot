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

    @Test
    public void libreElecsLoneDefaultOutput() throws Exception {
        ObjectMapper m = new ObjectMapper();
        // Only "Default" from PulseAudio: its one output, the add-on's
        assertEquals("PULSE:Default", KodiAudioOutput.lonePulseDefault(m.readTree(
                "[{\"label\":\"HDMI\",\"value\":\"ALSA:hdmi\"},{\"label\":\"Bluetooth Audio\",\"value\":\"PULSE:Default\"}]")));
        // Another PulseAudio output is listed: "Default" could be either
        assertNull(KodiAudioOutput.lonePulseDefault(m.readTree(
                "[{\"value\":\"PULSE:Default\"},{\"label\":\"librespot\",\"value\":\"PULSE:librespot\"}]")));
        assertNull(KodiAudioOutput.lonePulseDefault(m.readTree("[{\"value\":\"ALSA:hdmi\"}]")));
    }

    @Test
    public void theLibreElecFixIsOneLineForTheAutostartFile() {
        String c = LibreElecFix.COMMAND;
        org.junit.Assert.assertFalse(c.contains("\n"));
        // With room to spare: LibreELEC's shell cuts a pasted line at 1024 characters
        org.junit.Assert.assertTrue(c.length() + " characters", c.length() <= LibreElecFix.SHELL_LINE_MAX - 100);
        org.junit.Assert.assertTrue(c.startsWith("f=/storage/.config/autostart.sh;"));
        // Every line it puts there is marked, so pasting it again replaces them
        for (String line : LibreElecFix.LINES) org.junit.Assert.assertTrue(line, line.contains(LibreElecFix.TAG));
        org.junit.Assert.assertTrue(c.contains("-e '/" + LibreElecFix.TAG + "/d'"));
        org.junit.Assert.assertTrue(c.endsWith("systemctl restart service.snapserver;echo Done"));
    }

    @Test
    public void theAddedStreamsIdAsSnapserverAnswers() throws Exception {
        // Snapserver 0.31 to 0.34: {"id":"Kodi"}
        org.junit.Assert.assertEquals("Kodi", SnapControl.addedStream(new org.json.JSONObject("{\"id\":\"Kodi\"}")));
        org.junit.Assert.assertEquals("Kodi", SnapControl.addedStream(new org.json.JSONObject("{\"stream_id\":\"Kodi\"}")));
        org.junit.Assert.assertNull(SnapControl.addedStream(new org.json.JSONObject("{}")));
        org.junit.Assert.assertNull(SnapControl.addedStream("ok"));
    }
}
