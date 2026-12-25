/*
 * Copyright 2015 DanhDroid. All rights reserved.
 * Copyright 2019 Upabjojr. All rights reserved.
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
package org.xbmc.kore.ui.sections.localfile;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;


import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.method.Player;
import org.xbmc.kore.jsonrpc.method.Playlist;
import org.xbmc.kore.jsonrpc.type.PlayerType;
import org.xbmc.kore.jsonrpc.type.PlaylistType;
import org.xbmc.kore.ui.AbstractListFragment;
import org.xbmc.kore.ui.BaseMediaActivity;
import org.xbmc.kore.ui.OnBackPressedListener;
import org.xbmc.kore.utils.CharacterDrawable;
import org.xbmc.kore.utils.LogUtils;
import org.xbmc.kore.utils.UIUtils;
import org.xbmc.kore.ui.generic.PlayConfirm;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Files on the phone, to play on Kodi.
 *
 * The phone's storage is reached through folders the user adds with the system's folder picker, so the app needs no
 * storage permission. The top level lists those folders, plus entries to add one and to pick single files (the
 * folder picker can't add the Download folder itself, for example).
 */
public class LocalMediaFileListFragment extends AbstractListFragment implements OnBackPressedListener {
    private static final String TAG = LogUtils.makeLogTag(LocalMediaFileListFragment.class);

    private static final String DIR_STACK = "dirStack";
    private static final String[] PLAYABLE_TYPES = {"video/*", "audio/*", "image/*"};
    private static final String[] CHILD_COLUMNS = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
    };

    private HttpApp http_app = null;
    private HostManager hostManager;
    /**
     * Handler on which to post RPC callbacks
     */
    private final Handler callbackHandler = new Handler(Looper.getMainLooper());

    /** Folders entered, from an added folder down; empty on the top level */
    private ArrayList<LocalFileLocation> dirStack = new ArrayList<>();

    /** Lists folders off the main thread; only the latest listing is shown */
    private final ExecutorService lister = Executors.newSingleThreadExecutor();
    private int listing = 0;

    private final ActivityResultLauncher<Uri> addFolderLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), this::onFolderPicked);
    private final ActivityResultLauncher<String[]> pickFilesLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), this::onFilesPicked);

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        if (context instanceof BaseMediaActivity)
            ((BaseMediaActivity) context).setBackPressedListener(this);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        hostManager = HostManager.getInstance(requireContext());

        try {
            http_app = HttpApp.getInstance(getContext(), 8080);
        } catch (IOException ioe) {
            Toast.makeText(requireContext(), getString(R.string.error_starting_http_server), Toast.LENGTH_LONG)
                 .show();
        }

        if (savedInstanceState != null) {
            ArrayList<LocalFileLocation> saved = savedInstanceState.getParcelableArrayList(DIR_STACK);
            if (saved != null) dirStack = saved;
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        show();
    }

    @Override
    public void onDestroy() {
        lister.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putParcelableArrayList(DIR_STACK, dirStack);
    }

    @Override
    public void onRefresh() {
        show();
        hideRefreshAnimation();
    }

    @Override
    public boolean onBackPressed() {
        return navigateToParentDir();
    }

    @Override
    protected void onListItemClicked(View view, int position) {
        LocalFileLocation selection = ((MediaPictureListAdapter) getAdapter()).getItem(position);
        if (selection != null) handleFileSelect(selection);
    }

    @Override
    protected MediaPictureListAdapter createAdapter() {
        return new MediaPictureListAdapter(requireContext(), R.layout.item_file);
    }

    @Override
    protected String getEmptyResultsTitle() { return null; }

    /**
     * Override parent Connection Status callbacks, so that they don't disable the SwipeRefreshLayout and the list.
     * This fragment doesn't need a Kodi connection to show results
     */
    @Override
    public void onConnectionStatusError(int errorCode, String description) {}

    @Override
    public void onConnectionStatusSuccess() {}

    @Override
    public void onConnectionStatusNoResultsYet() {}

    void handleFileSelect(LocalFileLocation f) {
        switch (f.kind) {
            case LocalFileLocation.PARENT:
                navigateToParentDir();
                break;
            case LocalFileLocation.ADDED_FOLDER:
                Uri tree = Uri.parse(f.fullPath);
                Uri top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
                dirStack.add(new LocalFileLocation(LocalFileLocation.DOCUMENT, f.fileName, top.toString(), true,
                                                   DocumentsContract.Document.MIME_TYPE_DIR, null, null));
                show();
                break;
            case LocalFileLocation.ADD_FOLDER:
                addFolderLauncher.launch(null);
                break;
            case LocalFileLocation.PICK_FILES:
                pickFilesLauncher.launch(PLAYABLE_TYPES);
                break;
            default:
                if (f.isDirectory) {
                    dirStack.add(f);
                    show();
                } else {
                    PlayConfirm.thenPlay(requireContext(), f.fileName, () -> playMediaFile(f, null));
                }
        }
    }

    /**
     * Tries to navigate to the parent directory, returning whether it is possible
     * @return Whether it is possible to navigate
     */
    public boolean navigateToParentDir() {
        if (dirStack.isEmpty()) return false;
        dirStack.remove(dirStack.size() - 1);
        show();
        return true;
    }

    /** Lists the folder on top of the stack, or the top level */
    private void show() {
        final int thisListing = ++listing;
        final Context context = requireContext().getApplicationContext();
        final LocalFileLocation dir = dirStack.isEmpty() ? null : dirStack.get(dirStack.size() - 1);
        final String addFolder = getString(R.string.local_files_add_folder),
                addFolderDetails = getString(R.string.local_files_add_folder_details),
                pickFiles = getString(R.string.local_files_pick_files),
                pickFilesDetails = getString(R.string.local_files_pick_files_details);
        lister.execute(() -> {
            List<LocalFileLocation> items = null;
            try {
                if (dir == null) {
                    items = topLevel(context);
                    items.add(new LocalFileLocation(LocalFileLocation.ADD_FOLDER, addFolder, null, false, null,
                                                    addFolderDetails, null));
                    items.add(new LocalFileLocation(LocalFileLocation.PICK_FILES, pickFiles, null, false, null,
                                                    pickFilesDetails, null));
                } else {
                    items = children(context, Uri.parse(dir.fullPath));
                    items.add(0, new LocalFileLocation(LocalFileLocation.PARENT, "..", null, true, null, null, null));
                }
            } catch (Exception e) {
                LogUtils.LOGW(TAG, "Couldn't list " + (dir == null ? "the added folders" : dir.fullPath) + ": " + e);
            }
            final List<LocalFileLocation> result = items;
            callbackHandler.post(() -> {
                if (thisListing != listing || !isAdded() || binding == null) return;
                if (result == null) {
                    ((MediaPictureListAdapter) getAdapter()).setFilelistItems(new ArrayList<>());
                    showStatusMessage(null, getString(R.string.local_files_cant_open));
                } else {
                    ((MediaPictureListAdapter) getAdapter()).setFilelistItems(result);
                }
            });
        });
    }

    /** The added folders, by name */
    private static List<LocalFileLocation> topLevel(Context context) {
        List<LocalFileLocation> items = new ArrayList<>();
        for (Uri tree : addedFolders(context)) {
            String treeId = DocumentsContract.getTreeDocumentId(tree);
            String name = displayName(context, DocumentsContract.buildDocumentUriUsingTree(tree, treeId));
            if (TextUtils.isEmpty(name)) name = lastPart(treeId);
            if (TextUtils.isEmpty(name)) name = treeId;
            String where = folderPath(treeId);
            items.add(new LocalFileLocation(LocalFileLocation.ADDED_FOLDER, name, tree.toString(), true,
                                            DocumentsContract.Document.MIME_TYPE_DIR,
                                            name.equals(where) ? null : where, null));
        }
        Collections.sort(items, (a, b) -> a.fileName.compareToIgnoreCase(b.fileName));
        return items;
    }

    /** What's in a folder: folders first, then files, each by name */
    private static List<LocalFileLocation> children(Context context, Uri dir) {
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(dir, DocumentsContract.getDocumentId(dir));
        List<LocalFileLocation> folders = new ArrayList<>(), files = new ArrayList<>();
        try (Cursor c = context.getContentResolver().query(childrenUri, CHILD_COLUMNS, null, null, null)) {
            if (c == null) throw new IllegalStateException("No cursor for " + childrenUri);
            while (c.moveToNext()) {
                String id = c.getString(0), name = c.getString(1), mime = c.getString(2);
                if (id == null || name == null) continue;
                boolean isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                String uri = DocumentsContract.buildDocumentUriUsingTree(dir, id).toString();
                String size = (isDir || c.isNull(3)) ? null : Formatter.formatShortFileSize(context, c.getLong(3));
                (isDir ? folders : files).add(new LocalFileLocation(LocalFileLocation.DOCUMENT, name, uri, isDir,
                                                                    mime, null, size));
            }
        }
        Collections.sort(folders, (a, b) -> a.fileName.compareToIgnoreCase(b.fileName));
        Collections.sort(files, (a, b) -> a.fileName.compareToIgnoreCase(b.fileName));
        folders.addAll(files);
        return folders;
    }

    private static String displayName(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                                                          null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception e) {
            LogUtils.LOGW(TAG, "No name for " + uri + ": " + e);
        }
        return null;
    }

    /** "primary:DCIM/Camera" -> "DCIM/Camera", other volumes keep their name: "1A2B-3C4D: Music" */
    private static String folderPath(String treeId) {
        int colon = treeId.indexOf(':');
        if (colon < 0) return treeId;
        String volume = treeId.substring(0, colon), path = treeId.substring(colon + 1);
        return "primary".equals(volume) ? path : volume + ": " + path;
    }

    private static String lastPart(String treeId) {
        String path = treeId.substring(treeId.indexOf(':') + 1);
        int slash = path.lastIndexOf('/');
        return (slash >= 0) ? path.substring(slash + 1) : path;
    }

    /** The folders the user added, in the order they were added */
    static List<Uri> addedFolders(Context context) {
        String saved = PreferenceManager.getDefaultSharedPreferences(context)
                                        .getString(Settings.KEY_PREF_LOCAL_FOLDERS, "");
        List<Uri> folders = new ArrayList<>();
        for (String line : saved.split("\n")) {
            if (!line.trim().isEmpty()) folders.add(Uri.parse(line.trim()));
        }
        return folders;
    }

    private static void saveFolders(Context context, List<Uri> folders) {
        StringBuilder sb = new StringBuilder();
        for (Uri folder : folders) sb.append(folder.toString()).append('\n');
        SharedPreferences.Editor editor = PreferenceManager.getDefaultSharedPreferences(context).edit();
        if (folders.isEmpty()) editor.remove(Settings.KEY_PREF_LOCAL_FOLDERS);
        else editor.putString(Settings.KEY_PREF_LOCAL_FOLDERS, sb.toString());
        editor.apply();
    }

    private void onFolderPicked(@Nullable Uri tree) {
        if (tree == null || !isAdded()) return;
        Context context = requireContext();
        try {
            context.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            LogUtils.LOGW(TAG, "No lasting access to " + tree + ": " + e);
            Toast.makeText(context, R.string.local_files_cant_add, Toast.LENGTH_LONG).show();
            return;
        }
        List<Uri> folders = addedFolders(context);
        if (!folders.contains(tree)) {
            folders.add(tree);
            saveFolders(context, folders);
        }
        dirStack.clear();
        show();
    }

    private void removeFolder(LocalFileLocation folder) {
        Context context = requireContext();
        Uri tree = Uri.parse(folder.fullPath);
        List<Uri> folders = addedFolders(context);
        folders.remove(tree);
        saveFolders(context, folders);
        try {
            context.getContentResolver().releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            // Already gone
            LogUtils.LOGD(TAG, "Access to " + tree + " was already gone: " + e);
        }
        show();
    }

    /** Files picked one by one: the first one plays, the others are queued after it */
    private void onFilesPicked(List<Uri> uris) {
        if (uris == null || uris.isEmpty() || !isAdded()) return;
        ContentResolver resolver = requireContext().getContentResolver();
        ArrayList<LocalFileLocation> picked = new ArrayList<>(uris.size());
        for (Uri uri : uris) {
            String name = displayName(requireContext(), uri);
            if (TextUtils.isEmpty(name)) name = uri.getLastPathSegment();
            picked.add(new LocalFileLocation(LocalFileLocation.DOCUMENT, name, uri.toString(), false,
                                             resolver.getType(uri), null, null));
        }
        LocalFileLocation first = picked.remove(0);
        playMediaFile(first, picked.isEmpty() ? null : picked);
    }

    /**
     * Starts playing the given media file
     * @param localFileLocation LocalFileLocation to start playing
     */
    private void playMediaFile(final LocalFileLocation localFileLocation, ArrayList<LocalFileLocation> queuedFiles) {
        if (http_app == null) return;

        http_app.addUri(Uri.parse(localFileLocation.fullPath));
        String url = http_app.getLinkToFile();

        PlaylistType.Item item = new PlaylistType.Item();
        item.file = url;
        Player.Open action = new Player.Open(item);
        action.execute(hostManager.getConnection(), new ApiCallback<String>() {
            @Override
            public void onSuccess(String result) {
                if (queuedFiles == null) return;
                // Queue the rest
                for (LocalFileLocation fl : queuedFiles) {
                    queueMediaFile(fl);
                }
            }

            @Override
            public void onError(int errorCode, String description) {
                if (!isResumed()) return;
                UIUtils.showSnackbar(getView(), String.format(getString(R.string.error_play_local_file), description));
            }
        }, callbackHandler);
    }

    /**
     * Queues the given media file on the active playlist, and starts it if nothing is playing
     * @param localFileLocation LocalFileLocation to queue
     */
    private void queueMediaFile(final LocalFileLocation localFileLocation) {
        if (http_app == null) return;

        http_app.addUri(Uri.parse(localFileLocation.fullPath));
        String url = http_app.getLinkToFile();

        final HostConnection connection = hostManager.getConnection();
        PlaylistType.Item item = new PlaylistType.Item();
        item.file = url;
        Playlist.Add action = new Playlist.Add(localFileLocation.getPlaylistTypeId(), item);
        action.execute(connection, new ApiCallback<String>() {
            @Override
            public void onSuccess(String result) {
                startPlaylistIfNoActivePlayers(connection, localFileLocation.getPlaylistTypeId(), callbackHandler);
            }

            @Override
            public void onError(int errorCode, String description) {
                if (!isResumed()) return;
                UIUtils.showSnackbar(getView(), String.format(getString(R.string.error_queue_media_file), description));
            }
        }, callbackHandler);
    }

    /**
     * Starts a playlist if no active players are playing
     * @param connection Host connection
     * @param playlistId PlaylistId to start
     * @param callbackHandler Handler on which to post method callbacks
     */
    private void startPlaylistIfNoActivePlayers(final HostConnection connection,
                                                final int playlistId,
                                                final Handler callbackHandler) {
        Player.GetActivePlayers action = new Player.GetActivePlayers();
        action.execute(connection, new ApiCallback<ArrayList<PlayerType.GetActivePlayersReturnType>>() {
            @Override
            public void onSuccess(ArrayList<PlayerType.GetActivePlayersReturnType> result ) {
                // find out if any player is running. If it is not, start one
                if (result.isEmpty()) {
                    Player.Open action = new Player.Open(Player.Open.TYPE_PLAYLIST, playlistId);
                    action.execute(connection, new ApiCallback<String>() {
                        @Override
                        public void onSuccess(String result) { }

                        @Override
                        public void onError(int errorCode, String description) {
                            if (!isResumed()) return;
                            UIUtils.showSnackbar(getView(), String.format(getString(R.string.error_play_media_file), description));
                        }
                    }, callbackHandler);
                }
            }

            @Override
            public void onError(int errorCode, String description) {
                if (!isResumed()) return;
                UIUtils.showSnackbar(getView(), String.format(getString(R.string.error_get_active_player), description));
            }
        }, callbackHandler);

    }

    private class MediaPictureListAdapter extends RecyclerView.Adapter<ViewHolder> {

        Context ctx;
        int resource;
        List<LocalFileLocation> fileLocationItems;

        int artWidth;
        int artHeight;

        private final View.OnClickListener itemMenuClickListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final int position = (Integer)v.getTag();
                if (fileLocationItems == null || position >= fileLocationItems.size()) return;
                final LocalFileLocation loc = fileLocationItems.get(position);
                if (loc.kind == LocalFileLocation.ADDED_FOLDER) {
                    final PopupMenu popupMenu = new PopupMenu(getActivity(), v);
                    popupMenu.getMenuInflater().inflate(R.menu.local_folder_item, popupMenu.getMenu());
                    popupMenu.setOnMenuItemClickListener(item -> {
                        if (item.getItemId() == R.id.action_remove_folder) {
                            removeFolder(loc);
                            return true;
                        }
                        return false;
                    });
                    popupMenu.show();
                } else if (loc.isFile()) {
                    final PopupMenu popupMenu = new PopupMenu(getActivity(), v);
                    popupMenu.getMenuInflater().inflate(R.menu.local_file_list_item, popupMenu.getMenu());
                    popupMenu.setOnMenuItemClickListener(item -> {
                        int itemId = item.getItemId();
                        if (itemId == R.id.action_queue_item) {
                            queueMediaFile(loc);
                            return true;
                        } else if (itemId == R.id.action_play_item) {
                            playMediaFile(loc, null);
                            return true;
                        } else if (itemId == R.id.action_play_from_this_item) {
                            ArrayList<LocalFileLocation> queuedFiles = new ArrayList<>(fileLocationItems.size());
                            LocalFileLocation fl;
                            for (int i = position + 1; i < fileLocationItems.size(); i++) {
                                fl = fileLocationItems.get(i);
                                if (fl.isFile()) queuedFiles.add(fl);
                            }
                            // start playing the selected one, then queue the rest
                            playMediaFile(loc, queuedFiles);
                            return true;
                        }
                        return false;
                    });
                    popupMenu.show();
                }
            }
        };

        MediaPictureListAdapter(Context context, int resource) {
            super();
            this.ctx = context;
            this.resource = resource;
            this.fileLocationItems = null;

            // Get the art dimensions
            Resources resources = context.getResources();
            artWidth = (int)(resources.getDimension(R.dimen.filelist_art_width) / UIUtils.IMAGE_RESIZE_FACTOR);
            artHeight = (int)(resources.getDimension(R.dimen.filelist_art_heigth) / UIUtils.IMAGE_RESIZE_FACTOR);
        }

        /**
         * Manually set the items on the adapter
         * Calls notifyDataSetChanged()
         *
         * @param items list of files/directories
         */
        public void setFilelistItems(List<LocalFileLocation> items) {
            this.fileLocationItems = items;
            notifyDataSetChanged();
        }

        public LocalFileLocation getItem(int position) {
            if (fileLocationItems == null || position < 0 || position >= fileLocationItems.size()) {
                return null;
            } else {
                return fileLocationItems.get(position);
            }
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(ctx)
                                        .inflate(resource, parent, false);
            return new ViewHolder(view, getContext(), artWidth, artHeight, itemMenuClickListener);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            LocalFileLocation fileLocation = this.getItem(position);
            if (fileLocation != null) holder.bindView(fileLocation, position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public int getItemCount() {
            if (fileLocationItems == null) {
                return 0;
            } else {
                return fileLocationItems.size();
            }
        }
    }

    /**
     * View holder pattern
     */
    private static class ViewHolder extends RecyclerView.ViewHolder {
        ImageView art;
        TextView title;
        TextView details;
        TextView sizeDuration;
        ImageView contextMenu;
        int artWidth;
        int artHeight;
        Context context;

        ViewHolder(View itemView, Context context, int artWidth, int artHeight,
                   View.OnClickListener itemMenuClickListener) {
            super(itemView);
            this.context = context;
            this.artWidth = artWidth;
            this.artHeight = artHeight;
            art = itemView.findViewById(R.id.art);
            title = itemView.findViewById(R.id.title);
            details = itemView.findViewById(R.id.details);
            contextMenu = itemView.findViewById(R.id.list_context_menu);
            sizeDuration = itemView.findViewById(R.id.other_info);
            contextMenu.setOnClickListener(itemMenuClickListener);
        }

        public void bindView(LocalFileLocation fileLocation, int position) {
            title.setText(fileLocation.fileName);
            setViewText(details, fileLocation.details);
            setViewText(sizeDuration, fileLocation.sizeDuration);

            CharacterDrawable avatarDrawable = UIUtils.getCharacterAvatar(context, fileLocation.fileName);
            HostManager.getLocalPicasso(context).cancelRequest(art);
            String mimeType = fileLocation.getMimeType();
            if (fileLocation.isFile() && mimeType != null && mimeType.startsWith("image/")) {
                HostManager.getLocalPicasso(context)
                       .load(Uri.parse(fileLocation.fullPath))
                       .placeholder(avatarDrawable)
                       .resize(artWidth, artHeight)
                       .centerCrop()
                       .into(art);
            } else {
                art.setImageDrawable(avatarDrawable);
            }

            // For the popup menu
            if (fileLocation.isFile() || fileLocation.kind == LocalFileLocation.ADDED_FOLDER) {
                contextMenu.setVisibility(View.VISIBLE);
                contextMenu.setTag(position);
            } else {
                contextMenu.setVisibility(View.GONE);
            }
        }

        private void setViewText(TextView v, String text) {
            v.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
            if (v.getVisibility() == View.VISIBLE)
                v.setText(UIUtils.applyMarkup(context, text));
        }
    }
}
