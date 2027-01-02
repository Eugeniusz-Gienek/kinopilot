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
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.PreferenceManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xbmc.kore.OnPhone;
import org.xbmc.kore.R;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.ui.sections.remote.RemoteActivity;
import org.xbmc.kore.ui.sections.settings.SettingsActivity;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Map;

/** What isn't music is left out, on the phone and on something that answers like Kodi (.github/player/kodi.py) */
@RunWith(AndroidJUnit4.class)
public class CutsOnPhoneTest extends OnPhone {
    /** A minute: it's silent until 0:12, and from 0:42 on */
    private static final String TALK = "/videos/Band - Talk.mkv", WIDE = "/videos/Band - Wide.mp4", ID = "dQw4w9WgXcQ";
    private static final long LENGTH = 60_000;
    private SharedPreferences prefs;

    @Before
    public void connected() throws Exception {
        connect();
        prefs = PreferenceManager.getDefaultSharedPreferences(app);
        forget();
        SponsorBlock.site = "http://10.0.2.2:8080";
        YouTube.search = "http://10.0.2.2:8080/youtubei/v1/search";
    }

    @After
    public void asItWas() throws Exception {
        tellKodi("Test.Tv", "{\"files\":[],\"lengths\":[]}");
        // Its library isn't for the others
        tellKodi("Test.Web", "{}");
        int host = HostManager.getInstance(app).getHostInfo().getId();
        prefs.edit().remove("cuts_on_kodi_" + host).remove("cuts_to_kodi_" + host).commit();
        tellKodi("JSONRPC.NotifyAll", "{\"message\":\"ytcast.skips_clear\",\"data\":{\"ask\":\"x\"}}");
        tellKodi("Test.Receiver", "{\"is\":\"\"}");
        forget();
        closeAll();
    }

    private void forget() throws Exception {
        prefs.edit().remove(PlayerSettings.CUTS).remove(PlayerSettings.SPONSORBLOCK).remove(PlayerSettings.CUTS_SEARCH).remove(CutSweep.SINCE).commit();
        CutFinder.forgetLooks();
        CutStore.keepChannel(app, "band", "nobody's", "Band");
        onMain(() -> {
            CutStore.keepFound(app, TALK, LENGTH, null, CutStore.BY_NAME, Cuts.NONE, 0);
            CutStore.keepOwn(app, TALK, LENGTH, null);
            return null;
        });
    }

    /** Suggested by its sound, saved, and then it's played like that */
    @Test
    public void byItsSound() throws Exception {
        play(TALK, WIDE);
        until("it plays", () -> it().player() != null && it().player().isPlaying() && it().player().getDuration() > 50_000);
        assertEquals("nobody has set anything", -1, onMain(() -> CutStore.of(app, TALK).cuts(LENGTH).in(5000)).intValue());
        onMain(() -> {
            CutsSheet.show(it(), HostManager.getInstance(app).getHostInfo().getId(), TALK, "Band - Talk", false);
            return null;
        });
        until("the sheet", () -> sheet() != null);
        until("suggested", () -> text(R.id.cuts_says).equals(app.getString(R.string.cuts_suggested)));
        take("beginning and end, suggested");
        press(R.id.cuts_ends_less);
        press(R.id.cuts_ends_more);
        press(R.id.cuts_save);
        until("no sheet", () -> sheet() == null);
        Cuts c = onMain(() -> CutStore.of(app, TALK).own);
        assertNotNull(c);
        assertEquals(String.valueOf(c), 11_700, c.begins(), 500);
        assertEquals(String.valueOf(c), 42_300, c.ends(LENGTH), 500);

        onMain(() -> { it().player().seekTo(0); return null; });
        until("the music", () -> at() >= c.begins() && at() < c.begins() + 5000);
        // Into what's cut by hand: it stays there
        onMain(() -> { it().player().seekTo(5000); return null; });
        SystemClock.sleep(1500);
        assertTrue("" + onMain(this::at), onMain(() -> at() < 9000));
        onMain(() -> { it().controls.show(true); return null; });
        take("what isn't played");
        onMain(() -> { it().player().seekTo(40_000); return null; });
        until("the next one", () -> it().player().getCurrentMediaItemIndex() == 1);

        // All of it after all
        onMain(() -> {
            CutStore.keepOwn(app, TALK, LENGTH, Cuts.NONE);
            it().player().seekTo(0, 0);
            return null;
        });
        SystemClock.sleep(1500);
        assertTrue("" + onMain(this::at), onMain(() -> at() < 8000));
    }

    /** SponsorBlock knows it: first YouTube is asked which one it is, and then only for the beginning of a hash */
    @Test
    public void bySponsorBlock() throws Exception {
        tellKodi("Test.Web", "{\"marks\":{\"" + ID + "\":[[0,13],[41,60]]},\"videos\":[{\"id\":\"BBBBBBBBBBB\",\"title\":\"Band - Talk (live)\",\"length\":\"1:00\",\"by\":\"Band\"},"
                             + "{\"id\":\"" + ID + "\",\"title\":\"BAND - Talk (Official Video)\",\"length\":\"1:00\",\"by\":\"A Label\"}]}");
        play(TALK);
        until("it plays", () -> it().player() != null && it().player().isPlaying());
        SystemClock.sleep(1500);
        assertEquals("not without being asked to", 0, tv().path("web").size());
        onMain(() -> { it().finish(); return null; });
        until("gone", () -> it() == null);

        prefs.edit().putBoolean(PlayerSettings.SPONSORBLOCK, true).commit();
        play(TALK, WIDE);
        until("the music", () -> at() >= 13_000);
        JsonNode asked = tv().path("web");
        assertEquals(String.valueOf(asked), 2, asked.size());
        assertEquals("YouTube: Band Talk", asked.path(0).asText());
        assertTrue(asked.path(1).asText().contains("/" + SponsorBlock.hash(ID).substring(0, 4) + "?"));
        assertFalse(asked.path(1).asText().contains(ID));
        onMain(() -> { it().player().seekTo(39_000); return null; });
        until("the next one", () -> it().player().getCurrentMediaItemIndex() == 1);
        // And it isn't asked again
        onMain(() -> { it().player().seekTo(0, 0); return null; });
        until("the music again", () -> it().player().getCurrentMediaItemIndex() == 0 && at() >= 13_000);
        assertEquals(2, tv().path("web").size());
    }

    /** The band is called something else there: its exact length tells, or somebody who knows, or the link once Kodi has it */
    @Test
    public void aBandWithANewName() throws Exception {
        prefs.edit().putBoolean(PlayerSettings.SPONSORBLOCK, true).commit();
        String videos = "\"videos\":[{\"id\":\"BBBBBBBBBBB\",\"title\":\"Another Song\",\"length\":\"3:00\",\"by\":\"Others\"},{\"id\":\"" + ID
                        + "\",\"title\":\"Talk (Official Video)\",\"length\":\"1:00\",\"by\":\"New Name\"}]";
        tellKodi("Test.Web", "{\"marks\":{\"" + ID + "\":[[0,13],[41,60]]}," + videos + "}");
        play(TALK);
        until("by its exact length", () -> ID.equals(CutStore.of(app, TALK).video));
        until("the music", () -> at() >= 13_000);

        // Without a mark that goes to its end, nobody knows how long it is
        again("{\"marks\":{\"" + ID + "\":[[0,14]]}," + videos + "}");
        play(TALK);
        until("it has asked", () -> CutStore.of(app, TALK).askedAt > 0);
        assertEquals(null, onMain(() -> CutStore.of(app, TALK).video));
        onMain(() -> {
            it().showCuts();
            return null;
        });
        until("the sheet", () -> sheet() != null && sheet().findViewById(R.id.cuts_save).isEnabled());
        press(R.id.cuts_by_sponsorblock);
        until("which one", () -> text(R.id.cuts_says).equals(app.getString(R.string.cuts_which_one)));
        press(R.id.cuts_does);
        node("Talk (Official Video)");
        take("choose the video");
        tap("Talk (Official Video)");
        until("marked", () -> text(R.id.cuts_says).equals(app.getString(R.string.cuts_by_others)));
        assertEquals(14_000, onMain(() -> CutStore.of(app, TALK).cuts(LENGTH).begins()).longValue());
        assertEquals(CutStore.BY_HAND, onMain(() -> CutStore.of(app, TALK).by).intValue());
        assertEquals("the next one of them is found by itself", "UC of New Name", CutStore.channelOf(app, "band")[0]);
        again("{\"marks\":{\"" + ID + "\":[[0,14]]}," + videos + "}");
        play(TALK);
        until("by the channel", () -> ID.equals(CutStore.of(app, TALK).video) && CutStore.of(app, TALK).by == CutStore.BY_NAME);
        assertEquals("with its new name", "YouTube: New Name Talk", tv().path("web").path(0).asText());

        // YouTube knows nothing like it. But by now Kodi has the link
        again("{\"videos\":[{\"id\":\"BBBBBBBBBBB\",\"title\":\"Another Song\",\"length\":\"3:00\",\"by\":\"Others\"}]}");
        play(TALK);
        until("not found", () -> CutStore.of(app, TALK).askedAt > 0 && CutStore.of(app, TALK).video == null);
        onMain(() -> { it().finish(); return null; });
        until("gone", () -> it() == null);
        CutFinder.forgetLooks();
        tellKodi("Test.Web", "{\"marks\":{\"CCCCCCCCCCC\":[[0,15]]},\"links\":{\"" + TALK + "\":\"CCCCCCCCCCC\"}}");
        play(TALK);
        until("by the link", () -> "CCCCCCCCCCC".equals(CutStore.of(app, TALK).video) && CutStore.of(app, TALK).by == CutStore.BY_LINK);
        until("the music by the link", () -> at() >= 15_000);
        assertEquals("YouTube isn't asked", 1, tv().path("web").size());
    }

    private void again(String web) throws Exception {
        onMain(() -> {
            if (it() != null) it().finish();
            return null;
        });
        until("gone", () -> it() == null);
        CutFinder.forgetLooks();
        onMain(() -> {
            CutStore.keepFound(app, TALK, LENGTH, null, CutStore.BY_NAME, Cuts.NONE, 0);
            return null;
        });
        tellKodi("Test.Web", web);
    }

    /** All of them at once, so that it's known before they're played. And it stays, whoever is offline */
    @Test
    public void allOfThem() throws Exception {
        prefs.edit().putBoolean(PlayerSettings.SPONSORBLOCK, true).commit();
        CutSweep.hurry = 20;
        String[] files = {"/clips/Band - Linked.mkv", "/clips/Band - Named.mkv", "/clips/Band - Unclear.mkv", "/clips/Band - Nothing.mkv", "/clips/Band - Mine.mkv"};
        String later = "/clips/Band - Later.mkv";
        onMain(() -> {
            for (String f : files) {
                CutStore.keepFound(app, f, 200_000, null, CutStore.BY_NAME, Cuts.NONE, 0);
                CutStore.keepOwn(app, f, 200_000, f.contains("Mine") ? Cuts.of(0, 5000) : null);
            }
            CutStore.keepFound(app, later, 200_000, null, CutStore.BY_NAME, Cuts.NONE, 0);
            return null;
        });
        String web = "\"marks\":{\"LLLLLLLLLLL\":[[0,10],[190,200]],\"MMMMMMMMMMM\":[[0,20]]},"
                     + "\"videos\":[{\"id\":\"MMMMMMMMMMM\",\"title\":\"Band - Named\",\"length\":\"3:20\",\"by\":\"Band\"}],"
                     + "\"library\":[{\"file\":\"/clips/Band - Linked.mkv\",\"title\":\"Linked\",\"artist\":[\"Band\"],\"runtime\":200,\"link\":\"LLLLLLLLLLL\"},"
                         + "{\"file\":\"/clips/Band - Named.mkv\",\"title\":\"Named\",\"artist\":[\"Band\"],\"runtime\":200},"
                         + "{\"file\":\"/clips/Band - Unclear.mkv\",\"title\":\"Unclear\",\"artist\":[\"Band\"],\"runtime\":200},"
                         + "{\"file\":\"/clips/Band - Nothing.mkv\",\"title\":\"Nothing\",\"artist\":[\"Band\"],\"runtime\":200,\"link\":\"NNNNNNNNNNN\"},"
                         + "{\"file\":\"/clips/Band - Mine.mkv\",\"title\":\"Mine\",\"artist\":[\"Band\"],\"runtime\":200}]";
        tellKodi("Test.Web", "{" + web + "}");
        open(CutListActivity.class);
        until("the list", () -> resumed().findViewById(R.id.cut_list_ask_new).isShown());
        assertEquals(app.getString(R.string.cuts_all_ask_new, 4), onMain(() -> ((TextView) resumed().findViewById(R.id.cut_list_ask_new)).getText().toString()));
        take("all music videos");
        assertTrue(onMain(() -> resumed().findViewById(R.id.cut_list_ask_new).performClick()));
        until("done", () -> CutSweep.end() == CutSweep.End.DONE);
        assertEquals("0-10000 190000-200000", onMain(() -> CutStore.of(app, files[0]).found.toString()));
        assertEquals("0-20000", onMain(() -> CutStore.of(app, files[1]).found.toString()));
        assertEquals(null, onMain(() -> CutStore.of(app, files[2]).video));
        assertEquals("NNNNNNNNNNN", onMain(() -> CutStore.of(app, files[3]).video));
        assertEquals("nobody has asked about mine", 0L, onMain(() -> CutStore.of(app, files[4]).askedAt).longValue());
        assertEquals("two for YouTube, three for SponsorBlock: " + tv().path("web"), 5, tv().path("web").size());
        SystemClock.sleep(500);
        take("all music videos, checked");

        // All of them again: which video it is stays, so YouTube is only asked where it isn't known
        again();
        until("done again", () -> CutSweep.end() == CutSweep.End.DONE);
        assertEquals(String.valueOf(tv().path("web")), 9, tv().path("web").size());

        // It's gone for good: everything stays
        tellKodi("Test.Web", "{\"down\":true," + web + "}");
        again();
        until("no answer", () -> CutSweep.end() == CutSweep.End.NO_ANSWER);
        assertEquals("0-10000 190000-200000", onMain(() -> CutStore.of(app, files[0]).found.toString()));
        SystemClock.sleep(500);
        take("SponsorBlock is away");

        // It's back, and the rest is still to do: those with a video. YouTube was there for the other one
        tellKodi("Test.Web", "{" + web + "}");
        until("there's a rest", () -> {
            TextView news = resumed().findViewById(R.id.cut_list_ask_new);
            return news.isShown() && news.getText().toString().equals(app.getString(R.string.cuts_all_go_on, 3));
        });
        onMain(() -> resumed().findViewById(R.id.cut_list_ask_new).performClick());
        until("the rest is done", () -> CutSweep.end() == CutSweep.End.DONE && CutSweep.done() == 3 && CutSweep.unfinished(app) == 0);

        // Everything is done. Is there something new? No, and then there is
        until("look for new ones", () -> ((TextView) resumed().findViewById(R.id.cut_list_ask_new)).getText().toString().equals(app.getString(R.string.cuts_all_look)));
        onMain(() -> resumed().findViewById(R.id.cut_list_ask_new).performClick());
        until("nothing new", () -> ((TextView) resumed().findViewById(R.id.cut_list_says)).getText().toString()
                .startsWith(app.getString(R.string.cuts_all_nothing_new) + "\n" + app.getString(R.string.cuts_all_checked, 5, 5, 3)));
        SystemClock.sleep(500);
        take("nothing new among the music videos");
        tellKodi("Test.Web", "{" + web.substring(0, web.length() - 1) + ",{\"file\":\"" + later + "\",\"title\":\"Later\",\"artist\":[\"Band\"],\"runtime\":200,\"link\":\"LLLLLLLLLLL\"}]}");
        onMain(() -> resumed().findViewById(R.id.cut_list_ask_new).performClick());
        until("the new one is checked", () -> CutSweep.end() == CutSweep.End.DONE && CutSweep.done() == 1 && CutStore.of(app, later).found.toString().equals("0-10000 190000-200000"));
        assertEquals("only the new one", 1, tv().path("web").size());
        tellKodi("Test.Web", "{" + web + "}");

        // The unclear one
        tap("Band - Unclear");
        node(app.getString(R.string.cuts_all_which));
        take("one of all music videos");
        tap(app.getString(R.string.cuts_all_which));
        node(app.getString(R.string.cuts_choose_title, "3:20"));
        tap("Band - Named");
        until("it's clear", () -> CutStore.of(app, files[2]).by == CutStore.BY_HAND && CutStore.of(app, files[2]).found.toString().equals("0-20000"));

        // Only some of them
        onMain(() -> {
            CutStore.keepFound(app, files[2], 200_000, null, CutStore.BY_NAME, Cuts.NONE, 77);
            return null;
        });
        assertTrue(onMain(() -> resumed().findViewById(R.id.cut_list_unclear).performClick()));
        until("the button for these", () -> ((TextView) resumed().findViewById(R.id.cut_list_ask_all)).getText().toString().equals(app.getString(R.string.cuts_all_ask_these, 1)));
        tellKodi("Test.Web", "{" + web + "}");
        onMain(() -> resumed().findViewById(R.id.cut_list_ask_all).performClick());
        until("these are done", () -> CutSweep.end() == CutSweep.End.DONE && CutSweep.some() && CutSweep.done() == 1);
        assertEquals("YouTube once, and nothing else: " + tv().path("web"), 1, tv().path("web").size());
        onMain(() -> {
            CutFinder.is(app, HostManager.getInstance(app).getHostInfo(), files[2], 200_000, "MMMMMMMMMMM", null, r -> { });
            return null;
        });
        until("it's clear once more", () -> CutStore.of(app, files[2]).by == CutStore.BY_HAND);

        // What's done by hand goes along with the settings
        com.fasterxml.jackson.databind.node.ObjectNode backup = new ObjectMapper().createObjectNode();
        CutBackup.export(app, backup);
        onMain(() -> {
            CutStore.keepOwn(app, files[4], 200_000, null);
            CutStore.keepFound(app, files[2], 200_000, null, CutStore.BY_NAME, Cuts.NONE, 0);
            return null;
        });
        CutBackup.apply(app, new ObjectMapper().readTree(backup.toString()));
        Map<String, CutStore.Known> all = CutStore.all(app);
        assertEquals("0-5000", String.valueOf(CutStore.in(all, files[4]).own));
        assertEquals("MMMMMMMMMMM", CutStore.in(all, files[2]).video);
        assertEquals(CutStore.BY_HAND, CutStore.in(all, files[2]).by);
    }

    private void again() throws Exception {
        until("the button", () -> resumed().findViewById(R.id.cut_list_ask_all).isShown());
        onMain(() -> resumed().findViewById(R.id.cut_list_ask_all).performClick());
        node(app.getString(R.string.cuts_all_again_title));
        // The dialog's button is called like the one behind it
        onMain(() -> {
            CutSweep.start(resumed(), HostManager.getInstance(app).getHostInfo(), true);
            return null;
        });
        shell("input keyevent 4");
    }

    /** Kodi does it with what any Kodi can do */
    @Test
    public void onKodi() throws Exception {
        tellKodi("Test.Web", "{\"videos\":[{\"id\":\"BBBBBBBBBBB\",\"title\":\"Another Song\",\"length\":\"3:00\",\"by\":\"Others\"}]}");
        onMain(() -> {
            CutStore.keepOwn(app, TALK, LENGTH, Cuts.of(0, 12_000, 42_000, LENGTH));
            return null;
        });
        tellKodi("Test.Tv", "{\"files\":[\"" + TALK + "\",\"" + WIDE + "\"],\"lengths\":[60,90]}");
        open(RemoteActivity.class);
        untilTv("to the music", t -> t.path("did").toString().contains("seek 12.0") && t.path("at").asDouble() >= 12);
        tellKodi("Test.Tv", "{\"at\":36}");
        untilTv("the next one", t -> t.path("now").asInt() == 1);
        assertEquals("next", tv().path("did").path(1).asText());
        double left = tv().path("left").path(TALK).asDouble();
        assertTrue("" + left, left == 0 || left >= 42 && left < 43.5);
        untilTv("it counts as played", t -> t.path("did").toString().contains("played 3") && t.path("left").path(TALK).asDouble() == 0);

        // Only this one: it stops there
        tellKodi("Test.Tv", "{\"files\":[\"" + TALK + "\"],\"lengths\":[60]}");
        untilTv("to the music again", t -> t.path("at").asDouble() >= 12);
        tellKodi("Test.Tv", "{\"at\":38}");
        untilTv("it stops", t -> t.path("did").toString().contains("stop"));

        // Set while Kodi plays it
        tellKodi("Test.Tv", "{\"files\":[\"" + TALK + "\",\"" + WIDE + "\"],\"lengths\":[60,90]}");
        onMain(() -> {
            CutsSheet.show(resumed(), HostManager.getInstance(app).getHostInfo().getId(), TALK, "Band - Talk", true);
            return null;
        });
        until("the sheet", () -> sheet() != null && text(R.id.cuts_says).equals(app.getString(R.string.cuts_by_you)));
        SystemClock.sleep(3000);
        take("beginning and end on Kodi");
        assertFalse("nothing is jumped over now", tv().path("did").toString().contains("seek"));
        press(R.id.cuts_ends_play);
        untilTv("its end", t -> t.path("did").toString().contains("seek 37.0"));
        press(R.id.cuts_by_sponsorblock);
        until("which one", () -> text(R.id.cuts_says).equals(app.getString(R.string.cuts_which_one)));
        take("which video is it");
        press(R.id.cuts_does);
        tap(app.getString(R.string.cuts_enter_link));
        node(app.getString(R.string.cuts_link_title));
        take("enter its link");
        tap(app.getString(android.R.string.cancel));
        press(R.id.cuts_whole);
        until("no sheet", () -> sheet() == null);
        assertTrue(onMain(() -> CutStore.of(app, TALK).own.isEmpty()));
    }

    /** With an add-on that can write next to the videos, Kodi does it by itself, and the phone keeps out of it */
    @Test
    public void byKodiItself() throws Exception {
        onMain(() -> {
            CutStore.keepOwn(app, TALK, LENGTH, Cuts.of(0, 12_000, 42_000, LENGTH));
            CutStore.keepOwn(app, WIDE, 90_000, null);
            return null;
        });
        String library = "{\"library\":[{\"file\":\"" + TALK + "\",\"title\":\"Talk\",\"artist\":[\"Band\"],\"runtime\":60},{\"file\":\"" + WIDE
                         + "\",\"title\":\"Wide\",\"artist\":[\"Band\"],\"runtime\":90}]}";
        tellKodi("Test.Web", library);
        open(CutListActivity.class);
        until("the list", () -> resumed().findViewById(R.id.cut_list_chips).isShown());
        SystemClock.sleep(1500);
        assertFalse("without the add-on there's nothing about it", onMain(() -> resumed().findViewById(R.id.cut_list_kodi).isShown()));
        closeAll();
        tellKodi("Test.Receiver", "{\"is\":\"old\"}");
        open(CutListActivity.class);
        untilKodiSays(app.getString(R.string.cuts_kodi_old));
        take("Kodi needs a newer add-on");
        closeAll();
        tellKodi("Test.Receiver", "{\"is\":\"there\"}");
        open(CutListActivity.class);
        untilKodiSays(app.getString(R.string.cuts_kodi_about));
        take("Kodi can do it by itself");
        onMain(() -> resumed().findViewById(R.id.cut_list_kodi_save).performClick());
        node(app.getString(R.string.cuts_kodi_save_title));
        take("let Kodi do it");
        tap(app.getString(R.string.cuts_kodi_save));
        untilKodiSays(app.getString(R.string.cuts_kodi_on, 1));
        assertEquals("## Kinopilot {}\n0.000\t12.000\t0\n42.000\t60.000\t0\n", lists().path(TALK).asText());
        take("Kodi does it by itself");

        // A tablet has set something meanwhile
        tellKodi("Test.Receiver", "{\"is\":\"there\",\"knows\":[{\"file\":\"" + WIDE + "\",\"own\":\"0-7000\",\"found\":\"\",\"by\":0,\"at\":0,\"length\":90000,\"hand\":"
                                   + (System.currentTimeMillis() + 5000) + "}]}");
        onMain(() -> resumed().findViewById(R.id.cut_list_kodi_save).performClick());
        until("it's here, too", () -> String.valueOf(CutStore.of(app, WIDE).own).equals("0-7000"));
        untilKodiSays(app.getString(R.string.cuts_kodi_on, 2) + "\n" + app.getString(R.string.cuts_kodi_newer, 1));
        take("newer ones from Kodi");

        // What changes here goes there
        onMain(() -> {
            CutStore.keepOwn(app, TALK, LENGTH, Cuts.of(0, 11_000, 42_000, LENGTH));
            return null;
        });
        long end = SystemClock.uptimeMillis() + 20_000;
        while (!lists().path(TALK).asText().contains("0.000\t11.000") && SystemClock.uptimeMillis() < end) SystemClock.sleep(300);
        assertTrue(lists().toString(), lists().path(TALK).asText().contains("0.000\t11.000"));
        closeAll();

        // Kodi has read that: its video is 31 s long now
        open(RemoteActivity.class);
        tellKodi("Test.Tv", "{\"files\":[\"" + TALK + "\",\"" + WIDE + "\"],\"lengths\":[31,83]}");
        SystemClock.sleep(5000);
        tellKodi("Test.Tv", "{\"at\":28}");
        untilTv("the next one", t -> t.path("now").asInt() == 1);
        assertEquals("Kodi did it alone", "[\"end\"]", tv().path("did").toString());

        // And where it is in the video is still right
        tellKodi("Test.Tv", "{\"files\":[\"" + TALK + "\",\"" + WIDE + "\"],\"lengths\":[31,83]}");
        onMain(() -> {
            CutsSheet.show(resumed(), HostManager.getInstance(app).getHostInfo().getId(), TALK, "Band - Talk", true);
            return null;
        });
        until("the sheet", () -> sheet() != null && text(R.id.cuts_says).equals(app.getString(R.string.cuts_by_you) + "\n" + app.getString(R.string.cuts_kodi_next_time)));
        assertEquals(CutsSheet.clock(42_000), onMain(() -> text(R.id.cuts_ends_at)));
        take("beginning and end, Kodi does it by itself");
        press(R.id.cuts_ends_play);
        untilTv("its end, as Kodi counts", t -> t.path("did").toString().contains("seek 26.0"));
        closeAll();
        tellKodi("Test.Tv", "{\"files\":[],\"lengths\":[]}");

        // And no more
        open(CutListActivity.class);
        until("the button", () -> resumed().findViewById(R.id.cut_list_kodi_remove).isShown());
        onMain(() -> resumed().findViewById(R.id.cut_list_kodi_remove).performClick());
        node(app.getString(R.string.cuts_kodi_remove_title));
        tap(app.getString(R.string.cuts_kodi_remove));
        untilKodiSays(app.getString(R.string.cuts_kodi_removed, 2) + "\n" + app.getString(R.string.cuts_kodi_about));
        assertEquals(0, lists().size());
        assertEquals("what's known here stays", 11_000L, onMain(() -> CutStore.of(app, TALK).own.begins()).longValue());
        onMain(() -> {
            CutStore.keepOwn(app, WIDE, 90_000, null);
            return null;
        });
    }

    private void untilKodiSays(String what) throws Exception {
        until("Kodi: " + what, () -> {
            TextView t = resumed().findViewById(R.id.cut_list_kodi_says);
            return t != null && t.isShown() && t.getText().toString().equals(what);
        });
    }

    private static JsonNode lists() throws Exception {
        return ask("Test.Receiver", "{\"is\":\"there\"}").path("lists");
    }

    @Test
    public void inTheSettings() throws Exception {
        open(SettingsActivity.class);
        androidx.recyclerview.widget.RecyclerView list = onMain(() -> resumed().findViewById(androidx.preference.R.id.recycler_view));
        onMain(() -> {
            androidx.preference.PreferenceFragmentCompat f = null;
            for (androidx.fragment.app.Fragment x : ((FragmentActivity) resumed()).getSupportFragmentManager().getFragments())
                if (x instanceof androidx.preference.PreferenceFragmentCompat) f = (androidx.preference.PreferenceFragmentCompat) x;
            f.scrollToPreference("pref_cuts_search");
            return null;
        });
        SystemClock.sleep(1000);
        assertNotNull(list);
        take("skipping in the settings");
    }

    // ---- Helpers

    private interface Tv {
        boolean is(JsonNode tv);
    }

    private static JsonNode tv() throws Exception {
        return ask("Test.Tv", "{}");
    }

    private static JsonNode ask(String what, String params) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://10.0.2.2:8080/jsonrpc").openConnection();
        c.setDoOutput(true);
        c.getOutputStream().write(("{\"id\":1,\"method\":\"" + what + "\",\"params\":" + params + "}").getBytes(StandardCharsets.UTF_8));
        return new ObjectMapper().readTree(c.getInputStream()).path("result");
    }

    private void untilTv(String what, Tv is) throws Exception {
        long end = SystemClock.uptimeMillis() + LONG_MS;
        while (!is.is(tv())) {
            if (SystemClock.uptimeMillis() > end) {
                take("NOT " + what);
                throw new AssertionError("Not: " + what + ", but " + tv());
            }
            SystemClock.sleep(150);
        }
    }

    private void play(String... files) {
        ArrayList<Bundle> list = new ArrayList<>();
        for (String f : files) list.add(new PlayItem(f, f.replaceAll(".* - |\\.[^.]*$", ""), true).subtitle("Band").toBundle());
        app.startActivity(new Intent(app, PlayerActivity.class).putParcelableArrayListExtra(PlayerActivity.EXTRA_ITEMS, list)
                                  .putExtra(PlayerActivity.EXTRA_START, 0).putExtra(PlayerActivity.EXTRA_POSITION, 0L)
                                  .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        until("the player's screen", () -> it() != null);
    }

    private PlayerActivity it() {
        Activity a = resumed();
        return a instanceof PlayerActivity ? (PlayerActivity) a : null;
    }

    private long at() {
        return it().player().getCurrentPosition();
    }

    private View sheet() {
        for (androidx.fragment.app.Fragment f : ((FragmentActivity) resumed()).getSupportFragmentManager().getFragments())
            if (f instanceof CutsSheet && ((DialogFragment) f).getView() != null) return f.getView();
        return null;
    }

    private String text(int id) {
        return ((TextView) sheet().findViewById(id)).getText().toString();
    }

    private void press(int id) throws Exception {
        SystemClock.sleep(200);
        assertTrue(onMain(() -> sheet().findViewById(id).performClick()));
    }
}
