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
package org.xbmc.kore.utils;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.util.LruCache;

import androidx.annotation.NonNull;

import com.squareup.picasso.Cache;

/**
 * The pictures kept in memory, wherever they're from. Picasso's own way of keeping them can't be made smaller for a while,
 * and big pictures add up: in the background they'd take the memory other apps need.
 */
public final class PictureMemory implements Cache {
    private static final int MB = 1024 * 1024;
    /** About twenty big ones; what's further away in a list comes from the phone's storage quickly enough */
    private static final int MOST = 48 * MB;
    /** The last few, which are mostly still on the screen: so they don't flash when one comes back */
    private static final int IN_BACKGROUND = 16 * MB;

    private final LruCache<String, Bitmap> pictures;

    public PictureMemory(Context context) {
        this(most(((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryClass()));
    }

    PictureMemory(int bytes) {
        pictures = new LruCache<String, Bitmap>(bytes) {
            @Override
            protected int sizeOf(@NonNull String key, @NonNull Bitmap picture) {
                return picture.getAllocationByteCount();
            }
        };
    }

    /** @param memoryClass What Android lets an app have, in MB: at most a seventh of that */
    static int most(int memoryClass) {
        return Math.min(MOST, memoryClass * MB / 7);
    }

    /** Off the screen */
    public void trim() {
        pictures.trimToSize(IN_BACKGROUND);
    }

    @Override
    public Bitmap get(String key) {
        return pictures.get(key);
    }

    @Override
    public void set(String key, Bitmap picture) {
        // One that doesn't fit would push all the others out, for nothing
        if (picture.getAllocationByteCount() > pictures.maxSize()) pictures.remove(key);
        else pictures.put(key, picture);
    }

    @Override
    public int size() {
        return pictures.size();
    }

    @Override
    public int maxSize() {
        return pictures.maxSize();
    }

    @Override
    public void clear() {
        pictures.evictAll();
    }

    /** Picasso's keys: the address, then what was done to the picture, each on a line of its own */
    @Override
    public void clearKeyUri(String uri) {
        for (String key : pictures.snapshot().keySet()) if (key.startsWith(uri + "\n")) pictures.remove(key);
    }
}
