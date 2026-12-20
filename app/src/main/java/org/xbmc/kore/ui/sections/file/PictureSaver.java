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

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.ui.generic.BatchProgress;
import org.xbmc.kore.utils.ArtLoader;
import org.xbmc.kore.utils.KodiImageUrl;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Saves pictures (Kodi's, through Kodi, or ones kept on the phone) into the phone's Pictures/Kinopilot folder,
 * where the gallery sees them.
 */
final class PictureSaver {
    private PictureSaver() { }

    static final String FOLDER = "Kinopilot";
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    /**
     * Saves one picture and says how it went
     * @param picture A Kodi image URL or path, or a file:// on the phone
     * @param file The media file it's the picture of, for the name
     */
    static void save(Context context, String picture, @Nullable String file) {
        List<String> pictures = new ArrayList<>(), files = new ArrayList<>();
        pictures.add(picture);
        files.add(file);
        save(context, pictures, files);
    }

    /** Saves several pictures (pictures.get(i) is the picture of files.get(i)) and says how it went */
    static void save(Context context, final List<String> pictures, final List<String> files) {
        if (pictures.isEmpty() || !canWrite(context)) return;
        final Context app = context.getApplicationContext();
        final HostManager hostManager = HostManager.getInstance(context);
        final OkHttpClient client = hostManager.getHostInfo() == null ? null :
                // Kodi makes a video's frame when asked, which can take a while for a file on the network
                hostManager.getConnection().getOkHttpClient().newBuilder().readTimeout(60, TimeUnit.SECONDS).build();
        // Several take a while: a window shows how it goes
        final BatchProgress progress = pictures.size() > 1 ?
                BatchProgress.show(context, context.getString(R.string.save_pictures_title), pictures.size()) : null;
        if (pictures.size() > 1 && progress == null) {
            Toast.makeText(context, R.string.saving_pictures, Toast.LENGTH_SHORT).show();
        }
        final String where = Environment.DIRECTORY_PICTURES + "/" + FOLDER;
        final List<String> all = new ArrayList<>(pictures), names = new ArrayList<>(files);
        io.execute(() -> {
            int saved = 0, done = 0;
            for (int i = 0; i < all.size(); i++) {
                if (progress != null) {
                    if (progress.isStopped()) break;
                    final int at = i, savedSoFar = saved;
                    // The file, and the folder it's in below
                    String path = i < names.size() ? names.get(i) : null;
                    String folder = path != null ? org.xbmc.kore.ui.generic.KodiImagePicker.parentOf(path) : null;
                    final String name = path == null ? null :
                                        folder == null ? path : PreviewArt.lastSegment(path) + "\n" + folder;
                    mainHandler.post(() -> progress.update(at, app.getString(R.string.save_pictures_counts,
                                                                             savedSoFar, at - savedSoFar), name));
                }
                try {
                    byte[] bytes = read(app, hostManager, client, all.get(i));
                    if (bytes != null && write(app, nameFor(all.get(i), i < names.size() ? names.get(i) : null),
                                               bytes)) {
                        saved++;
                    }
                } catch (Exception | OutOfMemoryError ignored) {
                }
                done++;
            }
            if (progress != null) {
                final int count = done, ok = saved;
                mainHandler.post(() -> progress.finish(count, app.getString(R.string.save_pictures_counts, ok,
                                                                            count - ok),
                                                       ok > 0 ? app.getString(R.string.picture_saved, where) : null));
                return;
            }
            final int ok = saved, failed = all.size() - saved;
            mainHandler.post(() -> {
                String message;
                if (failed == 0 && ok == 1) {
                    message = app.getString(R.string.picture_saved, Environment.DIRECTORY_PICTURES + "/" + FOLDER);
                } else if (failed == 0) {
                    message = app.getResources().getQuantityString(R.plurals.pictures_saved, ok, ok,
                                                                   Environment.DIRECTORY_PICTURES + "/" + FOLDER);
                } else if (ok == 0) {
                    message = app.getString(R.string.picture_save_failed);
                } else {
                    message = app.getString(R.string.pictures_saved_some, ok, failed);
                }
                Toast.makeText(app, message, Toast.LENGTH_LONG).show();
            });
        });
    }

    /** Android 9 and older need the storage permission for the Pictures folder: asks for it if missing */
    private static boolean canWrite(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        if (context instanceof Activity) {
            ActivityCompat.requestPermissions((Activity) context,
                                              new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE}, 0);
        }
        Toast.makeText(context, R.string.save_picture_permission, Toast.LENGTH_LONG).show();
        return false;
    }

    @Nullable
    private static byte[] read(Context context, HostManager hostManager, @Nullable OkHttpClient client,
                               String picture) throws Exception {
        if (ArtLoader.isLocal(picture)) {
            String path = Uri.parse(picture).getPath();
            if (path == null) return null;
            try (InputStream in = new FileInputStream(path)) {
                return readAll(in);
            }
        }
        if (client == null || hostManager.getHostInfo() == null) return null;
        // Kodi fetches (and caches) web pictures too, so the phone only ever talks to Kodi
        String url = hostManager.getHostInfo().getImageUrl(KodiImageUrl.fromFile(picture, KodiImageUrl.TYPE_PICTURE));
        if (url == null) return null;
        try (Response response = client.newCall(new Request.Builder().url(url).build()).execute()) {
            if (!response.isSuccessful() || response.body() == null) return null;
            byte[] bytes = response.body().bytes();
            return typeOf(bytes) != null ? bytes : null;
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        return out.toByteArray();
    }

    private static boolean write(Context context, String name, byte[] bytes) throws Exception {
        String[] type = typeOf(bytes);
        if (type == null) return false;
        String fileName = name + "." + type[1];
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = context.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
            values.put(MediaStore.Images.Media.MIME_TYPE, type[0]);
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + FOLDER);
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                                      values);
            if (uri == null) return false;
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException();
                out.write(bytes);
            } catch (Exception e) {
                resolver.delete(uri, null, null);
                throw e;
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
            return true;
        }
        @SuppressWarnings("deprecation")
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), FOLDER);
        if (!dir.exists() && !dir.mkdirs()) return false;
        File file = new File(dir, fileName);
        for (int i = 1; file.exists(); i++) file = new File(dir, name + " (" + i + ")." + type[1]);
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        }
        MediaScannerConnection.scanFile(context, new String[] {file.getAbsolutePath()}, new String[] {type[0]}, null);
        return true;
    }

    /** {mime type, extension} from the picture's first bytes, null if it isn't a picture */
    @VisibleForTesting
    @Nullable
    static String[] typeOf(byte[] b) {
        if (b == null || b.length < 12) return null;
        if ((b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8) return new String[] {"image/jpeg", "jpg"};
        if ((b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return new String[] {"image/png", "png"};
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return new String[] {"image/gif", "gif"};
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' &&
            b[11] == 'P') return new String[] {"image/webp", "webp"};
        if (b[0] == 'B' && b[1] == 'M') return new String[] {"image/bmp", "bmp"};
        return null;
    }

    /**
     * A name for the saved picture (without extension): the media file's name and what the picture is
     * ("Song-frame", "Song-cover", "Song-thumb", "Song-fanart")
     */
    @VisibleForTesting
    static String nameFor(String picture, @Nullable String file) {
        String base = file != null ? PreviewArt.withoutExtension(PreviewArt.lastSegment(file)) : "";
        String what;
        if (ArtLoader.isLocal(picture)) {
            what = "picture";
        } else {
            String inner = picture;
            if (inner.startsWith("image://")) {
                inner = inner.substring("image://".length());
                if (inner.endsWith("/")) inner = inner.substring(0, inner.length() - 1);
                if (inner.startsWith("video@") || inner.startsWith("music@")) {
                    String kind = inner.startsWith("video@") ? "frame" : "cover";
                    String of = PreviewArt.withoutExtension(PreviewArt.lastSegment(PreviewArt.decode(inner.substring(6))));
                    return clean((base.isEmpty() ? of : base) + "-" + kind);
                }
                inner = PreviewArt.decode(inner);
            }
            int query = inner.indexOf('?');
            if (query > 0 && inner.startsWith("http")) inner = inner.substring(0, query);
            what = PreviewArt.withoutExtension(PreviewArt.lastSegment(inner));
        }
        if (base.isEmpty()) return clean(TextUtils.isEmpty(what) ? "picture" : what);
        // "Song-thumb.jpg" already says whose it is
        if (what.toLowerCase(Locale.ROOT).startsWith(base.toLowerCase(Locale.ROOT))) return clean(what);
        return clean(base + "-" + what);
    }

    /** Letters of any language, digits, spaces and . _ - only, as file names on every phone take them */
    private static String clean(String name) {
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); ) {
            int c = name.codePointAt(i);
            out.appendCodePoint(Character.isLetterOrDigit(c) || c == ' ' || c == '.' || c == '_' || c == '-' ? c : '_');
            i += Character.charCount(c);
        }
        String s = out.toString().trim();
        while (s.startsWith(".")) s = s.substring(1);
        if (s.length() > 120) s = s.substring(0, 120);
        return s.isEmpty() ? "picture" : s;
    }
}
