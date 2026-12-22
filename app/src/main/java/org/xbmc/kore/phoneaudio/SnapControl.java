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

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Snapserver's control port (JSON-RPC, a message per line; 1705 by default): puts our client on the stream that
 * carries Kodi's sound, adding that stream if the Snapserver add-on was set to stream something else.
 */
final class SnapControl implements Closeable {
    /** Where LibreELEC's Snapserver add-on has Kodi's sound go (its PulseAudio "Snapserver" output) */
    static final String KODI_PIPE = "/tmp/snapkodi";
    /** Our own stream on it, when there's none: plain PCM in short chunks, for the least delay */
    static final String KODI_STREAM_URI =
            "pipe://" + KODI_PIPE + "?name=Kodi&codec=pcm&chunk_ms=20&sampleformat=48000:16:2";

    private final Socket socket;
    private final BufferedReader in;
    private final OutputStream out;
    private int lastId;

    SnapControl(String host, int port) throws IOException {
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 5000);
        socket.setSoTimeout(5000);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        out = socket.getOutputStream();
    }

    /** Calls a method and waits for its answer (notifications in between are skipped) */
    Object call(String method, @Nullable JSONObject params) throws IOException, JSONException {
        int id = ++lastId;
        JSONObject request = new JSONObject().put("id", id).put("jsonrpc", "2.0").put("method", method);
        if (params != null) request.put("params", params);
        out.write((request + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
        while (true) {
            String line = in.readLine();
            if (line == null) throw new IOException("Snapserver closed the connection");
            line = line.trim();
            if (line.isEmpty() || !line.startsWith("{")) continue;
            JSONObject answer = new JSONObject(line);
            if (answer.optInt("id", -1) != id) continue;
            JSONObject error = answer.optJSONObject("error");
            if (error != null) throw new IOException(error.optString("message", "Snapserver error"));
            return answer.opt("result");
        }
    }

    JSONObject status() throws IOException, JSONException {
        Object result = call("Server.GetStatus", null);
        if (!(result instanceof JSONObject)) throw new IOException("Snapserver sent no status");
        return (JSONObject) result;
    }

    /**
     * Puts the client (once Snapserver lists it) on the stream with Kodi's sound
     * @return The stream's id
     */
    String listenToKodi(String clientId) throws IOException, JSONException, InterruptedException {
        JSONObject status = status();
        String stream = kodiStream(status);
        if (stream == null) {
            stream = addedStream(call("Stream.AddStream", new JSONObject().put("streamUri", KODI_STREAM_URI)));
            if (stream == null) throw new IOException("Snapserver didn't add the stream");
            status = status();
        }
        // The client shows up a moment after it said hello
        String[] group = groupOf(status, clientId);
        for (int i = 0; group == null && i < 20; i++) {
            Thread.sleep(250);
            group = groupOf(status(), clientId);
        }
        if (group == null) throw new IOException("Snapserver doesn't list this phone");
        if (!stream.equals(group[1])) {
            call("Group.SetStream", new JSONObject().put("id", group[0]).put("stream_id", stream));
        }
        return stream;
    }

    /** The id of the stream Stream.AddStream made: Snapserver answers {"id": ...} (stream_id taken as well) */
    @VisibleForTesting
    @Nullable
    static String addedStream(@Nullable Object result) {
        if (!(result instanceof JSONObject)) return null;
        JSONObject r = (JSONObject) result;
        String id = r.optString("id", "");
        if (id.isEmpty()) id = r.optString("stream_id", "");
        return id.isEmpty() ? null : id;
    }

    /** The stream reading Kodi's sound, or null */
    @VisibleForTesting
    @Nullable
    static String kodiStream(JSONObject status) {
        JSONArray streams = status.optJSONObject("server") != null ?
                            status.optJSONObject("server").optJSONArray("streams") : null;
        if (streams == null) return null;
        for (int i = 0; i < streams.length(); i++) {
            JSONObject s = streams.optJSONObject(i);
            if (s == null) continue;
            JSONObject uri = s.optJSONObject("uri");
            String path = uri != null ? uri.optString("path", "") : "";
            String raw = uri != null ? uri.optString("raw", "") : "";
            if (KODI_PIPE.equals(path) || raw.contains(KODI_PIPE + "?") || raw.endsWith(KODI_PIPE)) {
                return s.optString("id", null);
            }
        }
        return null;
    }

    /** {group id, its stream} of the group the client is in, or null when it isn't listed (yet) */
    @VisibleForTesting
    @Nullable
    static String[] groupOf(JSONObject status, String clientId) {
        JSONObject server = status.optJSONObject("server");
        JSONArray groups = server != null ? server.optJSONArray("groups") : null;
        if (groups == null) return null;
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            JSONArray clients = g != null ? g.optJSONArray("clients") : null;
            if (clients == null) continue;
            for (int j = 0; j < clients.length(); j++) {
                JSONObject c = clients.optJSONObject(j);
                if (c != null && clientId.equals(c.optString("id"))) {
                    return new String[] {g.optString("id"), g.optString("stream_id")};
                }
            }
        }
        return null;
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
