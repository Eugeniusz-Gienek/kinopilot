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

import org.junit.Test;

public class HeatTest {
    private static Heat.Reading battery(float c) {
        return new Heat.Reading(c, 0);
    }

    @Test
    public void theWorseOneCounts() {
        assertEquals(Heat.FINE, Heat.level(battery(41.9f), 42, 46));
        assertEquals(Heat.WARM, Heat.level(battery(42), 42, 46));
        assertEquals(Heat.HOT, Heat.level(battery(46), 42, 46));
        assertEquals(Heat.WARM, Heat.level(new Heat.Reading(30, 2), 42, 46));
        assertEquals(Heat.HOT, Heat.level(new Heat.Reading(Float.NaN, 4), 42, 46));
        assertEquals(Heat.FINE, Heat.level(new Heat.Reading(Float.NaN, -1), 42, 46));
    }

    @Test
    public void saysItOnce() {
        Heat.Watch w = new Heat.Watch();
        float[] times = {40, 42, 42.5f, 41.8f, 42.1f, 46, 47, 45.5f, 46, 44, 46.2f, 39, 42};
        int[] says = {0, 1, 0, 0, 0, 2, 0, 0, 0, 0, 2, 0, 1};
        for (int n = 0; n < times.length; n++) assertEquals(times[n] + " as number " + n, says[n], w.next(battery(times[n]), 42, 46));
    }
}
