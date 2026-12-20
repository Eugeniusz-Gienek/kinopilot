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
package org.xbmc.kore.ui.sections.audio;

import android.database.Cursor;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.loader.content.Loader;

import org.xbmc.kore.ui.AbstractCursorListFragment;
import org.xbmc.kore.ui.RecyclerViewCursorAdapter;

/**
 * A Music list with the tools Files has (see MusicListTools): sort, direction, list style, A–Z strip and band
 * names. This wires them into the list's life cycle.
 */
abstract class MusicCursorListFragment extends AbstractCursorListFragment {

    /** Null for a list without them (an album's tracks keep their order) */
    @Nullable
    protected MusicListTools tools;

    /**
     * Called before the adapter is created, with the arguments read
     * @return The list's tools, or null for none
     */
    @Nullable
    protected abstract MusicListTools createListTools();

    @Override
    protected String getKodiLibrary() {
        return org.xbmc.kore.jsonrpc.method.Files.Media.MUSIC;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        // Before super, which creates the adapter (it reads the list style and sort)
        tools = createListTools();
        super.onCreate(savedInstanceState);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (tools != null) tools.attach(view, binding.list);
    }

    @Override
    public void onResume() {
        super.onResume();
        // Picks up settings changes (A–Z strip, band names)
        if (tools != null) tools.refresh();
    }

    @Override
    public void onDestroyView() {
        if (tools != null) tools.detach();
        super.onDestroyView();
    }

    @Override
    public void onLoadFinished(@NonNull Loader<Cursor> cursorLoader, Cursor cursor) {
        super.onLoadFinished(cursorLoader, cursor);
        if (tools != null) tools.onCursor(cursor);
    }

    @Override
    public void onLoaderReset(@NonNull Loader<Cursor> cursorLoader) {
        if (tools != null) tools.onCursor(null);
        super.onLoaderReset(cursorLoader);
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        if (tools != null && isAdded()) tools.onCreateOptionsMenu(menu, inflater);
        super.onCreateOptionsMenu(menu, inflater);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (tools != null && tools.onOptionsItemSelected(item)) return true;
        return super.onOptionsItemSelected(item);
    }

    /** An adapter whose scroller bubble follows the list's sort */
    abstract static class Adapter extends RecyclerViewCursorAdapter {
        @Nullable
        final MusicListTools tools;

        Adapter(@Nullable MusicListTools tools) {
            this.tools = tools;
        }

        @NonNull
        @Override
        protected String sectionNameFor(Cursor cursor) {
            return tools != null ? tools.sectionName(cursor, getSectionColumnIdx()) : super.sectionNameFor(cursor);
        }

        boolean artistOnTop() {
            return tools != null && tools.artistOnTop();
        }
    }
}
