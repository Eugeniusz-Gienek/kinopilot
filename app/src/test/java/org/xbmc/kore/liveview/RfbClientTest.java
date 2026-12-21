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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.Deflater;

/** The VNC client against a small server written here: handshake, password, encodings, input */
public class RfbClientTest {
    private static final int RED = 0xFFFF0000, GREEN = 0xFF00FF00, BLUE = 0xFF0000FF, GREY = 0xFF808080,
            JPEG_COLOUR = 0xFF123456;

    /** Records what the client reports */
    private static final class Events implements RfbClient.Listener {
        final CountDownLatch connected = new CountDownLatch(1), closed = new CountDownLatch(1);
        final CountDownLatch[] updates = {new CountDownLatch(1), new CountDownLatch(2), new CountDownLatch(3)};
        volatile String name, error;
        volatile boolean needsPassword;
        volatile int width, height, resizedW, resizedH;
        volatile RfbClient client;
        final AtomicReference<int[]> afterFirst = new AtomicReference<>(), afterSecond = new AtomicReference<>();
        int count;

        @Override
        public void onConnected(String name, int width, int height) {
            this.name = name;
            this.width = width;
            this.height = height;
            connected.countDown();
        }

        @Override
        public void onResized(int width, int height) {
            resizedW = width;
            resizedH = height;
        }

        @Override
        public void onUpdate(int x, int y, int w, int h) {
            count++;
            if (count == 1) afterFirst.set(client.framebuffer().pixels().clone());
            if (count == 2) afterSecond.set(client.framebuffer().pixels().clone());
            for (CountDownLatch l : updates) l.countDown();
        }

        @Override
        public void onClosed(String error, boolean needsPassword) {
            this.error = error;
            this.needsPassword = needsPassword;
            closed.countDown();
        }
    }

    private static void rect(DataOutputStream o, int x, int y, int w, int h, int encoding) throws IOException {
        o.writeShort(x);
        o.writeShort(y);
        o.writeShort(w);
        o.writeShort(h);
        o.writeInt(encoding);
    }

    /** A pixel as the client asked for them: B, G, R, unused */
    private static void pixel(DataOutputStream o, int argb) throws IOException {
        o.write(argb & 0xFF);
        o.write((argb >> 8) & 0xFF);
        o.write((argb >> 16) & 0xFF);
        o.write(0);
    }

    private static byte[] zlib(byte[] data) {
        Deflater d = new Deflater();
        d.setInput(data);
        // A sync flush, like a server keeping one stream for the whole connection
        byte[] out = new byte[data.length + 64];
        int n = d.deflate(out, 0, out.length, Deflater.SYNC_FLUSH);
        byte[] r = new byte[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    private static void readRequest(DataInputStream in) throws IOException {
        assertEquals(3, in.readUnsignedByte());
        in.readFully(new byte[9]);
    }

    @Test
    public void handshakeEncodingsAndInput() throws Exception {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Events events = new Events();
        AtomicReference<Throwable> serverError = new AtomicReference<>();
        AtomicReference<byte[]> pointer = new AtomicReference<>(), key = new AtomicReference<>();
        AtomicReference<int[]> encodings = new AtomicReference<>();
        CountDownLatch inputSeen = new CountDownLatch(1), release = new CountDownLatch(1);
        Thread t = new Thread(() -> {
            try (Socket s = server.accept()) {
                DataInputStream in = new DataInputStream(s.getInputStream());
                DataOutputStream o = new DataOutputStream(s.getOutputStream());
                o.write("RFB 003.008\n".getBytes(StandardCharsets.US_ASCII));
                byte[] v = new byte[12];
                in.readFully(v);
                assertEquals("RFB 003.008\n", new String(v, StandardCharsets.US_ASCII));
                o.write(new byte[]{2, 1, 2}); // none and VNC password: with a password the client takes VNC
                assertEquals(2, in.readUnsignedByte());
                byte[] challenge = new byte[16];
                for (int i = 0; i < 16; i++) challenge[i] = (byte) (i * 17);
                o.write(challenge);
                byte[] response = new byte[16];
                in.readFully(response);
                assertArrayEquals(VncAuth.response("secret", challenge), response);
                o.writeInt(0);
                assertEquals(1, in.readUnsignedByte()); // shared
                o.writeShort(4);
                o.writeShort(2);
                o.write(new byte[16]);
                byte[] name = "kmsvnc test".getBytes(StandardCharsets.UTF_8);
                o.writeInt(name.length);
                o.write(name);
                o.flush();
                byte[] format = new byte[20];
                in.readFully(format);
                assertEquals(0, format[0]);
                assertEquals(32, format[4]);
                assertEquals(16, format[14]); // red shift
                assertEquals(2, in.readUnsignedByte());
                in.readUnsignedByte();
                int[] e = new int[in.readUnsignedShort()];
                for (int i = 0; i < e.length; i++) e[i] = in.readInt();
                encodings.set(e);
                readRequest(in);

                // Update 1: raw 2x2 on the left, copied to the right
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                DataOutputStream b = new DataOutputStream(buf);
                b.write(0);
                b.write(0);
                b.writeShort(2);
                rect(b, 0, 0, 2, 2, RfbClient.ENC_RAW);
                pixel(b, RED);
                pixel(b, GREEN);
                pixel(b, BLUE);
                pixel(b, GREY);
                rect(b, 2, 0, 2, 2, RfbClient.ENC_COPYRECT);
                b.writeShort(0);
                b.writeShort(0);
                o.write(buf.toByteArray());
                o.flush();
                readRequest(in);

                // Update 2: ZRLE solid tile over everything, Tight fill and JPEG on the right
                buf.reset();
                b.write(0);
                b.write(0);
                b.writeShort(3);
                rect(b, 0, 0, 4, 2, RfbClient.ENC_ZRLE);
                byte[] z = zlib(new byte[]{1, (byte) 0x80, (byte) 0x80, (byte) 0x80}); // solid, B G R
                b.writeInt(z.length);
                b.write(z);
                rect(b, 3, 0, 1, 2, RfbClient.ENC_TIGHT);
                b.write(0x80);
                b.write(new byte[]{(byte) 0xFF, 0, 0}); // fill: R G B
                rect(b, 2, 1, 1, 1, RfbClient.ENC_TIGHT);
                b.write(0x90);
                b.write(3); // compact length
                b.write(new byte[]{1, 2, 3});
                o.write(buf.toByteArray());
                o.flush();
                readRequest(in);

                // Update 3: smaller screen
                buf.reset();
                b.write(0);
                b.write(0);
                b.writeShort(1);
                rect(b, 0, 0, 2, 1, RfbClient.ENC_DESKTOP_SIZE);
                o.write(buf.toByteArray());
                o.flush();
                readRequest(in);

                // Input from the client
                byte[] p = new byte[6];
                in.readFully(p);
                pointer.set(p);
                byte[] k = new byte[8];
                in.readFully(k);
                key.set(k);
                inputSeen.countDown();
                // Open until the client is stopped: its own stop, not the server going away, ends it
                release.await(5, TimeUnit.SECONDS);
            } catch (Throwable e) {
                serverError.set(e);
                inputSeen.countDown();
            }
        });
        t.start();

        RfbClient.JpegDecoder jpeg = (data, length, pixels, offset, stride, w, h) -> {
            if (length != 3 || data[0] != 1 || data[2] != 3) return false;
            for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) pixels[offset + r * stride + c] = JPEG_COLOUR;
            return true;
        };
        RfbClient client = new RfbClient("127.0.0.1", server.getLocalPort(), "secret", jpeg, events);
        events.client = client;
        client.start();
        assertTrue(events.connected.await(5, TimeUnit.SECONDS));
        assertEquals("kmsvnc test", events.name);
        assertEquals(4, events.width);
        assertEquals(2, events.height);
        assertTrue(events.updates[2].await(5, TimeUnit.SECONDS));
        assertArrayEquals(new int[]{RED, GREEN, RED, GREEN, BLUE, GREY, BLUE, GREY}, events.afterFirst.get());
        assertArrayEquals(new int[]{GREY, GREY, GREY, RED, GREY, GREY, JPEG_COLOUR, RED}, events.afterSecond.get());
        assertEquals(2, events.resizedW);
        assertEquals(1, events.resizedH);
        assertEquals(2, client.framebuffer().width());

        // kmsvnc gets Tight with a JPEG quality
        int[] e = encodings.get();
        assertNotNull(e);
        assertEquals(RfbClient.ENC_TIGHT, e[0]);
        assertEquals(RfbClient.ENC_QUALITY_0 + RfbClient.JPEG_QUALITY, e[e.length - 1]);

        client.pointer(ScreenView.LEFT, 300, 2);
        client.key(true, Keysyms.RETURN);
        assertTrue(inputSeen.await(5, TimeUnit.SECONDS));
        if (serverError.get() != null) throw new AssertionError(serverError.get());
        assertArrayEquals(new byte[]{5, 1, 1, 44, 0, 2}, pointer.get());
        assertArrayEquals(new byte[]{4, 1, 0, 0, 0, 0, (byte) 0xff, 0x0d}, key.get());

        client.stop();
        assertTrue(events.closed.await(5, TimeUnit.SECONDS));
        release.countDown();
        assertEquals(null, events.error);
        server.close();
    }

    /** One security exchange: what the server offers, what it answers */
    private Events securityOnly(byte[] offer, String password, int result) throws Exception {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            try (Socket s = server.accept()) {
                DataInputStream in = new DataInputStream(s.getInputStream());
                DataOutputStream o = new DataOutputStream(s.getOutputStream());
                o.write("RFB 003.008\n".getBytes(StandardCharsets.US_ASCII));
                in.readFully(new byte[12]);
                o.write(offer);
                int chosen = in.readUnsignedByte();
                if (chosen == 2) {
                    o.write(new byte[16]);
                    in.readFully(new byte[16]);
                }
                o.writeInt(result);
                byte[] reason = "Authentication failed".getBytes(StandardCharsets.US_ASCII);
                o.writeInt(reason.length);
                o.write(reason);
                o.flush();
                in.read();
            } catch (IOException ignored) {
            }
        });
        t.start();
        Events events = new Events();
        RfbClient client = new RfbClient("127.0.0.1", server.getLocalPort(), password, (a, b, c, d, e, f, g) -> false,
                                         events);
        events.client = client;
        client.start();
        assertTrue(events.closed.await(5, TimeUnit.SECONDS));
        server.close();
        return events;
    }

    @Test
    public void wrongPasswordAsksForIt() throws Exception {
        Events e = securityOnly(new byte[]{1, 2}, "wrong", 1);
        assertTrue(e.needsPassword);
        assertEquals("Authentication failed", e.error);
    }

    @Test
    public void noPasswordGivenAsksForIt() throws Exception {
        Events e = securityOnly(new byte[]{1, 2}, null, 1);
        assertTrue(e.needsPassword);
        assertEquals("password needed", e.error);
    }

    @Test
    public void otherFailuresDontAskForAPassword() throws Exception {
        Events e = securityOnly(new byte[]{1, 1}, null, 1);
        assertFalse(e.needsPassword);
        assertEquals("Authentication failed", e.error);
    }

    @Test
    public void loginsItDoesntSpeakAreNamed() throws Exception {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            try (Socket s = server.accept()) {
                DataInputStream in = new DataInputStream(s.getInputStream());
                DataOutputStream o = new DataOutputStream(s.getOutputStream());
                o.write("RFB 003.008\n".getBytes(StandardCharsets.US_ASCII));
                in.readFully(new byte[12]);
                o.write(new byte[]{2, 30, 35}); // Apple's logins only
                o.flush();
                in.read();
            } catch (IOException ignored) {
            }
        });
        t.start();
        Events e = new Events();
        RfbClient client = new RfbClient("127.0.0.1", server.getLocalPort(), "secret", (a, b, c, d, f, g, h) -> false,
                                         e);
        e.client = client;
        client.start();
        assertTrue(e.closed.await(5, TimeUnit.SECONDS));
        server.close();
        assertFalse(e.needsPassword);
        assertEquals(RfbClient.UNSUPPORTED_LOGIN + " 30 35", e.error);
    }

    @Test
    public void compactLengths() throws Exception {
        assertEquals(5, RfbClient.compactLength(stream(5)));
        assertEquals(0x80 + 1, RfbClient.compactLength(stream(0x81, 0x01)));
        assertEquals(10000, RfbClient.compactLength(stream(0x90, 0xCE, 0x00)));
        assertEquals((3 << 14) | (0x7F << 7) | 0x7F, RfbClient.compactLength(stream(0xFF, 0xFF, 3)));
    }

    private static DataInputStream stream(int... bytes) {
        byte[] b = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) b[i] = (byte) bytes[i];
        return new DataInputStream(new ByteArrayInputStream(b));
    }

    @Test
    public void vncPasswordUsesItsFirstEightCharacters() throws Exception {
        // The DES key is the password's bytes, each bit-reversed (as VNC servers do it)
        assertEquals((byte) 0x80, VncAuth.reverse((byte) 0x01));
        assertEquals((byte) 0x86, VncAuth.reverse((byte) 0x61));
        byte[] challenge = new byte[16];
        byte[] a = VncAuth.response("password", challenge), b = VncAuth.response("password-and-more", challenge);
        assertArrayEquals(a, b); // only the first 8 characters count
        assertEquals(16, a.length);
    }

    @Test
    public void keysyms() {
        assertEquals('a', Keysyms.ofChar('a'));
        assertEquals(0xe9, Keysyms.ofChar('é'));
        assertEquals(0x01000000 | 'ł', Keysyms.ofChar('ł'));
        assertEquals(Keysyms.RETURN, Keysyms.ofChar('\n'));
    }
}
