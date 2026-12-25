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

import androidx.annotation.Nullable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.UUID;

/**
 * The add-on "Music Videos by File Name" on Kodi, an information provider that needs no .nfo files: whether it's there, what
 * it says about a folder, and having it used for one. It answers in a property of Kodi's home window.
 */
final class FileNamesAddon {
    static final String ID = "metadata.musicvideos.filenames", TYPE = "xbmc.metadata.scraper.musicvideos";
    static final String REPOSITORY = "repository.eugeniusz-gienek";
    static final String REPOSITORY_URL = "https://eugeniusz-gienek.github.io/kodi-addons/";
    private static final String ANSWER = "Window(Home).Property(filenames.answer)", VERSION = "Window(Home).Property(filenames.version)";
    private static final int TRIES = 12, BETWEEN_MS = 500;

    enum State {
        /** Not on Kodi, and Kodi doesn't know where to get it from */
        UNKNOWN_TO_KODI,
        NOT_INSTALLED,
        SWITCHED_OFF,
        /** It's there, but doesn't answer: just installed, or a version from before it talked to apps */
        SILENT,
        /** Kodi takes this folder's music videos by their file name */
        IN_USE,
        /** The folder has music videos, but only with an .nfo file */
        LOCAL_ONLY,
        /** Music videos, with some other information provider */
        OTHER_PROVIDER,
        /** Films or TV shows */
        FILMS,
        /** Kodi doesn't look into this folder at all */
        NO_CONTENT,
        /** Kodi's library is on a database server, where the add-on can't change it */
        ON_A_SERVER,
        UNREACHABLE
    }

    interface Told {
        /** @param folder The one that decides: the folder asked about, or one it's in */
        void onTold(State state, String folder);
    }

    private final HostConnection connection;
    private final Handler main;

    FileNamesAddon(HostConnection connection, Handler main) {
        this.connection = connection;
        this.main = main;
    }

    /** What's the matter with this folder */
    void about(final String folder, final Told told) {
        new GenericApiMethod("Addons.GetAddonDetails").param("addonid", ID).params("properties", "enabled")
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        if (result.path("addon").path("enabled").asBoolean(true)) talk("filenames.about", folder, told);
                        else told.onTold(State.SWITCHED_OFF, folder);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        if (errorCode != org.xbmc.kore.jsonrpc.ApiException.API_ERROR) told.onTold(State.UNREACHABLE, folder);
                        else lookForRepository(folder, told);
                    }
                }, main);
    }

    private void lookForRepository(final String folder, final Told told) {
        new GenericApiMethod("Addons.GetAddonDetails").param("addonid", REPOSITORY)
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) { told.onTold(State.NOT_INSTALLED, folder); }

                    @Override
                    public void onError(int errorCode, String description) { told.onTold(State.UNKNOWN_TO_KODI, folder); }
                }, main);
    }

    /** Has it used for the folder; to be confirmed by the person before */
    void use(String folder, Told told) {
        talk("filenames.use", folder, told);
    }

    void switchOn(final Runnable done) {
        new GenericApiMethod("Addons.SetAddonEnabled").param("addonid", ID).param("enabled", true)
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) { done.run(); }

                    @Override
                    public void onError(int errorCode, String description) { done.run(); }
                }, main);
    }

    private void talk(String message, final String folder, final Told told) {
        final String id = UUID.randomUUID().toString();
        new GenericApiMethod("JSONRPC.NotifyAll").param("sender", "kinopilot").param("message", message)
                .param("data", GenericApiMethod.object().put("id", id).put("folder", folder))
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) { listen(id, folder, TRIES, told); }

                    @Override
                    public void onError(int errorCode, String description) { told.onTold(State.UNREACHABLE, folder); }
                }, main);
    }

    private void listen(final String id, final String folder, final int tries, final Told told) {
        main.postDelayed(() -> new GenericApiMethod("XBMC.GetInfoLabels").params("labels", ANSWER, VERSION)
                .execute(connection, new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        JsonNode answer = parse(result.path(ANSWER).asText(""));
                        if (answer != null && id.equals(answer.path("id").asText())) {
                            told.onTold(stateOf(answer.path("state").asText()), answer.path("folder").asText(folder));
                        } else if (tries <= 1 || result.path(VERSION).asText("").isEmpty()) {
                            // Without a version there's nobody who'd answer
                            told.onTold(State.SILENT, folder);
                        } else {
                            listen(id, folder, tries - 1, told);
                        }
                    }

                    @Override
                    public void onError(int errorCode, String description) { told.onTold(State.UNREACHABLE, folder); }
                }, main), BETWEEN_MS);
    }

    @Nullable
    private static JsonNode parse(String text) {
        try {
            return text.isEmpty() ? null : new ObjectMapper().readTree(text);
        } catch (Exception e) {
            return null;
        }
    }

    static State stateOf(String word) {
        switch (word) {
            case "ours": return State.IN_USE;
            case "local": return State.LOCAL_ONLY;
            case "other": return State.OTHER_PROVIDER;
            case "films": return State.FILMS;
            case "none": return State.NO_CONTENT;
            case "unavailable": return State.ON_A_SERVER;
            default: return State.SILENT;
        }
    }
}
