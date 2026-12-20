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
package org.xbmc.kore.ui.sections.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The Music lists' search and sorted-by text */
public class MusicListToolsTest {

    @Test
    public void searchLooksInEveryColumn() {
        List<String> args = new ArrayList<>();
        assertEquals("(songs.title LIKE ? OR songs.displayartist LIKE ?)",
                     MusicListTools.searchIn(" night ", args, "songs.title", "songs.displayartist"));
        assertEquals(Arrays.asList("%night%", "%night%"), args);
    }

    @Test
    public void noSearchWithoutText() {
        List<String> args = new ArrayList<>();
        assertNull(MusicListTools.searchIn("  ", args, "songs.title"));
        assertNull(MusicListTools.searchIn(null, args, "songs.title"));
        assertEquals(0, args.size());
    }

    @Test
    public void leadingTheIsSortedPast() {
        assertEquals("Hardkiss", MusicListTools.withoutCommonTokens("The Hardkiss"));
        assertEquals("Hardkiss", MusicListTools.withoutCommonTokens("the Hardkiss"));
        assertEquals("Theatre of Tragedy", MusicListTools.withoutCommonTokens("Theatre of Tragedy"));
        assertEquals("The", MusicListTools.withoutCommonTokens("The"));
    }
}
