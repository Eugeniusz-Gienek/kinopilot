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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VideoMarkTest {
    @Test
    public void whatItIs() {
        assertEquals("4K", VideoMark.text(3840, 2160, ""));
        assertEquals("4K HDR", VideoMark.text(3840, 2160, "hdr10"));
        assertEquals("cinemas have a wider one", "4K", VideoMark.text(4096, 2160, null));
        assertEquals("without its black bars", "4K", VideoMark.text(3840, 1600, ""));
        assertEquals("standing", "4K", VideoMark.text(2160, 3840, ""));
        assertEquals("4:3", "4K", VideoMark.text(2880, 2160, ""));
        assertEquals("8K HDR", VideoMark.text(7680, 4320, "hlg"));
        assertEquals("HDR", VideoMark.text(1920, 1080, "dolbyvision"));
        assertNull(VideoMark.text(1920, 1080, ""));
        assertNull(VideoMark.text(2560, 1440, null));
        // Not known
        assertNull(VideoMark.text(0, 0, null));
        assertNull(VideoMark.text(-1, -1, ""));
    }

    @Test
    public void howHardItIs() {
        assertTrue("a DVD", VideoMark.isEasy(720, 576));
        assertTrue(VideoMark.isEasy(1280, 720));
        assertFalse(VideoMark.isEasy(1920, 800));
        assertFalse(VideoMark.isEasy(3840, 2160));
        assertFalse("not known", VideoMark.isEasy(0, 0));
    }

    /** Before Android is asked. The names are Kodi's */
    @Test
    public void whatItIsCalled() {
        assertEquals("video/avc", VideoMark.mime("h264"));
        assertEquals("video/avc", VideoMark.mime("AVC1"));
        assertEquals("video/hevc", VideoMark.mime("hevc"));
        assertEquals("video/hevc", VideoMark.mime("hev1"));
        assertEquals("video/av01", VideoMark.mime("av1"));
        assertEquals("video/x-vnd.on2.vp9", VideoMark.mime("vp9"));
        assertNull(VideoMark.mime("something new"));
        assertNull(VideoMark.mime(null));
        assertNull("nobody has asked the phone yet", VideoMark.inHardware(1920, 1080, "h264", null));
        assertNull(VideoMark.inHardware(3840, 2160, "", null));
    }
}
