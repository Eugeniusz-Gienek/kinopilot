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
package org.xbmc.kore.ui.generic;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.xbmc.kore.jsonrpc.method.Files;

public class LibraryReportTest {
    @Test
    public void scannedIntoTheLibraryOfItsKind() {
        assertEquals(Files.Media.MUSIC, LibraryReport.mediaOf("/media/KitchenMedia/Music/Music/Song.FLAC"));
        assertEquals(Files.Media.MUSIC, LibraryReport.mediaOf("smb://nas/a/Song.mp3"));
        assertEquals(Files.Media.VIDEO, LibraryReport.mediaOf("smb://nas/Videos/Clip.mkv"));
        assertEquals(Files.Media.VIDEO, LibraryReport.mediaOf("smb://nas/Videos/Clip.mp4"));
    }

    @Test
    public void successorsAreMediaFilesOfTheSameName() {
        assertEquals("DIANNE - After the Storm - WAV", LibraryReport.withoutExtension("DIANNE - After the Storm - WAV.wav"));
        org.junit.Assert.assertTrue(LibraryReport.isMediaFile("/m/DIANNE - After the Storm - WAV.flac"));
        org.junit.Assert.assertTrue(LibraryReport.isMediaFile("/m/Tristania - A Sequel of Decay.m4a"));
        // A picture or an .nfo next to it has the same name, but isn't its successor
        org.junit.Assert.assertFalse(LibraryReport.isMediaFile("/m/Tristania - A Sequel of Decay.jpg"));
        org.junit.Assert.assertFalse(LibraryReport.isMediaFile("/m/Clip.nfo"));
    }
}
