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

import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Which video on YouTube a music video is: by a link, by its file's name, or looked up by band, song and length */
final class YouTube {
    /** Only the tests ask somebody else */
    static String search = "https://www.youtube.com/youtubei/v1/search?prettyPrint=false";
    private static final String CLIENT = "WEB", VERSION = "2.20261201.01.00", ONLY_VIDEOS = "EgIQAQ==";
    private static final String ID = "[A-Za-z0-9_-]{11}";
    private static final Pattern LINK = Pattern.compile("(?:youtu\\.be/|youtube(?:-nocookie)?\\.com/(?:watch\\?(?:[^\\s#]*&)?v=|shorts/|live/|embed/|v/))(" + ID + ")(?![A-Za-z0-9_-])");
    /** As yt-dlp names its files: "Band - Song [dQw4w9WgXcQ].mkv" */
    private static final Pattern IN_NAME = Pattern.compile("\\[(" + ID + ")](?:\\.[A-Za-z0-9]{2,5})?$");
    private static final long SAME_LENGTH_MS = 2100;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+"), ACCENTS = Pattern.compile("\\p{M}+");
    /** In a name without meaning anything for which song it is */
    private static final Set<String> EMPTY = new HashSet<>(Arrays.asList("official", "music", "video", "clip", "audio", "hd", "hq", "uhd", "4k", "8k", "hdr", "remastered", "remaster",
            "the", "a", "an", "and", "und", "feat", "ft", "featuring", "with", "by", "visualizer", "visualiser", "lyric", "lyrics"));
    /** Another recording then, even if it's as long */
    private static final Set<String> OTHER = new HashSet<>(Arrays.asList("live", "karaoke", "instrumental", "remix", "acoustic", "reaction", "reacts", "nightcore", "slowed", "sped",
            "demo", "rehearsal", "tutorial", "drum", "guitar", "piano", "bass", "extended"));
    private static final Set<String> COVER = new HashSet<>(Arrays.asList("cover", "covers", "covered", "tribute"));
    /** In a channel's name without meaning whose it is */
    private static final Set<String> CHANNEL = new HashSet<>(Arrays.asList("band", "records", "tv", "channel", "topic"));
    private static final Pattern PERFORMER = Pattern.compile("(?i)\\b(?:cover|covers|covered|performed|played)\\s+by\\s+([^)\\]|]+)"), BRACKETS = Pattern.compile("\\([^)]*\\)|\\[[^]]*]");

    private YouTube() { }

    @Nullable
    static String idOfLink(@Nullable String text) {
        if (text == null) return null;
        Matcher m = LINK.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    @Nullable
    static String idInName(String file) {
        Matcher m = IN_NAME.matcher(file);
        return m.find() ? m.group(1) : null;
    }

    static boolean isId(@Nullable String id) {
        return id != null && id.matches(ID);
    }

    // ---- Looking it up

    static String question(String band, String song) {
        JsonNodeFactory f = JsonNodeFactory.instance;
        ObjectNode q = f.objectNode();
        q.putObject("context").putObject("client").put("clientName", CLIENT).put("clientVersion", VERSION).put("hl", "en").put("gl", "US");
        return q.put("query", (band + " " + song).trim()).put("params", ONLY_VIDEOS).toString();
    }

    static final class Found {
        final String id, title, by;
        final long lengthMs;
        /** Stays the same when it's renamed. Null: several have published it together */
        @Nullable final String channel;

        Found(String id, String title, String by, long lengthMs, @Nullable String channel) {
            this.id = id;
            this.title = title;
            this.by = by;
            this.lengthMs = lengthMs;
            this.channel = channel;
        }
    }

    /** What it found, best first as YouTube sees it. They rearrange this now and then, so it's looked for anywhere in there */
    static List<Found> read(JsonNode answer) {
        List<Found> all = new ArrayList<>();
        collect(answer, all);
        return all;
    }

    private static void collect(JsonNode n, List<Found> all) {
        JsonNode v = n.path("videoRenderer");
        if (v.isObject()) {
            long length = length(text(v.path("lengthText")));
            String id = v.path("videoId").asText("");
            if (isId(id) && length > 0) all.add(new Found(id, text(v.path("title")), text(v.path("ownerText")), length,
                                                                  v.path("ownerText").path("runs").path(0).path("navigationEndpoint").path("browseEndpoint").path("browseId").asText(null)));
            return;
        }
        for (JsonNode child : n) if (child.isContainerNode()) collect(child, all);
    }

    private static String text(JsonNode t) {
        if (t.has("simpleText")) return t.path("simpleText").asText();
        StringBuilder b = new StringBuilder();
        for (JsonNode r : t.path("runs")) b.append(r.path("text").asText());
        return b.toString();
    }

    /** "1:02:03" */
    static long length(String clock) {
        if (!clock.matches("\\d{1,3}(:\\d{2}){1,2}")) return 0;
        long s = 0;
        for (String part : clock.split(":")) s = 60 * s + Long.parseLong(part);
        return s * 1000;
    }

    // ---- Which one of them it is

    /** What a music video is called here. More than one band, if they've done it together */
    static final class Song {
        final List<String> bands;
        final String title;
        final long lengthMs;

        Song(List<String> bands, String title, long lengthMs) {
            this.bands = bands;
            this.title = title;
            this.lengthMs = lengthMs;
        }
    }

    /**
     * Those that it can be: as long, called like that, and no other recording. First the ones on the band's own channel, whatever
     * name that has by now, then those with the band in the title.
     *
     * @param channel The band's, if somebody has shown which one that is
     * @param sure False: those where the band isn't named at all. It may have another name there, or it's somebody else's song
     */
    static List<Found> which(List<Found> all, Song song, @Nullable String channel, boolean sure) {
        List<Found> own = new ArrayList<>(), others = new ArrayList<>();
        Set<String> title = core(song.title), ours = words(song.title), version = new HashSet<>(ours);
        for (String b : song.bands) ours.addAll(words(b));
        version.retainAll(OTHER);
        for (Found f : all) {
            Set<String> theirs = words(f.title), another = new HashSet<>(theirs);
            another.retainAll(OTHER);
            another.removeAll(ours);
            if (Math.abs(f.lengthMs - song.lengthMs) > SAME_LENGTH_MS || !another.isEmpty() || !theirs.containsAll(title) || !theirs.containsAll(version)) continue;
            boolean isOwn = channel != null && channel.equals(f.channel) || isBy(f.by, song.bands), named = isNamed(f.title, song.bands);
            if (!Collections.disjoint(theirs, COVER) && !isOwn) {
                // "AC/DC - Back in Black (cover by Somebody)" is Somebody's, and "Storytime (Nightwish cover)" isn't Nightwish's
                Matcher m = PERFORMER.matcher(f.title);
                named &= m.find() ? isNamed(m.group(1), song.bands) : !Collections.disjoint(ours, COVER);
                if (!named) continue;
            }
            if (isOwn) own.add(f);
            else if (named == sure) others.add(f);
        }
        if (!sure) return others;
        own.addAll(others);
        return own;
    }

    /** What the song is called, without who else is on it and whose it was: "(feat. Kim) (AC-DC Cover)" */
    private static Set<String> core(String title) {
        Set<String> core = words(BRACKETS.matcher(title).replaceAll(" ").replaceFirst("(?i)\\s(feat|ft)\\.?\\s.*", " "));
        core.removeAll(EMPTY);
        if (!core.isEmpty()) return core;
        core = words(title);
        core.removeAll(EMPTY);
        return core.isEmpty() ? words(title) : core;
    }

    /** "AC/DC" and "ACDC", "Sershen & Zaritskaya" and "Sershen&Zaritskaya" */
    private static boolean isNamed(String text, List<String> bands) {
        Set<String> there = words(text);
        String joined = joined(text);
        for (String band : bands) {
            Set<String> name = words(band);
            name.removeAll(EMPTY);
            if (name.isEmpty()) name = words(band);
            String one = joined(band);
            if (!name.isEmpty() && there.containsAll(name) || one.length() > 3 && joined.contains(one)) return true;
        }
        return false;
    }

    /** Its channel: "Nightwish", "acdcVEVO", or "Ghost" for "Ghost B.C." */
    private static boolean isBy(String by, List<String> bands) {
        if (isNamed(by, bands)) return true;
        Set<String> there = words(by.replaceAll("(?i)vevo|official", " "));
        there.removeAll(CHANNEL);
        there.removeAll(EMPTY);
        boolean says = false;
        for (String w : there) says |= w.length() > 3;
        if (says) for (String band : bands) if (words(band).containsAll(there)) return true;
        return false;
    }

    /** The same band, however it's written */
    static String joined(String text) {
        List<String> all = words(new String[]{text});
        all.removeAll(EMPTY);
        return String.join("", all.isEmpty() ? words(new String[]{text}) : all);
    }

    /** For somebody to choose from: as long as ours first, and as YouTube found them otherwise */
    static List<Found> toChoose(List<Found> all, long lengthMs, int most) {
        List<Found> near = new ArrayList<>(), rest = new ArrayList<>();
        for (Found f : all) (Math.abs(f.lengthMs - lengthMs) <= SAME_LENGTH_MS ? near : rest).add(f);
        near.addAll(rest);
        return near.subList(0, Math.min(most, near.size()));
    }

    private static Set<String> words(String text) {
        return new HashSet<>(words(new String[]{text}));
    }

    private static List<String> words(String... texts) {
        List<String> all = new ArrayList<>();
        for (String text : texts) {
            String plain = ACCENTS.matcher(Normalizer.normalize(text.toLowerCase(Locale.ROOT).replace('ł', 'l').replace("ß", "ss").replaceAll("['’‘´`]", ""), Normalizer.Form.NFD)).replaceAll("");
            Matcher m = WORD.matcher(plain);
            while (m.find()) all.add(m.group());
        }
        return all;
    }
}
