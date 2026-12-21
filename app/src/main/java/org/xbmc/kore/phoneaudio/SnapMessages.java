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

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Snapcast's binary protocol (as Snapserver speaks it on its stream port, 1704 by default): every message is a
 * 26-byte base (type, ids, sent and received times, payload size), little endian, then its payload.
 */
final class SnapMessages {
    private SnapMessages() { }

    static final int BASE_SIZE = 26;
    static final int CODEC_HEADER = 1, WIRE_CHUNK = 2, SERVER_SETTINGS = 3, TIME = 4, HELLO = 5, CLIENT_INFO = 7,
            ERROR = 8;

    static final class Base {
        int type, id, refersTo;
        /** In the sender's clock, microseconds */
        long sentUs;
        long receivedUs;
        long size;
    }

    static Base readBase(byte[] b) {
        ByteBuffer bb = ByteBuffer.wrap(b, 0, BASE_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        Base m = new Base();
        m.type = bb.getShort() & 0xffff;
        m.id = bb.getShort() & 0xffff;
        m.refersTo = bb.getShort() & 0xffff;
        m.sentUs = readTv(bb);
        m.receivedUs = readTv(bb);
        m.size = bb.getInt() & 0xffffffffL;
        return m;
    }

    /** A whole message: base (sent at sentUs, in our clock) and payload */
    static byte[] message(int type, int id, long sentUs, byte[] payload) {
        ByteBuffer bb = ByteBuffer.allocate(BASE_SIZE + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        bb.putShort((short) type).putShort((short) id).putShort((short) 0);
        putTv(bb, sentUs);
        putTv(bb, 0);
        bb.putInt(payload.length);
        bb.put(payload);
        return bb.array();
    }

    /** A JSON payload (Hello, Client Info): its size, then the text */
    static byte[] json(String json) {
        byte[] text = json.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(4 + text.length).order(ByteOrder.LITTLE_ENDIAN).putInt(text.length).put(text)
                         .array();
    }

    /** A Time request: the latency field is the server's to fill in */
    static byte[] timeRequest() {
        return new byte[8];
    }

    static ByteBuffer payload(byte[] p) {
        return ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN);
    }

    /** A size-prefixed string (JSON, codec name, error) */
    static String readString(ByteBuffer p) {
        int n = p.getInt();
        if (n < 0 || n > p.remaining()) throw new IllegalArgumentException("Bad string size " + n);
        byte[] text = new byte[n];
        p.get(text);
        return new String(text, StandardCharsets.UTF_8);
    }

    /** A size-prefixed block of bytes (codec header, audio chunk) */
    static byte[] readBytes(ByteBuffer p) {
        int n = p.getInt();
        if (n < 0 || n > p.remaining()) throw new IllegalArgumentException("Bad block size " + n);
        byte[] data = new byte[n];
        p.get(data);
        return data;
    }

    /** A time: seconds and microseconds, as microseconds */
    static long readTv(ByteBuffer bb) {
        int sec = bb.getInt();
        int usec = bb.getInt();
        return sec * 1_000_000L + usec;
    }

    static void putTv(ByteBuffer bb, long us) {
        bb.putInt((int) Math.floorDiv(us, 1_000_000L));
        bb.putInt((int) Math.floorMod(us, 1_000_000L));
    }
}
