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

import org.xbmc.kore.liveview.RfbClient;

/**
 * A real mouse on Kodi's device, with buttons and a wheel: Live view's connection, only that nobody asks for the picture.
 * So it costs Kodi's device nothing.
 */
final class RealMouse implements Mouse {
    interface Listener {
        /** Now it can be used. On the connection's own thread, as the other one */
        void ready();

        /** It isn't there, or not any more */
        void gone(String why);
    }

    private static final int LEFT = 1, RIGHT = 4, WHEEL_UP = 8, WHEEL_DOWN = 16;

    private final RfbClient client;
    private volatile int width, height;
    private int x, y, buttons;

    RealMouse(String host, int port, String password, Listener listener) {
        client = new RfbClient(host, port, password, null, new RfbClient.Listener() {
            @Override
            public void onConnected(String name, int w, int h) {
                onResized(w, h);
                listener.ready();
            }

            @Override
            public void onResized(int w, int h) {
                width = Math.max(1, w);
                height = Math.max(1, h);
            }

            @Override
            public void onUpdate(int x, int y, int w, int h) { }

            @Override
            public void onClosed(String error, boolean needsPassword) {
                if (error != null) listener.gone(error);
            }
        });
        client.withoutPicture();
    }

    void start() {
        client.start();
    }

    @Override
    public void move(float x, float y) {
        this.x = Math.min(width - 1, Math.round(x * width));
        this.y = Math.min(height - 1, Math.round(y * height));
        client.pointer(buttons, this.x, this.y);
    }

    @Override
    public void button(int which, boolean down) {
        int bit = which == Gestures.LEFT ? LEFT : RIGHT;
        set(down ? buttons | bit : buttons & ~bit);
    }

    private void set(int buttons) {
        this.buttons = buttons;
        client.pointer(buttons, x, y);
    }

    /** Lists that go sideways take the same wheel in Kodi */
    @Override
    public void scroll(int notches, boolean sideways) {
        int bit = notches > 0 ? WHEEL_DOWN : WHEEL_UP;
        for (int n = Math.min(40, Math.abs(notches)); n > 0; n--) {
            set(buttons | bit);
            set(buttons & ~bit);
        }
    }

    @Override
    public void stop() {
        if (buttons == 0) {
            client.stop();
            return;
        }
        // Nobody else would let go of it
        set(0);
        new Thread(() -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException ignored) {
                // Then at once
            }
            client.stop();
        }).start();
    }
}
