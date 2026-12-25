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

import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.ApiException;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.jsonrpc.type.ListType;
import org.xbmc.kore.ui.sections.file.MediaFileListFragment.FileLocation;
import org.xbmc.kore.ui.sections.playlists.PlaylistFiles;
import org.xbmc.kore.ui.sections.playlists.TagPlaylists;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What's on a playlist, as one list: the videos Kodi's library has (its own listing of the playlist's tag) and the
 * files it doesn't have there, which look the way they do in their folder. One that Kodi can't find stays listed,
 * marked as such: its drive may just be off, and it can be taken off the playlist.
 */
final class PlaylistListing {
    /** From this many files of one folder on, the folder is listed once instead of asking for each file (for
     *  which Kodi reads the folder as well) */
    private static final int WHOLE_FOLDER_FROM = 4;

    private final Context context;
    private final HostManager hostManager;
    private final String playlist, previews;
    private final Handler handler;
    private final FolderListing.Result result;
    private final List<FileLocation> items = new ArrayList<>();
    private final Set<String> listed = new HashSet<>();
    private final ArrayDeque<Map.Entry<String, List<String>>> folders = new ArrayDeque<>();

    private PlaylistListing(Context context, HostManager hostManager, String playlist, String previews,
                            Handler handler, FolderListing.Result result) {
        this.context = context;
        this.hostManager = hostManager;
        this.playlist = playlist;
        this.previews = previews;
        this.handler = handler;
        this.result = result;
    }

    /** @param dir Kodi's listing of the playlist's tag, or {@link PlaylistFiles}' place if it has none */
    static void fetch(Context context, HostManager hostManager, FileLocation dir, String playlist,
                      @Nullable ListType.Sort sort, String previews, Handler handler,
                      final FolderListing.Result result) {
        final List<String> files = PlaylistFiles.of(context, playlist);
        final PlaylistListing listing = new PlaylistListing(context, hostManager, playlist, previews, handler, result);
        if (PlaylistFiles.isPlace(dir.file)) {
            listing.start(Collections.emptyList(), files);
            return;
        }
        FolderListing.fetch(context, hostManager, dir, Files.Media.VIDEO, sort, previews, handler,
                            new FolderListing.Result() {
            @Override
            public void onListed(List<FileLocation> tagged) {
                listing.start(tagged, files);
            }

            @Override
            public void onError(int errorCode, String description) {
                // Kodi forgets a tag once nothing has it, the files are still there then
                if (errorCode == ApiException.API_ERROR && !files.isEmpty()) {
                    listing.start(Collections.emptyList(), files);
                } else {
                    result.onError(errorCode, description);
                }
            }
        });
    }

    private void start(List<FileLocation> tagged, List<String> files) {
        items.addAll(tagged);
        for (FileLocation f : tagged) listed.add(f.file);
        List<String> left = new ArrayList<>();
        for (String file : files) {
            // Tagged by now, so no need to remember it here
            if (listed.contains(file)) PlaylistFiles.remove(context, file, playlist);
            else left.add(file);
        }
        folders.addAll(PlaylistFiles.byFolder(left).entrySet());
        next();
    }

    private void next() {
        Map.Entry<String, List<String>> e = folders.poll();
        if (e == null) {
            result.onListed(items);
            return;
        }
        FileLocation folder = new FileLocation(e.getKey(), e.getKey(), true, null, false);
        if (e.getValue().size() >= WHOLE_FOLDER_FROM) {
            listFolder(folder, e.getValue());
        } else {
            askForEach(folder, new ArrayDeque<>(e.getValue()), new ArrayList<>());
        }
    }

    private void listFolder(final FileLocation folder, final List<String> files) {
        FolderListing.fetch(context, hostManager, folder, Files.Media.VIDEO, null, previews, handler,
                            new FolderListing.Result() {
            @Override
            public void onListed(List<FileLocation> there) {
                Map<String, FileLocation> byPath = new HashMap<>();
                for (FileLocation f : there) byPath.put(f.file, f);
                Collection<String> notSeen = new ArrayList<>();
                for (String file : files) {
                    FileLocation f = byPath.get(file);
                    if (f != null) add(f); else notSeen.add(file);
                }
                askForEach(folder, new ArrayDeque<>(notSeen), new ArrayList<>());
            }

            @Override
            public void onError(int errorCode, String description) {
                if (errorCode != ApiException.API_ERROR) {
                    result.onError(errorCode, description);
                    return;
                }
                for (String file : files) addMissing(folder, file);
                next();
            }
        });
    }

    private void askForEach(final FileLocation folder, final ArrayDeque<String> files, final List<FileLocation> found) {
        final String file = files.poll();
        if (file == null) {
            if (Settings.PREVIEWS_OWN.equals(previews) && !found.isEmpty() && !FolderListing.isVirtualFolder(folder.file)) {
                FolderListing.addOwnPictures(hostManager, folder, found, handler, this::next);
            } else {
                next();
            }
            return;
        }
        new GenericApiMethod("Files.GetFileDetails").param("file", file).param("media", Files.Media.VIDEO)
                .params("properties", FolderListing.properties(Files.Media.VIDEO, previews, file))
                .execute(hostManager.getConnection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode answer) {
                        JsonNode details = answer.path("filedetails");
                        if (details.path("filetype").isTextual()) {
                            FileLocation f = FileLocation.newInstanceFromItemFile(
                                    context, new ListType.ItemFile(details), folder, Files.Media.VIDEO, previews);
                            found.add(f);
                            add(f);
                        } else {
                            addMissing(folder, file);
                        }
                        askForEach(folder, files, found);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        if (errorCode != ApiException.API_ERROR) {
                            result.onError(errorCode, description);
                            return;
                        }
                        addMissing(folder, file);
                        askForEach(folder, files, found);
                    }
                }, handler);
    }

    private void add(final FileLocation f) {
        items.add(f);
        // In Kodi's library by now: the playlist's tag then, so that it's on it in Kodi and on other phones too
        if (TagPlaylists.supports(f.libraryType) && f.libraryId > 0) {
            TagPlaylists.addTo(context, f.libraryType, f.libraryId, Collections.singletonList(playlist), (r, error) -> {
                if (error == null) PlaylistFiles.remove(context, f.file, playlist);
            });
        }
    }

    private void addMissing(FileLocation folder, String file) {
        FileLocation f = new FileLocation(MediaFileListFragment.getFilenameFromPath(file), file, false, folder, false,
                                          context.getString(R.string.playlist_file_missing), null, null);
        f.missing = true;
        items.add(f);
    }
}
