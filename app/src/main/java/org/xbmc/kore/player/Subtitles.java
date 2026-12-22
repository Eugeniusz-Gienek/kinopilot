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

import android.os.Handler;

import androidx.media3.common.MimeTypes;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.Locale;

/**
 * Subtitle files lying next to a video on Kodi's side (Movie.srt, Movie.pl.srt, Movie.eng.ass...), the way Kodi
 * itself finds them. Subtitles inside the file the player finds by itself.
 */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class Subtitles {
    interface Done {
        void done();
    }

    private static final String[] TYPES = {".srt", ".ass", ".ssa", ".vtt"};
    private static final long GIVE_UP_MS = 4000;

    private Subtitles() {
    }

    /** Adds what's found to the item; done is called once either way (soon, if Kodi doesn't answer) */
    static void find(HostInfo host, HostConnection kodi, PlayItem item, Handler main, Done done) {
        if (!KodiStream.isWeb(item.file) && KodiStream.whyNot(item.file) == KodiStream.OK) {
            int slash = Math.max(item.file.lastIndexOf('/'), item.file.lastIndexOf('\\'));
            if (slash > 0) {
                String folder = item.file.substring(0, slash + 1);
                String name = item.file.substring(slash + 1);
                int dot = name.lastIndexOf('.');
                String base = (dot > 0 ? name.substring(0, dot) : name).toLowerCase(Locale.ROOT);
                boolean[] over = {false};
                Runnable finish = () -> {
                    if (over[0]) return;
                    over[0] = true;
                    done.done();
                };
                main.postDelayed(finish, GIVE_UP_MS);
                new GenericApiMethod("Files.GetDirectory").param("directory", folder).param("media", "files")
                        .execute(kodi, new ApiCallback<JsonNode>() {
                            @Override
                            public void onSuccess(JsonNode r) {
                                if (over[0]) return;
                                for (JsonNode f : r.path("files")) {
                                    String file = f.path("file").asText("");
                                    String label = file.substring(Math.max(file.lastIndexOf('/'),
                                                                           file.lastIndexOf('\\')) + 1);
                                    add(host, item, file, label, base);
                                }
                                main.removeCallbacks(finish);
                                finish.run();
                            }

                            @Override
                            public void onError(int errorCode, String description) {
                                main.removeCallbacks(finish);
                                finish.run();
                            }
                        }, main);
                return;
            }
        }
        done.done();
    }

    /** One file of the folder: kept when it's a subtitle named after the video */
    static void add(HostInfo host, PlayItem item, String file, String label, String base) {
        String lower = label.toLowerCase(Locale.ROOT);
        String type = null;
        for (String t : TYPES) {
            if (lower.endsWith(t)) type = t;
        }
        if (type == null || !lower.startsWith(base)) return;
        String middle = lower.substring(base.length(), lower.length() - type.length());
        // Just the video's name, or its name plus a language (and perhaps "forced" and the like)
        if (!middle.isEmpty() && middle.charAt(0) != '.' && middle.charAt(0) != '_' && middle.charAt(0) != '-') return;
        String language = "";
        for (String part : middle.split("[._\\- ]+")) {
            if (part.length() == 2 || part.length() == 3) {
                language = part;
                break;
            }
        }
        item.subtitleUrls.add(KodiStream.url(host, file));
        item.subtitleTypes.add(".srt".equals(type) ? MimeTypes.APPLICATION_SUBRIP :
                               ".vtt".equals(type) ? MimeTypes.TEXT_VTT : MimeTypes.TEXT_SSA);
        item.subtitleLanguages.add(language);
    }
}
