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
package org.xbmc.kore.ui.sections.file;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class PictureSaverTest {
    private static final String VIDEO = "smb://nas/Music Videos/Epica - Cry for the Moon.mkv";

    @Test
    public void frameAndCoverAreNamedAfterTheFile() {
        assertEquals("Epica - Cry for the Moon-frame",
                     PictureSaver.nameFor("image://video@smb%3a%2f%2fnas%2fMusic%20Videos%2fEpica%20-%20Cry%20for%20the%20Moon.mkv/",
                                          VIDEO));
        assertEquals("Song-cover", PictureSaver.nameFor("image://music@smb%3a%2f%2fnas%2fSong.flac/",
                                                        "smb://nas/Song.flac"));
        // Without the media file, the picture's own file gives the name
        assertEquals("Song-frame", PictureSaver.nameFor("image://video@smb%3a%2f%2fnas%2fSong.mkv/", null));
    }

    @Test
    public void ownPictureKeepsItsName() {
        assertEquals("Epica - Cry for the Moon-thumb",
                     PictureSaver.nameFor("image://smb%3a%2f%2fnas%2fMusic%20Videos%2fEpica%20-%20Cry%20for%20the%20Moon-thumb.jpg/",
                                          VIDEO));
    }

    @Test
    public void sharedPicturesGetTheFileName() {
        assertEquals("Epica - Cry for the Moon-fanart",
                     PictureSaver.nameFor("image://smb%3a%2f%2fnas%2fMusic%20Videos%2ffanart.jpg/", VIDEO));
        assertEquals("Epica - Cry for the Moon-abc123",
                     PictureSaver.nameFor("image://https%3a%2f%2fexample.org%2fart%2fabc123.jpg%3fw%3d500/", VIDEO));
        assertEquals("Epica - Cry for the Moon-picture",
                     PictureSaver.nameFor("file:///data/user/0/app/files/folder_art/x.jpg", VIDEO));
    }

    @Test
    public void namesAreSafeForFiles() {
        assertEquals("AC_DC - T.N.T.-frame",
                     PictureSaver.nameFor("image://video@smb%3a%2f%2fnas%2fAC%2fDC%20-%20T.N.T..mkv/", "smb://nas/AC:DC - T.N.T..mkv"));
        assertEquals("Mägo de Oz-frame",
                     PictureSaver.nameFor("image://video@x/", "smb://nas/Mägo de Oz.mkv"));
    }

    @Test
    public void typeComesFromTheBytes() {
        assertArrayEquals(new String[] {"image/jpeg", "jpg"},
                          PictureSaver.typeOf(bytes(0xff, 0xd8, 0xff, 0xe0, 0, 0, 0, 0, 0, 0, 0, 0)));
        assertArrayEquals(new String[] {"image/png", "png"},
                          PictureSaver.typeOf(bytes(0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0)));
        assertArrayEquals(new String[] {"image/webp", "webp"},
                          PictureSaver.typeOf(bytes('R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P')));
        // An error page isn't a picture
        assertNull(PictureSaver.typeOf("<html><body>404</body></html>".getBytes()));
        assertNull(PictureSaver.typeOf(new byte[3]));
    }

    private static byte[] bytes(int... values) {
        byte[] b = new byte[values.length];
        for (int i = 0; i < values.length; i++) b[i] = (byte) values[i];
        return b;
    }
}
