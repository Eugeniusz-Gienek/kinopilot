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

import static org.junit.Assert.assertEquals;

import android.os.SystemClock;
import android.widget.ScrollView;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xbmc.kore.OnPhone;
import org.xbmc.kore.R;
import org.xbmc.kore.ui.sections.file.FileActivity;

/** A video that Kodi leaves out of its library, all the way until it's in. Run by .github/workflows/player.yml */
@RunWith(AndroidJUnit4.class)
public class NotAddedOnPhoneTest extends OnPhone {
    private static final String VIDEO = "Violet - At Home (Official Video).mp4";

    @Before
    public void aKodi() throws Exception {
        connect();
    }

    @After
    public void closed() throws Exception {
        closeAll();
    }

    @Test
    public void thereIsAWayOut() throws Exception {
        tellKodi("Test.Addon", "{\"is\":\"unknown\"}");
        open(FileActivity.class);
        tap("My own");
        until("my own", () -> row(VIDEO) != null);
        menuOf(VIDEO);
        tap(app.getString(R.string.menu_add_to_library));
        node(app.getString(R.string.way_what_helps));
        take("not added");
        tap(app.getString(R.string.way_what_helps));

        // Nothing there yet: the repository first
        until("the page", () -> resumed() instanceof NotAddedActivity && text(app.getString(R.string.live_view_add_repo)) != null);
        SystemClock.sleep(500);
        take("ways out");
        scroll(1200);
        take("ways out below");
        scroll(5000);
        take("ways out at the end");
        assertEquals("Violet", onMain(() -> field(R.string.way_artist)));
        assertEquals("At Home", onMain(() -> field(R.string.way_title)));
        scroll(0);
        tap(app.getString(R.string.live_view_add_repo));
        node(app.getString(R.string.live_view_repo_confirm_title));
        take("a repository");
        tap(app.getString(R.string.live_view_repo_confirm_yes));
        until("the steps", () -> text(app.getString(R.string.live_view_type_address)) != null);
        scroll(500);
        take("the steps");
        scroll(0);

        // What happens on the TV shows here
        tellKodi("Test.Addon", "{\"is\":\"repository\"}");
        until("to install", () -> text(app.getString(R.string.live_view_install)) != null);
        take("to install");
        tellKodi("Test.Addon", "{\"is\":\"there\"}");
        until("to use", () -> text(app.getString(R.string.way_names_use)) != null);
        take("to use");
        tap(app.getString(R.string.way_names_use));
        node(app.getString(R.string.way_use_title));
        take("really");
        tap(app.getString(R.string.way_names_use));
        until("it's in", () -> text(app.getString(R.string.way_done_title)) != null);
        take("it is in");
        tap(app.getString(R.string.way_done));
        until("the list", () -> resumed() instanceof FileActivity);
    }

    @Test
    public void films() throws Exception {
        onMain(() -> { app.startActivity(NotAddedActivity.intent(app, "/gone/Old Film (1999).mp4", "/gone/", 6)
                                                         .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return null; });
        until("the page", () -> resumed() instanceof NotAddedActivity);
        tap(app.getString(R.string.way_film));
        until("a film's fields", () -> field(R.string.way_year) != null);
        assertEquals("1999", onMain(() -> field(R.string.way_year)));
        assertEquals("Old Film", onMain(() -> field(R.string.way_title)));
        take("a film");
    }

    private void scroll(int to) throws Exception {
        onMain(() -> { find(resumed().getWindow().getDecorView(), v -> v instanceof ScrollView && v.getParent() != null && ((ScrollView) v).getChildCount() == 1
                                                                      && v.getHeight() > 800).scrollTo(0, to); return null; });
        SystemClock.sleep(400);
    }

    /** What's in the field with this hint */
    private String field(int hint) {
        com.google.android.material.textfield.TextInputLayout l = (com.google.android.material.textfield.TextInputLayout)
                find(resumed().getWindow().getDecorView(), v -> v instanceof com.google.android.material.textfield.TextInputLayout
                        && app.getString(hint).contentEquals(String.valueOf(((com.google.android.material.textfield.TextInputLayout) v).getHint())));
        return l == null || l.getEditText() == null ? null : l.getEditText().getText().toString();
    }
}
