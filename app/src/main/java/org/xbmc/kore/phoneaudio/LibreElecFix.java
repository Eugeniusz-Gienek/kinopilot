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

/**
 * Two LibreELEC quirks keep Kodi's sound from reaching the Snapserver add-on, fixed with one command to paste over SSH:
 * <ul>
 * <li>Its Kodi leaves the first PulseAudio output out of its list, and after a boot that's the add-on's. The box's
 * autostart file makes a placeholder output before Kodi and the add-on start, so the placeholder is the one left out.
 * <li>Its Spotify add-on suspends every PulseAudio output when it starts and when it stops playing ("pactl suspend-sink
 * 1" names no output), Snapserver's too. The autostart file starts a watcher that wakes Snapserver's output again
 * whenever an output changes; that only lifts such a suspend, PulseAudio still rests it when nothing plays.
 * </ul>
 * Right away, Snapserver's output is made again after the placeholder (a new output isn't suspended). Every line it puts
 * into the autostart file is marked, so pasting it again replaces them instead of adding more
 */
final class LibreElecFix {
    private LibreElecFix() { }

    static final String AUTOSTART = "/storage/.config/autostart.sh";
    static final String TAG = "# Kinopilot";
    /** LibreELEC's shell takes at most 1024 characters on a typed (or pasted) line */
    static final int SHELL_LINE_MAX = 1024;

    private static final String PLACEHOLDER = "pactl load-module module-null-sink sink_name=placeholder"
            + " sink_properties=device.description=Placeholder";

    /** The autostart file's lines, each marked */
    static final String[] LINES = {
        TAG + ": lets Kodi list the Snapserver output and keeps it awake",
        "for i in $(seq 10);do pactl info>/dev/null 2>&1&&break;sleep 1;done " + TAG,
        PLACEHOLDER + " " + TAG,
        "(while :;do pactl subscribe|while read -r e;do case $e in *\" on sink \"*)pactl suspend-sink Snapserver 0;;"
                + "esac;done;sleep 5;done)>/dev/null 2>&1& " + TAG,
    };

    /**
     * Below the autostart file's #! line if it has one, else on top (before anything there that might exit); marked
     * lines from before go (and the unmarked ones of the first version), then the same right now. Kept terse: it has
     * to fit on one shell line
     */
    static final String COMMAND = command();

    private static String command() {
        StringBuilder lines = new StringBuilder();
        for (String l : LINES) lines.append(" '").append(l).append('\'');
        return "f=" + AUTOSTART + ";touch $f;{ sed -n '1{/^#!/p;}' $f;printf '%s\\n'" + lines + ";"
               + "sed -e '1{/^#!/d;}' -e '/" + TAG + "/d' -e '/pactl info/d' -e '/=placeholder/d' $f;}>$f.new"
               + "&&mv $f.new $f;" + PLACEHOLDER + ">/dev/null 2>&1;"
               + "for m in $(pactl list short modules|grep =Snapserver|cut -f1);do pactl unload-module $m;done;"
               + "systemctl restart service.snapserver;echo Done";
    }
}
