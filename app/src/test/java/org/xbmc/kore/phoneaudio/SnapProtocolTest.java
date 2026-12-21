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
package org.xbmc.kore.phoneaudio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Snapcast's messages as they go over the wire, the clock maths, and the stream formats */
public class SnapProtocolTest {

    @Test
    public void messageRoundTrip() {
        byte[] payload = SnapMessages.json("{\"ClientName\":\"Kinopilot\"}");
        byte[] m = SnapMessages.message(SnapMessages.HELLO, 7, 12_345_678_901L, payload);
        assertEquals(SnapMessages.BASE_SIZE + payload.length, m.length);
        SnapMessages.Base b = SnapMessages.readBase(m);
        assertEquals(SnapMessages.HELLO, b.type);
        assertEquals(7, b.id);
        assertEquals(12_345_678_901L, b.sentUs);
        assertEquals(0, b.receivedUs);
        assertEquals(payload.length, b.size);
        ByteBuffer p = SnapMessages.payload(java.util.Arrays.copyOfRange(m, SnapMessages.BASE_SIZE, m.length));
        assertEquals("{\"ClientName\":\"Kinopilot\"}", SnapMessages.readString(p));
        // Little endian, as the protocol says
        assertEquals(SnapMessages.HELLO, m[0]);
        assertEquals(0, m[1]);
    }

    @Test
    public void timesBeforeTheEpochKeepTheirMicroseconds() {
        ByteBuffer bb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        SnapMessages.putTv(bb, -1_500_000L);
        bb.flip();
        assertEquals(-1_500_000L, SnapMessages.readTv(bb));
    }

    @Test
    public void clockOffsetIsTheMedianOfHalfTheDifference() {
        TimeSync t = new TimeSync();
        // Server 1 s ahead, 5 ms each way: there 1005 ms, back -995 ms
        t.add(1_005_000, -995_000);
        assertEquals(1_000_000, t.offsetUs());
        // A slow trip back doesn't move the median far
        t.add(1_005_000, -900_000);
        t.add(1_006_000, -994_000);
        assertEquals(1_000_000, t.offsetUs());
        assertEquals(500_000, t.serverToLocalUs(1_500_000));
        assertEquals(1_500_000, t.localToServerUs(500_000));
        assertTrue(t.isValid());
    }

    @Test
    public void pcmFormatFromItsWaveHeader() {
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36).put("WAVE".getBytes(StandardCharsets.US_ASCII));
        h.put("fmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 2)
         .putInt(48000).putInt(48000 * 4).putShort((short) 4).putShort((short) 16);
        h.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(0);
        AudioFormatInfo f = AudioFormatInfo.fromWave(h.array());
        assertEquals(48000, f.rate);
        assertEquals(2, f.channels);
        assertEquals(16, f.bits);
        assertNull(AudioFormatInfo.fromWave("not a wave header".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    public void flacFormatFromItsStreamInfo() {
        byte[] h = new byte[8 + 34];
        System.arraycopy("fLaC".getBytes(StandardCharsets.US_ASCII), 0, h, 0, 4);
        h[4] = (byte) 0x80; // last block, type 0 (STREAMINFO)
        h[7] = 34;
        // 48000 Hz (0x0BB80), 2 channels (1), 16 bits (15): 0B B8 01 F0
        h[8 + 10] = 0x0B;
        h[8 + 11] = (byte) 0xB8;
        h[8 + 12] = 0x02;
        h[8 + 13] = (byte) 0xF0;
        AudioFormatInfo f = AudioFormatInfo.fromFlac(h);
        assertEquals(48000, f.rate);
        assertEquals(2, f.channels);
        assertEquals(16, f.bits);
    }

    @Test
    public void addonVersionsCompareAsNumbers() {
        assertTrue(AddonOnTv.compareVersions("0.34.0.10", "0.34.0.9") > 0);
        assertTrue(AddonOnTv.compareVersions("0.34.0.3", "0.34.0.2") > 0);
        assertTrue(AddonOnTv.compareVersions("0.33.9", "0.34.0.0") < 0);
        assertEquals(0, AddonOnTv.compareVersions("1.0", "1.0.0"));
        assertTrue(AddonOnTv.compareVersions("", "0.1") < 0);
    }

    /** Kodi at 100 s at phone time 1000 ms (offset 99000), reporting a time up to 200 ms stale */
    @Test
    public void kodiClockFindsTheFreshestAnswer() {
        KodiClock c = new KodiClock();
        long offset = 99000;
        java.util.Random r = new java.util.Random(7);
        long t = 1000;
        for (int i = 0; i < 40; i++) {
            long rtt = 4 + r.nextInt(12);
            long kodi = (t + rtt / 2) + offset - r.nextInt(200);
            c.add(t, t + rtt, kodi, 1);
            t += 250 + r.nextInt(50);
        }
        assertTrue(c.playing());
        long err = c.kodiAt(t) - (t + offset);
        assertTrue("error " + err, Math.abs(err) <= 30);
    }

    @Test
    public void kodiClockSeesJumpsAndPauses() {
        KodiClock c = new KodiClock();
        c.add(0, 10, 5000, 1);
        assertTrue(c.takeJump());
        c.add(300, 310, 5300, 1);
        assertTrue(!c.takeJump());
        // Seek: 30 s ahead
        c.add(600, 610, 35600, 1);
        assertTrue(c.takeJump());
        assertEquals(1, c.answers());
        assertEquals(35600 - 605 + 1000, c.kodiAt(1000));
        // A stale answer isn't a jump
        c.add(900, 910, 35900 - 180, 1);
        assertTrue(!c.takeJump());
        // Paused
        c.add(1200, 1210, 36100, 0);
        assertTrue(c.takeJump());
        assertTrue(!c.playing());
        assertEquals(36100, c.stillAt());
        // A slow answer is left out
        c.add(1500, 1900, 36400, 1);
        assertTrue(c.takeJump());
        assertTrue(!c.playing());
    }

    @Test
    public void playAlongKnowsWhatItCantFollow() {
        assertEquals(PlayAlong.CANT_ADDON, PlayAlong.whyNot("plugin://plugin.video.youtube/play/?video_id=x"));
        assertEquals(PlayAlong.CANT_ADDON, PlayAlong.whyNot("pvr://channels/tv/All/pvr.iptv_1.pvr"));
        assertEquals(PlayAlong.CANT_DISC, PlayAlong.whyNot("stack:///media/a/part1.avi , /media/a/part2.avi"));
        assertEquals(PlayAlong.CANT_DISC, PlayAlong.whyNot("/storage/films/Film.ISO"));
        assertEquals(-1, PlayAlong.whyNot("smb://nas/films/Film (2001).mkv"));
        assertEquals(-1, PlayAlong.whyNot("/storage/music/Band - Song.flac"));
        assertEquals(-1, PlayAlong.whyNot("nfs://nas/clips/clip.mp4"));
    }

    @Test
    public void playAlongCatchesUpGently() {
        assertEquals(1f, PlayAlong.correction(0), 0);
        assertEquals(1f, PlayAlong.correction(10), 0);
        // Phone 100 ms ahead: 5 % slower would be too much, at most 4 %
        assertEquals(0.96f, PlayAlong.correction(100), 0.0001);
        assertEquals(0.98f, PlayAlong.correction(40), 0.0001);
        assertEquals(1.02f, PlayAlong.correction(-40), 0.0001);
        assertEquals(1.04f, PlayAlong.correction(-240), 0.0001);
    }
}
