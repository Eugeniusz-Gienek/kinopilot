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

import android.os.Build;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;

/**
 * A Snapcast client: connects to Snapserver's stream port, says hello, keeps its clock in step with the server's,
 * and plays what it sends (see Player), at our own delay rather than Snapserver's buffer (a second, made for
 * several rooms in step; here the picture on the TV is what the sound has to keep up with).
 */
final class SnapClient {
    /** When sound last came from Snapserver (elapsedRealtime), 0 before any. It sends sound while its stream gets
     *  some, silence too, so none at all while Kodi plays means Kodi's sound doesn't reach it */
    long lastChunkAt() {
        return lastChunkAt;
    }

    interface Listener {
        /** Connected and introduced: the server knows the client now */
        void onConnected();

        /** It ended (not by stop()): why, for the person */
        void onFailed(String reason);

        /** Snapserver sends a codec this can't play */
        void onUnsupportedCodec(String codec);
    }

    private static final int MAX_MESSAGE = 4 * 1024 * 1024;

    private final String host;
    private final int port;
    private final String clientId;
    private final Listener listener;
    private final TimeSync time = new TimeSync();
    private volatile long delayUs;
    /** When sound last came (elapsedRealtime), 0 before any */
    private volatile long lastChunkAt;
    private volatile boolean running;
    private volatile Socket socket;
    private OutputStream out;
    private int nextId = 1;
    @Nullable private Decoder decoder;
    @Nullable private volatile Player player;
    private int volume = 100;
    private boolean muted;

    SnapClient(String host, int port, String clientId, long delayUs, Listener listener) {
        this.host = host;
        this.port = port;
        this.clientId = clientId;
        this.delayUs = delayUs;
        this.listener = listener;
    }

    void start() {
        running = true;
        new Thread(this::run, "phone-audio-client").start();
    }

    void stop() {
        running = false;
        closeSocket();
    }

    void setDelayUs(long delayUs) {
        this.delayUs = delayUs;
        Player p = player;
        if (p != null) p.setDelayUs(delayUs);
    }

    /** Our clock is System.nanoTime(), in microseconds; the server only ever sees it in what it echoes */
    static long nowUs() {
        return System.nanoTime() / 1000L;
    }

    private void run() {
        String failure = null;
        try {
            Socket s = new Socket();
            socket = s;
            s.connect(new InetSocketAddress(host, port), 5000);
            s.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 64 * 1024));
            out = s.getOutputStream();
            send(SnapMessages.HELLO, SnapMessages.json(hello()));
            startTimeSync();
            listener.onConnected();
            byte[] base = new byte[SnapMessages.BASE_SIZE];
            while (running) {
                in.readFully(base);
                long receivedUs = nowUs();
                SnapMessages.Base b = SnapMessages.readBase(base);
                if (b.size > MAX_MESSAGE) throw new IOException("Message too big: " + b.size);
                byte[] payload = new byte[(int) b.size];
                in.readFully(payload);
                handle(b, receivedUs, payload);
            }
        } catch (IOException | RuntimeException | JSONException e) {
            if (running) failure = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
        } finally {
            running = false;
            closeSocket();
            Player p = player;
            player = null;
            if (p != null) p.release();
            if (decoder != null) decoder.release();
            decoder = null;
        }
        if (failure != null) listener.onFailed(failure);
    }

    private void handle(SnapMessages.Base b, long receivedUs, byte[] payload) throws JSONException {
        ByteBuffer p = SnapMessages.payload(payload);
        switch (b.type) {
            case SnapMessages.TIME: {
                long toServerUs = SnapMessages.readTv(p);
                time.add(toServerUs, receivedUs - b.sentUs);
                break;
            }
            case SnapMessages.SERVER_SETTINGS: {
                JSONObject settings = new JSONObject(SnapMessages.readString(p));
                volume = settings.optInt("volume", 100);
                muted = settings.optBoolean("muted", false);
                Player pl = player;
                if (pl != null) pl.setVolume(volume, muted);
                break;
            }
            case SnapMessages.CODEC_HEADER: {
                String codec = SnapMessages.readString(p);
                byte[] header = SnapMessages.readBytes(p);
                Player old = player;
                player = null;
                if (old != null) old.release();
                if (decoder != null) decoder.release();
                decoder = null;
                try {
                    decoder = Decoder.create(codec, header);
                } catch (IOException e) {
                    running = false;
                    listener.onUnsupportedCodec(codec);
                    closeSocket();
                    return;
                }
                Player pl = new Player(decoder.format, time, delayUs);
                pl.setVolume(volume, muted);
                player = pl;
                break;
            }
            case SnapMessages.WIRE_CHUNK: {
                lastChunkAt = android.os.SystemClock.elapsedRealtime();
                long serverUs = SnapMessages.readTv(p);
                byte[] data = SnapMessages.readBytes(p);
                Decoder d = decoder;
                Player pl = player;
                if (d != null && pl != null) d.decode(data, serverUs, pl::enqueue);
                break;
            }
            case SnapMessages.ERROR: {
                p.getInt();
                String error = SnapMessages.readString(p);
                String details = p.remaining() >= 4 ? SnapMessages.readString(p) : "";
                running = false;
                listener.onFailed(details.isEmpty() ? error : error + ": " + details);
                closeSocket();
                break;
            }
            default:
                break;
        }
    }

    /** Quickly at first, so the clock is right before the sound starts; then every second */
    private void startTimeSync() {
        Thread t = new Thread(() -> {
            int quick = 50;
            while (running) {
                try {
                    send(SnapMessages.TIME, SnapMessages.timeRequest());
                    Thread.sleep(quick-- > 0 ? 20 : 1000);
                } catch (IOException | InterruptedException e) {
                    return;
                }
            }
        }, "phone-audio-time");
        t.setDaemon(true);
        t.start();
    }

    private void send(int type, byte[] payload) throws IOException {
        OutputStream o = out;
        if (o == null) throw new IOException("Not connected");
        synchronized (this) {
            o.write(SnapMessages.message(type, nextId++ & 0xffff, nowUs(), payload));
            o.flush();
        }
    }

    private String hello() throws JSONException {
        JSONObject j = new JSONObject();
        j.put("Arch", Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "android");
        j.put("ClientName", "Kinopilot");
        j.put("HostName", Build.MODEL);
        j.put("ID", clientId);
        j.put("Instance", 1);
        j.put("MAC", "00:00:00:00:00:00");
        j.put("OS", "Android " + Build.VERSION.RELEASE);
        j.put("SnapStreamProtocolVersion", 2);
        j.put("Version", "0.35.0");
        return j.toString();
    }

    private void closeSocket() {
        Socket s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }
}
