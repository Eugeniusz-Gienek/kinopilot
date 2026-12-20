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
package org.xbmc.kore.ui.widgets;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The A–Z strip's letters */
public class LetterIndexTest {

    @Test
    public void eachLetterOnceAtItsFirstItem() {
        List<String> letters = new ArrayList<>();
        List<Integer> positions = new ArrayList<>();
        LetterIndex.lettersOf(Arrays.asList(null, "Apocalyptica", "amaranthe", "Ägypten", "Beyond the Black",
                                            "1349", ""),
                              letters, positions);
        assertEquals(Arrays.asList("A", "B", "#"), letters);
        assertEquals(Arrays.asList(1, 4, 5), positions);
    }

    @Test
    public void lettersWithoutAccents() {
        assertEquals("L", LetterIndex.letterOf("Łzy"));
        assertEquals("Б", LetterIndex.letterOf("біла вежа"));
        assertEquals("#", LetterIndex.letterOf(null));
    }
}
