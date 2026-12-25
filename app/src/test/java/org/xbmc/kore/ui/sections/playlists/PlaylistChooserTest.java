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
package org.xbmc.kore.ui.sections.playlists;

import static org.junit.Assert.assertEquals;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/** The .nfo looked for next to a video that Kodi didn't take into its library */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class PlaylistChooserTest {
    @Test
    public void nfoName() {
        assertEquals("TARJA - Jingle Bells.nfo",
                     PlaylistChooser.nfoName("/media/KitchenMedia/Wideo/TARJA - Jingle Bells.mkv"));
        assertEquals("Mr. Big - To Be With You.nfo",
                     PlaylistChooser.nfoName("smb://box/clips/Mr. Big - To Be With You.mp4"));
        assertEquals("clip.nfo", PlaylistChooser.nfoName("C:\\clips\\clip.avi"));
    }
}
