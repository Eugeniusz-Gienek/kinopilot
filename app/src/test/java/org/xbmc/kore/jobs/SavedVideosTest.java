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
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Which finished saves are news, and where they went */
@RunWith(AndroidJUnit4.class)
@Config(sdk = 28)
public class SavedVideosTest {
    private static List<String> news(String done, long seen) {
        List<String> files = new ArrayList<>();
        for (CastSaving.Item i : SavedVideos.since(CastSaving.Queue.parse("{\"jobs\":[],\"done\":" + done + "}").done, seen)) files.add(i.file);
        return files;
    }

    @Test
    public void onlyNewOnes() {
        String done = "[{\"id\":4,\"state\":\"cancelled\",\"title\":\"X\",\"at\":400},"
                + "{\"id\":3,\"state\":\"done\",\"file\":\"IN THIS MOMENT - Forever\",\"at\":300},"
                + "{\"id\":2,\"state\":\"failed\",\"title\":\"Y\",\"at\":250},"
                + "{\"id\":1,\"state\":\"done\",\"file\":\"TARJA - Dark Christmas\",\"at\":200}]";
        assertEquals(Arrays.asList("IN THIS MOMENT - Forever", "TARJA - Dark Christmas"), news(done, 0));
        assertEquals(Collections.singletonList("IN THIS MOMENT - Forever"), news(done, 200));
        assertTrue(news(done, 300).isEmpty());
    }

    @Test
    public void whereTheyWent() throws Exception {
        assertEquals(Arrays.asList("/var/media/KitchenMedia/Wideo/", "smb://box/clips/"), new ArrayList<>(SavedVideos.folders(new ObjectMapper().readTree(
                "{\"musicvideos\":[{\"file\":\"/var/media/KitchenMedia/Wideo/A - B.mkv\"},{\"file\":\"/var/media/KitchenMedia/Wideo/C - D.mkv\"},"
                + "{\"file\":\"smb://box/clips/E - F.mkv\"},{\"label\":\"no file\"}]}"))));
        assertEquals(Collections.singletonList("D:\\Clips\\"), new ArrayList<>(SavedVideos.folders(new ObjectMapper().readTree(
                "{\"musicvideos\":[{\"file\":\"D:\\\\Clips\\\\A - B.mkv\"}]}"))));
        assertTrue(SavedVideos.folders(new ObjectMapper().readTree("{\"limits\":{\"total\":0}}")).isEmpty());
    }
}
