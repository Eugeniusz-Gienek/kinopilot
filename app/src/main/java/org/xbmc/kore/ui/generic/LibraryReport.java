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
package org.xbmc.kore.ui.generic;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONObject;
import org.xbmc.kore.R;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.ui.sections.file.FolderArt;
import org.xbmc.kore.ui.sections.file.ListPictureChooser;
import org.xbmc.kore.ui.sections.file.MediaFileListFragment.FileLocation;
import org.xbmc.kore.utils.ArtLoader;
import org.xbmc.kore.utils.KodiImageUrl;
import org.xbmc.kore.utils.LibraryUpdater;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The files whose picture in lists Kodi's library doesn't have: not in the library, or Kodi refused it. Kept per
 * Kodi between runs: each run takes out the files it gave a picture and puts in the ones it couldn't, so the list
 * can be looked at (and fixed) later. A file whose picture was since removed, or is one from the phone, drops out.
 */
public final class LibraryReport {
    private LibraryReport() { }

    private static final String PREFS = "library_pictures_report";
    /** Not in the library, and Kodi reads no tags in it (its music library only takes tagged files) */
    static final String NO_TAGS = "#notags";
    /** Its picture is from the phone: Kodi can't reach it (not kept in the report, read from FolderArt) */
    private static final String PHONE = "#phone";

    private static boolean isRefusal(String error) {
        return !error.isEmpty() && !NO_TAGS.equals(error) && !PHONE.equals(error);
    }

    /** Told when the report changed (e.g. Settings, to show the new counts) */
    @Nullable private static Runnable listener;

    public static void setListener(@Nullable Runnable onChanged) {
        listener = onChanged;
    }

    private static void changed() {
        if (listener != null) listener.run();
    }

    /** File -> Kodi's error, or "" when it just isn't in the library */
    private static Map<String, String> load(Context context, int hostId) {
        Map<String, String> out = new TreeMap<>();
        String json = prefs(context).getString(String.valueOf(hostId), null);
        if (json == null) return out;
        try {
            JSONObject o = new JSONObject(json);
            Iterator<String> files = o.keys();
            while (files.hasNext()) {
                String file = files.next();
                out.put(file, o.optString(file, ""));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void save(Context context, int hostId, Map<String, String> report) {
        SharedPreferences.Editor edit = prefs(context).edit();
        if (report.isEmpty()) {
            edit.remove(String.valueOf(hostId));
        } else {
            try {
                JSONObject o = new JSONObject();
                for (Map.Entry<String, String> e : report.entrySet()) o.put(e.getKey(), e.getValue());
                edit.putString(String.valueOf(hostId), o.toString());
            } catch (Exception ignored) {
                return;
            }
        }
        edit.apply();
        changed();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * After a run: the files it tried come out, those it couldn't give a picture go back in
     * @param missed File -> Kodi's error, or "" when it isn't in the library
     */
    static void update(Context context, int hostId, Collection<String> tried, Map<String, String> missed) {
        Map<String, String> report = load(context, hostId);
        for (String file : tried) report.remove(file);
        report.putAll(missed);
        save(context, hostId, report);
    }

    /** The report as it stands: without files whose picture is gone (or is the phone's, Kodi can't have that) */
    private static Map<String, String> current(Context context, int hostId) {
        Map<String, String> report = load(context, hostId);
        Map<String, String> pictures = FolderArt.filePicturesOnKodi(context, hostId);
        boolean changed = report.keySet().retainAll(pictures.keySet());
        if (changed) save(context, hostId, report);
        return report;
    }

    /** {not in the library, refused, with a picture from the phone} for the current Kodi, null when nothing */
    @Nullable
    public static int[] counts(Context context) {
        HostManager hostManager = HostManager.getInstance(context);
        if (hostManager.getHostInfo() == null) return null;
        int hostId = hostManager.getHostInfo().getId();
        Map<String, String> report = current(context, hostId);
        int phone = FolderArt.filesWithPhonePictures(context, hostId).size();
        if (report.isEmpty() && phone == 0) return null;
        int refused = 0;
        for (String error : report.values()) if (isRefusal(error)) refused++;
        return new int[] {report.size() - refused, refused, phone};
    }

    /** Lists them: Kodi's refusals first, then the ones not in the library, with ways to fix them */
    public static void show(final Context context) {
        HostManager hostManager = HostManager.getInstance(context);
        if (hostManager.getHostInfo() == null) return;
        final int hostId = hostManager.getHostInfo().getId();
        final Map<String, String> report = current(context, hostId);
        List<String> phone = FolderArt.filesWithPhonePictures(context, hostId);
        if (report.isEmpty() && phone.isEmpty()) {
            Toast.makeText(context, R.string.library_report_empty, Toast.LENGTH_SHORT).show();
            changed();
            return;
        }
        List<Object> rows = new ArrayList<>();
        List<String> refused = new ArrayList<>(), missing = new ArrayList<>();
        for (Map.Entry<String, String> e : report.entrySet()) {
            (isRefusal(e.getValue()) ? refused : missing).add(e.getKey());
        }
        if (!refused.isEmpty()) {
            rows.add(context.getString(R.string.library_report_failed_header, refused.size()));
            rows.addAll(asFiles(refused, report));
        }
        if (!missing.isEmpty()) {
            rows.add(context.getString(R.string.library_report_missing_header, missing.size()));
            rows.addAll(asFiles(missing, report));
        }
        if (!phone.isEmpty()) {
            // Kodi can't have these until they get a picture it can reach (from its files, a frame, another file's)
            rows.add(context.getString(R.string.library_report_phone_header, phone.size()));
            for (String f : phone) rows.add(new FileRow(f, PHONE));
        }

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 24);
        TextView hint = new TextView(context);
        hint.setPadding(pad, dp(context, 4), pad, dp(context, 8));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setAlpha(0.8f);
        hint.setText(R.string.library_report_hint);
        root.addView(hint);
        ListView list = new ListView(context);
        final Adapter adapter = new Adapter(context, rows, hostId);
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.library_report_title)
                .setView(root);
        // Phone pictures alone: nothing for Kodi to read again
        if (!report.isEmpty()) {
            builder.setPositiveButton(R.string.library_report_scan_send, (d, w) ->
                    scanThenSend(context, hostId, new ArrayList<>(report.keySet())));
        }
        final AlertDialog dialog = builder
                .setNeutralButton(R.string.library_report_copy, (d, w) -> {
                    StringBuilder text = new StringBuilder();
                    for (Object row : rows) {
                        if (row instanceof String) {
                            if (text.length() > 0) text.append('\n');
                            text.append(row).append('\n');
                        } else {
                            FileRow f = (FileRow) row;
                            text.append(f.path);
                            if (!f.error.isEmpty()) text.append("  (").append(f.reason(context)).append(')');
                            text.append('\n');
                        }
                    }
                    copy(context, text.toString().trim());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            Object row = adapter.getItem(position);
            if (row instanceof FileRow) fileMenu(context, (FileRow) row, adapter);
        });
        dialog.show();
    }

    /**
     * Has Kodi read the files' folders again (only what's new or changed there), one after the other, then sends
     * their pictures again: what was just tagged, converted or renamed gets into the library, and its picture too
     */
    private static void scanThenSend(final Context context, final int hostId, final List<String> files) {
        // Each folder once, in the library its files go to
        final List<String[]> folders = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String file : files) {
            String folder = KodiImagePicker.parentOf(file);
            if (folder == null) continue;
            String media = mediaOf(file);
            if (seen.add(media + "|" + folder)) folders.add(new String[] {media, folder});
        }
        final BatchProgress progress = BatchProgress.show(context, context.getString(R.string.library_scan_title),
                                                          folders.size());
        final Runnable send = () -> {
            Map<String, String> pictures = FolderArt.filePicturesOnKodi(context, hostId);
            pictures.keySet().retainAll(files);
            LibraryEditor.sendThumbs(context, pictures);
        };
        new Object() {
            int index;
            int failed;
            @Nullable String error;

            void next() {
                if (progress != null && progress.isStopped()) {
                    progress.finish(index, context.getString(R.string.library_scan_counts, index - failed, failed),
                                    error);
                    return;
                }
                if (index >= folders.size()) {
                    if (progress != null) progress.close();
                    if (failed > 0 && error != null) {
                        Toast.makeText(context.getApplicationContext(), error, Toast.LENGTH_LONG).show();
                    }
                    send.run();
                    return;
                }
                final String[] folder = folders.get(index);
                if (progress != null) {
                    // Kodi says nothing until it's done with the folder: what's going on, and a moving bar
                    String what = context.getString(R.string.library_scan_wait);
                    if (failed > 0) {
                        what += "\n" + context.getString(R.string.library_scan_counts, index - failed, failed);
                    }
                    progress.update(index, what, folder[1]);
                    progress.working(true);
                }
                LibraryUpdater.scanQuietly(context, folder[0], folder[1], problem -> {
                    if (problem != null) {
                        failed++;
                        error = problem;
                    }
                    index++;
                    next();
                });
            }
        }.next();
    }

    private static List<FileRow> asFiles(List<String> files, Map<String, String> report) {
        List<FileRow> out = new ArrayList<>();
        for (String f : files) out.add(new FileRow(f, report.get(f)));
        return out;
    }

    /**
     * What can be done about one: its picture changed, its path to the clipboard, or its folder scanned into the
     * library
     */
    private static void fileMenu(final Context context, final FileRow row, final Adapter adapter) {
        final String folder = KodiImagePicker.parentOf(row.path);
        List<String> options = new ArrayList<>();
        options.add(context.getString(R.string.library_report_picture));
        options.add(context.getString(R.string.library_report_copy_path));
        if (folder != null) options.add(context.getString(R.string.library_report_scan_folder));
        new MaterialAlertDialogBuilder(context)
                .setTitle(KodiImagePicker.nameOf(row.path))
                .setItems(options.toArray(new String[0]), (d, which) -> {
                    if (which == 0) {
                        choosePicture(context, row, adapter);
                    } else if (which == 1) {
                        copy(context, row.path);
                    } else {
                        // Kodi then reads what's new there; "Try them again" gives it the pictures
                        LibraryUpdater.scan(context, mediaOf(row.path), folder);
                    }
                })
                .show();
    }

    /** The file's "Picture in lists" menu, as in Files */
    private static void choosePicture(Context context, FileRow row, final Adapter adapter) {
        String media = mediaOf(row.path);
        boolean music = Files.Media.MUSIC.equals(media);
        String folder = KodiImagePicker.parentOf(row.path);
        String name = KodiImagePicker.nameOf(row.path);
        int dot = name.lastIndexOf('.');
        ListPictureChooser.show(context, row.path,
                                folder != null ? new FileLocation(folder, folder, true, null, false) : null,
                                KodiImageUrl.fromFile(row.path, music ? KodiImageUrl.TYPE_MUSIC :
                                                                         KodiImageUrl.TYPE_VIDEO),
                                dot > 0 ? name.substring(0, dot) : name, media, adapter::notifyDataSetChanged);
    }

    private static final String[] AUDIO = {".mp3", ".flac", ".wav", ".ogg", ".oga", ".opus", ".m4a", ".aac", ".wma",
            ".ape", ".aiff", ".aif", ".alac", ".wv", ".dsf", ".dff", ".mka", ".mpc", ".tta"};
    private static final String[] VIDEO = {".mkv", ".mp4", ".m4v", ".avi", ".mov", ".webm", ".ts", ".m2ts", ".wmv",
            ".mpg", ".mpeg", ".vob", ".flv", ".3gp", ".ogv"};

    /** A music or video file (not a picture, subtitles, .nfo...) */
    static boolean isMediaFile(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        for (String ext : AUDIO) if (p.endsWith(ext)) return true;
        for (String ext : VIDEO) if (p.endsWith(ext)) return true;
        return false;
    }

    static String withoutExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** Which of Kodi's libraries a file goes to, by its extension */
    @VisibleForTesting
    static String mediaOf(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        for (String ext : AUDIO) if (p.endsWith(ext)) return Files.Media.MUSIC;
        return Files.Media.VIDEO;
    }

    private static void copy(Context context, String text) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("Kinopilot", text));
        Toast.makeText(context, R.string.library_report_copied, Toast.LENGTH_SHORT).show();
    }

    private static final class FileRow {
        final String path;
        final String error;

        FileRow(String path, @Nullable String error) {
            this.path = path;
            this.error = error == null ? "" : error;
        }

        /** Why the library didn't take it, when that's known */
        String reason(Context context) {
            if (NO_TAGS.equals(error)) return context.getString(R.string.library_report_no_tags);
            if (PHONE.equals(error)) return context.getString(R.string.library_report_phone);
            return error;
        }
    }

    private static final class Adapter extends ArrayAdapter<Object> {
        final int hostId;

        Adapter(Context context, List<Object> rows, int hostId) {
            super(context, 0, rows);
            this.hostId = hostId;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return getItem(position) instanceof String ? 0 : 1;
        }

        @Override
        public boolean isEnabled(int position) {
            return getItem(position) instanceof FileRow;
        }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            Context context = getContext();
            Object row = getItem(position);
            int pad = dp(context, 24);
            if (row instanceof String) {
                TextView header = convertView instanceof TextView ? (TextView) convertView : new TextView(context);
                header.setPadding(pad, dp(context, 12), pad, dp(context, 4));
                header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                header.setTypeface(header.getTypeface(), android.graphics.Typeface.BOLD);
                header.setText((String) row);
                return header;
            }
            LinearLayout item;
            ImageView picture;
            TextView name, why, where;
            ImageButton change;
            if (convertView instanceof LinearLayout) {
                item = (LinearLayout) convertView;
                picture = (ImageView) item.getChildAt(0);
                LinearLayout texts = (LinearLayout) item.getChildAt(1);
                name = (TextView) texts.getChildAt(0);
                why = (TextView) texts.getChildAt(1);
                where = (TextView) texts.getChildAt(2);
                change = (ImageButton) item.getChildAt(2);
            } else {
                item = new LinearLayout(context);
                item.setOrientation(LinearLayout.HORIZONTAL);
                item.setGravity(android.view.Gravity.CENTER_VERTICAL);
                item.setPadding(pad, dp(context, 6), dp(context, 12), dp(context, 6));
                // Its picture now, as the lists show it
                picture = new ImageView(context);
                picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
                item.addView(picture, new LinearLayout.LayoutParams(dp(context, 80), dp(context, 45)));
                LinearLayout texts = new LinearLayout(context);
                texts.setOrientation(LinearLayout.VERTICAL);
                name = new TextView(context);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                name.setMaxLines(2);
                name.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(name);
                why = new TextView(context);
                why.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                texts.addView(why);
                where = new TextView(context);
                where.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                where.setAlpha(0.7f);
                // The whole folder: with subfolders, a cut one doesn't say where the file is
                where.setMaxLines(4);
                texts.addView(where);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT,
                                                                              1f);
                tlp.setMarginStart(dp(context, 12));
                item.addView(texts, tlp);
                // Its "Picture in lists" menu; not focusable, or the row couldn't be tapped
                change = new ImageButton(context);
                change.setFocusable(false);
                change.setImageResource(R.drawable.ic_round_image_24);
                TypedValue color = new TypedValue();
                if (context.getTheme().resolveAttribute(R.attr.colorOnSurfaceVariant, color, true)) {
                    change.setImageTintList(android.content.res.ColorStateList.valueOf(
                            color.resourceId != 0 ? context.getColor(color.resourceId) : color.data));
                }
                change.setContentDescription(context.getString(R.string.library_report_picture));
                TypedValue ripple = new TypedValue();
                context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
                change.setBackgroundResource(ripple.resourceId);
                item.addView(change, new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
            }
            final FileRow f = (FileRow) row;
            name.setText(KodiImagePicker.nameOf(f.path));
            why.setText(f.reason(context));
            why.setVisibility(f.error.isEmpty() ? View.GONE : View.VISIBLE);
            String folder = KodiImagePicker.parentOf(f.path);
            where.setText(folder != null ? folder : f.path);
            String art = FolderArt.get(context, hostId, f.path);
            if (art != null && ArtLoader.isLocal(art)) {
                ArtLoader.load(context, HostManager.getInstance(context), art, "", picture, dp(context, 160),
                               dp(context, 90));
            } else if (art != null) {
                ArtLoader.loadKodiArt(context, picture, art, dp(context, 160));
            } else {
                picture.setImageDrawable(null);
            }
            change.setOnClickListener(v -> choosePicture(context, f, this));
            return item;
        }
    }

    private static int dp(Context context, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                                               context.getResources().getDisplayMetrics());
    }
}
