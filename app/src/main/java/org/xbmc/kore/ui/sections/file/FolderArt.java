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

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.Nullable;

import org.xbmc.kore.utils.ArtLoader;
import org.xbmc.kore.utils.KodiImageUrl;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Kore's own pictures for folders, and for files (a per-file choice of the picture lists show), per Kodi host
 * and path. Kodi's JSON-RPC can't write files or set art on
 * plain folders, so these only show in Kore. A picture from the phone is copied (downscaled) into the app's
 * storage; a picture from Kodi's files is kept as a Kodi image URL.
 */
public final class FolderArt {
    private FolderArt() { }

    private static final String PREFS = "folder_art";
    private static final String DIR = "folder_art";
    private static final int MAX_SIZE = 1024;

    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static Map<String, String> cache;

    public interface Done {
        void onDone(boolean ok);
    }

    private static String key(int hostId, String path) {
        return hostId + "|" + path;
    }

    private static synchronized Map<String, String> all(Context context) {
        if (cache == null) {
            cache = new HashMap<>();
            for (Map.Entry<String, ?> e : prefs(context).getAll().entrySet()) {
                if (e.getValue() instanceof String) cache.put(e.getKey(), (String) e.getValue());
            }
        }
        return cache;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Every picture, keyed "hostId|path", for a settings export */
    public static synchronized Map<String, String> allPictures(Context context) {
        return new HashMap<>(all(context));
    }

    /**
     * The pictures set for files (not folders) on one Kodi that Kodi itself can reach (not the phone's),
     * path -> picture, e.g. to give them to Kodi's library
     */
    public static synchronized Map<String, String> filePicturesOnKodi(Context context, int hostId) {
        Map<String, String> out = new java.util.TreeMap<>();
        String prefix = hostId + "|";
        for (Map.Entry<String, String> e : all(context).entrySet()) {
            if (!e.getKey().startsWith(prefix)) continue;
            String path = e.getKey().substring(prefix.length());
            if (path.isEmpty() || path.endsWith("/") || path.endsWith("\\")) continue;
            if (e.getValue() == null || e.getValue().isEmpty() || ArtLoader.isLocal(e.getValue())) continue;
            out.put(path, e.getValue());
        }
        return out;
    }

    /** The files (not folders) on one Kodi with a picture from the phone, which Kodi can't reach */
    public static synchronized java.util.List<String> filesWithPhonePictures(Context context, int hostId) {
        java.util.List<String> out = new ArrayList<>();
        String prefix = hostId + "|";
        for (Map.Entry<String, String> e : all(context).entrySet()) {
            if (!e.getKey().startsWith(prefix) || !ArtLoader.isLocal(e.getValue())) continue;
            String path = e.getKey().substring(prefix.length());
            if (path.isEmpty() || path.endsWith("/") || path.endsWith("\\")) continue;
            out.add(path);
        }
        java.util.Collections.sort(out);
        return out;
    }

    /** Where pictures from the phone are kept */
    public static File pictureDir(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), DIR);
    }

    /** Replaces every picture (settings import); files of pictures no longer used are deleted */
    @SuppressLint("ApplySharedPref")
    public static synchronized void replaceAll(Context context, Map<String, String> pictures) {
        Set<String> used = new HashSet<>(pictures.values());
        for (String old : all(context).values()) {
            if (ArtLoader.isLocal(old) && !used.contains(old)) {
                //noinspection ResultOfMethodCallIgnored
                new File(Uri.parse(old).getPath()).delete();
            }
        }
        SharedPreferences.Editor editor = prefs(context).edit().clear();
        for (Map.Entry<String, String> e : pictures.entrySet()) editor.putString(e.getKey(), e.getValue());
        editor.commit();
        cache = null;
    }

    /** The folder's image URL (file:// on the phone, or a Kodi image URL), null if none was set */
    @Nullable
    public static String get(Context context, int hostId, @Nullable String path) {
        if (path == null) return null;
        return all(context).get(key(hostId, path));
    }

    /** Uses a ready picture URL (a Kodi image URL, e.g. a frame of the video or library artwork) */
    public static void setUrl(Context context, int hostId, String path, String url) {
        put(context, hostId, path, url);
    }

    /** Uses a picture from Kodi's files */
    public static void setKodiImage(Context context, int hostId, String path, String kodiImagePath) {
        put(context, hostId, path, KodiImageUrl.fromFile(kodiImagePath, KodiImageUrl.TYPE_PICTURE));
    }

    /** One picture from Kodi's files for several folders or files */
    public static void setKodiImage(Context context, int hostId, List<String> paths, String kodiImagePath) {
        String url = KodiImageUrl.fromFile(kodiImagePath, KodiImageUrl.TYPE_PICTURE);
        for (String path : paths) put(context, hostId, path, url);
    }

    /** Uses a picture from the phone: copies a downscaled JPEG into the app's storage (off the main thread) */
    public static void setPhoneImage(Context context, final int hostId, final String path, final Uri source,
                                     final Done done) {
        setPhoneImage(context, hostId, java.util.Collections.singletonList(path), source, done);
    }

    /** One picture from the phone for several folders or files: copied once, shared by all of them */
    public static void setPhoneImage(Context context, final int hostId, final List<String> paths, final Uri source,
                                     final Done done) {
        if (paths.isEmpty()) {
            done.onDone(false);
            return;
        }
        final String path = paths.get(0);
        final List<String> all = new ArrayList<>(paths);
        final Context app = context.getApplicationContext();
        io.execute(() -> {
            boolean ok = false;
            try {
                Bitmap bitmap = decode(app, source);
                if (bitmap != null) {
                    File dir = new File(app.getFilesDir(), DIR);
                    if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
                        dir.mkdirs();
                    // A new name each time, so Picasso's cache doesn't keep showing the old picture
                    File file = new File(dir, sha1(key(hostId, path)) + "-" + System.currentTimeMillis() + ".jpg");
                    try (OutputStream out = new FileOutputStream(file)) {
                        ok = bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out);
                    }
                    if (ok) {
                        final String url = Uri.fromFile(file).toString();
                        mainHandler.post(() -> {
                            for (String p : all) put(app, hostId, p, url);
                        });
                    } else {
                        //noinspection ResultOfMethodCallIgnored
                        file.delete();
                    }
                }
            } catch (Exception | OutOfMemoryError e) {
                ok = false;
            }
            final boolean result = ok;
            mainHandler.post(() -> done.onDone(result));
        });
    }

    /** Moves a picture to another key (e.g. a renamed playlist), keeping its file */
    public static void move(Context context, int hostId, String fromPath, String toPath) {
        String from = key(hostId, fromPath), to = key(hostId, toPath);
        String url;
        synchronized (FolderArt.class) {
            url = all(context).remove(from);
            if (url != null) all(context).put(to, url);
        }
        if (url == null) return;
        prefs(context).edit().remove(from).putString(to, url).apply();
    }

    public static void remove(Context context, int hostId, String path) {
        put(context, hostId, path, null);
    }

    private static void put(Context context, int hostId, String path, @Nullable String url) {
        String k = key(hostId, path);
        String old;
        boolean oldStillUsed;
        synchronized (FolderArt.class) {
            old = url == null ? all(context).remove(k) : all(context).put(k, url);
            // One phone picture can be shared by many files (set for a selection): keep it while any uses it
            oldStillUsed = old != null && all(context).containsValue(old);
        }
        if (url == null) prefs(context).edit().remove(k).apply();
        else prefs(context).edit().putString(k, url).apply();
        if (ArtLoader.isLocal(old) && !old.equals(url) && !oldStillUsed) {
            final File oldFile = new File(Uri.parse(old).getPath());
            io.execute(() -> {
                //noinspection ResultOfMethodCallIgnored
                oldFile.delete();
            });
        }
    }

    @Nullable
    private static Bitmap decode(Context context, Uri source) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Applies the photo's rotation, and downscales while decoding
            ImageDecoder.Source src = ImageDecoder.createSource(context.getContentResolver(), source);
            return ImageDecoder.decodeBitmap(src, (decoder, info, s) -> {
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                float scale = Math.min(1f, (float) MAX_SIZE / Math.max(w, h));
                decoder.setTargetSize(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(source)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIZE) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        try (InputStream in = context.getContentResolver().openInputStream(source)) {
            return BitmapFactory.decodeStream(in, null, options);
        }
    }

    private static String sha1(String s) {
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
