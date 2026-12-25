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
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.jsonrpc.type.ItemType;
import org.xbmc.kore.ui.sections.file.MediaFileListFragment.FileLocation;
import org.xbmc.kore.utils.ArtLoader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * "Copy from another file": browses Kodi's folders, starting in the current one, showing each file and folder with
 * the picture it has in lists, and hands over the picked one's picture. A tap on a file picks it; a folder opens,
 * and its button picks its picture.
 */
final class CopyPictureBrowser {
    private CopyPictureBrowser() { }

    interface Callback {
        /**
         * @param from The file or folder it's from
         * @param picture The picture's URL, as FolderArt keeps it (a Kodi image URL or a file:// on the phone)
         */
        void onPicked(String from, String picture);
    }

    /**
     * @param start The folder to start in, null for the sources
     * @param mediaType Files tab media type (video / music)
     * @param exclude A file or folder not to offer (the one getting the picture), or null
     */
    static void browse(Context context, @Nullable FileLocation start, String mediaType, @Nullable String exclude,
                       Callback callback) {
        HostManager hostManager = HostManager.getInstance(context);
        if (hostManager.getHostInfo() == null) return;
        new Browser(context, hostManager, mediaType, exclude, callback).open(start);
    }

    private static final class Entry {
        @Nullable final FileLocation location;  // null: ".."
        @Nullable final String picture;          // null: none (a folder without one, "..")

        Entry(@Nullable FileLocation location, @Nullable String picture) {
            this.location = location;
            this.picture = picture;
        }
    }

    private static final class Browser {
        final Context context;
        final HostManager hostManager;
        final int hostId;
        final String mediaType;
        @Nullable final String exclude;
        final Callback callback;
        final Handler handler = new Handler(Looper.getMainLooper());
        final Adapter adapter;
        AlertDialog dialog;
        final TextView pathView, emptyView;
        final ProgressBar progress;
        @Nullable FileLocation current;
        int request;

        Browser(Context context, HostManager hostManager, String mediaType, @Nullable String exclude,
                Callback callback) {
            this.context = context;
            this.hostManager = hostManager;
            this.hostId = hostManager.getHostInfo().getId();
            this.mediaType = mediaType;
            this.exclude = exclude;
            this.callback = callback;
            adapter = new Adapter(context, hostManager, this::pick);

            LinearLayout root = new LinearLayout(context);
            root.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(context, 20);
            pathView = new TextView(context);
            pathView.setPadding(pad, dp(context, 4), pad, dp(context, 4));
            pathView.setSingleLine(true);
            pathView.setEllipsize(TextUtils.TruncateAt.START);
            root.addView(pathView);
            progress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
            progress.setIndeterminate(true);
            root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                                 ViewGroup.LayoutParams.WRAP_CONTENT));
            emptyView = new TextView(context);
            emptyView.setPadding(pad, dp(context, 12), pad, dp(context, 12));
            emptyView.setText(R.string.copy_picture_none);
            emptyView.setVisibility(View.GONE);
            root.addView(emptyView);
            ListView list = new ListView(context);
            list.setAdapter(adapter);
            root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            list.setOnItemClickListener((parent, view, position, id) -> {
                Entry e = adapter.getItem(position);
                if (e == null) return;
                if (e.location == null) {
                    open(current != null ? current.parentDirectory : null);
                } else if (e.location.isDirectory) {
                    open(e.location);
                } else {
                    pick(e);
                }
            });

            dialog = new MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.copy_picture_title)
                    .setView(root)
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();
            dialog.show();
        }

        void pick(Entry e) {
            if (e.location == null || e.picture == null) return;
            dialog.dismiss();
            callback.onPicked(e.location.file, e.picture);
        }

        void open(@Nullable final FileLocation dir) {
            final int myRequest = ++request;
            progress.setVisibility(View.VISIBLE);
            emptyView.setVisibility(View.GONE);
            if (dir == null || dir.file == null) {
                openSources(myRequest);
                return;
            }
            final String previews = Settings.getFilePreviews(context);
            final String key = FolderCache.key(hostId, mediaType, dir.file, previews);
            // A folder seen in Files is usually cached already: same pictures as there, right away
            FolderCache.get(context, key, dir, (cached, old) -> {
                if (myRequest != request) return;
                if (cached != null) {
                    show(dir, cached);
                    return;
                }
                FolderListing.fetch(context, hostManager, dir, mediaType, null, previews, handler,
                                    new FolderListing.Result() {
                    @Override
                    public void onListed(List<FileLocation> items) {
                        if (myRequest == request) show(dir, items);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        // Gone, or above a source's top folder: back to the sources
                        if (myRequest == request) openSources(myRequest);
                    }
                });
            });
        }

        void openSources(final int myRequest) {
            new Files.GetSources(mediaType).execute(hostManager.getConnection(),
                                                    new ApiCallback<List<ItemType.Source>>() {
                @Override
                public void onSuccess(List<ItemType.Source> result) {
                    if (myRequest != request) return;
                    List<FileLocation> sources = new ArrayList<>();
                    for (ItemType.Source s : result) {
                        if (s.file != null && !s.file.startsWith("addons://")) {
                            sources.add(new FileLocation(s.label, s.file, true, null, false));
                        }
                    }
                    show(null, sources);
                }

                @Override
                public void onError(int errorCode, String description) {
                    if (myRequest != request) return;
                    show(null, Collections.emptyList());
                }
            }, handler);
        }

        void show(@Nullable FileLocation dir, List<FileLocation> items) {
            current = dir;
            progress.setVisibility(View.GONE);
            pathView.setText(dir != null ? dir.file : context.getString(R.string.image_sources));
            List<Entry> folders = new ArrayList<>(), files = new ArrayList<>();
            for (FileLocation item : items) {
                if (item.file == null || "..".equals(item.title)) continue;
                // What the list shows for it: a picture picked in Kinopilot wins
                String picture = FolderArt.get(context, hostId, item.file);
                if (TextUtils.isEmpty(picture)) picture = item.artUrl;
                if (TextUtils.isEmpty(picture) || samePath(item.file, exclude)) picture = null;
                if (item.isDirectory) {
                    // Listed even without a picture (or when it's the one getting it): it can be opened
                    folders.add(new Entry(item, picture));
                } else if (picture != null) {
                    files.add(new Entry(item, picture));
                }
            }
            Collections.sort(folders, (a, b) -> compare(a.location.title, b.location.title));
            Collections.sort(files, (a, b) -> compare(PreviewArt.lastSegment(a.location.file),
                                                      PreviewArt.lastSegment(b.location.file)));
            adapter.clear();
            if (dir != null) adapter.add(new Entry(null, null));
            // Files first: they're what's wanted, usually right here
            adapter.addAll(files);
            adapter.addAll(folders);
            boolean anyPicture = !files.isEmpty();
            for (Entry e : folders) if (e.picture != null) anyPicture = true;
            emptyView.setVisibility(dir != null && !anyPicture ? View.VISIBLE : View.GONE);
        }

        private static boolean samePath(String a, @Nullable String b) {
            if (b == null) return false;
            return trimSlash(a).equals(trimSlash(b));
        }

        private static String trimSlash(String p) {
            return p.endsWith("/") || p.endsWith("\\") ? p.substring(0, p.length() - 1) : p;
        }

        private static int compare(@Nullable String a, @Nullable String b) {
            return (a == null ? "" : a).toLowerCase(Locale.ROOT).compareTo((b == null ? "" : b).toLowerCase(Locale.ROOT));
        }
    }

    private interface OnPick {
        void pick(Entry e);
    }

    private static final class Adapter extends ArrayAdapter<Entry> {
        final HostManager hostManager;
        final OnPick onPick;

        Adapter(Context context, HostManager hostManager, OnPick onPick) {
            super(context, 0, new ArrayList<>());
            this.hostManager = hostManager;
            this.onPick = onPick;
        }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            Context context = getContext();
            LinearLayout row;
            FrameLayout frame;
            ImageView image, badge;
            TextView label, name;
            ImageButton use;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                frame = (FrameLayout) row.getChildAt(0);
                image = (ImageView) frame.getChildAt(0);
                badge = (ImageView) frame.getChildAt(1);
                LinearLayout texts = (LinearLayout) row.getChildAt(1);
                label = (TextView) texts.getChildAt(0);
                name = (TextView) texts.getChildAt(1);
                use = (ImageButton) row.getChildAt(2);
            } else {
                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int pad = dp(context, 20);
                row.setPadding(pad, dp(context, 6), pad, dp(context, 6));
                row.setMinimumHeight(dp(context, 56));

                frame = new FrameLayout(context);
                image = new ImageView(context);
                frame.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                                  ViewGroup.LayoutParams.MATCH_PARENT));
                // A folder's picture: a small folder sign in the corner, so it's not taken for a file
                badge = new ImageView(context);
                badge.setImageResource(R.drawable.ic_round_folder_24);
                badge.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
                android.graphics.drawable.GradientDrawable round = new android.graphics.drawable.GradientDrawable();
                round.setColor(0x99000000);
                round.setCornerRadius(dp(context, 4));
                badge.setBackground(round);
                int bp = dp(context, 2);
                badge.setPadding(bp, bp, bp, bp);
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(context, 20), dp(context, 20),
                                                                            Gravity.BOTTOM | Gravity.START);
                blp.setMargins(bp, bp, bp, bp);
                frame.addView(badge, blp);
                row.addView(frame, new LinearLayout.LayoutParams(dp(context, 112), dp(context, 63)));

                LinearLayout texts = new LinearLayout(context);
                texts.setOrientation(LinearLayout.VERTICAL);
                label = new TextView(context);
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                label.setMaxLines(2);
                label.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(label);
                name = new TextView(context);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                name.setTextColor(resolveColor(context, R.attr.colorOnSurfaceVariant));
                texts.addView(name);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMarginStart(dp(context, 16));
                row.addView(texts, lp);

                // Picks a folder's picture (a tap on the row opens the folder); not focusable, or the row
                // couldn't be tapped
                use = new ImageButton(context);
                use.setFocusable(false);
                use.setImageResource(R.drawable.ic_round_content_copy_24);
                use.setImageTintList(ColorStateList.valueOf(resolveColor(context, R.attr.colorOnSurfaceVariant)));
                use.setContentDescription(context.getString(R.string.copy_picture_use_folder));
                TypedValue ripple = new TypedValue();
                context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
                use.setBackgroundResource(ripple.resourceId);
                LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48));
                ulp.setMarginStart(dp(context, 4));
                row.addView(use, ulp);
            }
            final Entry e = getItem(position);
            if (e == null) return row;
            boolean folderPicture = e.location != null && e.location.isDirectory && e.picture != null;
            use.setVisibility(folderPicture ? View.VISIBLE : View.GONE);
            use.setOnClickListener(folderPicture ? v -> onPick.pick(e) : null);
            badge.setVisibility(folderPicture ? View.VISIBLE : View.GONE);
            hostManager.getPicasso().cancelRequest(image);
            ViewGroup.LayoutParams flp = frame.getLayoutParams();
            if (e.location == null || (e.location.isDirectory && e.picture == null)) {
                // "..", and folders without a picture: a small icon
                flp.width = dp(context, 48);
                flp.height = dp(context, 48);
                frame.setBackground(null);
                image.setScaleType(ImageView.ScaleType.CENTER);
                image.setImageResource(R.drawable.ic_round_folder_24);
                image.setImageTintList(ColorStateList.valueOf(resolveColor(context, R.attr.colorOnSurfaceVariant)));
                label.setText(e.location == null ? ".." : e.location.title);
                name.setVisibility(View.GONE);
            } else {
                flp.width = dp(context, 112);
                flp.height = dp(context, 63);
                frame.setBackgroundColor(resolveColor(context, R.attr.colorSurfaceVariant));
                image.setImageTintList(null);
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (ArtLoader.isLocal(e.picture)) {
                    ArtLoader.load(context, hostManager, e.picture, "", image, dp(context, 224), dp(context, 126));
                } else {
                    ArtLoader.loadKodiArt(context, image, e.picture, dp(context, 224));
                }
                label.setText(e.location.title);
                String fileName = PreviewArt.lastSegment(e.location.file);
                name.setText(fileName);
                name.setVisibility(fileName.equals(e.location.title) || e.location.isDirectory ? View.GONE :
                                   View.VISIBLE);
            }
            frame.setLayoutParams(flp);
            return row;
        }
    }

    private static int dp(Context context, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                                               context.getResources().getDisplayMetrics());
    }

    private static int resolveColor(Context context, int attr) {
        TypedValue tv = new TypedValue();
        if (!context.getTheme().resolveAttribute(attr, tv, true)) return 0xFF808080;
        return tv.resourceId != 0 ? context.getColor(tv.resourceId) : tv.data;
    }
}
