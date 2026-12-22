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

import android.os.Handler;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.fasterxml.jackson.databind.JsonNode;

import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;

import java.util.Locale;

/** Kodi's audio output device (Settings → System → Audio): which it is, and the Snapserver one */
final class KodiAudioOutput {
    private KodiAudioOutput() { }

    static final String SETTING = "audiooutput.audiodevice";

    interface Found {
        /**
         * @param snapserver Kodi's Snapserver output, null if it doesn't offer one
         * @param current The output in use
         * @param loneDefault PulseAudio's default output when it's the only PulseAudio one Kodi offers, else null
         */
        void onFound(@Nullable String snapserver, @Nullable String current, @Nullable String loneDefault);

        void onError(String description);
    }

    static void find(HostConnection connection, Handler handler, final Found found) {
        GenericApiMethod get = new GenericApiMethod("Settings.GetSettings").param("level", "expert");
        get.param("filter", GenericApiMethod.object().put("section", "system").put("category", "audio"));
        get.execute(connection, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                for (JsonNode s : result.path("settings")) {
                    if (!SETTING.equals(s.path("id").asText())) continue;
                    JsonNode options = s.path("options");
                    found.onFound(snapserverOption(options), s.path("value").asText(null), lonePulseDefault(options));
                    return;
                }
                found.onFound(null, null, null);
            }

            @Override
            public void onError(int errorCode, String description) {
                found.onError(description);
            }
        }, handler);
    }

    /** The option of Kodi's output list that is the Snapserver add-on's PulseAudio output */
    @VisibleForTesting
    @Nullable
    static String snapserverOption(JsonNode options) {
        for (JsonNode o : options) {
            String value = o.path("value").asText("");
            String label = o.path("label").asText("");
            if ((value + " " + label).toLowerCase(Locale.ROOT).contains("snapserver")) return value;
        }
        return null;
    }

    static final String PULSE_DEFAULT = "PULSE:Default";

    /**
     * LibreELEC's Kodi leaves the first PulseAudio output out of its list (its "Default" takes that place), so the
     * Snapserver add-on's output can be missing. When "Default" is the only PulseAudio entry, PulseAudio has just that
     * one output (it always keeps one), and with the add-on running that's Snapserver's: "Default" plays into it
     */
    @VisibleForTesting
    @Nullable
    static String lonePulseDefault(JsonNode options) {
        boolean hasDefault = false;
        for (JsonNode o : options) {
            String value = o.path("value").asText("");
            if (!value.startsWith("PULSE:")) continue;
            if (!PULSE_DEFAULT.equals(value)) return null;
            hasDefault = true;
        }
        return hasDefault ? PULSE_DEFAULT : null;
    }

    static void set(HostConnection connection, Handler handler, String device, ApiCallback<JsonNode> callback) {
        new GenericApiMethod("Settings.SetSettingValue").param("setting", SETTING).param("value", device)
                .execute(connection, callback, handler);
    }
}
