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
package org.xbmc.kore.phoneaudio;

import android.os.Handler;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.ArrayList;
import java.util.List;

/**
 * Gets an add-on's page up on the TV, so the person only presses Install: Kodi's add-on browser where the add-on is
 * listed once (its repository's category; Kodi's search lists every version it knows, all alike), Kodi's selection
 * moved onto it (the newest, if listed more than once), and its page opened.
 * <p>
 * Only window opening and key presses, which Kodi doesn't wait on; what's on screen is read over HTTP
 * (HostConnection sends GUI and info label calls there).
 */
public final class AddonOnTv {
    public interface Done {
        /** @param onItsPage The add-on's page is open; false: the browser is (or may be) up, the rest is the person's */
        void done(boolean onItsPage);
    }

    public interface StillWanted {
        boolean stillWanted();
    }

    static final String LE_REPO = "repository.libreelec.tv";
    /** How far up and down the list it looks for the add-on */
    private static final int REACH = 50;
    private static final int ROUNDS = 4;
    private static final long LOAD_WAIT_MS = 20000;

    private final HostConnection connection;
    private final Handler main;
    private final String addonId, type, search;
    private final String[] repositories;
    private int repository;
    private final StillWanted wanted;
    private final Done done;
    private String path;
    private long loadUntil;
    private int round;
    /** Down/up moved by whole rows (a grid of icons): move by right/left instead */
    private boolean sideways;
    private int lastDistance = Integer.MAX_VALUE;

    private AddonOnTv(HostConnection connection, Handler main, String addonId, String type, String search,
                      String[] repositories, StillWanted wanted, Done done) {
        this.connection = connection;
        this.repositories = repositories;
        this.main = main;
        this.addonId = addonId;
        this.type = type;
        this.search = search;
        this.wanted = wanted;
        this.done = done;
    }

    /**
     * @param type The add-on's type, its category in the repository (xbmc.service)
     * @param search What to search for when LibreELEC's repository isn't there
     */
    static void show(HostConnection connection, Handler main, String addonId, String type, String search,
                     StillWanted wanted, Done done) {
        show(connection, main, addonId, type, search, new String[]{LE_REPO}, wanted, done);
    }

    /**
     * @param repositories Where it is offered, tried in turn: the first one installed on Kodi is opened. An
     *                     add-on browser folder (addons://...) is opened as it is.
     */
    public static void show(HostConnection connection, Handler main, String addonId, String type, String search,
                            String[] repositories, StillWanted wanted, Done done) {
        new AddonOnTv(connection, main, addonId, type, search, repositories, wanted, done).begin();
    }

    private void begin() {
        if (repository >= repositories.length) {
            open("addons://search/" + search);
            return;
        }
        String repo = repositories[repository];
        // A folder of Kodi's add-on browser (the installed ones: addons://user/...)
        if (repo.startsWith("addons://")) {
            open(repo);
            return;
        }
        new GenericApiMethod("Addons.GetAddonDetails").param("addonid", repo)
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        open("addons://" + repo + "/" + type + "/");
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        repository++;
                        begin();
                    }
                }, main);
    }

    private void open(String folder) {
        if (!wanted.stillWanted()) return;
        path = folder;
        activate();
        loadUntil = System.currentTimeMillis() + LOAD_WAIT_MS;
        main.postDelayed(this::waitForList, 700);
    }

    private void activate() {
        new GenericApiMethod("GUI.ActivateWindow").param("window", "addonbrowser")
                .param("parameters", GenericApiMethod.array().add(path))
                .execute(connection, null, null);
    }

    /** Kodi refuses to open a window while a dialog is up: to be asked again then, for when that's gone */
    public static void unlessOpen(HostConnection connection, Handler main, String window, Runnable then) {
        final String open = "Window.IsActive(" + window + ")";
        new GenericApiMethod("XBMC.GetInfoBooleans").params("booleans", open).execute(connection, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                if (!result.path(open).asBoolean(true)) then.run();
            }

            @Override
            public void onError(int errorCode, String description) { }
        }, main);
    }

    private static String trimmed(String p) {
        return p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }

    /** Until the browser shows that folder, filled */
    private void waitForList() {
        if (!wanted.stillWanted()) return;
        new GenericApiMethod("XBMC.GetInfoLabels").params("labels", "Container.FolderPath", "Container.NumItems")
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        String folder = result.path("Container.FolderPath").asText("");
                        String count = result.path("Container.NumItems").asText("");
                        if (trimmed(folder).equalsIgnoreCase(trimmed(path)) && !count.isEmpty() && !"0".equals(count)) {
                            main.postDelayed(AddonOnTv.this::locate, 300);
                        } else {
                            again();
                        }
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        again();
                    }

                    void again() {
                        if (System.currentTimeMillis() > loadUntil) {
                            done.done(false);
                        } else {
                            unlessOpen(connection, main, "addonbrowser", AddonOnTv.this::activate);
                            main.postDelayed(AddonOnTv.this::waitForList, 1000);
                        }
                    }
                }, main);
    }

    /** Where the add-on is in the list, from the selected item: 0 there, 3 three below, -2 two above */
    private void locate() {
        if (!wanted.stillWanted()) return;
        List<String> labels = new ArrayList<>();
        for (int d = -REACH; d <= REACH; d++) {
            labels.add(idLabel(d));
            labels.add(versionLabel(d));
        }
        new GenericApiMethod("XBMC.GetInfoLabels").params("labels", labels.toArray(new String[0]))
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        Integer best = null;
                        String bestVersion = null;
                        for (int d = -REACH; d <= REACH; d++) {
                            if (!addonId.equals(result.path(idLabel(d)).asText(""))) continue;
                            String version = result.path(versionLabel(d)).asText("");
                            int c = bestVersion == null ? 1 : compareVersions(version, bestVersion);
                            if (c > 0 || (c == 0 && Math.abs(d) < Math.abs(best))) {
                                best = d;
                                bestVersion = version;
                            }
                        }
                        if (best == null) done.done(false);
                        else if (best == 0) openPage();
                        else move(best);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        done.done(false);
                    }
                }, main);
    }

    private static String idLabel(int d) {
        return "Container.ListItemNoWrap(" + d + ").Property(Addon.ID)";
    }

    private static String versionLabel(int d) {
        return "Container.ListItemNoWrap(" + d + ").AddonVersion";
    }

    private void move(int distance) {
        if (++round > ROUNDS) {
            done.done(false);
            return;
        }
        // No closer than before: down/up go by rows here
        if (Math.abs(distance) >= lastDistance) sideways = true;
        lastDistance = Math.abs(distance);
        String key = sideways ? (distance > 0 ? "Input.Right" : "Input.Left") :
                     (distance > 0 ? "Input.Down" : "Input.Up");
        for (int i = 0; i < Math.abs(distance); i++) {
            new GenericApiMethod(key).execute(connection, null, null);
        }
        main.postDelayed(this::locate, 600 + 40L * Math.abs(distance));
    }

    private void openPage() {
        if (!wanted.stillWanted()) return;
        new GenericApiMethod("Input.Select").execute(connection, null, null);
        main.postDelayed(() -> new GenericApiMethod("XBMC.GetInfoBooleans")
                .params("booleans", "Window.IsActive(addoninformation)")
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        done.done(result.path("Window.IsActive(addoninformation)").asBoolean(false));
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        done.done(false);
                    }
                }, main), 1200);
    }

    /** Dotted versions, numbers compared as numbers (0.34.0.10 after 0.34.0.9) */
    static int compareVersions(String a, String b) {
        String[] x = a.split("[^0-9]+"), y = b.split("[^0-9]+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long p = i < x.length && !x[i].isEmpty() ? parse(x[i]) : 0;
            long q = i < y.length && !y[i].isEmpty() ? parse(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static long parse(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
