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
package org.xbmc.kore;

import android.app.Application;

import org.xbmc.kore.host.ForegroundConnection;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.utils.CrashCatcher;

/**
 * Application class. Installs the local crash catcher, see {@link CrashCatcher}, and keeps the connection to
 * Kodi open while the app is in front, see {@link ForegroundConnection}.
 */
public class KinopilotApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashCatcher.install(this);
        ForegroundConnection.install(this);
    }

    /** Off the screen: the memory is for whatever the phone is used for now */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) HostManager.trimPictures();
    }
}
