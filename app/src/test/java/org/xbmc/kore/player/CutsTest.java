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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class CutsTest {
    private static final long LENGTH = 260_000;

    private static JsonNode json(String s) throws Exception {
        return new ObjectMapper().readTree(s.replace('\'', '"'));
    }

    @Test
    public void beginningAndEnd() {
        Cuts c = Cuts.of(232_000, 259_000, 200, 14_200);
        assertEquals("200-14200 232000-259000", c.toString());
        assertEquals(14_200, c.begins());
        assertEquals(232_000, c.ends(LENGTH));
        assertTrue(c.isBeginning(0) && !c.isEnd(0, LENGTH) && c.isEnd(1, LENGTH));
        assertEquals(0, c.in(200));
        assertEquals(-1, c.in(14_200));
        assertEquals(1, c.in(240_000));
        assertEquals(1, c.after(14_200));
        assertEquals(-1, c.after(232_000));
        assertTrue(c.between(LENGTH).isEmpty());
        assertEquals(c, Cuts.parse(c.toString()));
    }

    @Test
    public void onesThatTouchAreOne() {
        assertEquals("0-30000", Cuts.of(0, 10_000, 9_000, 20_000, 20_300, 30_000).toString());
        assertEquals("the one inside is gone", "0-30000", Cuts.of(0, 30_000, 9_000, 20_000).toString());
        assertSame(Cuts.NONE, Cuts.of(5000, 5300));
        assertSame(Cuts.NONE, Cuts.parse(""));
        assertSame(Cuts.NONE, Cuts.parse("no-thing"));
        assertEquals(0, Cuts.NONE.begins());
        assertEquals(LENGTH, Cuts.NONE.ends(LENGTH));
    }

    @Test
    public void byHand() {
        Cuts found = Cuts.of(0, 20_000, 100_000, 130_000, 250_000, LENGTH);
        assertEquals("100000-130000", found.between(LENGTH).toString());
        assertEquals("0-15000 100000-130000 245000-260000", Cuts.around(15_000, 245_000, LENGTH, found.between(LENGTH)).toString());
        assertEquals("100000-130000", Cuts.around(0, LENGTH, LENGTH, found.between(LENGTH)).toString());
        assertEquals("what's in the middle goes with the end", "100000-260000", Cuts.around(0, 110_000, LENGTH, found.between(LENGTH)).toString());
        assertSame(Cuts.NONE, Cuts.around(0, LENGTH, LENGTH, Cuts.NONE));
    }

    @Test
    public void sponsorBlock() throws Exception {
        // Only the beginning of the hash, and not the video
        String a = SponsorBlock.address("dQw4w9WgXcQ");
        assertTrue(a, a.startsWith("https://sponsor.ajay.app/api/skipSegments/" + SponsorBlock.hash("dQw4w9WgXcQ").substring(0, 4) + "?"));
        assertFalse(a.contains("dQw4w9WgXcQ"));
        JsonNode answer = json("[{'videoID':'AAAAAAAAAAA','segments':[{'segment':[0,99],'category':'music_offtopic','videoDuration':260}]},"
                               + "{'videoID':'dQw4w9WgXcQ','segments':["
                               + "{'segment':[0,21.808],'category':'music_offtopic','actionType':'skip','videoDuration':260.1},"
                               + "{'segment':[249.65,262],'category':'music_offtopic','actionType':'skip','videoDuration':0},"
                               + "{'segment':[50,60],'category':'music_offtopic','actionType':'skip','videoDuration':300},"
                               + "{'segment':[30,31.5],'category':'music_offtopic','actionType':'skip','videoDuration':260},"
                               + "{'segment':[70,80],'category':'outro','actionType':'skip','videoDuration':260}]}]");
        assertEquals("0-21808 249650-260000", SponsorBlock.read(answer, "dQw4w9WgXcQ", LENGTH).toString());
        assertSame(Cuts.NONE, SponsorBlock.read(answer, "BBBBBBBBBBB", LENGTH));
        assertSame("nearly nothing left", Cuts.NONE, SponsorBlock.read(json("[{'videoID':'dQw4w9WgXcQ','segments':[{'segment':[0,250],'category':'music_offtopic'}]}]"), "dQw4w9WgXcQ", LENGTH));
    }

    @Test
    public void links() {
        assertEquals("dQw4w9WgXcQ", YouTube.idOfLink("Look: https://youtu.be/dQw4w9WgXcQ?si=x"));
        assertEquals("dQw4w9WgXcQ", YouTube.idOfLink("https://music.youtube.com/watch?list=abc&v=dQw4w9WgXcQ&t=3"));
        assertEquals("dQw4w9WgXcQ", YouTube.idOfLink("youtube.com/shorts/dQw4w9WgXcQ"));
        assertNull(YouTube.idOfLink("https://example.com/watch?v=dQw4w9WgXcQ"));
        assertNull(YouTube.idOfLink("https://youtu.be/short"));
        assertEquals("dQw4w9WgXcQ", YouTube.idInName("/x/Band - Song [dQw4w9WgXcQ].mkv"));
        assertNull(YouTube.idInName("/x/Band - Song [Official 4K].mkv"));
        assertNull(YouTube.idInName("/x/[dQw4w9WgXcQ]/Band - Song.mkv"));
    }

    private static YouTube.Found one(String id, String title, String by, String length) {
        return new YouTube.Found(id, title, by, YouTube.length(length), "of " + by);
    }

    private static String which(List<YouTube.Found> all, String band, String song, String length, String channel, boolean sure) {
        StringBuilder ids = new StringBuilder();
        for (YouTube.Found f : YouTube.which(all, new YouTube.Song(Arrays.asList(band.split(";")), song, YouTube.length(length)), channel, sure)) ids.append(ids.length() == 0 ? "" : " ").append(f.id);
        return ids.toString();
    }

    private static String which(List<YouTube.Found> all, String band, String song, String length) {
        return which(all, band, song, length, null, true);
    }

    @Test
    public void whichVideoItIs() {
        List<YouTube.Found> all = Arrays.asList(
                one("live", "NIGHTWISH - Storytime (Live at Wacken)", "Nuclear Blast Records", "4:20"),
                one("long", "NIGHTWISH - Storytime (OFFICIAL MUSIC VIDEO)", "Nightwish", "5:20"),
                one("other", "Nightwish - Amaranth (OFFICIAL VIDEO)", "Nightwish", "4:20"),
                one("cover", "Storytime (Nightwish cover)", "Somebody", "4:21"),
                one("label", "NIGHTWISH - Storytime (OFFICIAL MUSIC VIDEO)", "Nuclear Blast Records", "4:21"),
                one("own", "Storytime", "Nightwish", "4:19"));
        assertEquals("their own first", "own label", which(all, "Nightwish", "Storytime", "4:20"));
        assertEquals("live", which(all, "Nightwish", "Storytime (Live at Wacken)", "4:20"));
        assertEquals("", which(all, "Nightwish", "Ghost Love Score", "4:20"));
        assertEquals("", which(all, "Epica", "Storytime", "4:20"));
        assertEquals("somebody has to look, or its exact length", "label own", which(all, "Epica", "Storytime", "4:20", null, false));
        assertEquals("however it's written", "x", which(Arrays.asList(one("x", "ACDC - Thunderstruck", "acdcVEVO", "4:20")), "AC/DC", "Thunderstruck", "4:20"));
        assertEquals("x", which(Arrays.asList(one("x", "Blind Guardian’s “Don’t Talk To Strangers”", "x", "4:19")), "Blind Guardian", "Don't Talk to Strangers", "4:20"));
        assertEquals("the band only as the channel", "x", which(Arrays.asList(one("x", "Où vont les rêves", "Therion", "4:20")), "Therion", "Ou Vont Les Reves", "4:20"));
        assertEquals("x", which(Arrays.asList(one("x", "Dämmerland, Jennifer Haben, Eklipse feat. Beyond The Black - Rosenrot (Offizielles Musikvideo)", "Dämmerland and 2 more", "4:48")),
                                "Beyond the Black;Dämmerland;Jennifer Haben;Eklipse", "Rosenrot", "4:48"));
    }

    /** Sershen & Zaritskaya are NOAPOLOGY now, and so is their channel. The titles are still the old ones */
    @Test
    public void aBandWithANewName() {
        List<YouTube.Found> all = Arrays.asList(
                one("copy", "AC-DC: Highway to hell cover by Sershen Zaritskaya ( feat. Kim Ross and Shturmak )", "maíz death", "3:35"),
                one("hell", "AC/DC - Highway To Hell cover by Sershen&Zaritskaya (feat. Kim, Ross and Shturmak)", "NOAPOLOGY", "3:35"),
                one("acdc", "AC/DC - Highway to Hell (Official Video)", "AC/DC", "3:28"),
                one("leo", "AC/DC - Highway to Hell (metal cover by Leo Moracchioli)", "Frog Leap Studios", "3:35"),
                one("black", "AC/DC - Back in Black (cover by Sershen&Zaritskaya feat. Kim and Shturmak)", "NOAPOLOGY", "5:18"),
                one("kiss", "KISS - I Was Made For Lovin' You (cover by @Sershen & Zarítskaya feat. @Halocene)", "NOAPOLOGY", "4:48"));
        assertEquals("hell", which(all, "NOAPOLOGY", "Highway To Hell (feat. Kim, Ross, Shturmak) (AC-DC Cover)", "3:35"));
        assertEquals("hell", which(all, "Noapology", "Highway to hell", "3:35"));
        assertEquals("copy hell", which(all, "Sershen & Zaritskaya", "Highway To Hell", "3:35"));
        assertEquals("black", which(all, "Sershen & Zaritskaya", "Back In Black", "5:18"));
        assertEquals("kiss", which(all, "NOAPOLOGY", "I Was Made For Lovin' You (feat. Halocene) (KISS Cover)", "4:47"));
        assertEquals("not somebody's cover of it", "", which(all, "AC/DC", "Highway to Hell", "3:35"));
        assertEquals("nobody's cover, if it isn't clear", "", which(all, "Daria Z.", "Highway to Hell", "3:35", null, false));
        assertEquals("somebody has shown their channel once", "hell", which(all, "Daria Z.", "Highway to Hell", "3:35", "of NOAPOLOGY", true));
        // Shorter and longer names
        assertEquals("x", which(Arrays.asList(one("x", "Year Zero (Censored)", "Ghost", "5:12")), "Ghost B.C.", "Year Zero", "5:12"));
        assertEquals("x", which(Arrays.asList(one("x", "Unholy Warcry", "Rhapsody of Fire", "5:54")), "Rhapsody", "Unholy Warcry", "5:54"));
        List<YouTube.Found> old = Arrays.asList(one("x", "RHAPSODY - Emerald Sword (Official Video)", "Limb Music", "5:34"));
        assertEquals("", which(old, "Rhapsody of Fire", "Emerald Sword", "5:34"));
        assertEquals("x", which(old, "Rhapsody of Fire", "Emerald Sword", "5:34", null, false));
        assertEquals("sershenzaritskaya", YouTube.joined("Sershen & Zarítskaya"));
    }

    @Test
    public void toAFractionOfASecond() throws Exception {
        assertEquals(317_347, SponsorBlock.exactLength(json("[{'videoID':'A','segments':[{'segment':[306.2,317.99],'videoDuration':317.347}]}]"), "A", 318_000));
        assertEquals("a mark to the end", 214_261, SponsorBlock.exactLength(json("[{'videoID':'A','segments':[{'segment':[207.9,214.261],'videoDuration':0}]}]"), "A", 215_000));
        assertEquals(0, SponsorBlock.exactLength(json("[{'videoID':'A','segments':[{'segment':[0,10],'videoDuration':0}]}]"), "A", 215_000));
        assertEquals("a whole second says nothing", 0, SponsorBlock.exactLength(json("[{'videoID':'A','segments':[{'segment':[0,10],'videoDuration':215}]}]"), "A", 215_000));
        assertEquals(0, SponsorBlock.exactLength(json("[{'videoID':'B','segments':[{'segment':[0,215],'videoDuration':0}]}]"), "A", 215_000));
    }

    @Test
    public void forSomebodyToChoose() {
        List<YouTube.Found> all = Arrays.asList(one("a", "a", "a", "3:00"), one("b", "b", "b", "4:20"), one("c", "c", "c", "5:00"), one("d", "d", "d", "4:21"));
        StringBuilder ids = new StringBuilder();
        for (YouTube.Found f : YouTube.toChoose(all, LENGTH, 3)) ids.append(f.id);
        assertEquals("bda", ids.toString());
    }

    @Test
    public void whatYouTubeAnswers() throws Exception {
        List<YouTube.Found> all = YouTube.read(json("{'contents':{'x':[{'itemSectionRenderer':{'contents':["
                + "{'videoRenderer':{'videoId':'dQw4w9WgXcQ','title':{'runs':[{'text':'Band - '},{'text':'Song'}]},'lengthText':{'simpleText':'4:20'},'ownerText':{'runs':[{'text':'Band','navigationEndpoint':{'browseEndpoint':{'browseId':'UC1'}}}]}}},"
                + "{'videoRenderer':{'videoId':'BBBBBBBBBBB','title':{'runs':[{'text':'It is live now'}]}}},"
                + "{'adSlotRenderer':{}}]}}]}}"));
        assertEquals(1, all.size());
        assertEquals("Band - Song", all.get(0).title);
        assertEquals("Band", all.get(0).by);
        assertEquals("UC1", all.get(0).channel);
        assertEquals(LENGTH, all.get(0).lengthMs);
        assertEquals(3_723_000, YouTube.length("1:02:03"));
        assertEquals(0, YouTube.length("LIVE"));
        JsonNode q = new ObjectMapper().readTree(YouTube.question("Band", "Song \"x\""));
        assertEquals("Band Song \"x\"", q.path("query").asText());
    }

    // ---- When to jump

    private final CutWatch w = new CutWatch();

    private void is(int what, long value, long ms, long time) {
        assertEquals(what, w.at(ms, time, LENGTH));
        if (what == CutWatch.LOOK || what == CutWatch.JUMP) assertEquals(value, w.value());
    }

    @Test
    public void jumpsWhenItGetsThere() {
        w.begins(Cuts.of(0, 14_000, 100_000, 110_000, 240_000, LENGTH));
        is(CutWatch.JUMP, 14_000, 50, 0);
        is(CutWatch.LOOK, 15_000, 14_100, 600);
        is(CutWatch.LOOK, 1_000, 99_000, 85_500);
        is(CutWatch.LOOK, 20, 99_990, 86_490);
        is(CutWatch.JUMP, 110_000, 100_012, 86_512);
        // Kodi takes a moment to get there
        is(CutWatch.LOOK, 15_000, 110_000, 88_000);
        is(CutWatch.LOOK, 500, 239_500, 217_500);
        is(CutWatch.END, 0, 240_020, 218_020);
    }

    @Test
    public void staysWhereSomebodyWantsToBe() {
        w.begins(Cuts.of(0, 14_000, 240_000, LENGTH));
        is(CutWatch.JUMP, 14_000, 50, 0);
        is(CutWatch.LOOK, 15_000, 20_000, 6_000);
        // Into the end by hand: it's played
        is(CutWatch.LOOK, 15_000, 245_000, 8_000);
        is(CutWatch.LOOK, 15_000, 250_000, 13_000);
        // And out of it again: then it counts again
        is(CutWatch.LOOK, 2_000, 238_000, 14_000);
        is(CutWatch.END, 0, 240_010, 16_010);
        // Somewhere into the beginning by hand
        is(CutWatch.LOOK, 15_000, 7_000, 17_000);
        // But from its very start: that's playing it once more
        is(CutWatch.LOOK, 15_000, 100_000, 18_000);
        is(CutWatch.JUMP, 14_000, 400, 19_000);
    }

    @Test
    public void foundWhileItPlays() {
        w.begins(Cuts.NONE);
        is(CutWatch.NOTHING, 0, 50, 0);
        is(CutWatch.NOTHING, 0, 2_050, 2_000);
        w.set(Cuts.of(0, 14_000));
        is(CutWatch.JUMP, 14_000, 2_100, 2_050);
        // Paused for long, and on again
        is(CutWatch.LOOK, 15_000, 20_000, 8_000);
        is(CutWatch.LOOK, 15_000, 20_010, 500_000);
        // Somebody looks in when it's in the middle of something
        w.begins(Cuts.of(0, 14_000, 240_000, LENGTH));
        is(CutWatch.LOOK, 15_000, 250_000, 0);
        w.begins(Cuts.of(0, 30_000));
        is(CutWatch.LOOK, 15_000, 20_000, 0);
    }

    // ---- By the sound

    private static long[] music(String levels) {
        Wave wave = new Wave();
        String[] all = levels.split(" ");
        for (String l : all) {
            String[] x = l.split(":");
            String[] s = x[0].split("-");
            for (int n = Integer.parseInt(s[0]); n < Integer.parseInt(s[1]); n++) {
                double v = Double.parseDouble(x[1]);
                wave.add(n, v * v * 100, 100);
            }
        }
        wave.is(Wave.State.DONE);
        return wave.music(250_000);
    }

    @Test
    public void whereTheMusicIs() {
        assertEquals("all of it", "[0, 250000]", Arrays.toString(music("0-1000:0.2")));
        assertEquals("silence around it", "[10000, 225000]", Arrays.toString(music("0-40:0.0001 40-900:0.2 900-1000:0.001")));
        assertEquals("a click and a bang don't count", "[10000, 225000]",
                     Arrays.toString(music("0-10:0.0001 10-12:0.3 12-40:0.0001 40-900:0.2 900-950:0.001 950-953:0.5 953-1000:0.001")));
        assertEquals("a break in the middle stays", "[0, 250000]", Arrays.toString(music("0-500:0.2 500-540:0.0001 540-1000:0.15")));
        assertEquals("quiet at first, but it's music", "[0, 250000]", Arrays.toString(music("0-200:0.03 200-1000:0.2")));
        assertNull(music("0-1000:0"));
        assertNull("nobody has listened yet", new Wave().music(250_000));
    }

    /** What Kodi does by its edit list, and what its time means then */
    @Test
    public void editLists() {
        Edl e = Edl.parse("## Kinopilot {\"at\":5}\n0.000\t14.200\t0\n50.000\t62.400\t0\n");
        // As seen in Kodi 20: a video of 60.371 s is 33.771 s long then, and its 31.12 is 45.32
        assertEquals(60_371, e.length(33_771));
        assertEquals(14_200, e.real(0));
        assertEquals(45_320, e.real(31_120));
        assertEquals(31_120, e.kodi(45_320));
        assertEquals("what's left out is where it begins", 0, e.kodi(9000));
        assertEquals(35_800, e.kodi(55_000));
        // The same is nothing left to do. And more than that is only the rest
        assertEquals(Cuts.NONE, e.left(Cuts.of(0, 14_200, 50_000, 60_371)));
        assertEquals("25800-30800", e.left(Cuts.of(0, 14_200, 40_000, 45_000, 50_000, 60_371)).toString());
        Cuts longer = e.left(Cuts.of(0, 14_200, 47_000, 60_371));
        assertEquals("32800-35800", longer.toString());
        assertTrue(longer.isEnd(0, 33_771));
        assertEquals(Edl.parse("0 14.2 0\n50 62.371 0"), Edl.like(Cuts.of(300, 14_200, 50_000, 60_000), 60_371));
        assertEquals(Edl.NONE, Edl.like(Cuts.of(0, 55_000), 60_000));
        // Others' ones: other times, other things, and what Kodi doesn't take
        assertEquals(Edl.parse("10 20 0\n70.5 80 0"), Edl.parse("0:01:10.5 00:01:20 0\r\n10.0  20 0\r\n30 40 3\n15 25 0\n5 90 0\n35 2\n\nsomething\n9 8 0"));
        for (String nothing : new String[]{null, "", "10 20 3", "#100 #200 0"}) assertTrue(Edl.parse(nothing).isEmpty());
        assertEquals(1234, Edl.NONE.real(1234));
    }
}
