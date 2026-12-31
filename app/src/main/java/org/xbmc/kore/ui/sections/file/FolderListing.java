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
import android.os.Handler;
import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.jsonrpc.type.ListType;
import org.xbmc.kore.ui.sections.file.MediaFileListFragment.FileLocation;
import org.xbmc.kore.ui.sections.playlists.PlaylistFiles;
import org.xbmc.kore.utils.KodiImageUrl;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A folder's listing as Files shows it: Kodi's files with the picture each one gets in lists (previews setting,
 * videos' own pictures, music video artists' pictures). Used by Files and by "copy from another file".
 */
final class FolderListing {
    private FolderListing() { }

    interface Result {
        void onListed(List<FileLocation> items);

        /** @param errorCode One of ApiException's: API_ERROR when Kodi itself refused, else it wasn't reached */
        void onError(int errorCode, String description);
    }

    /** Kodi's virtual folders (library, playlists, UPnP), not real folders on a disk */
    static boolean isVirtualFolder(@Nullable String path) {
        return path == null || path.startsWith("videodb://") || path.startsWith("musicdb://") ||
               path.startsWith("special://") || path.startsWith("upnp://") || path.startsWith("plugin://") ||
               PlaylistFiles.isPlace(path);
    }

    /**
     * Properties to ask Kodi for. In "frame" previews mode videos don't use Kodi's thumbnails, and asking
     * for them makes Kodi look for artwork files next to every file, which is slow for big folders. Kodi's library
     * folders (videodb://) have their artwork in the database, so it's cheap there, and the category folders
     * (artists, albums) need it
     */
    static String[] properties(String mediaType, String previews, @Nullable String path) {
        List<String> properties = new ArrayList<>(Arrays.asList(
                ListType.FieldsFiles.TITLE, ListType.FieldsFiles.ARTIST,
                ListType.FieldsFiles.ALBUM, ListType.FieldsFiles.TRACK, ListType.FieldsFiles.DURATION,
                ListType.FieldsFiles.TAGLINE, ListType.FieldsFiles.RUNTIME,
                ListType.FieldsFiles.SEASON, ListType.FieldsFiles.EPISODE,
                ListType.FieldsFiles.SHOWTITLE, ListType.FieldsFiles.THUMBNAIL, ListType.FieldsFiles.FILE,
                ListType.FieldsFiles.DISPLAYARTIST,
                ListType.FieldsFiles.SIZE, ListType.FieldsFiles.LASTMODIFIED, ListType.FieldsFiles.MIMETYPE));
        // What's in the library comes with its size, codec and HDR. Kodi has them at hand, so it takes no longer
        if (Files.Media.VIDEO.equalsIgnoreCase(mediaType)) properties.add(ListType.FieldsFiles.STREAMDETAILS);
        // In "own picture" mode the video's own picture is found from the folder's picture files instead
        if (Files.Media.VIDEO.equalsIgnoreCase(mediaType) &&
            (Settings.PREVIEWS_FRAME.equals(previews) || Settings.PREVIEWS_OWN.equals(previews)) &&
            (path == null || !path.startsWith("videodb://"))) {
            properties.remove(ListType.FieldsFiles.THUMBNAIL);
        }
        return properties.toArray(new String[0]);
    }

    /**
     * Gets a folder's files from Kodi, with their pictures; result is called on handler
     * @param sort Kodi's sort, null for its default
     */
    static void fetch(Context context, final HostManager hostManager, final FileLocation dir, final String mediaType,
                      @Nullable ListType.Sort sort, final String previews, final Handler handler,
                      final Result result) {
        final Context app = context.getApplicationContext();
        Files.GetDirectory action = new Files.GetDirectory(dir.file, mediaType, sort,
                                                           properties(mediaType, previews, dir.file));
        action.execute(hostManager.getConnection(), new ApiCallback<List<ListType.ItemFile>>() {
            @Override
            public void onSuccess(List<ListType.ItemFile> files) {
                final List<FileLocation> items = new ArrayList<>(files.size());
                for (ListType.ItemFile item : files) {
                    items.add(FileLocation.newInstanceFromItemFile(context, item, dir, mediaType, previews));
                }
                // Videos' own pictures from the folder's picture files ("own picture" previews)
                if (Files.Media.VIDEO.equalsIgnoreCase(mediaType) && Settings.PREVIEWS_OWN.equals(previews) &&
                    !isVirtualFolder(dir.file)) {
                    addOwnPictures(hostManager, dir, items, handler, () -> result.onListed(items));
                    return;
                }
                // Music video artists rarely have pictures of their own in Kodi's video library
                if (MusicVideoArtistArt.appliesTo(dir.file)) {
                    MusicVideoArtistArt.fill(app, items, previews, () -> result.onListed(items));
                    return;
                }
                result.onListed(items);
            }

            @Override
            public void onError(int errorCode, String description) {
                result.onError(errorCode, description);
            }
        }, handler);
    }

    /**
     * Lists the folder's pictures (a quick listing, no artwork lookups) and gives each video the picture
     * made for it ("Video-thumb.jpg" and the like), if there is one; the others keep their frame
     */
    static void addOwnPictures(HostManager hostManager, FileLocation dir, final List<FileLocation> items,
                                       Handler handler, final Runnable done) {
        new GenericApiMethod("Files.GetDirectory").param("directory", dir.file).param("media", Files.Media.PICTURES)
                .params("properties", "file")
                .execute(hostManager.getConnection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        Map<String, String> pictures = new HashMap<>();
                        for (JsonNode f : result.path("files")) {
                            String file = f.path("file").asText("");
                            if (!file.isEmpty() && !"directory".equals(f.path("filetype").asText())) {
                                pictures.put(file.toLowerCase(Locale.ROOT), file);
                            }
                        }
                        for (FileLocation item : items) {
                            if (item.isDirectory) continue;
                            String own = PreviewArt.findOwn(item.file, pictures);
                            if (own != null) item.artUrl = KodiImageUrl.fromFile(own, KodiImageUrl.TYPE_PICTURE);
                        }
                        done.run();
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        // Frames it is
                        done.run();
                    }
                }, handler);
    }
}
