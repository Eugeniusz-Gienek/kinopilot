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
package org.xbmc.kore.ui.sections.playlists;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The videos on playlists that Kodi's library doesn't have (see {@link TagPlaylists} for the ones it has). Kodi takes
 * a video into its library only when it finds information about it, which home videos, one's own songs and the like
 * don't have, and nothing outside its library can carry a tag. Kodi also can't be asked to write a playlist file, so
 * these are remembered here, by path, per Kodi host. They go along with the settings export.
 */
public final class PlaylistFiles {
    private PlaylistFiles() { }

    /** Stands for "only the files kept here" where a folder's path is expected; never sent to Kodi */
    private static final String PLACE = "playlist-files://";

    private static final ObjectMapper mapper = new ObjectMapper();

    /** The place to browse for a playlist that has nothing from Kodi's library */
    static String place(String playlist) {
        return PLACE + playlist;
    }

    public static boolean isPlace(@Nullable String path) {
        return path != null && path.startsWith(PLACE);
    }

    /**
     * Whether a file can still be played later from its path. Not so for what an add-on makes up while it plays
     * (a cast from the phone, for one), and channels aren't files at all
     */
    public static boolean canKeep(@Nullable String file) {
        if (file == null || file.isEmpty()) return false;
        String f = file.toLowerCase(Locale.ROOT);
        if (f.startsWith("plugin://") || f.startsWith("pvr://")) return false;
        return !f.matches("https?://([^/@]*@)?(127\\.[0-9.]+|localhost|\\[::1])([:/].*)?");
    }

    // ---- Kept per host ----

    private static String key(Context context) {
        return "files_" + TagPlaylists.hostId(context);
    }

    private static Map<String, List<String>> read(Context context) {
        try {
            return parse(TagPlaylists.storage(context).getString(key(context), null));
        } catch (ClassCastException e) {
            return new LinkedHashMap<>();
        }
    }

    private static void write(Context context, Map<String, List<String>> playlists) {
        TagPlaylists.storage(context).edit().putString(key(context), toJson(playlists)).apply();
    }

    /** A playlist's files, in the order they were added */
    public static List<String> of(Context context, String playlist) {
        List<String> files = read(context).get(playlist);
        return files != null ? files : new ArrayList<>();
    }

    /** The playlists that have files here */
    static Set<String> names(Context context) {
        return read(context).keySet();
    }

    /** The playlists a file is on */
    static Set<String> playlistsOf(Context context, String file) {
        return playlistsOf(read(context), file);
    }

    /** Puts a file on exactly these playlists */
    static void set(Context context, String file, Set<String> playlists) {
        Map<String, List<String>> all = read(context);
        remove(all, file, null);
        add(all, Collections.singletonList(file), playlists);
        write(context, all);
    }

    static void add(Context context, Collection<String> files, Collection<String> playlists) {
        Map<String, List<String>> all = read(context);
        add(all, files, playlists);
        write(context, all);
    }

    /** @param playlist Null to take it off all of them */
    public static void remove(Context context, String file, @Nullable String playlist) {
        Map<String, List<String>> all = read(context);
        if (remove(all, file, playlist)) write(context, all);
    }

    /** Renames a playlist, or forgets its files when newName is null */
    static void rename(Context context, String playlist, @Nullable String newName) {
        Map<String, List<String>> all = read(context);
        List<String> files = all.remove(playlist);
        if (files == null) return;
        if (newName != null) add(all, files, Collections.singletonList(newName));
        write(context, all);
    }

    // ---- The plain part ----

    @NonNull
    @VisibleForTesting
    static Map<String, List<String>> parse(@Nullable String json) {
        Map<String, List<String>> playlists = new LinkedHashMap<>();
        if (json == null) return playlists;
        JsonNode root;
        try {
            root = mapper.readTree(json);
        } catch (Exception e) {
            return playlists;
        }
        if (root == null || !root.isObject()) return playlists;
        Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> e = fields.next();
            Set<String> files = new LinkedHashSet<>();
            for (JsonNode f : e.getValue()) if (f.isTextual() && !f.asText().isEmpty()) files.add(f.asText());
            if (!files.isEmpty()) playlists.put(e.getKey(), new ArrayList<>(files));
        }
        return playlists;
    }

    @VisibleForTesting
    static String toJson(Map<String, List<String>> playlists) {
        ObjectNode root = mapper.createObjectNode();
        for (Map.Entry<String, List<String>> e : playlists.entrySet()) {
            ArrayNode files = root.putArray(e.getKey());
            for (String f : e.getValue()) files.add(f);
        }
        return root.toString();
    }

    @VisibleForTesting
    static Set<String> playlistsOf(Map<String, List<String>> all, String file) {
        Set<String> names = new LinkedHashSet<>();
        for (Map.Entry<String, List<String>> e : all.entrySet()) if (e.getValue().contains(file)) names.add(e.getKey());
        return names;
    }

    @VisibleForTesting
    static void add(Map<String, List<String>> all, Collection<String> files, Collection<String> playlists) {
        for (String playlist : playlists) {
            List<String> old = all.get(playlist);
            Set<String> on = new LinkedHashSet<>(old != null ? old : Collections.emptyList());
            on.addAll(files);
            if (!on.isEmpty()) all.put(playlist, new ArrayList<>(on));
        }
    }

    /** @return Whether it was on any; a playlist left without files is dropped */
    @VisibleForTesting
    static boolean remove(Map<String, List<String>> all, String file, @Nullable String playlist) {
        boolean changed = false;
        Iterator<Map.Entry<String, List<String>>> entries = all.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<String, List<String>> e = entries.next();
            if (playlist != null && !playlist.equals(e.getKey())) continue;
            if (e.getValue().remove(file)) changed = true;
            if (e.getValue().isEmpty()) entries.remove();
        }
        return changed;
    }

    /** The files by the folder they're in, both in the order they come */
    public static Map<String, List<String>> byFolder(Collection<String> files) {
        Map<String, List<String>> folders = new LinkedHashMap<>();
        for (String file : files) {
            String folder = file.substring(0, Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1);
            List<String> there = folders.get(folder);
            if (there == null) {
                there = new ArrayList<>();
                folders.put(folder, there);
            }
            there.add(file);
        }
        return folders;
    }
}
