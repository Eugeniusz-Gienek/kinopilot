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
package org.xbmc.kore.touchpad;

/** What the touchpad moves. Places go from 0 to 1, from the left and from the top */
interface Mouse {
    void move(float x, float y);

    /** @param which Gestures.LEFT or RIGHT */
    void button(int which, boolean down);

    void scroll(int notches, boolean sideways);

    /** It isn't used any more */
    void stop();
}
