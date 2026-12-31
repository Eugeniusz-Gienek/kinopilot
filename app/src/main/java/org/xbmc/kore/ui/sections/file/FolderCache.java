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
package org.xbmc.kore.ui.sections.file;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.xbmc.kore.Settings;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.ui.sections.file.MediaFileListFragment.FileLocation;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Cache of Files folder listings, in memory and on disk (app cache dir, so Android may clear it), so big folders
 * show instantly. The Files list shows the cached listing first and refreshes it from Kodi (see Settings for
 * when). Only what Kodi returned for the folder is cached, not the ".." entry.
 */
public final class FolderCache {
    private FolderCache() { }

    private static final int MEMORY_ENTRIES = 40;
    private static final int DISK_ENTRIES = 300;
    private static final String DIR = "folders";

    private static final LruCache<String, List<FileLocation>> memory = new LruCache<>(MEMORY_ENTRIES);
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final ObjectMapper mapper = new ObjectMapper();

    private static final String[] PREVIEWS = {Settings.PREVIEWS_FRAME, Settings.PREVIEWS_ARTWORK, Settings.PREVIEWS_OFF, Settings.PREVIEWS_OWN};

    /** Goes up when more is kept about files: listings from before lack that, also where they're never refreshed */
    private static final int VERSION = 3;

    public interface Result {
        /** @param old Kept by an earlier version of the app, so something about the files is missing: to be fetched again */
        void onResult(@Nullable List<FileLocation> items, boolean old);
    }

    /**
     * @param variant Anything that changes how items are built (e.g. the previews mode, which decides the art URLs)
     */
    public static String key(int hostId, String mediaType, String path, String variant) {
        return hostId + "|" + mediaType + "|" + variant + "|" + path;
    }

    /** Whether the folder was listed since the app started: not something kept from days ago */
    static boolean isInMemory(String key) {
        return memory.get(key) != null;
    }

    /** Looks the folder up (memory, then disk off the main thread) and calls back on the main thread */
    public static void get(final Context context, final String key, final FileLocation parent, final Result result) {
        List<FileLocation> cached = memory.get(key);
        if (cached != null) {
            result.onResult(cached, false);
            return;
        }
        final File file = fileFor(context, key);
        io.execute(() -> {
            List<FileLocation> items = null;
            boolean old = false;
            try {
                if (file.exists()) {
                    JsonNode kept = mapper.readTree(file);
                    old = kept.path("version").asInt(1) != VERSION;
                    items = fromJson(kept.isArray() ? kept : kept.path("items"), parent);
                    // Touch it, so pruning keeps the folders that are actually used
                    //noinspection ResultOfMethodCallIgnored
                    file.setLastModified(System.currentTimeMillis());
                }
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
            final List<FileLocation> loaded = items;
            final boolean outdated = old;
            if (loaded != null && !outdated) memory.put(key, loaded);
            mainHandler.post(() -> result.onResult(loaded, outdated));
        });
    }

    public static void put(Context context, final String key, final List<FileLocation> items) {
        final List<FileLocation> copy = Collections.unmodifiableList(new ArrayList<>(items));
        memory.put(key, copy);
        final File file = fileFor(context, key);
        final File dir = file.getParentFile();
        io.execute(() -> {
            try {
                if (dir != null && !dir.exists()) //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                ObjectNode kept = mapper.createObjectNode();
                kept.put("version", VERSION);
                kept.set("items", toJson(copy));
                mapper.writeValue(file, kept);
                prune(dir);
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        });
    }

    /** Told on the main thread when something came into a folder */
    public interface ChangeListener {
        /** @param folder As Kodi writes it, null when it isn't known which one */
        void onFolderChanged(@Nullable String folder);
    }

    private static final List<ChangeListener> listeners = new ArrayList<>();

    static void addListener(ChangeListener listener) {
        if (!listeners.contains(listener)) listeners.add(listener);
    }

    static void removeListener(ChangeListener listener) {
        listeners.remove(listener);
    }

    /**
     * Something new is in a folder (on the main thread). Lists that show it are told; what's kept of it is still shown
     * at first, but fetched again the next time, also by those who otherwise only refresh by hand
     * @param folder As Kodi writes it, null when it isn't known which one: then only open lists are told
     */
    public static void changed(Context context, int hostId, @Nullable String folder) {
        if (folder != null) {
            String bare = folder.replaceAll("[/\\\\]+$", "");
            final List<File> files = new ArrayList<>();
            for (String path : new String[] {bare, bare + "/", bare + "\\"}) {
                for (String mediaType : Files.Media.allValues) {
                    for (String previews : PREVIEWS) {
                        String key = key(hostId, mediaType, path, previews);
                        memory.remove(key);
                        files.add(fileFor(context, key));
                    }
                }
            }
            io.execute(() -> {
                for (File file : files) if (file.exists()) markOld(file);
            });
        }
        for (ChangeListener listener : new ArrayList<>(listeners)) listener.onFolderChanged(folder);
    }

    private static void markOld(File file) {
        try {
            JsonNode kept = mapper.readTree(file);
            ObjectNode old = mapper.createObjectNode();
            old.put("version", 0);
            old.set("items", kept.isArray() ? kept : kept.path("items"));
            mapper.writeValue(file, old);
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    /** Whether a list of shown has what's in folder: that folder itself, a source of several folders with it among
     *  them, or Kodi's own lists of music videos */
    static boolean shows(@Nullable String shown, String folder) {
        if (shown == null) return false;
        String bare = folder.replaceAll("[/\\\\]+$", "");
        if (shown.replaceAll("[/\\\\]+$", "").equals(bare)) return true;
        if (shown.startsWith("multipath://")) {
            for (String part : shown.substring("multipath://".length()).split("/")) {
                if (Uri.decode(part).replaceAll("[/\\\\]+$", "").equals(bare)) return true;
            }
            return false;
        }
        return shown.startsWith("videodb://") && shown.contains("musicvideos");
    }

    public static void clear(Context context) {
        memory.evictAll();
        final File dir = new File(context.getCacheDir(), DIR);
        io.execute(() -> {
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) //noinspection ResultOfMethodCallIgnored
                f.delete();
        });
    }

    /** Whether two listings show the same thing (so a refresh that changed nothing doesn't redraw the list) */
    public static boolean sameContent(@Nullable List<FileLocation> a, @Nullable List<FileLocation> b) {
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            FileLocation x = a.get(i), y = b.get(i);
            if (x.isDirectory != y.isDirectory || x.sizeBytes != y.sizeBytes ||
                !Objects.equals(x.file, y.file) || !Objects.equals(x.title, y.title) ||
                !Objects.equals(x.details, y.details) || !Objects.equals(x.sizeDuration, y.sizeDuration) ||
                !Objects.equals(x.artUrl, y.artUrl) || !Objects.equals(x.date, y.date) ||
                !Objects.equals(x.artist, y.artist) || !Objects.equals(x.band, y.band) ||
                !Objects.equals(x.artists, y.artists) ||
                !Objects.equals(x.album, y.album) ||
                !Objects.equals(x.rawTitle, y.rawTitle) || !Objects.equals(x.modifiedFull, y.modifiedFull) ||
                !Objects.equals(x.libraryType, y.libraryType) || x.libraryId != y.libraryId ||
                x.videoWidth != y.videoWidth || x.videoHeight != y.videoHeight ||
                !Objects.equals(x.videoCodec, y.videoCodec) || !Objects.equals(x.videoHdr, y.videoHdr)) {
                return false;
            }
        }
        return true;
    }

    private static File fileFor(Context context, String key) {
        return new File(new File(context.getCacheDir(), DIR), sha1(key) + ".json");
    }

    /** Keeps the most recently used DISK_ENTRIES folders */
    private static void prune(File dir) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null || files.length <= DISK_ENTRIES) return;
        Arrays.sort(files, (f1, f2) -> Long.compare(f2.lastModified(), f1.lastModified()));
        for (int i = DISK_ENTRIES; i < files.length; i++) //noinspection ResultOfMethodCallIgnored
            files[i].delete();
    }

    private static ArrayNode toJson(List<FileLocation> items) {
        ArrayNode array = mapper.createArrayNode();
        for (FileLocation f : items) {
            ObjectNode o = array.addObject();
            o.put("title", f.title);
            o.put("file", f.file);
            o.put("dir", f.isDirectory);
            o.put("details", f.details);
            o.put("sizeDuration", f.sizeDuration);
            o.put("art", f.artUrl);
            o.put("date", f.date);
            o.put("rawTitle", f.rawTitle);
            o.put("artist", f.artist);
            o.put("band", f.band);
            if (f.artists != null) {
                ArrayNode artists = o.putArray("artists");
                for (String artist : f.artists) artists.add(artist);
            }
            o.put("album", f.album);
            o.put("size", f.sizeBytes);
            o.put("modified", f.modifiedFull);
            o.put("libType", f.libraryType);
            o.put("libId", f.libraryId);
            if (f.missing) o.put("missing", true);
            if (f.videoWidth > 0) {
                o.put("width", f.videoWidth);
                o.put("height", f.videoHeight);
                o.put("codec", f.videoCodec);
                o.put("hdr", f.videoHdr);
            }
        }
        return array;
    }

    private static List<FileLocation> fromJson(JsonNode array, FileLocation parent) {
        if (array == null || !array.isArray()) return null;
        List<FileLocation> items = new ArrayList<>(array.size());
        for (JsonNode o : array) {
            FileLocation f = new FileLocation(text(o, "title"), text(o, "file"), o.path("dir").asBoolean(false),
                                              parent, false, text(o, "details"), text(o, "sizeDuration"),
                                              text(o, "art"), text(o, "date"));
            f.rawTitle = text(o, "rawTitle");
            f.artist = text(o, "artist");
            f.band = text(o, "band");
            if (o.path("artists").isArray()) {
                f.artists = new ArrayList<>();
                for (JsonNode artist : o.path("artists")) f.artists.add(artist.asText());
            }
            f.album = text(o, "album");
            f.sizeBytes = o.path("size").asLong(0);
            f.modifiedFull = text(o, "modified");
            f.libraryType = text(o, "libType");
            f.libraryId = o.path("libId").asInt(-1);
            f.missing = o.path("missing").asBoolean(false);
            f.videoWidth = o.path("width").asInt(0);
            f.videoHeight = o.path("height").asInt(0);
            f.videoCodec = text(o, "codec");
            f.videoHdr = text(o, "hdr");
            items.add(f);
        }
        return items;
    }

    private static String text(JsonNode o, String key) {
        JsonNode v = o.get(key);
        return v == null || v.isNull() ? null : v.asText();
    }

    static String sha1(String s) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
