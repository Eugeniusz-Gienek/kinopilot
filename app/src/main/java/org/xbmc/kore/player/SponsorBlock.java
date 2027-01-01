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

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;

/**
 * SponsorBlock (sponsor.ajay.app): people mark there what isn't music in YouTube's music videos, among other things. It's
 * asked with the first characters of the video's hash only, which many videos have, and answers for all of them. So it
 * doesn't get to know which one it was.
 */
final class SponsorBlock {
    /** Only the tests ask somebody else */
    static String site = "https://sponsor.ajay.app";
    /** What certainly isn't music. "Intro" and "outro" aren't here: in a music video there's often music with them */
    private static final List<String> NOT_MUSIC = Arrays.asList("music_offtopic", "sponsor", "selfpromo", "interaction");
    /** Another version of the video, if its length is that much different */
    private static final long SAME_LENGTH_MS = 2500;
    /** If that little would be left, somebody has marked it wrong */
    private static final long LEFT_MS = 45_000;
    /** Going there takes longer than that would */
    private static final long WORTH_MS = 2000;
    private static final int PREFIX = 4;

    private SponsorBlock() { }

    static String address(String video) {
        StringBuilder kinds = new StringBuilder();
        for (String k : NOT_MUSIC) kinds.append(kinds.length() == 0 ? "" : "%2C").append("%22").append(k).append("%22");
        return site + "/api/skipSegments/" + hash(video).substring(0, PREFIX) + "?service=YouTube&actionTypes=%5B%22skip%22%5D&categories=%5B" + kinds + "%5D";
    }

    static String hash(String video) {
        try {
            StringBuilder b = new StringBuilder();
            for (byte h : MessageDigest.getInstance("SHA-256").digest(video.getBytes(StandardCharsets.UTF_8)))
                b.append(Character.forDigit(h >> 4 & 15, 16)).append(Character.forDigit(h & 15, 16));
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * How long the video is, to a fraction of a second: YouTube itself only tells whole ones. By what it was when somebody
     * marked it, or by a mark that goes to its end. 0: it can't be told
     */
    static long exactLength(JsonNode answer, String video, long aboutMs) {
        double end = 0;
        for (JsonNode v : answer) {
            if (!video.equals(v.path("videoID").asText())) continue;
            for (JsonNode s : v.path("segments")) {
                double was = s.path("videoDuration").asDouble(0);
                if (was > 0 && Math.abs(was * 1000 - aboutMs) < 1500 && was != Math.rint(was)) return Math.round(was * 1000);
                end = Math.max(end, s.path("segment").path(1).asDouble(0));
            }
        }
        return Math.abs(end * 1000 - aboutMs) < 1000 ? Math.round(end * 1000) : 0;
    }

    /** Out of everything it answered, what's about this video */
    static Cuts read(JsonNode answer, String video, long lengthMs) {
        for (JsonNode v : answer) {
            if (!video.equals(v.path("videoID").asText())) continue;
            JsonNode all = v.path("segments");
            long[] at = new long[2 * all.size()];
            int n = 0;
            for (JsonNode s : all) {
                JsonNode where = s.path("segment");
                double was = s.path("videoDuration").asDouble(0);
                if (!NOT_MUSIC.contains(s.path("category").asText()) || !"skip".equals(s.path("actionType").asText("skip")) || where.size() != 2
                    || was > 0 && Math.abs(was * 1000 - lengthMs) > SAME_LENGTH_MS) continue;
                long from = Math.round(where.path(0).asDouble() * 1000), to = Math.min(lengthMs, Math.round(where.path(1).asDouble() * 1000));
                if (to - from < WORTH_MS) continue;
                at[n++] = from;
                at[n++] = to;
            }
            Cuts cuts = Cuts.of(Arrays.copyOf(at, n));
            return lengthMs - cuts.length() < Math.min(LEFT_MS, lengthMs / 2) ? Cuts.NONE : cuts;
        }
        return Cuts.NONE;
    }
}
