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
package org.xbmc.kore.about;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Locale;

public class AboutKodiTest {
    @Test
    public void kodisSpaceLabelsRead() {
        // Kodi writes them as "12345 MB Free", "100 % Used" in its own language
        assertEquals(12345, AboutKodiFragment.number("12345 MB Free"));
        assertEquals(-1, AboutKodiFragment.number(""));
        assertEquals(-1, AboutKodiFragment.number(null));
    }

    @Test
    public void sizesInMbOrGb() {
        Locale was = Locale.getDefault();
        Locale.setDefault(Locale.ENGLISH);
        try {
            assertEquals("512 MB", AboutKodiFragment.size(512));
            assertEquals("1.5 GB", AboutKodiFragment.size(1536));
        } finally {
            Locale.setDefault(was);
        }
    }

    @Test
    public void linkStateWithoutItsLabel() {
        assertEquals("Connected", AboutKodiFragment.afterColon("Link: Connected"));
        assertEquals("Połączony", AboutKodiFragment.afterColon("Połączenie: Połączony"));
        // An address keeps its colons
        assertEquals("fe80::1", AboutKodiFragment.afterColon("fe80::1"));
    }
}
