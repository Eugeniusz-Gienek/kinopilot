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
package org.xbmc.kore.host;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Keeps one TCP connection to Kodi (port 9090) open while any screen of the app is visible.
 *
 * The connection closes after 30 s without traffic, and only screens with live updates keep it busy, so moving
 * between screens used to mean disconnecting and connecting again. Kodi 21 can crash when a remote disconnects
 * while it's sending notifications, so fewer disconnects is better. This keeps the connection check running
 * (a ping every few seconds) for as long as the app is in front. In the background it stops, and the connection
 * closes on its own like before, unless something is playing and the notification keeps it in use.
 * <p>
 * It also has the pictures in memory go when the app has left the screen. Android's own word for that (onTrimMemory) doesn't
 * come as long as the notification's service is running, so all the time while Kodi plays.
 */
public class ForegroundConnection implements Application.ActivityLifecycleCallbacks,
                                             HostConnectionObserver.ConnectionStatusObserver {
    private final Application app;
    private int startedActivities = 0;
    @Nullable private HostConnectionObserver observing;

    private ForegroundConnection(Application app) {
        this.app = app;
    }

    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new ForegroundConnection(app));
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
        startedActivities++;
        main.removeCallbacks(offScreen);
        // Every start, so a host switch (a new observer) is picked up on the next screen
        HostManager hostManager = HostManager.getInstance(app);
        HostConnection connection = hostManager.getConnection();
        HostConnectionObserver observer = hostManager.getHostConnectionObserver();
        if (observer != observing) stopObserving();
        // Over HTTP there's no connection to keep open
        if (observer == null || connection == null || connection.getProtocol() != HostConnection.PROTOCOL_TCP) return;
        observing = observer;
        observer.registerConnectionStatusObserver(this);
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
        startedActivities = Math.max(0, startedActivities - 1);
        if (startedActivities == 0) {
            stopObserving();
            // Not when the phone is only being turned
            main.postDelayed(offScreen, OFF_SCREEN_MS);
        }
    }

    private static final long OFF_SCREEN_MS = 2000;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** The memory is for whatever the phone is used for now */
    private final Runnable offScreen = HostManager::trimPictures;

    private void stopObserving() {
        if (observing != null) observing.unregisterConnectionStatusObserver(this);
        observing = null;
    }

    // The screens show the connection status, this only keeps the check going
    @Override public void onConnectionStatusNoResultsYet() { }
    @Override public void onConnectionStatusSuccess() { }
    @Override public void onConnectionStatusError(int errorCode, String description) { }

    @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) { }
    @Override public void onActivityResumed(@NonNull Activity activity) { }
    @Override public void onActivityPaused(@NonNull Activity activity) { }
    @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) { }
    @Override public void onActivityDestroyed(@NonNull Activity activity) { }
}
