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
package org.xbmc.kore.player;

import android.content.Context;
import android.net.Uri;
import android.util.Base64;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.ResolvingDataSource;

import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Kodi's files as the phone fetches them: through Kodi's web server (its /vfs/), signed in when Kodi asks for it */
public final class KodiStream {
    /** Why something Kodi plays can't be played here */
    public static final int OK = -1, NOT_A_FILE = 0, DISC = 1;

    private KodiStream() {
    }

    /** Where the phone fetches a path of Kodi's from (internet addresses as they are) */
    public static String url(HostInfo host, String path) {
        if (isWeb(path)) return path;
        return host.getHttpURL() + "/vfs/" + Uri.encode(path);
    }

    /** The same for another app, which can't be handed a password other than in the address */
    public static String urlWithLogin(HostInfo host, String path) {
        if (isWeb(path)) return path;
        String login = host.getPassword() == null || host.getPassword().isEmpty() ? "" :
                       Uri.encode(host.getUsername()) + ":" + Uri.encode(host.getPassword()) + "@";
        return String.format(Locale.US, "%s://%s%s:%d/vfs/%s", host.isHttps ? "https" : "http", login,
                             host.getAddress(), host.getHttpPort(), Uri.encode(path));
    }

    static boolean isWeb(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        return p.startsWith("http://") || p.startsWith("https://");
    }

    /** What can't be played here: add-on items, live TV and the like aren't files; disc images need Kodi */
    public static int whyNot(String path) {
        if (path == null || path.isEmpty()) return NOT_A_FILE;
        String p = path.toLowerCase(Locale.ROOT);
        if (p.startsWith("plugin://") || p.startsWith("pvr://") || p.startsWith("addons://") ||
            p.startsWith("upnp://") || p.startsWith("videodb://") || p.startsWith("musicdb://") ||
            p.startsWith("library://") || p.startsWith("special://")) {
            return NOT_A_FILE;
        }
        if (p.startsWith("stack://") || p.endsWith(".iso") || p.endsWith(".ifo") || p.endsWith(".bdmv") ||
            p.contains("/video_ts/") || p.startsWith("dvd://") || p.startsWith("bluray://")) {
            return DISC;
        }
        return OK;
    }

    /**
     * Fetching from Kodi, with the login of the Kodi the address belongs to when it has one; other addresses work
     * too, and never get a Kodi's login
     */
    @OptIn(markerClass = UnstableApi.class)
    public static DataSource.Factory dataSources(Context context) {
        Context app = context.getApplicationContext();
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(20000)
                .setUserAgent("Kinopilot");
        DataSource.Factory sources = new ResolvingDataSource.Factory(http, spec -> {
            Map<String, String> login = loginFor(app, spec.uri);
            return login == null ? spec : spec.withAdditionalHeaders(login);
        });
        return new DefaultDataSource.Factory(app, sources);
    }

    /** Kodi's login for an address on one of the Kodis set up here, null for others (or none needed) */
    static Map<String, String> loginFor(Context context, Uri uri) {
        if (uri == null || uri.getHost() == null) return null;
        for (HostInfo h : HostManager.getInstance(context).getHosts()) {
            if (!uri.getHost().equalsIgnoreCase(h.getAddress())) continue;
            int port = uri.getPort() != -1 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
            if (port != h.getHttpPort()) continue;
            if (h.getUsername() == null || h.getUsername().isEmpty()) return null;
            Map<String, String> login = new HashMap<>();
            String token = Base64.encodeToString((h.getUsername() + ":" + h.getPassword())
                                                         .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            login.put("Authorization", "Basic " + token);
            return login;
        }
        return null;
    }
}
