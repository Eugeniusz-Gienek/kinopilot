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

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A VNC (RFB) client: connects, answers the password check, asks for 32-bit pixels and the encodings it knows
 * (Tight JPEG when the server is kmsvnc, ZRLE, CopyRect, Raw, the screen size changing), keeps Kodi's screen up to
 * date in a Framebuffer, and sends the pointer and keys.
 * <p>
 * Plain Java: the JPEG decoding comes from outside (Android's on the phone).
 */
public final class RfbClient {
    public interface Listener {
        void onConnected(String name, int width, int height);

        void onResized(int width, int height);

        /** An update is in: this part changed (called on the client's thread) */
        void onUpdate(int x, int y, int w, int h);

        /**
         * It ended
         * @param error null when stopped on purpose
         * @param needsPassword the server asks for a password that wasn't given, or the one given was wrong
         */
        void onClosed(String error, boolean needsPassword);
    }

    public interface JpegDecoder {
        /** Decodes a JPEG into the pixels at offset, row stride; false when it can't */
        boolean decode(byte[] data, int length, int[] pixels, int offset, int stride, int w, int h);
    }

    /**
     * How the error starts when the server only offers logins this client doesn't speak (TightVNC 4's own
     * password check, Apple's): the list of what it offered follows
     */
    public static final String UNSUPPORTED_LOGIN = "unsupported security types:";

    static final int ENC_RAW = 0, ENC_COPYRECT = 1, ENC_TIGHT = 7, ENC_ZRLE = 16, ENC_DESKTOP_SIZE = -223,
            ENC_QUALITY_0 = -32;
    /** Tight JPEG quality level (0-9): 6 is what kmsvnc and TigerVNC take by default */
    static final int JPEG_QUALITY = 6;

    private final String host;
    private final int port;
    private final String password;
    private final JpegDecoder jpeg;
    private final Listener listener;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "LiveViewSend"));
    private volatile Socket socket;
    private volatile OutputStream out;
    private volatile boolean stopped;
    private Framebuffer fb;
    private String name = "";
    private final ZrleDecoder zrle = new ZrleDecoder();
    private byte[] buf = new byte[1 << 16];
    /** Off: never asks for Tight (to try ZRLE against kmsvnc) */
    boolean allowTight = true;

    public RfbClient(String host, int port, String password, JpegDecoder jpeg, Listener listener) {
        this.host = host;
        this.port = port;
        this.password = password;
        this.jpeg = jpeg;
        this.listener = listener;
    }

    /** Only the pointer and the keys: the picture is never asked for. Before start */
    public void withoutPicture() {
        picture = false;
    }

    private boolean picture = true;

    public void start() {
        new Thread(this::run, "LiveView").start();
    }

    public void stop() {
        stopped = true;
        closeSocket();
        writer.shutdownNow();
    }

    public Framebuffer framebuffer() {
        return fb;
    }

    public String name() {
        return name;
    }

    /** The pointer: where, and which buttons are down (1 left, 2 middle, 4 right, 8/16 wheel up/down) */
    public void pointer(int buttons, int x, int y) {
        send(new byte[]{5, (byte) buttons, (byte) (x >> 8), (byte) x, (byte) (y >> 8), (byte) y});
    }

    /** A key, by X11 keysym */
    public void key(boolean down, int keysym) {
        send(new byte[]{4, (byte) (down ? 1 : 0), 0, 0, (byte) (keysym >> 24), (byte) (keysym >> 16),
                (byte) (keysym >> 8), (byte) keysym});
    }

    private void send(byte[] message) {
        if (stopped) return;
        try {
            writer.execute(() -> write(message));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
        }
    }

    private void write(byte[] message) {
        OutputStream o = out;
        if (o == null) return;
        try {
            synchronized (this) {
                o.write(message);
                o.flush();
            }
        } catch (IOException e) {
            closeSocket();
        }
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

    private void run() {
        String error = null;
        boolean needsPassword = false;
        try {
            Socket s = new Socket();
            socket = s;
            s.connect(new InetSocketAddress(host, port), 5000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(0);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 1 << 16));
            out = new BufferedOutputStream(s.getOutputStream());
            try {
                handshake(in);
            } catch (AuthException e) {
                needsPassword = true;
                throw e;
            }
            loop(in);
        } catch (IOException | java.security.GeneralSecurityException | RuntimeException e) {
            if (!stopped) error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
        } finally {
            closeSocket();
            writer.shutdownNow();
            listener.onClosed(stopped ? null : (error == null ? "closed" : error), needsPassword && !stopped);
        }
    }

    private static final class AuthException extends IOException {
        AuthException(String message) {
            super(message);
        }
    }

    private void handshake(DataInputStream in) throws IOException, java.security.GeneralSecurityException {
        byte[] version = new byte[12];
        in.readFully(version);
        String v = new String(version, StandardCharsets.US_ASCII);
        if (!v.startsWith("RFB ")) throw new IOException("not a VNC server");
        int major = Integer.parseInt(v.substring(4, 7)), minor = Integer.parseInt(v.substring(8, 11));
        int use = major > 3 || minor >= 8 ? 8 : minor >= 7 ? 7 : 3;
        writeNow(("RFB 003.00" + use + "\n").getBytes(StandardCharsets.US_ASCII));

        int type;
        if (use == 3) {
            type = in.readInt();
            if (type == 0) throw new IOException(reason(in));
        } else {
            int n = in.readUnsignedByte();
            if (n == 0) throw new IOException(reason(in));
            boolean none = false, vnc = false;
            StringBuilder offered = new StringBuilder();
            for (int i = 0; i < n; i++) {
                int t = in.readUnsignedByte();
                if (t == 1) none = true;
                if (t == 2) vnc = true;
                offered.append(' ').append(t);
            }
            if (vnc && password != null && !password.isEmpty()) type = 2;
            else if (none) type = 1;
            else if (vnc) throw new AuthException("password needed");
            else throw new IOException(UNSUPPORTED_LOGIN + offered);
            writeNow(new byte[]{(byte) type});
        }
        if (type == 2) {
            if (password == null || password.isEmpty()) throw new AuthException("password needed");
            byte[] challenge = new byte[16];
            in.readFully(challenge);
            writeNow(VncAuth.response(password, challenge));
        } else if (type != 1) {
            throw new IOException(UNSUPPORTED_LOGIN + " " + type);
        }
        // The result: always in 3.8, after a password in older ones
        if (use == 8 || type == 2) {
            int result = in.readInt();
            if (result != 0) {
                String why = use == 8 ? reason(in) : "authentication failed";
                if (type == 2) throw new AuthException(why);
                throw new IOException(why);
            }
        }

        writeNow(new byte[]{1}); // shared: other viewers stay connected
        int w = in.readUnsignedShort(), h = in.readUnsignedShort();
        in.readFully(new byte[16]);
        byte[] n = new byte[Math.min(in.readInt(), 1 << 16)];
        in.readFully(n);
        name = new String(n, StandardCharsets.UTF_8);
        fb = new Framebuffer(w, h);

        // 32-bit pixels, little-endian, red in bits 16-23: bytes B, G, R, x
        writeNow(new byte[]{0, 0, 0, 0, 32, 24, 0, 1, 0, (byte) 255, 0, (byte) 255, 0, (byte) 255, 16, 8, 0, 0, 0,
                0});
        int[] encodings = allowTight && name.toLowerCase(java.util.Locale.ROOT).contains("kmsvnc")
                          ? new int[]{ENC_TIGHT, ENC_ZRLE, ENC_COPYRECT, ENC_RAW, ENC_DESKTOP_SIZE,
                                      ENC_QUALITY_0 + JPEG_QUALITY}
                          // Tight from other servers may use its zlib modes, which aren't here
                          : new int[]{ENC_ZRLE, ENC_COPYRECT, ENC_RAW, ENC_DESKTOP_SIZE};
        byte[] se = new byte[4 + 4 * encodings.length];
        se[0] = 2;
        se[2] = (byte) (encodings.length >> 8);
        se[3] = (byte) encodings.length;
        for (int i = 0; i < encodings.length; i++) {
            int e = encodings[i];
            se[4 + 4 * i] = (byte) (e >> 24);
            se[5 + 4 * i] = (byte) (e >> 16);
            se[6 + 4 * i] = (byte) (e >> 8);
            se[7 + 4 * i] = (byte) e;
        }
        writeNow(se);
        listener.onConnected(name, w, h);
        requestUpdate(false);
    }

    private static String reason(DataInputStream in) throws IOException {
        int n = Math.min(in.readInt(), 4096);
        byte[] b = new byte[n];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }

    private void writeNow(byte[] b) throws IOException {
        synchronized (this) {
            out.write(b);
            out.flush();
        }
    }

    private void requestUpdate(boolean incremental) throws IOException {
        if (!picture) return;
        int w = fb.width(), h = fb.height();
        writeNow(new byte[]{3, (byte) (incremental ? 1 : 0), 0, 0, 0, 0, (byte) (w >> 8), (byte) w, (byte) (h >> 8),
                (byte) h});
    }

    private void loop(DataInputStream in) throws IOException {
        while (!stopped) {
            int type = in.readUnsignedByte();
            switch (type) {
                case 0:
                    update(in);
                    break;
                case 1: {
                    in.readUnsignedByte();
                    in.readUnsignedShort();
                    int n = in.readUnsignedShort();
                    in.readFully(new byte[n * 6]);
                    break;
                }
                case 2:
                    break;
                case 3: {
                    in.readFully(new byte[3]);
                    int n = in.readInt();
                    skip(in, n);
                    break;
                }
                default:
                    throw new IOException("unknown message " + type);
            }
        }
    }

    private static void skip(DataInputStream in, int n) throws IOException {
        while (n > 0) {
            int s = in.skipBytes(n);
            if (s <= 0) throw new EOFException();
            n -= s;
        }
    }

    private void update(DataInputStream in) throws IOException {
        in.readUnsignedByte();
        int rects = in.readUnsignedShort();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = 0, maxY = 0;
        boolean resized = false;
        for (int i = 0; i < rects; i++) {
            int x = in.readUnsignedShort(), y = in.readUnsignedShort();
            int w = in.readUnsignedShort(), h = in.readUnsignedShort();
            int enc = in.readInt();
            if (enc == ENC_DESKTOP_SIZE) {
                fb.resize(w, h);
                resized = true;
                listener.onResized(w, h);
                continue;
            }
            synchronized (fb) {
                if (!fb.fits(x, y, w, h)) throw new IOException("rectangle outside the screen");
                rect(in, x, y, w, h, enc);
            }
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x + w);
            maxY = Math.max(maxY, y + h);
        }
        if (resized) listener.onUpdate(0, 0, fb.width(), fb.height());
        else if (maxX > minX && maxY > minY) listener.onUpdate(minX, minY, maxX - minX, maxY - minY);
        requestUpdate(!resized);
    }

    private byte[] read(DataInputStream in, int n) throws IOException {
        if (buf.length < n) buf = new byte[Math.max(n, buf.length * 2)];
        in.readFully(buf, 0, n);
        return buf;
    }

    private void rect(DataInputStream in, int x, int y, int w, int h, int enc) throws IOException {
        int[] px = fb.pixels();
        int stride = fb.width();
        switch (enc) {
            case ENC_RAW: {
                byte[] b = read(in, w * h * 4);
                int p = 0;
                for (int row = 0; row < h; row++) {
                    int o = (y + row) * stride + x;
                    for (int col = 0; col < w; col++, p += 4) {
                        px[o + col] = 0xFF000000 | ((b[p + 2] & 0xFF) << 16) | ((b[p + 1] & 0xFF) << 8) | (b[p] & 0xFF);
                    }
                }
                break;
            }
            case ENC_COPYRECT: {
                int sx = in.readUnsignedShort(), sy = in.readUnsignedShort();
                if (!fb.fits(sx, sy, w, h)) throw new IOException("copy from outside the screen");
                fb.copy(sx, sy, x, y, w, h);
                break;
            }
            case ENC_ZRLE: {
                int n = in.readInt();
                if (n < 0 || n > (64 << 20)) throw new IOException("ZRLE: bad length");
                zrle.decode(read(in, n), n, fb, x, y, w, h);
                break;
            }
            case ENC_TIGHT:
                tight(in, x, y, w, h, px, stride);
                break;
            default:
                throw new IOException("unexpected encoding " + enc);
        }
    }

    private void tight(DataInputStream in, int x, int y, int w, int h, int[] px, int stride) throws IOException {
        int control = in.readUnsignedByte();
        int kind = control >> 4;
        if (kind == 8) {
            // Fill: red, green, blue
            int r = in.readUnsignedByte(), g = in.readUnsignedByte(), b = in.readUnsignedByte();
            fb.fill(x, y, w, h, 0xFF000000 | (r << 16) | (g << 8) | b);
        } else if (kind == 9) {
            int n = compactLength(in);
            byte[] data = read(in, n);
            if (!jpeg.decode(data, n, px, y * stride + x, stride, w, h)) throw new IOException("bad JPEG");
        } else {
            throw new IOException("Tight compression " + kind + " isn't supported");
        }
    }

    static int compactLength(DataInputStream in) throws IOException {
        int b = in.readUnsignedByte();
        int n = b & 0x7F;
        if ((b & 0x80) != 0) {
            b = in.readUnsignedByte();
            n |= (b & 0x7F) << 7;
            if ((b & 0x80) != 0) n |= in.readUnsignedByte() << 14;
        }
        return n;
    }
}
