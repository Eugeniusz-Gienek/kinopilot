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
package org.xbmc.kore.player;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * What's known about videos' beginnings and ends: marked by hand, or by SponsorBlock. It's kept on the phone and by the
 * video's path, and neither the video nor Kodi knows about it. For the main thread: it's a few rows.
 */
final class CutStore extends SQLiteOpenHelper {
    private static final String NAME = "cuts.db", TABLE = "cuts", BANDS = "bands";
    private static final int VERSION = 3;
    /** How it's known which video it is: found by its name, by a link in Kodi or in the file's name, or somebody has said so */
    static final int BY_NAME = 0, BY_LINK = 1, BY_HAND = 2;
    /** A video with another length than it had then is another video */
    static final long SAME_LENGTH_MS = 2500;

    /** One video */
    static final class Known {
        /** By hand. Null: nobody has. None: it's played from the beginning to the end, whatever others say */
        @Nullable final Cuts own;
        @NonNull final Cuts found;
        /** On YouTube */
        @Nullable final String video;
        final int by;
        final long askedAt, lengthMs;
        /** When somebody has last decided something by hand, and when what was found has last become something else */
        final long handAt, foundAt;

        private Known(@Nullable Cuts own, @NonNull Cuts found, @Nullable String video, int by, long askedAt, long lengthMs, long handAt, long foundAt) {
            this.own = own;
            this.found = found;
            this.video = video;
            this.by = by;
            this.askedAt = askedAt;
            this.lengthMs = lengthMs;
            this.handAt = handAt;
            this.foundAt = foundAt;
        }

        Cuts cuts() {
            return own != null ? own : found;
        }

        /** For a video of that length */
        Cuts cuts(long lengthMs) {
            return Math.abs(lengthMs - this.lengthMs) <= SAME_LENGTH_MS ? cuts() : Cuts.NONE;
        }
    }

    private static final Known NOTHING = new Known(null, Cuts.NONE, null, BY_NAME, 0, 0, 0, 0);

    interface Changed {
        void changed(String file);
    }

    private static final CopyOnWriteArraySet<Changed> LISTENERS = new CopyOnWriteArraySet<>();
    @Nullable private static CutStore store;

    private CutStore(Context context) {
        super(context.getApplicationContext(), NAME, null, VERSION);
    }

    private static synchronized CutStore get(Context context) {
        if (store == null) store = new CutStore(context);
        return store;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " (file TEXT PRIMARY KEY, length INTEGER NOT NULL, own TEXT, found TEXT, video TEXT, asked INTEGER NOT NULL DEFAULT 0, by INTEGER NOT NULL DEFAULT 0, hand INTEGER NOT NULL DEFAULT 0, changed INTEGER NOT NULL DEFAULT 0)");
        bands(db);
    }

    /** A band's channel, whatever either is called by now */
    private static void bands(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + BANDS + " (band TEXT PRIMARY KEY, channel TEXT NOT NULL, name TEXT NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int from, int to) {
        if (from < 2) {
            db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN by INTEGER NOT NULL DEFAULT 0");
            // It finds more by now
            db.execSQL("UPDATE " + TABLE + " SET asked=0 WHERE video IS NULL");
            bands(db);
        }
        if (from < 3) {
            db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN hand INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN changed INTEGER NOT NULL DEFAULT 0");
            // Nobody knows any more when that was
            db.execSQL("UPDATE " + TABLE + " SET changed=asked");
            db.execSQL("UPDATE " + TABLE + " SET hand=" + System.currentTimeMillis() + " WHERE own IS NOT NULL OR by=" + BY_HAND);
        }
    }

    static void listen(Changed l) {
        LISTENERS.add(l);
    }

    static void leave(Changed l) {
        LISTENERS.remove(l);
    }

    /** Without a login that may be in it: that one can change, and nobody has to keep it here */
    private static String key(String file) {
        return file.replaceFirst("^([A-Za-z][A-Za-z0-9+.-]*://)[^/@]*@", "$1");
    }

    @NonNull
    static Known of(Context context, @Nullable String file) {
        if (file == null || file.isEmpty()) return NOTHING;
        // Asked several times a second while it plays
        if (file.equals(lastFile)) return last;
        last = read(context, file);
        lastFile = file;
        return last;
    }

    @Nullable private static String lastFile;
    private static Known last = NOTHING;

    private static Known read(Context context, String file) {
        try (Cursor c = get(context).getReadableDatabase().query(TABLE, new String[]{"own", "found", "video", "asked", "length", "by", "hand", "changed"}, "file=?", new String[]{key(file)}, null, null, null)) {
            if (!c.moveToFirst()) return NOTHING;
            return known(c);
        } catch (SQLiteException e) {
            Log.w("CutStore", e);
            return NOTHING;
        }
    }

    /** Everything that's known, by {@link #key}. From any thread */
    static Map<String, Known> all(Context context) {
        Map<String, Known> all = new HashMap<>();
        try (Cursor c = get(context).getReadableDatabase().query(TABLE, new String[]{"own", "found", "video", "asked", "length", "by", "hand", "changed", "file"}, null, null, null, null, null)) {
            while (c.moveToNext()) all.put(c.getString(8), known(c));
        } catch (SQLiteException e) {
            Log.w("CutStore", e);
        }
        return all;
    }

    private static Known known(Cursor c) {
        return new Known(c.isNull(0) ? null : Cuts.parse(c.getString(0)), Cuts.parse(c.getString(1)), c.getString(2), c.getInt(5), c.getLong(3), c.getLong(4), c.getLong(6), c.getLong(7));
    }

    static Known in(Map<String, Known> all, String file) {
        Known k = all.get(key(file));
        return k == null ? NOTHING : k;
    }

    /** What somebody has done by hand, to take it along to another phone. What was found can be found again */
    static void export(Context context, ArrayNode videos, ArrayNode bands) {
        for (Map.Entry<String, Known> e : all(context).entrySet()) {
            Known k = e.getValue();
            if (k.own == null && k.by != BY_HAND) continue;
            ObjectNode v = videos.addObject().put("file", e.getKey()).put("length", k.lengthMs).put("hand", k.handAt);
            if (k.own != null) v.put("own", k.own.toString());
            if (k.by == BY_HAND && k.video != null) v.put("video", k.video);
        }
        try (Cursor c = get(context).getReadableDatabase().query(BANDS, new String[]{"band", "channel", "name"}, null, null, null, null, null)) {
            while (c.moveToNext()) bands.addObject().put("band", c.getString(0)).put("channel", c.getString(1)).put("name", c.getString(2));
        } catch (SQLiteException e) {
            Log.w("CutStore", e);
        }
    }

    /** And there it's added to what's there */
    static void add(Context context, JsonNode videos, JsonNode bands) {
        SQLiteDatabase db = get(context).getWritableDatabase();
        db.beginTransaction();
        try {
            for (JsonNode j : videos) {
                String file = j.path("file").asText(""), video = j.path("video").asText(null);
                if (file.isEmpty()) continue;
                ContentValues v = new ContentValues();
                v.put("length", j.path("length").asLong());
                v.put("hand", j.path("hand").asLong(1));
                if (j.has("own")) v.put("own", Cuts.parse(j.path("own").asText()).toString());
                if (YouTube.isId(video)) {
                    v.put("video", video);
                    v.put("by", BY_HAND);
                }
                if (db.update(TABLE, v, "file=?", new String[]{key(file)}) > 0) continue;
                v.put("file", key(file));
                db.insert(TABLE, null, v);
            }
            for (JsonNode j : bands) if (!j.path("band").asText("").isEmpty() && !j.path("channel").asText("").isEmpty()) keepChannel(context, j.path("band").asText(), j.path("channel").asText(), j.path("name").asText());
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** @param own Null: as if nobody had ever done it */
    static void keepOwn(Context context, String file, long lengthMs, @Nullable Cuts own) {
        ContentValues v = new ContentValues();
        v.put("own", own == null ? null : own.toString());
        v.put("hand", System.currentTimeMillis());
        keep(context, file, lengthMs, v);
        KodiSkips.changed(context, file);
    }

    /** As it is at Kodi, where somebody else has left it */
    static void take(Context context, String file, long lengthMs, @Nullable Cuts own, Cuts found, @Nullable String video, int by, long handAt, long foundAt) {
        ContentValues v = new ContentValues();
        v.put("own", own == null ? null : own.toString());
        v.put("found", found.toString());
        v.put("video", video);
        v.put("by", by);
        v.put("hand", handAt);
        v.put("changed", foundAt);
        v.put("asked", Math.max(read(context, file).askedAt, foundAt));
        keep(context, file, lengthMs, v);
    }

    static void keepFound(Context context, String file, long lengthMs, @Nullable String video, int by, Cuts found, long askedAt) {
        ContentValues v = new ContentValues();
        v.put("found", found.toString());
        v.put("video", video);
        v.put("by", by);
        v.put("asked", askedAt);
        Known k = read(context, file);
        boolean same = k.askedAt > 0 && k.found.equals(found) && java.util.Objects.equals(k.video, video);
        if (!same) v.put("changed", askedAt);
        if (by == BY_HAND && !(k.by == BY_HAND && java.util.Objects.equals(k.video, video))) v.put("hand", askedAt);
        keep(context, file, lengthMs, v);
        if (!same) KodiSkips.changed(context, file);
    }

    private static void keep(Context context, String file, long lengthMs, ContentValues v) {
        v.put("length", lengthMs);
        try {
            SQLiteDatabase db = get(context).getWritableDatabase();
            if (db.update(TABLE, v, "file=?", new String[]{key(file)}) == 0) {
                v.put("file", key(file));
                db.insertOrThrow(TABLE, null, v);
            }
        } catch (SQLiteException e) {
            Log.w("CutStore", e);
            return;
        }
        lastFile = null;
        for (Changed l : LISTENERS) l.changed(file);
    }

    /** From any thread */
    static void keepChannel(Context context, String band, String channel, String name) {
        ContentValues v = new ContentValues();
        v.put("band", band);
        v.put("channel", channel);
        v.put("name", name);
        try {
            get(context).getWritableDatabase().insertWithOnConflict(BANDS, null, v, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (SQLiteException e) {
            Log.w("CutStore", e);
        }
    }

    /** Its id, and what it's called. Null: nobody has shown it yet */
    @Nullable
    static String[] channelOf(Context context, String band) {
        try (Cursor c = get(context).getReadableDatabase().query(BANDS, new String[]{"channel", "name"}, "band=?", new String[]{band}, null, null, null)) {
            return c.moveToFirst() ? new String[]{c.getString(0), c.getString(1)} : null;
        } catch (SQLiteException e) {
            Log.w("CutStore", e);
            return null;
        }
    }

    static boolean same(@Nullable String one, @Nullable String other) {
        return one != null && other != null && key(one).equals(key(other));
    }
}
