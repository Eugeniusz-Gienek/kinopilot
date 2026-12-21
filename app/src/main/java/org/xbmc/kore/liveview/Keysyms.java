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

import android.view.KeyEvent;

/** Android keys and characters as the X11 keysyms VNC sends */
final class Keysyms {
    static final int BACKSPACE = 0xff08, TAB = 0xff09, RETURN = 0xff0d, ESCAPE = 0xff1b, DELETE = 0xffff,
            HOME = 0xff50, LEFT = 0xff51, UP = 0xff52, RIGHT = 0xff53, DOWN = 0xff54, PAGE_UP = 0xff55,
            PAGE_DOWN = 0xff56, END = 0xff57, INSERT = 0xff63, F1 = 0xffbe, SHIFT = 0xffe1, CONTROL = 0xffe3,
            ALT = 0xffe9;

    private Keysyms() {
    }

    /** A character: Latin-1 as itself, the rest as Unicode keysyms */
    static int ofChar(int codePoint) {
        if (codePoint == '\n' || codePoint == '\r') return RETURN;
        if (codePoint == '\t') return TAB;
        if (codePoint == '\b') return BACKSPACE;
        if ((codePoint >= 0x20 && codePoint <= 0x7e) || (codePoint >= 0xa0 && codePoint <= 0xff)) return codePoint;
        return 0x01000000 | codePoint;
    }

    /** A key with no character of its own, 0 for those that have one (or aren't sent) */
    static int ofKeyCode(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DEL: return BACKSPACE;
            case KeyEvent.KEYCODE_FORWARD_DEL: return DELETE;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER: return RETURN;
            case KeyEvent.KEYCODE_ESCAPE: return ESCAPE;
            case KeyEvent.KEYCODE_TAB: return TAB;
            case KeyEvent.KEYCODE_DPAD_LEFT: return LEFT;
            case KeyEvent.KEYCODE_DPAD_UP: return UP;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return RIGHT;
            case KeyEvent.KEYCODE_DPAD_DOWN: return DOWN;
            case KeyEvent.KEYCODE_MOVE_HOME: return HOME;
            case KeyEvent.KEYCODE_MOVE_END: return END;
            case KeyEvent.KEYCODE_PAGE_UP: return PAGE_UP;
            case KeyEvent.KEYCODE_PAGE_DOWN: return PAGE_DOWN;
            case KeyEvent.KEYCODE_INSERT: return INSERT;
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT: return SHIFT;
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_CTRL_RIGHT: return CONTROL;
            case KeyEvent.KEYCODE_ALT_LEFT:
            case KeyEvent.KEYCODE_ALT_RIGHT: return ALT;
            default:
                if (keyCode >= KeyEvent.KEYCODE_F1 && keyCode <= KeyEvent.KEYCODE_F12)
                    return F1 + (keyCode - KeyEvent.KEYCODE_F1);
                return 0;
        }
    }
}
