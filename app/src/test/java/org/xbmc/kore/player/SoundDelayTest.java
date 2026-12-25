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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.media.AudioDeviceInfo;

import org.junit.Test;

public class SoundDelayTest {
    @Test
    public void aDevicesOwnValueGoesFirst() {
        assertEquals(80, SoundDelay.choose(80, 200, true));
        assertEquals(0, SoundDelay.choose(0, 200, true));
        assertEquals(200, SoundDelay.choose(null, 200, true));
    }

    @Test
    public void theCommonValueIsForBluetoothOnly() {
        assertEquals(0, SoundDelay.choose(null, 200, false));
        assertEquals(-40, SoundDelay.choose(-40, 200, false));
    }

    @Test
    public void lateSoundHoldsThePictureBack() {
        assertEquals(9_850_000, SoundDelay.picture(10_000_000, 150, 1));
        assertEquals(10_150_000, SoundDelay.picture(10_000_000, -150, 1));
        // Twice as fast: the same delay covers twice as much of the video
        assertEquals(9_700_000, SoundDelay.picture(10_000_000, 150, 2));
    }

    @Test
    public void staysWithinReason() {
        assertEquals(SoundDelay.MAX, SoundDelay.clamp(5000));
        assertEquals(-SoundDelay.MAX, SoundDelay.clamp(-5000));
    }

    @Test
    public void sameNameOnACableIsAnotherOutput() {
        SoundDelay.Output bluetooth = new SoundDelay.Output("Headphones", AudioDeviceInfo.TYPE_BLUETOOTH_A2DP);
        SoundDelay.Output cable = new SoundDelay.Output("Headphones", AudioDeviceInfo.TYPE_USB_HEADSET);
        assertTrue(bluetooth.bluetooth);
        assertFalse(cable.bluetooth);
        assertFalse(bluetooth.key().equals(cable.key()));
        // One device, two ways to talk to it over Bluetooth
        assertEquals(bluetooth.key(), new SoundDelay.Output("Headphones", AudioDeviceInfo.TYPE_BLE_HEADSET).key());
    }
}
