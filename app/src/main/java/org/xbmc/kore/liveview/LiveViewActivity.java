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

import android.os.Bundle;
import android.view.View;

import androidx.fragment.app.Fragment;

import com.google.android.material.appbar.AppBarLayout;

import org.xbmc.kore.R;
import org.xbmc.kore.ui.BaseMediaActivity;

/** Live view: Kodi's screen on the phone */
public class LiveViewActivity extends BaseMediaActivity {
    @Override
    protected String getActionBarTitle() {
        return getString(R.string.live_view);
    }

    @Override
    protected Fragment createFragment() {
        return new LiveViewFragment();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The toolbar stays put (nothing here scrolls), so the screen below gets exactly the room that's left
        View toolbar = findViewById(R.id.default_toolbar);
        if (toolbar != null && toolbar.getLayoutParams() instanceof AppBarLayout.LayoutParams)
            ((AppBarLayout.LayoutParams) toolbar.getLayoutParams()).setScrollFlags(0);
        View container = findViewById(R.id.fragment_container);
        if (container != null) container.getLayoutParams().height = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
    }

    /** The now playing panel would cover the bottom of Kodi's screen */
    @Override
    protected boolean hasNowPlayingPanel() {
        return false;
    }
}
