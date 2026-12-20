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
package org.xbmc.kore;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.xbmc.kore.jsonrpc.method.GUI;

/** Which Kodi window opens an add-on that a shared link needs */
public class PendingShareTest {

    @Test
    public void addOnsOpenInTheWindowForTheirKind() {
        assertEquals(GUI.ActivateWindow.VIDEOS, PendingShare.windowFor("plugin.video.youtube"));
        assertEquals(GUI.ActivateWindow.MUSIC, PendingShare.windowFor("plugin.audio.soundcloud"));
        assertEquals(GUI.ActivateWindow.PICTURES, PendingShare.windowFor("plugin.image.flickr"));
        // Anything else: videos, where most shared links go
        assertEquals(GUI.ActivateWindow.VIDEOS, PendingShare.windowFor("plugin.video.sendtokodi"));
        assertEquals(GUI.ActivateWindow.VIDEOS, PendingShare.windowFor("plugin.program.something"));
    }
}
