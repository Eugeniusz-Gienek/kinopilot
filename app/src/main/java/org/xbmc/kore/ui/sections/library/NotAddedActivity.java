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
package org.xbmc.kore.ui.sections.library;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import org.xbmc.kore.R;
import org.xbmc.kore.ui.BaseMediaActivity;

/** What to do about a video that Kodi didn't take into its library */
public class NotAddedActivity extends BaseMediaActivity {
    /**
     * @param folder The folder it's in
     * @param others How many more videos of that folder aren't in the library
     */
    public static Intent intent(Context context, String file, String folder, int others) {
        return new Intent(context, NotAddedActivity.class).putExtra(NotAddedFragment.FILE, file)
                .putExtra(NotAddedFragment.FOLDER, folder).putExtra(NotAddedFragment.OTHERS, others);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // One comes here from a list, and goes back there
        if (savedInstanceState == null) updateActionBar(getActionBarTitle(), true);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.way_bar_title);
    }

    /** Kodi did, in the end */
    void added() {
        updateActionBar(getString(R.string.way_done_title), true);
    }

    @Override
    protected Fragment createFragment() {
        NotAddedFragment fragment = new NotAddedFragment();
        fragment.setArguments(getIntent().getExtras());
        return fragment;
    }
}
