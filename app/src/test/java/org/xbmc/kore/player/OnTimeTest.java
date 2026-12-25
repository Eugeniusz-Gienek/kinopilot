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

public class OnTimeTest {
    private static final long REFRESH = 16_666_667;

    private static int steps(int now, double lateMs) {
        return OnTime.steps(now, (long) (lateMs * 1e6), REFRESH);
    }

    @Test
    public void halfARefreshIsAsGoodAsItGets() {
        assertEquals(0, steps(0, 0));
        assertEquals(0, steps(0, 8.4));
        assertEquals(0, steps(0, 12));
        assertEquals(1, steps(1, -8.4));
    }

    @Test
    public void lateOnesSetOutEarlier() {
        assertEquals(1, steps(0, 16.7));
        assertEquals(1, steps(0, 20));
        assertEquals(2, steps(0, 30));
        assertEquals(2, steps(1, 14));
        assertEquals(OnTime.MOST, steps(0, 500));
    }

    @Test
    public void andNotForLongerThanNeeded() {
        assertEquals(0, steps(1, -16));
        assertEquals(1, steps(3, -33));
        assertEquals(0, steps(0, -20));
    }

    /** What a correction leaves behind is never a reason for the next one */
    @Test
    public void doesntGoBackAndForth() {
        for (double late = -40; late <= 40; late += 0.1) {
            int then = steps(1, late);
            if (then == OnTime.MOST || then == 0) continue;
            assertEquals(then, steps(then, late - (then - 1) * REFRESH / 1e6));
        }
    }

    @Test
    public void oneOddPictureDoesntCount() {
        assertEquals(3, OnTime.middle(new long[]{3, 900, 2, 4, 1}));
    }
}
