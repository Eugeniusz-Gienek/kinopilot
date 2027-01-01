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
            "the", "a", "an", "and", "feat", "ft", "featuring", "with", "by", "visualizer", "visualiser", "lyric", "lyrics"));
    /** Another recording then, even if it's as long */
    private static final Set<String> OTHER = new HashSet<>(Arrays.asList("live", "cover", "karaoke", "instrumental", "remix", "acoustic", "reaction", "reacts", "nightcore", "slowed", "sped",
            "demo", "rehearsal", "tutorial", "drum", "guitar", "piano", "bass", "extended"));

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

        Found(String id, String title, String by, long lengthMs) {
            this.id = id;
            this.title = title;
            this.by = by;
            this.lengthMs = lengthMs;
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
            if (isId(id) && length > 0) all.add(new Found(id, text(v.path("title")), text(v.path("ownerText")), length));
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

    /** The first one that's as long, is called like that, by that band, and isn't another recording of it. Or null */
    @Nullable
    static Found best(List<Found> all, String band, String song, long lengthMs) {
        Set<String> ours = words(band + " " + song), title = words(song), name = words(band);
        title.removeAll(EMPTY);
        name.removeAll(EMPTY);
        if (title.isEmpty()) title = words(song);
        if (name.isEmpty()) name = words(band);
        for (Found f : all) {
            if (Math.abs(f.lengthMs - lengthMs) > SAME_LENGTH_MS) continue;
            Set<String> theirs = words(f.title), and = words(f.by);
            Set<String> another = new HashSet<>(theirs);
            another.retainAll(OTHER);
            another.removeAll(ours);
            if (!another.isEmpty() || !theirs.containsAll(title)) continue;
            and.addAll(theirs);
            // "AC/DC" and "ACDC", "NightwishOfficial"
            String joined = String.join("", words(f.title, f.by));
            if (and.containsAll(name) || joined.contains(String.join("", words(new String[]{band})))) return f;
        }
        return null;
    }

    private static Set<String> words(String text) {
        return new HashSet<>(words(new String[]{text}));
    }

    private static List<String> words(String... texts) {
        List<String> all = new ArrayList<>();
        for (String text : texts) {
            String plain = ACCENTS.matcher(Normalizer.normalize(text.toLowerCase(Locale.ROOT).replace('ł', 'l').replace("ß", "ss").replaceAll("['’`]", ""), Normalizer.Form.NFD)).replaceAll("");
            Matcher m = WORD.matcher(plain);
            while (m.find()) all.add(m.group());
        }
        return all;
    }
}
