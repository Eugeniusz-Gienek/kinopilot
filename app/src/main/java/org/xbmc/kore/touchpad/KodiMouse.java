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
package org.xbmc.kore.touchpad;

import org.xbmc.kore.eventclient.Packet;
import org.xbmc.kore.eventclient.PacketACTION;
import org.xbmc.kore.eventclient.PacketMOUSE;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Kodi's own pointer, moved over the network (its event server). That's in every Kodi, and needs no add-on. It can only be
 * moved like that: Kodi doesn't take clicks or a wheel at a place. But whatever is under the pointer has the focus, so a
 * click is "select", the right button opens its menu, and the wheel scrolls its list. What needs a real button, like
 * dragging or a click somewhere on the progress bar, isn't possible. See RealMouse for that.
 */
final class KodiMouse implements Mouse {
    /** What it asks Kodi, and the answer: null if there's none */
    interface Asks {
        void labels(Then then, String... labels);

        void isActive(Is is, String window);
    }

    interface Then {
        void then(Map<String, String> labels);
    }

    interface Is {
        void is(boolean yes);
    }

    static final String FOCUS = "System.CurrentControlID";
    private static final String VIDEO = "fullscreenvideo", ITEMS = "Container(%s).NumItems";
    /** A button held for so long opens the menu, as Kodi has it for a real one */
    private static final long LONG_MS = 1000;
    /** Kodi moves the focus with its next picture, so for a moment it still says what was there before */
    private static final long SETTLES_MS = 70;
    /** "Scroll down" moves a list by two and a half rows, a wheel by one */
    private static final float ROWS = 2.5f;
    /** After that long without, it's another list, maybe */
    private static final long SCROLLS_MS = 700;

    private final InetAddress kodi;
    private final int port;
    private final Asks asks;
    private final DatagramSocket socket;
    private final ScheduledExecutorService sends = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "Touchpad"));
    /** The newest place, and only that: nobody needs the ones it has passed meanwhile */
    private final AtomicReference<float[]> place = new AtomicReference<>();
    private volatile float x = 0.5f, y = 0.5f;
    private volatile long movedAt;
    // From here on only on the thread that calls
    private long pressedAt, scrolledAt;
    private final boolean[] down = new boolean[2];
    private float pressedX, pressedY, owed;
    /** What scrolls: a list, a group of buttons, the video, or nobody knows yet */
    private int under = UNKNOWN;
    private static final int UNKNOWN = 0, ASKED = 1, LIST = 2, BUTTONS = 3, FILM = 4, NOTHING = 5;

    KodiMouse(InetAddress kodi, int port, Asks asks) throws IOException {
        this.kodi = kodi;
        this.port = port;
        this.asks = asks;
        socket = new DatagramSocket();
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    private void send(Packet p) {
        try {
            p.send(socket, kodi, port);
        } catch (IOException e) {
            // As if it got lost on the way
        }
    }

    private void later(Runnable what, long ms) {
        try {
            sends.schedule(what, ms, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            // Stopped
        }
    }

    private void act(String what) {
        later(() -> send(new PacketACTION(what, PacketACTION.ACTION_BUTTON)), 0);
    }

    @Override
    public void move(float x, float y) {
        this.x = x;
        this.y = y;
        movedAt = now();
        under = UNKNOWN;
        show();
    }

    private void show() {
        if (place.getAndSet(new float[]{x, y}) == null) later(() -> {
            float[] p = place.getAndSet(null);
            if (p != null) send(new PacketMOUSE(Math.round(p[0] * 65535), Math.round(p[1] * 65535)));
        }, 0);
    }

    @Override
    public void button(int which, boolean isDown) {
        if (down[which] == isDown) return;
        down[which] = isDown;
        if (isDown) {
            pressedAt = now();
            pressedX = x;
            pressedY = y;
            return;
        }
        // Dragged: see above
        if (Math.hypot(x - pressedX, (y - pressedY) * 9 / 16) > 0.02) return;
        boolean menu = which == Gestures.RIGHT || now() - pressedAt >= LONG_MS;
        // The pointer may have been still while the list under it has moved
        show();
        boolean sure = now() - movedAt > SETTLES_MS && now() - scrolledAt > 2 * SCROLLS_MS;
        later(() -> click(menu), sure ? 10 : SETTLES_MS);
    }

    private void click(boolean menu) {
        asks.labels(is -> {
            String focus = is == null ? "" : is.get(FOCUS);
            if (focus == null || focus.isEmpty()) {
                // Kodi does nothing with a click next to everything, and goes back with the right button
                asks.isActive(film -> {
                    if (film) act(menu ? "Info" : "OSD");
                    else if (menu) act("PreviousMenu");
                }, VIDEO);
            } else if (menu) {
                asks.labels(list -> act(hasItems(list, focus) ? "ContextMenu" : "PreviousMenu"), String.format(ITEMS, focus));
            } else {
                act("Select");
            }
        }, FOCUS);
    }

    private static boolean hasItems(Map<String, String> labels, String id) {
        String n = labels == null ? null : labels.get(String.format(ITEMS, id));
        return n != null && !n.isEmpty();
    }

    @Override
    public void scroll(int notches, boolean sideways) {
        long now = now();
        if (now - scrolledAt > SCROLLS_MS) {
            under = UNKNOWN;
            owed = 0;
        }
        scrolledAt = now;
        owed += notches;
        if (under == UNKNOWN) {
            under = ASKED;
            look(sideways);
        } else if (under != ASKED) {
            pay(sideways);
        }
    }

    private void look(boolean sideways) {
        asks.labels(is -> {
            String focus = is == null || is.get(FOCUS) == null ? "" : is.get(FOCUS);
            asks.labels(list -> {
                if (!focus.isEmpty() && hasItems(list, focus)) found(LIST, sideways);
                else asks.isActive(film -> found(film ? FILM : focus.isEmpty() ? NOTHING : BUTTONS, sideways), VIDEO);
            }, String.format(ITEMS, focus));
        }, FOCUS);
    }

    private void found(int what, boolean sideways) {
        if (under != ASKED) return;
        under = what;
        pay(sideways);
    }

    private void pay(boolean sideways) {
        float each = under == LIST ? ROWS : under == FILM ? 2 : 1;
        int times = (int) (owed / each);
        if (times == 0) return;
        owed -= times * each;
        boolean on = times > 0;
        String what;
        switch (under) {
            case LIST: what = on ? "ScrollDown" : "ScrollUp"; break;
            case BUTTONS: what = sideways ? on ? "Right" : "Left" : on ? "Down" : "Up"; break;
            // What Kodi does with a wheel there: up is forward
            case FILM: what = on == sideways ? "AnalogSeekForward" : "AnalogSeekBack"; break;
            default: return;
        }
        for (int n = Math.min(40, Math.abs(times)); n > 0; n--) act(what);
    }

    @Override
    public void stop() {
        sends.shutdown();
        try {
            // What's on its way may still go out
            if (!sends.awaitTermination(50, TimeUnit.MILLISECONDS)) sends.shutdownNow();
        } catch (InterruptedException e) {
            sends.shutdownNow();
        }
        socket.close();
    }
}
