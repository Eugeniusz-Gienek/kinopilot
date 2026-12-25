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
package org.xbmc.kore.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class PictureMemoryTest {
    private static final int MB = 1024 * 1024;

    /** 1 MB */
    private static Bitmap picture() {
        return Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
    }

    @Test
    public void onlyTheLastOnesInTheBackground() {
        PictureMemory memory = new PictureMemory(40 * MB);
        for (int i = 0; i < 60; i++) memory.set("http://kodi/" + i + "\nresize:512x512\n", picture());
        assertTrue(memory.size() <= 40 * MB && memory.size() > 30 * MB);
        memory.get("http://kodi/30\nresize:512x512\n");
        memory.trim();
        assertTrue(memory.size() <= 16 * MB && memory.size() > 10 * MB);
        assertNotNull(memory.get("http://kodi/59\nresize:512x512\n"));
        assertNotNull("just looked at", memory.get("http://kodi/30\nresize:512x512\n"));
        assertNull(memory.get("http://kodi/31\nresize:512x512\n"));
    }

    @Test
    public void oneOfThemAgain() {
        PictureMemory memory = new PictureMemory(4 * MB);
        memory.set("http://kodi/1\nresize:512x512\n", picture());
        memory.set("http://kodi/12\nresize:512x512\n", picture());
        memory.clearKeyUri("http://kodi/1");
        assertNull(memory.get("http://kodi/1\nresize:512x512\n"));
        assertNotNull(memory.get("http://kodi/12\nresize:512x512\n"));
        memory.set("big", Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888));
        assertNull(memory.get("big"));
        assertNotNull(memory.get("http://kodi/12\nresize:512x512\n"));
    }

    @Test
    public void howMuch() {
        assertEquals(48 * MB, PictureMemory.most(512));
        assertEquals(128 * MB / 7, PictureMemory.most(128));
    }
}
