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
package org.xbmc.kore.ui.sections.library;

import android.os.Handler;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.ArrayList;
import java.util.List;

/**
 * Has Kodi read a video's .nfo now, the way a person does on the TV: opens the folder there, goes to the video and presses
 * Information. A library update isn't enough for that: in a folder with subfolders Kodi goes by the videos' names, sizes
 * and dates only, so an .nfo that came later changes nothing for it.
 */
final class InfoOnTv {
    interface Done {
        /** @param pressed Whether it got as far as pressing Information on the video */
        void onDone(boolean pressed);
    }

    interface StillWanted {
        boolean stillWanted();
    }

    /** So many items are asked about at once */
    private static final int BATCH = 100;
    private static final int ROUNDS = 6;
    private static final long LOAD_MS = 15_000, READ_MS = 5_000;

    private final HostConnection connection;
    private final Handler main;
    private final String folder, file;
    private final StillWanted wanted;
    private final Done done;
    private long loadUntil;
    private int count, round, lastDistance = Integer.MAX_VALUE;
    /** In a view with several columns, down and up go by rows: right and left then */
    private boolean sideways;

    private InfoOnTv(HostConnection connection, Handler main, String folder, String file, StillWanted wanted, Done done) {
        this.connection = connection;
        this.main = main;
        this.folder = folder;
        this.file = file;
        this.wanted = wanted;
        this.done = done;
    }

    static void read(HostConnection connection, Handler main, String folder, String file, StillWanted wanted, Done done) {
        new InfoOnTv(connection, main, folder, file, wanted, done).open();
    }

    private void open() {
        new GenericApiMethod("GUI.ActivateWindow").param("window", "videos")
                .param("parameters", GenericApiMethod.array().add(folder).add("return")).execute(connection, null, null);
        loadUntil = System.currentTimeMillis() + LOAD_MS;
        main.postDelayed(this::waitForList, 1000);
    }

    private static String trimmed(String p) {
        return p.endsWith("/") || p.endsWith("\\") ? p.substring(0, p.length() - 1) : p;
    }

    private abstract class Answer implements ApiCallback<JsonNode> {
        @Override
        public void onError(int errorCode, String description) { done.onDone(false); }
    }

    private void waitForList() {
        if (!wanted.stillWanted()) return;
        new GenericApiMethod("XBMC.GetInfoLabels").params("labels", "Container.FolderPath", "Container.NumItems")
                .execute(connection, new Answer() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        count = result.path("Container.NumItems").asInt(0);
                        if (count > 0 && trimmed(result.path("Container.FolderPath").asText("")).equalsIgnoreCase(trimmed(folder))) {
                            main.postDelayed(() -> locate(0), 500);
                        } else if (System.currentTimeMillis() > loadUntil) {
                            done.onDone(false);
                        } else {
                            main.postDelayed(InfoOnTv.this::waitForList, 500);
                        }
                    }
                }, main);
    }

    private static String label(int d) {
        return "Container.ListItemNoWrap(" + d + ").FileNameAndPath";
    }

    /** Where the video is, counted from the selected item: looks around it, then further and further away */
    private void locate(final int from) {
        if (!wanted.stillWanted()) return;
        final int to = from + BATCH / 2;
        List<String> labels = new ArrayList<>();
        for (int d = from; d < to; d++) {
            labels.add(label(d));
            if (d > 0) labels.add(label(-d));
        }
        new GenericApiMethod("XBMC.GetInfoLabels").params("labels", labels.toArray(new String[0]))
                .execute(connection, new Answer() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        for (int d = from; d < to; d++) {
                            if (file.equals(result.path(label(d)).asText(null))) {
                                move(d);
                                return;
                            }
                            if (d > 0 && file.equals(result.path(label(-d)).asText(null))) {
                                move(-d);
                                return;
                            }
                        }
                        // One more than Kodi counts: "..", and all of them may be on one side
                        if (to > count + 1) done.onDone(false);
                        else locate(to);
                    }
                }, main);
    }

    private void move(int distance) {
        if (distance == 0) {
            press();
            return;
        }
        if (++round > ROUNDS) {
            done.onDone(false);
            return;
        }
        if (Math.abs(distance) >= lastDistance) sideways = true;
        lastDistance = Math.abs(distance);
        String key = sideways ? (distance > 0 ? "Input.Right" : "Input.Left") : (distance > 0 ? "Input.Down" : "Input.Up");
        for (int i = 0; i < Math.abs(distance); i++) new GenericApiMethod(key).execute(connection, null, null);
        main.postDelayed(() -> locate(0), 600 + 40L * Math.abs(distance));
    }

    private void press() {
        new GenericApiMethod("Input.Info").execute(connection, null, null);
        main.postDelayed(() -> {
            // What it read is on the TV now; leaves it as it was
            new GenericApiMethod("XBMC.GetInfoBooleans").params("booleans", "Window.IsActive(movieinformation)")
                    .execute(connection, new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode result) {
                            if (result.path("Window.IsActive(movieinformation)").asBoolean(false))
                                new GenericApiMethod("Input.Back").execute(connection, null, null);
                        }

                        @Override
                        public void onError(int errorCode, String description) { }
                    }, main);
            done.onDone(true);
        }, READ_MS);
    }
}
