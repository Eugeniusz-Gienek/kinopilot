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
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.ui.generic.KodiImagePicker;
import org.xbmc.kore.ui.generic.LibraryEditor;
import org.xbmc.kore.ui.sections.file.MediaFileListFragment.FileLocation;
import org.xbmc.kore.utils.ArtLoader;
import org.xbmc.kore.utils.KodiImageUrl;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * "Picture in lists": which picture one file shows in Kore's lists, as an exception to the previews setting.
 * Offers, each with a preview: the setting's choice, a frame of the video (or the cover in a music file), the
 * pictures next to it made for it (thumb, poster, fanart...), Kodi's library artwork for it, or any other picture
 * on Kodi, or the one another file has. Nothing is downloaded or copied: the choice is kept as a Kodi picture
 * address. Any of the pictures can also be saved to the phone.
 */
public final class ListPictureChooser {
    private ListPictureChooser() { }

    private static final Handler handler = new Handler(Looper.getMainLooper());

    /** Back to the previews setting, a picture, another picture from Kodi's files, another file's picture */
    private static final int DEFAULT = 0, PICTURE = 1, OTHER = 2, COPY = 3;

    private static final class Option {
        final int kind;
        final String label;
        @Nullable final String url;
        @Nullable final String preview;

        Option(int kind, String label, @Nullable String url, @Nullable String preview) {
            this.kind = kind;
            this.label = label;
            this.url = url;
            this.preview = preview;
        }

        /** Whether there's a picture to see (and save) */
        boolean hasPicture() {
            return (kind == DEFAULT || kind == PICTURE) && preview != null && !preview.isEmpty();
        }
    }

    /**
     * @param file The file
     * @param folder The folder it's in, where "copy from another file" starts; null for the sources
     * @param defaultArt What the list shows for it without an exception (the previews setting's choice)
     * @param mediaType Files tab media type (video / music)
     * @param onChanged Called after the choice changed, to redraw the list
     */
    public static void show(final Context context, final String file, @Nullable final FileLocation folder,
                            @Nullable String defaultArt, String title, final String mediaType,
                            final Runnable onChanged) {
        final HostManager hostManager = HostManager.getInstance(context);
        if (hostManager.getHostInfo() == null) return;
        final int hostId = hostManager.getHostInfo().getId();
        final String current = FolderArt.get(context, hostId, file);
        final boolean music = Files.Media.MUSIC.equalsIgnoreCase(mediaType);

        final List<Option> options = new ArrayList<>();
        options.add(new Option(DEFAULT, context.getString(R.string.list_picture_default), null, defaultArt));
        String frame = KodiImageUrl.fromFile(file, music ? KodiImageUrl.TYPE_MUSIC : KodiImageUrl.TYPE_VIDEO);
        if (frame != null) {
            options.add(new Option(PICTURE,
                                   context.getString(music ? R.string.list_picture_cover : R.string.list_picture_frame),
                                   frame, frame));
        }
        final Adapter adapter = new Adapter(context, options, current, file);
        if (current != null && !current.equals(frame)) {
            // Picked earlier (from elsewhere on Kodi, or from the phone): keep it on the list, so it can be seen
            // and saved
            adapter.add(new Option(PICTURE, context.getString(ArtLoader.isLocal(current) ? R.string.image_from_phone :
                                                              R.string.list_picture_picked), current, current));
        }
        adapter.add(new Option(OTHER, context.getString(R.string.list_picture_other), null, null));
        adapter.add(new Option(COPY, context.getString(R.string.list_picture_copy), null, null));

        final AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.list_picture_title, title))
                .setAdapter(adapter, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.getListView().setOnItemClickListener((parent, view, position, id) -> {
            Option o = adapter.getItem(position);
            if (o == null) return;
            dialog.dismiss();
            if (o.kind == DEFAULT) {
                if (current != null) FolderArt.remove(context, hostId, file);
            } else if (o.kind == OTHER) {
                KodiImagePicker.browse(context, parentOf(file), image -> {
                    FolderArt.setKodiImage(context.getApplicationContext(), hostId, file, image);
                    toLibrary(context, file, KodiImageUrl.fromFile(image, KodiImageUrl.TYPE_PICTURE), mediaType);
                    onChanged.run();
                });
                return;
            } else if (o.kind == COPY) {
                CopyPictureBrowser.browse(context, folder, mediaType, file, (from, picture) -> {
                    FolderArt.setUrl(context.getApplicationContext(), hostId, file, picture);
                    toLibrary(context, file, picture, mediaType);
                    onChanged.run();
                });
                return;
            } else if (o.url != null) {
                FolderArt.setUrl(context, hostId, file, o.url);
                toLibrary(context, file, o.url, mediaType);
            }
            onChanged.run();
        });
        dialog.show();

        // The pictures next to the file that were made for it
        final String folderPath = parentOf(file);
        if (folderPath != null) {
            new GenericApiMethod("Files.GetDirectory").param("directory", folderPath).param("media", Files.Media.PICTURES)
                    .params("properties", "file")
                    .execute(hostManager.getConnection(), new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode result) {
                            String base = baseOf(file);
                            List<String> own = new ArrayList<>();
                            for (JsonNode f : result.path("files")) {
                                String path = f.path("file").asText("");
                                if ("directory".equals(f.path("filetype").asText())) continue;
                                String name = PreviewArt.lastSegment(path).toLowerCase(Locale.ROOT);
                                if (name.startsWith(base + "-") || name.startsWith(base + ".")) own.add(path);
                            }
                            // thumb, landscape, poster first, as in the previews setting
                            java.util.Collections.sort(own, (a, b) -> rank(a, base) - rank(b, base));
                            for (String path : own) {
                                String url = KodiImageUrl.fromFile(path, KodiImageUrl.TYPE_PICTURE);
                                String label = PreviewArt.lastSegment(path).substring(Math.min(base.length(),
                                        PreviewArt.lastSegment(path).length())).replaceFirst("^[-.]", "");
                                adapter.addBeforeLast(new Option(PICTURE,
                                                                 context.getString(R.string.list_picture_file, label),
                                                                 url, url));
                            }
                        }

                        @Override
                        public void onError(int errorCode, String description) { }
                    }, handler);
        }

        // Kodi's library artwork for it
        new GenericApiMethod("Files.GetFileDetails").param("file", file).param("media", music ? Files.Media.MUSIC : Files.Media.VIDEO)
                .params("properties", "art")
                .execute(hostManager.getConnection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        JsonNode art = result.path("filedetails").path("art");
                        Iterator<String> types = art.fieldNames();
                        while (types.hasNext()) {
                            String type = types.next();
                            String url = art.path(type).asText("");
                            if (url.isEmpty() || adapter.hasUrl(url)) continue;
                            String label = type.contains(".") ? type : LibraryEditor.artLabel(context, type);
                            adapter.addBeforeLast(new Option(PICTURE,
                                                             context.getString(R.string.list_picture_library, label),
                                                             url, url));
                        }
                    }

                    @Override
                    public void onError(int errorCode, String description) { }
                }, handler);
    }

    /**
     * Also makes the pictures picked for files their thumbnails in Kodi's library, when the setting says so (see
     * LibraryEditor.setThumbs); pictures on the phone stay out, Kodi can't reach them
     * @param pictures File path -> picture
     */
    static void toLibrary(Context context, java.util.Map<String, String> pictures, String mediaType) {
        if (!org.xbmc.kore.Settings.listPicturesToLibrary(context)) return;
        java.util.Map<String, String> reachable = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, String> e : pictures.entrySet()) {
            if (!TextUtils.isEmpty(e.getValue()) && !ArtLoader.isLocal(e.getValue())) {
                reachable.put(e.getKey(), e.getValue());
            }
        }
        LibraryEditor.setThumbs(context, reachable, mediaType);
    }

    static void toLibrary(Context context, String file, @Nullable String picture, String mediaType) {
        java.util.Map<String, String> one = new java.util.LinkedHashMap<>();
        one.put(file, picture);
        toLibrary(context, one, mediaType);
    }

    /** The same picture for all of the files */
    static void toLibrary(Context context, List<String> files, @Nullable String picture, String mediaType) {
        java.util.Map<String, String> all = new java.util.LinkedHashMap<>();
        for (String file : files) all.put(file, picture);
        toLibrary(context, all, mediaType);
    }

    private static int rank(String path, String base) {
        String rest = PreviewArt.lastSegment(path).toLowerCase(Locale.ROOT).substring(base.length());
        for (int i = 0; i < PreviewArt.OWN_SUFFIXES.length; i++) {
            if (rest.equals(PreviewArt.OWN_SUFFIXES[i])) return i;
        }
        return PreviewArt.OWN_SUFFIXES.length;
    }

    private static String baseOf(String file) {
        return PreviewArt.withoutExtension(PreviewArt.lastSegment(file)).toLowerCase(Locale.ROOT);
    }

    @Nullable
    private static String parentOf(String path) {
        int cut = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return cut > 0 ? path.substring(0, cut + 1) : null;
    }

    private static final class Adapter extends ArrayAdapter<Option> {
        @Nullable private final String current;
        private final String file;

        Adapter(Context context, List<Option> options, @Nullable String current, String file) {
            super(context, 0, options);
            this.current = current;
            this.file = file;
        }

        boolean hasUrl(String url) {
            for (int i = 0; i < getCount(); i++) {
                Option o = getItem(i);
                if (o != null && url.equals(o.url)) return true;
            }
            return false;
        }

        /** Keeps "another picture" and "copy from another file" last */
        void addBeforeLast(Option option) {
            if (option.url != null && hasUrl(option.url)) return;
            int at = getCount();
            for (int i = 0; i < getCount(); i++) {
                Option o = getItem(i);
                if (o != null && (o.kind == OTHER || o.kind == COPY)) {
                    at = i;
                    break;
                }
            }
            insert(option, at);
        }

        private boolean isCurrent(Option o) {
            if (o.kind == DEFAULT) return current == null;
            return o.kind == PICTURE && o.url != null && o.url.equals(current);
        }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            Context context = getContext();
            LinearLayout row;
            ImageView image;
            TextView label, note;
            ImageButton save;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                image = (ImageView) ((FrameLayout) row.getChildAt(0)).getChildAt(0);
                LinearLayout texts = (LinearLayout) row.getChildAt(1);
                label = (TextView) texts.getChildAt(0);
                note = (TextView) texts.getChildAt(1);
                save = (ImageButton) row.getChildAt(2);
            } else {
                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                int pad = dp(context, 20);
                row.setPadding(pad, dp(context, 8), pad, dp(context, 8));

                FrameLayout frame = new FrameLayout(context);
                frame.setBackgroundColor(resolveColor(context, R.attr.colorSurfaceVariant));
                image = new ImageView(context);
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                frame.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                                  ViewGroup.LayoutParams.MATCH_PARENT));
                // Big enough to see what it is: 16:9, like a video
                row.addView(frame, new LinearLayout.LayoutParams(dp(context, 128), dp(context, 72)));

                LinearLayout texts = new LinearLayout(context);
                texts.setOrientation(LinearLayout.VERTICAL);
                label = new TextView(context);
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                label.setMaxLines(2);
                label.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(label);
                note = new TextView(context);
                note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                note.setTextColor(resolveColor(context, R.attr.colorPrimary));
                note.setText(R.string.list_picture_current);
                texts.addView(note);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMarginStart(dp(context, 16));
                row.addView(texts, lp);

                // Saves this picture to the phone; not focusable, or the row itself couldn't be tapped
                save = new ImageButton(context);
                save.setFocusable(false);
                save.setImageResource(R.drawable.ic_round_download_24);
                save.setImageTintList(android.content.res.ColorStateList.valueOf(
                        resolveColor(context, R.attr.colorOnSurfaceVariant)));
                save.setContentDescription(context.getString(R.string.save_to_phone));
                TypedValue ripple = new TypedValue();
                context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
                save.setBackgroundResource(ripple.resourceId);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48));
                slp.setMarginStart(dp(context, 4));
                row.addView(save, slp);
            }
            Option o = getItem(position);
            if (o == null) return row;
            label.setText(o.label);
            if (o.hasPicture()) {
                save.setVisibility(View.VISIBLE);
                final String picture = o.preview;
                save.setOnClickListener(v -> PictureSaver.save(context, picture, file));
            } else {
                // Keeps the texts lined up with the rows that have the button
                save.setVisibility(View.INVISIBLE);
                save.setOnClickListener(null);
            }
            note.setVisibility(isCurrent(o) ? View.VISIBLE : View.GONE);
            HostManager hostManager = HostManager.getInstance(context);
            hostManager.getPicasso().cancelRequest(image);
            if (o.preview != null && !o.preview.isEmpty()) {
                image.setImageTintList(null);
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (ArtLoader.isLocal(o.preview)) {
                    ArtLoader.load(context, hostManager, o.preview, "", image, dp(context, 256), dp(context, 144));
                } else {
                    ArtLoader.loadKodiArt(context, image, o.preview, dp(context, 256));
                }
            } else {
                image.setScaleType(ImageView.ScaleType.CENTER);
                image.setImageResource(o.kind == OTHER ? R.drawable.ic_round_folder_24 :
                                       o.kind == COPY ? R.drawable.ic_round_content_copy_24 :
                                       R.drawable.ic_round_image_24);
                image.setImageTintList(android.content.res.ColorStateList.valueOf(
                        resolveColor(context, R.attr.colorOnSurfaceVariant)));
            }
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
