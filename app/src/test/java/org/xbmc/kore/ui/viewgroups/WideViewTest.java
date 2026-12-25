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
package org.xbmc.kore.ui.viewgroups;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** How many videos the wide view has in a row */
public class WideViewTest {
    @Test
    public void columns() {
        // A phone standing, lying, and lying with three asked for (a 21:9 one)
        assertEquals(1, WideView.columns(411, 960, true));
        assertEquals(2, WideView.columns(960, 411, false));
        assertEquals(3, WideView.columns(960, 411, true));
        // A tablet
        assertEquals(2, WideView.columns(800, 1280, false));
        assertEquals(3, WideView.columns(1280, 800, false));
    }
}
