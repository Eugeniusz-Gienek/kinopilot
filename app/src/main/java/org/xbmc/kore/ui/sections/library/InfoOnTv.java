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
import org.xbmc.kore.phoneaudio.AddonOnTv;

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
    /** So many key presses are on their way at once */
    private static final int PRESSES = 10;
    private static final int ROUNDS = 14;
    private static final long LOAD_MS = 20_000, READ_MS = 10_000;

    private final HostConnection connection;
    private final Handler main;
    private final String folder, file;
    private final StillWanted wanted;
    private final Done done;
    private long loadUntil;
    private int count, round;
    /** The control that is the list, for noticing when the focus has gone elsewhere */
    private String list;
    /** In a grid: how many columns it has; 0 when not known yet */
    private int columns;
    /** Without columns it's one line: from top to bottom, or from left to right. Which one shows after a first step */
    private boolean sideways, sure;
    private Integer before;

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

    /** Also brings the focus back to the list, which stays where it was */
    private void open() {
        activate();
        loadUntil = System.currentTimeMillis() + LOAD_MS;
        main.postDelayed(this::waitForList, 1000);
    }

    private void activate() {
        new GenericApiMethod("GUI.ActivateWindow").param("window", "videos")
                .param("parameters", GenericApiMethod.array().add(folder).add("return")).execute(connection, null, null);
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
                            AddonOnTv.unlessOpen(connection, main, "videos", InfoOnTv.this::activate);
                            main.postDelayed(InfoOnTv.this::waitForList, 1000);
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

    private void move(final int distance) {
        if (distance == 0) {
            press();
            return;
        }
        if (++round > ROUNDS) {
            done.onDone(false);
            return;
        }
        new GenericApiMethod("XBMC.GetInfoLabels")
                .params("labels", CONTROL, "Container.Column", "Container.Row", "Container.Position")
                .execute(connection, new Answer() {
                    @Override
                    public void onSuccess(JsonNode at) {
                        String control = at.path(CONTROL).asText("");
                        if (list == null) list = control;
                        if (!list.equals(control)) {
                            // That way is out of the list, so it goes the other way
                            if (!sure) sideways = !sideways;
                            before = null;
                            open();
                        } else if (at.path("Container.Column").asText("").isEmpty()) {
                            inLine(distance);
                        } else {
                            inGrid(distance, at.path("Container.Column").asInt(), at.path("Container.Row").asInt(),
                                   at.path("Container.Position").asInt());
                        }
                    }
                }, main);
    }

    private static final String CONTROL = "System.CurrentControlID";

    private void inLine(int distance) {
        // A first step shows whether it's the right direction
        if (!sure && before != null) {
            if (distance != before) sure = true;
            else sideways = !sideways;
        }
        before = distance;
        keys(sideways ? (distance > 0 ? "Right" : "Left") : (distance > 0 ? "Down" : "Up"), sure ? Math.abs(distance) : 1);
    }

    private void inGrid(int distance, int column, int row, int position) {
        if (row > 0) columns = (position - column) / row;
        if (columns <= 0) {
            // In the first row it can't be told yet; and when there's no other one, it doesn't matter
            if (before == null) {
                before = distance;
                keys("Down", 1);
                return;
            }
            columns = Integer.MAX_VALUE / 2;
        }
        int rows = Math.floorDiv(column + distance, columns), to = Math.floorMod(column + distance, columns);
        // Left first and right last: the last row may be short
        if (to < column) keys("Left", column - to);
        else if (rows != 0) keys(rows > 0 ? "Down" : "Up", Math.abs(rows));
        else keys("Right", to - column);
    }

    /** Presses a key so many times, then looks where that got to */
    private void keys(final String key, final int times) {
        if (!wanted.stillWanted()) return;
        if (times <= 0) {
            main.postDelayed(() -> locate(0), 500);
            return;
        }
        final int now = Math.min(times, PRESSES);
        final int[] answered = {0};
        for (int i = 0; i < now; i++) {
            new GenericApiMethod("Input." + key).execute(connection, new Answer() {
                @Override
                public void onSuccess(JsonNode result) {
                    if (++answered[0] == now) keys(key, times - now);
                }
            }, main);
        }
    }

    private void press() {
        new GenericApiMethod("Input.Info").execute(connection, null, null);
        readUntil = System.currentTimeMillis() + READ_MS;
        main.postDelayed(this::waitForInfo, 1000);
    }

    private long readUntil;
    private static final String INFO = "Window.IsActive(movieinformation)", KEYBOARD = "Window.IsActive(virtualkeyboard)";

    /** What Kodi read is on the TV then. Leaves it as it was: Kodi opens nothing else while that's there */
    private void waitForInfo() {
        new GenericApiMethod("XBMC.GetInfoBooleans").params("booleans", INFO, KEYBOARD)
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        // The keyboard: it couldn't make anything of the .nfo, and asks what to look for
                        boolean up = result.path(INFO).asBoolean(false) || result.path(KEYBOARD).asBoolean(false);
                        if (up) new GenericApiMethod("Input.Back").execute(connection, null, null);
                        if (up || System.currentTimeMillis() > readUntil) main.postDelayed(() -> done.onDone(true), 500);
                        else main.postDelayed(InfoOnTv.this::waitForInfo, 500);
                    }

                    @Override
                    public void onError(int errorCode, String description) { done.onDone(true); }
                }, main);
    }
}
