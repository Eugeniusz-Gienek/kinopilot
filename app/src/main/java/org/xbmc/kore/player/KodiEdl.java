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
import android.os.Handler;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.xbmc.kore.host.HostInfo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Looks at Kodi whether a video has an edit list: that's what Kodi goes by when it starts to play it */
public final class KodiEdl {
    public interface Then {
        /** @param edl Null: Kodi hasn't answered */
        void is(@Nullable Edl edl);
    }

    private static final int WAIT_MS = 3000, MOST_BYTES = 64 * 1024;
    private static final ExecutorService ONE = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "edl");
        t.setDaemon(true);
        return t;
    });

    private KodiEdl() { }

    public static void of(@NonNull Context context, @NonNull HostInfo host, @Nullable String file, @NonNull Handler on, @NonNull Then then) {
        if (file == null || KodiStream.isWeb(file) || KodiStream.whyNot(file) != KodiStream.OK) {
            on.post(() -> then.is(Edl.NONE));
            return;
        }
        Context app = context.getApplicationContext();
        ONE.execute(() -> {
            Edl edl = null;
            try {
                edl = get(app, KodiStream.url(host, name(file)));
            } catch (IOException | RuntimeException e) {
                Log.i("KodiEdl", "No answer: " + e.getClass().getSimpleName());
            }
            Edl is = edl;
            on.post(() -> then.is(is));
        });
    }

    /** As Kodi does it: the same name with another ending */
    static String name(String file) {
        int dot = file.lastIndexOf('.'), folder = Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\'));
        return (dot > folder ? file.substring(0, dot) : file) + ".edl";
    }

    private static Edl get(Context app, String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(WAIT_MS);
            c.setReadTimeout(WAIT_MS);
            Map<String, String> login = KodiStream.loginFor(app, Uri.parse(url));
            if (login != null) for (Map.Entry<String, String> e : login.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            int code = c.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return Edl.NONE;
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("It says " + code);
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] b = new byte[4096];
                for (int n; (n = in.read(b)) > 0 && all.size() < MOST_BYTES; ) all.write(b, 0, n);
            }
            return Edl.parse(all.toString("UTF-8"));
        } finally {
            c.disconnect();
        }
    }
}
