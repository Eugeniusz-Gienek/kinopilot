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
package org.xbmc.kore;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.host.actions.OpenSharedUrls;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.ApiException;
import org.xbmc.kore.jsonrpc.method.Addons;
import org.xbmc.kore.jsonrpc.method.GUI;
import org.xbmc.kore.jsonrpc.type.AddonType;

import java.util.Arrays;
import java.util.List;

/**
 * A shared link waiting for the Kodi add-on it needs.
 * <p>
 * Kodi 21 can lock up when it installs an add-on from inside a request to play: it installs on its main thread,
 * then waits there for the add-on in a way that stops the screen, while the add-on waits for the screen. So when
 * the add-on is missing, Kodi is asked to open it instead ({@link #showOnTv}), the link waits here, and the remote
 * screen sends it when the user says so: only they know when the add-on is installed and set up.
 * <p>
 * Kept in its own preferences file, so it stays out of settings backups.
 */
public final class PendingShare {
    private static final String PREFS = "pending_share";
    private static final String KEY_HOST_ID = "host_id", KEY_ADDON_ID = "addon_id", KEY_NAME = "name",
            KEY_URLS = "urls", KEY_QUEUE = "queue", KEY_PLAYLIST_TYPE = "playlist_type", KEY_SAVED_AT = "saved_at";
    /** A link nobody came back for within a day is forgotten */
    private static final long KEEP_MS = 24L * 60 * 60 * 1000;

    public final String addonId, name;
    public final List<String> urls;
    public final boolean queue;
    public final int playlistType;

    private PendingShare(String addonId, String name, List<String> urls, boolean queue, int playlistType) {
        this.addonId = addonId;
        this.name = name;
        this.urls = urls;
        this.queue = queue;
        this.playlistType = playlistType;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Keeps the link, replacing any other waiting one */
    static void save(Context context, HostInfo host, String addonId, String name, List<String> urls,
                     boolean queue, int playlistType) {
        prefs(context).edit()
                      .clear()
                      .putInt(KEY_HOST_ID, host.getId())
                      .putString(KEY_ADDON_ID, addonId)
                      .putString(KEY_NAME, name)
                      .putString(KEY_URLS, TextUtils.join("\n", urls))
                      .putBoolean(KEY_QUEUE, queue)
                      .putInt(KEY_PLAYLIST_TYPE, playlistType)
                      .putLong(KEY_SAVED_AT, System.currentTimeMillis())
                      .apply();
    }

    /** The link waiting for the Kodi in use, or null */
    @Nullable
    public static PendingShare get(Context context) {
        SharedPreferences prefs = prefs(context);
        String addonId = prefs.getString(KEY_ADDON_ID, null);
        if (addonId == null) return null;

        long age = System.currentTimeMillis() - prefs.getLong(KEY_SAVED_AT, 0);
        String urls = prefs.getString(KEY_URLS, "");
        if (age < 0 || age > KEEP_MS || TextUtils.isEmpty(urls)) {
            clear(context);
            return null;
        }
        // Waiting for another Kodi: kept, shown again when that one is back
        HostInfo active = HostManager.getInstance(context).getHostInfo();
        if (active == null || active.getId() != prefs.getInt(KEY_HOST_ID, -1)) return null;

        return new PendingShare(addonId, prefs.getString(KEY_NAME, addonId), Arrays.asList(urls.split("\n")),
                                prefs.getBoolean(KEY_QUEUE, false), prefs.getInt(KEY_PLAYLIST_TYPE, 0));
    }

    public static void clear(Context context) {
        prefs(context).edit().clear().apply();
    }

    /**
     * Has Kodi open the add-on, in the window for its kind. If it's missing, Kodi asks on the TV whether to install
     * it, installs it, and opens it, so it can be set up there. Kodi does all of that away from its main thread, as
     * it does for any add-on opened from its menus. Asked over HTTP: Kodi answers when the window is open.
     */
    static void showOnTv(Context context, HostInfo host, String addonId, ApiCallback<String> callback) {
        HostConnection http = new HostConnection(host);
        http.setProtocol(HostConnection.PROTOCOL_HTTP);
        new GUI.ActivateWindow(windowFor(addonId), "plugin://" + addonId + "/", "return")
                .execute(http, callback, new Handler(Looper.getMainLooper()));
    }

    /** Kodi's window for an add-on, by the kind of media its id names */
    static String windowFor(String addonId) {
        if (addonId.startsWith("plugin.audio.")) return GUI.ActivateWindow.MUSIC;
        if (addonId.startsWith("plugin.image.")) return GUI.ActivateWindow.PICTURES;
        return GUI.ActivateWindow.VIDEOS;
    }

    /** Has Kodi open this link's add-on (see {@link #showOnTv(Context, HostInfo, String, ApiCallback)}) */
    public void showOnTv(Context context, ApiCallback<String> callback) {
        HostInfo host = HostManager.getInstance(context).getHostInfo();
        if (host == null) {
            callback.onError(0, context.getString(R.string.not_connected));
            return;
        }
        showOnTv(context, host, addonId, callback);
    }

    public interface Callback {
        /** Sent to Kodi, and forgotten here */
        void onSent(boolean wasAlreadyPlaying);
        /** Kodi doesn't have the add-on yet: the link keeps waiting */
        void onNotInstalled();
        void onError(String description);
    }

    /**
     * Plays or queues the link, if Kodi has the add-on now. It's only asked to play once the add-on is there,
     * so Kodi never installs it from inside the request.
     */
    public void send(Context context, final Callback callback) {
        final Context app = context.getApplicationContext();
        final Handler handler = new Handler(Looper.getMainLooper());
        final HostConnection connection = HostManager.getInstance(app).getConnection();
        if (connection == null) {
            callback.onError(app.getString(R.string.not_connected));
            return;
        }
        new Addons.GetAddonDetails(addonId, AddonType.Fields.ENABLED).execute(connection, new ApiCallback<>() {
            @Override
            public void onSuccess(AddonType.Details details) {
                if (!Boolean.FALSE.equals(details.enabled)) {
                    open(app, connection, callback, handler);
                    return;
                }
                // Installed but turned off: asked to play it, so turn it on
                new Addons.SetAddonEnabled(addonId, true).execute(connection, new ApiCallback<>() {
                    @Override
                    public void onSuccess(String result) {
                        open(app, connection, callback, handler);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        callback.onError(description);
                    }
                }, handler);
            }

            @Override
            public void onError(int errorCode, String description) {
                if (errorCode == ApiException.API_ERROR) callback.onNotInstalled();
                else callback.onError(description);
            }
        }, handler);
    }

    private void open(final Context app, HostConnection connection, final Callback callback, Handler handler) {
        new OpenSharedUrls(app, urls, app.getString(R.string.app_name), app.getString(R.string.item_added_to_playlist),
                           queue, playlistType)
                .execute(connection, new ApiCallback<>() {
                    @Override
                    public void onSuccess(Boolean wasAlreadyPlaying) {
                        clear(app);
                        callback.onSent(Boolean.TRUE.equals(wasAlreadyPlaying));
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        callback.onError(description);
                    }
                }, handler);
    }
}
