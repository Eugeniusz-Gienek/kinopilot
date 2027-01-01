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
package org.xbmc.kore.liveview;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.PreferenceManager;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.ui.generic.NavigationDrawerFragment;

import java.util.HashSet;
import java.util.Set;

/**
 * Live view's settings: whether it's in the side menu (ticked among the side menu's entries, and there once Kodi
 * shares its screen), and per Kodi where its screen was found and the password typed for it.
 * <p>
 * The per-Kodi things are kept in their own file, out of the settings backup (a password doesn't go into a file
 * the person may send around).
 */
public final class LiveView {
    /** Its entry in the side menu's list of entries to show */
    public static final String MENU_ID = String.valueOf(NavigationDrawerFragment.ACTIVITY_LIVE_VIEW);
    /** Per Kodi: Live view was added to its side menu entries once (in the settings backup, like the entries) */
    public static final String PREF_OFFERED = "pref_live_view_offered_";

    static final String ADDON = "service.kmsvnc";
    static final String REPOSITORY = "repository.eugeniusz-gienek";
    static final String REPOSITORY_URL = "https://eugeniusz-gienek.github.io/kodi-addons/";
    /** What the VNC Server add-on publishes for apps like this one */
    static final String PROP = "Window(Home).Property(kmsvnc.";
    static final String PROP_PORT = PROP + "port)", PROP_RUNNING = PROP + "running)", PROP_PASSWORD = PROP + "password)",
            PROP_AUTH = PROP + "auth)", PROP_ERROR = PROP + "error)", PROP_VERSION = PROP + "version)";
    static final int DEFAULT_PORT = 5900;

    private static final String FILE = "live_view";
    private static final String SEEN = "seen_", PORT = "port_", PASSWORD = "password_", HINT = "hint_done";

    private LiveView() {
    }

    private static SharedPreferences own(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /**
     * A Kodi whose side menu entries were set up before Live view existed gets it ticked, once, like the entries
     * it started with (afterwards it stays as the person leaves it)
     */
    public static void offerInMenu(Context context, int hostId) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (prefs.getBoolean(PREF_OFFERED + hostId, false)) return;
        String key = Settings.getNavDrawerItemsPrefKey(hostId);
        Set<String> entries = prefs.getStringSet(key, null);
        SharedPreferences.Editor e = prefs.edit().putBoolean(PREF_OFFERED + hostId, true);
        if (entries != null && !entries.contains(MENU_ID)) {
            Set<String> more = new HashSet<>(entries);
            more.add(MENU_ID);
            e.putStringSet(key, more);
        }
        e.apply();
    }

    /** Ticked among the side menu's entries */
    private static boolean ticked(Context context, int hostId) {
        Set<String> entries = PreferenceManager.getDefaultSharedPreferences(context)
                                               .getStringSet(Settings.getNavDrawerItemsPrefKey(hostId), null);
        return entries == null || entries.contains(MENU_ID);
    }

    /** In the side menu: ticked there, and Kodi was seen sharing its screen (or one was found by hand) */
    public static boolean inMenu(Context context, int hostId) {
        offerInMenu(context, hostId);
        return ticked(context, hostId) && own(context).getBoolean(SEEN + hostId, false);
    }

    /**
     * Asks Kodi whether it shares its screen now (the add-on running), for the automatic side menu entry
     * @param changed Called on the main thread when the entry should come or go
     */
    public static void checkMenu(Context context, HostConnection connection, int hostId, Runnable changed) {
        if (connection == null || !ticked(context, hostId)) return;
        Context app = context.getApplicationContext();
        new GenericApiMethod("XBMC.GetInfoLabels").params("labels", PROP_PORT)
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        boolean sharing = !result.path(PROP_PORT).asText("").isEmpty();
                        // A screen found by hand (another VNC server) keeps it
                        if (!sharing && own(app).getInt(PORT + hostId, 0) > 0) return;
                        if (sharing != own(app).getBoolean(SEEN + hostId, false)) {
                            setSeen(app, hostId, sharing);
                            changed.run();
                        }
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                    }
                }, new Handler(Looper.getMainLooper()));
    }

    public interface Shared {
        void at(int port, String password);
    }

    /**
     * Where Kodi shares its screen right now, as far as it's known without looking for it or asking anybody: by its add-on,
     * or at the port that was typed in. Silent if it doesn't
     */
    public static void shared(Context context, HostConnection connection, int hostId, Shared shared) {
        if (connection == null) return;
        Context app = context.getApplicationContext();
        new GenericApiMethod("XBMC.GetInfoLabels").params("labels", PROP_PORT, PROP_RUNNING, PROP_PASSWORD, PROP_AUTH)
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        int port = ScreenFinder.parsePort(r.path(PROP_PORT).asText(""));
                        String told = r.path(PROP_PASSWORD).asText(""), typed = password(app, hostId);
                        if (!r.path(PROP_PORT).asText("").isEmpty()) {
                            if (!"true".equals(r.path(PROP_RUNNING).asText(""))) return;
                            boolean asks = "password".equals(r.path(PROP_AUTH).asText(""));
                            if (!told.isEmpty()) shared.at(port, told);
                            else if (!asks || typed != null) shared.at(port, asks ? typed : null);
                        } else if (manualPort(app, hostId) > 0) {
                            shared.at(manualPort(app, hostId), typed);
                        }
                    }

                    @Override
                    public void onError(int errorCode, String description) { }
                }, new Handler(Looper.getMainLooper()));
    }

    static void setSeen(Context context, int hostId, boolean seen) {
        own(context).edit().putBoolean(SEEN + hostId, seen).apply();
    }

    /** The port of a VNC server set by hand for this Kodi, 0 for none */
    static int manualPort(Context context, int hostId) {
        return own(context).getInt(PORT + hostId, 0);
    }

    static void setManualPort(Context context, int hostId, int port) {
        SharedPreferences.Editor e = own(context).edit();
        if (port > 0) e.putInt(PORT + hostId, port);
        else e.remove(PORT + hostId);
        e.apply();
    }

    static String password(Context context, int hostId) {
        return own(context).getString(PASSWORD + hostId, null);
    }

    static void setPassword(Context context, int hostId, String password) {
        SharedPreferences.Editor e = own(context).edit();
        if (password == null || password.isEmpty()) e.remove(PASSWORD + hostId);
        else e.putString(PASSWORD + hostId, password);
        e.apply();
    }

    static boolean hintDone(Context context) {
        return own(context).getBoolean(HINT, false);
    }

    static void setHintDone(Context context) {
        own(context).edit().putBoolean(HINT, true).apply();
    }
}
