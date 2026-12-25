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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.xbmc.kore.ui.sections.file.MediaFileListFragment.FileLocation;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Folder listings kept on the phone */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class FolderCacheTest {
    private final Context context = ApplicationProvider.getApplicationContext();
    private List<FileLocation> items;
    private Boolean old;

    private void get(String key) throws Exception {
        items = null;
        old = null;
        FolderCache.get(context, key, null, (cached, outdated) -> {
            items = cached;
            old = outdated;
        });
        for (int i = 0; i < 100 && old == null; i++) {
            Thread.sleep(20);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        assertNotNull(old);
    }

    /** Kept before there were all the artists in it: shown, but to be fetched again even by those who never refresh */
    @Test
    public void fromAnEarlierVersion() throws Exception {
        File dir = new File(context.getCacheDir(), "folders");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, FolderCache.sha1("old") + ".json"))) {
            out.write("[{\"title\":\"Song\",\"file\":\"/a/Song.mp4\",\"dir\":false,\"artist\":\"A, B\",\"band\":\"A\"}]".getBytes(StandardCharsets.UTF_8));
        }
        get("old");
        assertEquals("Song", items.get(0).title);
        assertTrue(old);
        // Also the next time, as long as nothing newer came
        get("old");
        assertTrue(old);
    }

    @Test
    public void asItIsNow() throws Exception {
        FileLocation song = new FileLocation("Song", "/a/Song.mp4", false, null, false);
        song.artists = Arrays.asList("A", "B");
        FolderCache.put(context, "new", Collections.singletonList(song));
        get("new");
        assertFalse(old);
        assertEquals(Arrays.asList("A", "B"), items.get(0).artists);
        get("nothing");
        assertFalse(old);
        assertEquals(null, items);
    }
}
