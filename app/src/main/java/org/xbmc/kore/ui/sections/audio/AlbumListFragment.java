/*
 * Copyright 2015 Synced Synapse. All rights reserved.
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

import android.content.Context;
import android.content.res.Resources;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.BaseColumns;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.loader.content.CursorLoader;
import androidx.preference.PreferenceManager;

import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.type.PlaylistType;
import org.xbmc.kore.provider.MediaContract;
import org.xbmc.kore.provider.MediaDatabase;
import org.xbmc.kore.service.library.LibrarySyncService;
import org.xbmc.kore.ui.AbstractInfoFragment;
import org.xbmc.kore.ui.RecyclerViewCursorAdapter;
import org.xbmc.kore.utils.LogUtils;
import org.xbmc.kore.utils.MediaPlayerUtils;
import org.xbmc.kore.utils.UIUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Fragment that presents the albums list
 */
public class AlbumListFragment extends MusicCursorListFragment {
    private static final String TAG = LogUtils.makeLogTag(AlbumListFragment.class);

    public interface OnAlbumSelectedListener {
        void onAlbumSelected(AbstractInfoFragment.DataHolder dataHolder, ImageView sharedImageView);
    }

    public static final String BUNDLE_KEY_GENREID = "genreid",
            BUNDLE_KEY_ARTISTID = "artistid";

    private int genreId = -1;
    private int artistId = -1;

    // Activity listener
    private OnAlbumSelectedListener listenerActivity;


    @Override
    protected String getListSyncType() { return LibrarySyncService.SYNC_ALL_MUSIC; }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        Bundle args = getArguments();
        if (args != null) {
            genreId = getArguments().getInt(BUNDLE_KEY_GENREID, -1);
            artistId = getArguments().getInt(BUNDLE_KEY_ARTISTID, -1);
        }

        return super.onCreateView(inflater, container, savedInstanceState);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        // Before super, which creates the list's tools: one artist's albums have no artist sorts
        Bundle args = getArguments();
        if (args != null) {
            genreId = args.getInt(BUNDLE_KEY_GENREID, -1);
            artistId = args.getInt(BUNDLE_KEY_ARTISTID, -1);
        }
        super.onCreate(savedInstanceState);
    }

    @Override
    protected MusicListTools createListTools() {
        String title = MediaContract.Albums.TITLE, artist = MediaContract.Albums.DISPLAYARTIST,
                year = MediaContract.Albums.YEAR;
        MusicListTools.Sort byTitle = new MusicListTools.Sort(
                "album", R.id.music_sort_title, null, AlbumListQuery.TITLE, MusicListTools.TEXT, false,
                MusicListTools.text(title));
        MusicListTools.Sort byYear = new MusicListTools.Sort(
                "year", R.id.music_sort_year, null, AlbumListQuery.YEAR, MusicListTools.YEAR, false,
                year, MusicListTools.text(title));
        if (artistId != -1) {
            // One artist's albums: by title or year, they're all one band
            return new MusicListTools(requireContext(), "artist_albums", true, this::restartLoader, byTitle, byYear);
        }
        MusicListTools tools = new MusicListTools(requireContext(), "albums", true, this::restartLoader, byTitle,
                new MusicListTools.Sort("artist", R.id.music_sort_artist, artist, AlbumListQuery.DISPLAYARTIST,
                                        MusicListTools.TEXT, true, MusicListTools.text(artist),
                                        MusicListTools.text(title)),
                new MusicListTools.Sort("artist_year", R.id.music_sort_artist_year, artist,
                                        AlbumListQuery.DISPLAYARTIST, MusicListTools.TEXT, true,
                                        MusicListTools.text(artist), year, MusicListTools.text(title)),
                byYear);
        if (!tools.hasSavedSort()) {
            // The sort chosen before the albums had these tools
            int old = PreferenceManager.getDefaultSharedPreferences(requireContext())
                                       .getInt(Settings.KEY_PREF_ALBUMS_SORT_ORDER,
                                               Settings.DEFAULT_PREF_ALBUMS_SORT_ORDER);
            tools.setSort(old == Settings.SORT_BY_ARTIST ? "artist" :
                          old == Settings.SORT_BY_ARTIST_YEAR ? "artist_year" :
                          old == Settings.SORT_BY_YEAR ? "year" : "album");
        }
        return tools;
    }

    @Override
    public void onAttach(@NonNull Context ctx) {
        super.onAttach(ctx);
        try {
            listenerActivity = (OnAlbumSelectedListener) ctx;
        } catch (ClassCastException e) {
            throw new ClassCastException(ctx + " must implement OnAlbumSelectedListener");
        }

        setSupportsSearch(true);
    }

    @Override
    public void onDetach() {
        super.onDetach();
        listenerActivity = null;
    }

    @Override
    protected void onListItemClicked(View view, int position) {
        super.onListItemClicked(view, position);
        // Get the movie id from the tag
        ViewHolder tag = (ViewHolder) view.getTag();
        // Notify the activity
        listenerActivity.onAlbumSelected(tag.dataHolder, tag.artView);
    }

    @Override
    protected String getEmptyResultsTitle() { return getString(R.string.no_albums_found_refresh); }

    @Override
    protected RecyclerViewCursorAdapter createCursorAdapter() {
        return new AlbumsAdapter(this, tools);
    }

    @Override
    protected CursorLoader createCursorLoader() {
        Uri uri;
        HostInfo hostInfo = HostManager.getInstance(requireContext()).getHostInfo();
        int hostId = hostInfo != null ? hostInfo.getId() : -1;

        if (artistId != -1) {
            uri = MediaContract.AlbumArtists.buildAlbumsForArtistListUri(hostId, artistId);
        } else if (genreId != -1) {
            uri = MediaContract.AlbumGenres.buildAlbumsForGenreListUri(hostId, genreId);
        } else {
            uri = MediaContract.Albums.buildAlbumsListUri(hostId);
        }

        // Title or artist
        List<String> args = new ArrayList<>();
        String selection = MusicListTools.searchIn(getSearchFilter(), args, MediaContract.Albums.TITLE,
                                                   MediaContract.Albums.DISPLAYARTIST);
        String[] selectionArgs = selection == null ? null : args.toArray(new String[0]);

        return new CursorLoader(requireContext(), uri, AlbumListQuery.PROJECTION, selection, selectionArgs,
                                tools != null ? tools.orderBy() : AlbumListQuery.SORT_BY_ALBUM);
    }

    /**
     * Album list query parameters.
     */
    public interface AlbumListQuery {
        String[] PROJECTION = {
                BaseColumns._ID,
                MediaContract.Albums.ALBUMID,
                MediaContract.Albums.TITLE,
                MediaContract.Albums.DISPLAYARTIST,
                MediaContract.Albums.GENRE,
                MediaContract.Albums.THUMBNAIL,
                MediaContract.Albums.YEAR,
                MediaContract.Albums.RATING,
                };

        String SORT_BY_ALBUM = MediaDatabase.sortCommonTokens(MediaContract.Albums.TITLE) + " COLLATE NOCASE ASC";
        String SORT_BY_ARTIST = MediaDatabase.sortCommonTokens(MediaContract.Albums.DISPLAYARTIST) + " COLLATE NOCASE ASC";
        String SORT_BY_ARTIST_YEAR = MediaDatabase.sortCommonTokens(MediaContract.Albums.DISPLAYARTIST)
                                     + " COLLATE NOCASE ASC, " + MediaContract.Albums.YEAR + " ASC";
        String SORT_BY_YEAR = MediaContract.Albums.YEAR + " ASC, "
                + MediaDatabase.sortCommonTokens(MediaContract.Albums.TITLE) + " COLLATE NOCASE ASC";

        int ID = 0;
        int ALBUMID = 1;
        int TITLE = 2;
        int DISPLAYARTIST = 3;
        int GENRE = 4;
        int THUMBNAIL = 5;
        int YEAR = 6;
        int RATING = 7;
    }

    private static class AlbumsAdapter extends MusicCursorListFragment.Adapter {
        private final HostManager hostManager;
        private final int artWidth, artHeight;
        private final Fragment fragment;

        public AlbumsAdapter(@NonNull Fragment fragment, MusicListTools tools) {
            super(tools);
            this.hostManager = HostManager.getInstance(fragment.requireContext());
            this.fragment = fragment;

            // Get the art dimensions
            // Use the same dimensions as in the details fragment, so that it hits Picasso's cache when
            // the user transitions to that fragment, avoiding another call and imediatelly showing the image
            Resources resources = fragment.requireContext().getResources();
            artWidth = resources.getDimensionPixelOffset(R.dimen.info_poster_width_square);
            artHeight = resources.getDimensionPixelOffset(R.dimen.info_poster_height_square);
        }

        @NonNull
        @Override
        public CursorViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(fragment.getContext())
                                      .inflate(R.layout.item_music_generic, parent, false);

            return new ViewHolder(view, fragment.getContext(), hostManager, artWidth, artHeight,
                                  albumlistItemMenuClickListener, this);
        }

        private final View.OnClickListener albumlistItemMenuClickListener = new View.OnClickListener() {
            @Override
            public void onClick(final View v) {
                final ViewHolder viewHolder = (ViewHolder)v.getTag();

                final PlaylistType.Item playListItem = new PlaylistType.Item();
                playListItem.albumid = viewHolder.dataHolder.getId();

                final PopupMenu popupMenu = new PopupMenu(fragment.getContext(), v);
                popupMenu.getMenuInflater().inflate(R.menu.musiclist_item, popupMenu.getMenu());
                popupMenu.getMenu().add(android.view.Menu.NONE, R.id.action_library_edit, 10, R.string.menu_library_edit);
                popupMenu.setOnMenuItemClickListener(item -> {
                    int itemId = item.getItemId();
                    if (itemId == R.id.action_play_on_phone) {
                        org.xbmc.kore.player.PhonePlayer.playSongs(fragment.requireActivity(), "albumid", playListItem.albumid, true, -1);
                        return true;
                    }
                    if (itemId == R.id.action_library_edit) {
                        org.xbmc.kore.ui.generic.LibraryEditor.editItem(fragment.requireContext(), "album", playListItem.albumid, null);
                        return true;
                    } else if (itemId == R.id.action_play) {
                        MediaPlayerUtils.play(fragment, playListItem);
                        return true;
                    } else if (itemId == R.id.action_queue) {
                        MediaPlayerUtils.queue(fragment, playListItem, PlaylistType.GetPlaylistsReturnType.AUDIO);
                        return true;
                    }
                    return false;
                });
                popupMenu.show();
            }
        };

        protected int getSectionColumnIdx() {
            return AlbumListQuery.TITLE;
        }
    }

    /**
     * View holder pattern
     */
    public static class ViewHolder extends RecyclerViewCursorAdapter.CursorViewHolder {
        TextView titleView;
        TextView artistView;
        TextView genresView;
        ImageView artView;
        HostManager hostManager;
        int artWidth;
        int artHeight;
        Context context;

        AbstractInfoFragment.DataHolder dataHolder = new AbstractInfoFragment.DataHolder(0);
        final MusicCursorListFragment.Adapter adapter;

        ViewHolder(View itemView, Context context, HostManager hostManager, int artWidth, int artHeight,
                   View.OnClickListener contextMenuClickListener, MusicCursorListFragment.Adapter adapter) {
            super(itemView);
            this.adapter = adapter;
            this.context = context;
            this.hostManager = hostManager;
            this.artWidth = artWidth;
            this.artHeight = artHeight;
            titleView = itemView.findViewById(R.id.title);
            artistView = itemView.findViewById(R.id.details);
            genresView = itemView.findViewById(R.id.other_info);
            artView = itemView.findViewById(R.id.art);

            // For the popupmenu
            ImageView contextMenu = itemView.findViewById(R.id.list_context_menu);
            contextMenu.setTag(this);
            contextMenu.setOnClickListener(contextMenuClickListener);
        }

        @Override
        public void bindView(Cursor cursor) {
            dataHolder.setId(cursor.getInt(AlbumListQuery.ALBUMID));
            dataHolder.setTitle(cursor.getString(AlbumListQuery.TITLE));
            dataHolder.setUndertitle(cursor.getString(AlbumListQuery.DISPLAYARTIST));

            if (adapter.artistOnTop() && !TextUtils.isEmpty(dataHolder.getUnderTitle())) {
                // Artist on top, album below
                titleView.setText(dataHolder.getUnderTitle());
                artistView.setText(dataHolder.getTitle());
            } else {
                titleView.setText(dataHolder.getTitle());
                artistView.setText(dataHolder.getUnderTitle());
            }
            int year = cursor.getInt(AlbumListQuery.YEAR);
            String genres = cursor.getString(AlbumListQuery.GENRE);
            String desc = (genres != null) ?
                          ((year > 0) ? genres + "  |  " + year : genres) :
                          String.valueOf(year);
            dataHolder.setDescription(desc);
            genresView.setText(desc);

            dataHolder.setPosterUrl(cursor.getString(AlbumListQuery.THUMBNAIL));
            UIUtils.loadImageWithCharacterAvatar(context, hostManager,
                                                 dataHolder.getPosterUrl(),
                                                 dataHolder.getTitle(),
                                                 artView, artWidth, artHeight);

            artView.setTransitionName("album" + dataHolder.getId());
        }
    }
}
