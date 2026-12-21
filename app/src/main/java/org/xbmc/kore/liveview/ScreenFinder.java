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
import android.os.Handler;
import android.os.Looper;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Works out how to see Kodi's screen: the VNC Server add-on tells where (and the password, when it shares it);
 * without it, a VNC server set by hand for this Kodi or one on the usual port. When there's none, says what's
 * missing, so the screen can tell the person what to do.
 */
final class ScreenFinder {
    interface Callback {
        void found(Found found);
    }

    static final class Found {
        static final int CONNECT = 0, ADDON_OFF = 1, SHARING_OFF = 2, ADDON_TROUBLE = 3, NEED_ADDON = 4,
                NO_KODI = 5;
        /** Where Kodi runs, for what to suggest: the add-on (LibreELEC, Linux), a VNC server for that system, none */
        static final int LIBREELEC = 0, LINUX = 1, WINDOWS = 2, MAC = 3, ANDROID = 4, APPLE_MOBILE = 5, NO_WAY = 6;

        final int kind;
        int port;
        /** The add-on's or the one typed before, null for none */
        String password;
        /** Kodi's add-on shares the screen (not a VNC server set up some other way) */
        boolean fromAddon;
        /** The add-on asks for a password and doesn't hand it out */
        boolean passwordKept;
        String error;
        int platform;
        /** The repository with the add-on is on Kodi already */
        boolean repositoryThere;

        Found(int kind) {
            this.kind = kind;
        }
    }

    /** While the add-on (re)starts: how long it's given */
    private static final int WAIT_ROUNDS = 8;
    private static final int PROBE_TIMEOUT_MS = 1500;

    private final Context context;
    private final HostConnection connection;
    private final String address;
    private final int hostId;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean cancelled;
    private int round;
    private String osInfo = "";

    ScreenFinder(Context context, HostConnection connection, String address, int hostId, Callback callback) {
        this.context = context.getApplicationContext();
        this.connection = connection;
        this.address = address;
        this.hostId = hostId;
        this.callback = callback;
    }

    void start() {
        askAddon();
    }

    void cancel() {
        cancelled = true;
    }

    private void deliver(Found found) {
        if (cancelled) return;
        main.post(() -> {
            if (!cancelled) callback.found(found);
        });
    }

    private void askAddon() {
        if (cancelled) return;
        new GenericApiMethod("XBMC.GetInfoLabels")
                .params("labels", LiveView.PROP_PORT, LiveView.PROP_RUNNING, LiveView.PROP_PASSWORD,
                        LiveView.PROP_AUTH, LiveView.PROP_ERROR, LiveView.PROP_VERSION, "System.OSVersionInfo")
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        osInfo = r.path("System.OSVersionInfo").asText("");
                        String port = r.path(LiveView.PROP_PORT).asText("");
                        String version = r.path(LiveView.PROP_VERSION).asText("");
                        if (!port.isEmpty()) {
                            if ("true".equals(r.path(LiveView.PROP_RUNNING).asText(""))) {
                                Found f = new Found(Found.CONNECT);
                                f.port = parsePort(port);
                                f.fromAddon = true;
                                String shared = r.path(LiveView.PROP_PASSWORD).asText("");
                                boolean asks = "password".equals(r.path(LiveView.PROP_AUTH).asText(""));
                                f.passwordKept = asks && shared.isEmpty();
                                f.password = !shared.isEmpty() ? shared :
                                             asks ? LiveView.password(context, hostId) : null;
                                LiveView.setSeen(context, hostId, true);
                                deliver(f);
                                return;
                            }
                            String error = r.path(LiveView.PROP_ERROR).asText("");
                            // Starting, or between tries: give it a moment before calling it trouble
                            if (round++ < WAIT_ROUNDS && error.isEmpty()) {
                                main.postDelayed(ScreenFinder.this::askAddon, 1000);
                                return;
                            }
                            Found f = new Found(Found.ADDON_TROUBLE);
                            f.error = error;
                            deliver(f);
                            return;
                        }
                        if (!version.isEmpty()) {
                            deliver(new Found(Found.SHARING_OFF));
                            return;
                        }
                        askInstalled();
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        Found f = new Found(Found.NO_KODI);
                        f.error = description;
                        deliver(f);
                    }
                }, main);
    }

    private void askInstalled() {
        if (cancelled) return;
        new GenericApiMethod("Addons.GetAddonDetails").param("addonid", LiveView.ADDON)
                .param("properties", GenericApiMethod.array().add("enabled"))
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        if (!r.path("addon").path("enabled").asBoolean(true)) {
                            deliver(new Found(Found.ADDON_OFF));
                        } else if (round++ < WAIT_ROUNDS) {
                            // On, but not running (yet): just turned on or installed
                            main.postDelayed(ScreenFinder.this::askAddon, 1000);
                        } else {
                            Found f = new Found(Found.ADDON_TROUBLE);
                            f.error = "";
                            deliver(f);
                        }
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        new Thread(ScreenFinder.this::probe, "LiveViewProbe").start();
                    }
                }, main);
    }

    /** No add-on: a VNC server set by hand for this Kodi, or one on the usual port */
    private void probe() {
        int manual = LiveView.manualPort(context, hostId);
        int port = manual > 0 && answers(address, manual) ? manual :
                   manual != LiveView.DEFAULT_PORT && answers(address, LiveView.DEFAULT_PORT) ? LiveView.DEFAULT_PORT :
                   0;
        if (cancelled) return;
        if (port > 0) {
            Found f = new Found(Found.CONNECT);
            f.port = port;
            f.password = LiveView.password(context, hostId);
            deliver(f);
            return;
        }
        main.post(this::askPlatform);
    }

    /** A VNC server answers there */
    static boolean answers(String host, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), PROBE_TIMEOUT_MS);
            s.setSoTimeout(PROBE_TIMEOUT_MS);
            InputStream in = s.getInputStream();
            byte[] b = new byte[4];
            int n = 0;
            while (n < 4) {
                int r = in.read(b, n, 4 - n);
                if (r < 0) return false;
                n += r;
            }
            return "RFB ".equals(new String(b, StandardCharsets.US_ASCII));
        } catch (Exception e) {
            return false;
        }
    }

    private void askPlatform() {
        if (cancelled) return;
        new GenericApiMethod("XBMC.GetInfoBooleans")
                .params("booleans", "System.Platform.Linux", "System.Platform.Android", "System.Platform.Windows",
                        "System.Platform.UWP", "System.Platform.OSX", "System.Platform.IOS", "System.Platform.TVOS",
                        "System.Platform.Darwin", "System.Platform.WebOS")
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        Found f = new Found(Found.NEED_ADDON);
                        // Most specific first: Android is Linux too, the Xbox's UWP is Windows too
                        if (osInfo.contains("LibreELEC")) f.platform = Found.LIBREELEC;
                        else if (is(r, "System.Platform.Android")) f.platform = Found.ANDROID;
                        else if (is(r, "System.Platform.UWP") || is(r, "System.Platform.WebOS")) f.platform = Found.NO_WAY;
                        else if (is(r, "System.Platform.Windows")) f.platform = Found.WINDOWS;
                        else if (is(r, "System.Platform.IOS") || is(r, "System.Platform.TVOS"))
                            f.platform = Found.APPLE_MOBILE;
                        else if (is(r, "System.Platform.OSX") || is(r, "System.Platform.Darwin")) f.platform = Found.MAC;
                        else if (is(r, "System.Platform.Linux")) f.platform = Found.LINUX;
                        else f.platform = Found.NO_WAY;
                        askRepository(f);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        Found f = new Found(Found.NEED_ADDON);
                        f.platform = osInfo.contains("LibreELEC") ? Found.LIBREELEC : Found.LINUX;
                        askRepository(f);
                    }
                }, main);
    }

    private static boolean is(JsonNode r, String label) {
        return r.path(label).asBoolean(false);
    }

    private void askRepository(Found f) {
        if (cancelled) return;
        new GenericApiMethod("Addons.GetAddonDetails").param("addonid", LiveView.REPOSITORY)
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode r) {
                        f.repositoryThere = true;
                        deliver(f);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        deliver(f);
                    }
                }, main);
    }

    private static int parsePort(String s) {
        try {
            int p = Integer.parseInt(s.trim());
            return p > 0 && p < 65536 ? p : LiveView.DEFAULT_PORT;
        } catch (NumberFormatException e) {
            return LiveView.DEFAULT_PORT;
        }
    }
}
