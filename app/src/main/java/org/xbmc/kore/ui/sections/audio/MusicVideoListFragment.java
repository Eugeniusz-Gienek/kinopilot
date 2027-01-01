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

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.BaseColumns;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.loader.content.CursorLoader;
import androidx.loader.content.Loader;

import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.player.VideoMark;
import org.xbmc.kore.provider.MediaContract;
import org.xbmc.kore.provider.MediaDatabase;
import org.xbmc.kore.service.library.LibrarySyncService;
import org.xbmc.kore.service.library.SyncUtils;
import org.xbmc.kore.ui.AbstractInfoFragment;
import org.xbmc.kore.ui.RecyclerViewCursorAdapter;
import org.xbmc.kore.ui.viewgroups.WideView;
import org.xbmc.kore.utils.Artists;
import org.xbmc.kore.utils.BandName;
import org.xbmc.kore.utils.LogUtils;
import org.xbmc.kore.utils.UIUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Fragment that presents the artists list
 */
public class MusicVideoListFragment extends MusicCursorListFragment {
    private static final String TAG = LogUtils.makeLogTag(MusicVideoListFragment.class);

    public interface OnMusicVideoSelectedListener {
        void onMusicVideoSelected(AbstractInfoFragment.DataHolder dataHolder, ImageView sharedImageView);
    }

    // Activity listener
    private OnMusicVideoSelectedListener listenerActivity;

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        VideoMark.follow(getViewLifecycleOwner(), binding.list);
    }

    @Override
    public void onAttach(@NonNull Context ctx) {
        super.onAttach(ctx);
        try {
            listenerActivity = (OnMusicVideoSelectedListener) ctx;
        } catch (ClassCastException e) {
            throw new ClassCastException(ctx + " must implement OnMusicVideoSelectedListener");
        }
        setSupportsSearch(true);
    }

    @Override
    public void onDetach() {
        super.onDetach();
        listenerActivity = null;
    }

    private boolean isWide() {
        return isAdded() && WideView.isOn(requireContext());
    }

    @Override
    protected int fixedColumns() {
        return isWide() ? WideView.columns(requireContext()) : 0;
    }

    @Override
    public void onResume() {
        super.onResume();
        // The wide view may have been switched in Files, or songs listed under every artist from now on
        if (shownWide != isWide()) viewChanged();
        if (shownEveryArtist != Settings.listUnderEveryArtist(requireContext())) restartLoader();
    }

    private boolean shownWide, shownEveryArtist;

    @SuppressLint("NotifyDataSetChanged")
    private void viewChanged() {
        shownWide = isWide();
        applyColumns();
        getAdapter().notifyDataSetChanged();
        requireActivity().invalidateOptionsMenu();
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        WideView.onCreateOptionsMenu(requireContext(), menu, inflater);
        super.onCreateOptionsMenu(menu, inflater);
        menu.add(Menu.NONE, R.id.cut_list, 22, R.string.cuts_all_title);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (WideView.onOptionsItemSelected(requireContext(), item, this::viewChanged)) return true;
        if (item.getItemId() == R.id.cut_list) {
            startActivity(new android.content.Intent(requireContext(), org.xbmc.kore.player.CutListActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onLoadFinished(@NonNull Loader<Cursor> loader, Cursor cursor) {
        shownEveryArtist = Settings.listUnderEveryArtist(requireContext());
        super.onLoadFinished(loader, shownEveryArtist && tools != null && tools.sort().byArtist ?
                                     underEveryArtist(cursor, tools.descending()) : cursor);
    }

    /** Each clip under everyone who's on it (see Artists) */
    private static Cursor underEveryArtist(Cursor c, boolean descending) {
        List<List<String>> credits = new ArrayList<>();
        List<String> bands = new ArrayList<>();
        for (boolean more = c.moveToFirst(); more; more = c.moveToNext()) {
            String band = bandOf(c), all = c.getString(MusicVideosListQuery.ARTIST);
            bands.add(band);
            List<String> artists = new ArrayList<>();
            if (band != null) artists.add(band);
            // The band's own name may have a comma in it, what comes after it is a list
            if (band != null && all != null && all.startsWith(band + SyncUtils.LIST_DELIMITER)) {
                Collections.addAll(artists, all.substring(band.length() + SyncUtils.LIST_DELIMITER.length())
                                               .split(SyncUtils.LIST_DELIMITER));
            } else if (band != null && all != null) {
                artists.add(all);
            }
            credits.add(Artists.credited(artists, c.getString(MusicVideosListQuery.TITLE)));
        }
        return RepeatedRowsCursor.byArtist(c, Artists.apart(credits), MusicVideosListQuery.TITLE, descending);
    }

    @Override
    protected String getKodiLibrary() {
        return org.xbmc.kore.jsonrpc.method.Files.Media.VIDEO;
    }

    @Override
    protected String getListSyncType() { return LibrarySyncService.SYNC_ALL_MUSIC_VIDEOS; }

    @Override
    protected void onListItemClicked(View view, int position) {
        super.onListItemClicked(view, position);
        // Get the movie id from the tag
        ViewHolder tag = (ViewHolder)view.getTag();
        // Notify the activity
        listenerActivity.onMusicVideoSelected(tag.dataHolder, tag.artView);
    }

    @Override
    protected String getEmptyResultsTitle() { return getString(R.string.no_music_videos_found_refresh); }

    @Override
    protected RecyclerViewCursorAdapter createCursorAdapter() {
        return new MusicVideosAdapter(getActivity(), tools);
    }

    @Override
    protected MusicListTools createListTools() {
        String title = MediaContract.MusicVideos.TITLE, album = MediaContract.MusicVideos.ALBUM,
                year = MediaContract.MusicVideos.YEAR,
                // Synced before the band was kept: the artists, as stored
                band = "COALESCE(" + MediaContract.MusicVideos.BAND + ", " + MediaContract.MusicVideos.ARTIST + ")";
        return new MusicListTools(requireContext(), "music_videos", true, this::restartLoader,
                new MusicListTools.Sort("title", R.id.music_sort_title, null, MusicVideosListQuery.TITLE,
                                        MusicListTools.TEXT, false, MusicListTools.text(title)),
                new MusicListTools.Sort("artist", R.id.music_sort_artist, band, MusicVideosListQuery.ARTIST,
                                        MusicListTools.TEXT, true, MusicListTools.text(band),
                                        MusicListTools.text(title))
                        .withReader(MusicVideoListFragment::bandOf),
                new MusicListTools.Sort("album", R.id.music_sort_album, album, MusicVideosListQuery.ALBUM,
                                        MusicListTools.TEXT, false, MusicListTools.text(album),
                                        MusicListTools.text(title)),
                new MusicListTools.Sort("year", R.id.music_sort_year, null, MusicVideosListQuery.YEAR,
                                        MusicListTools.YEAR, false, year, MusicListTools.text(band),
                                        MusicListTools.text(title)));
    }

    /** The clip's band; for clips synced before it was kept, the first of the stored artists */
    private static String bandOf(Cursor c) {
        if (c instanceof RepeatedRowsCursor) return ((RepeatedRowsCursor) c).artist();
        String band = c.getString(MusicVideosListQuery.BAND);
        if (band != null) return band;
        String artists = c.getString(MusicVideosListQuery.ARTIST);
        if (artists == null) return null;
        int comma = artists.indexOf(SyncUtils.LIST_DELIMITER);
        return BandName.of(comma > 0 ? artists.substring(0, comma) : artists);
    }

    @Override
    protected CursorLoader createCursorLoader() {
        HostInfo hostInfo = HostManager.getInstance(requireContext()).getHostInfo();
        Uri uri = MediaContract.MusicVideos.buildMusicVideosListUri(hostInfo != null ? hostInfo.getId() : -1);

        // Title, artist or album
        java.util.List<String> args = new java.util.ArrayList<>();
        String selection = MusicListTools.searchIn(getSearchFilter(), args, MediaContract.MusicVideos.TITLE,
                                                   MediaContract.MusicVideos.ARTIST,
                                                   MediaContract.MusicVideos.ALBUM);
        String[] selectionArgs = selection == null ? null : args.toArray(new String[0]);

        return new CursorLoader(requireContext(), uri,
                MusicVideosListQuery.PROJECTION, selection, selectionArgs,
                tools != null ? tools.orderBy() : MusicVideosListQuery.SORT);
    }

    /**
     * Videos list query parameters.
     */
    private interface MusicVideosListQuery {
        String[] PROJECTION = {
                BaseColumns._ID,
                MediaContract.MusicVideos.MUSICVIDEOID,
                MediaContract.MusicVideos.TITLE,
                MediaContract.MusicVideos.ARTIST,
                MediaContract.MusicVideos.ALBUM,
                MediaContract.MusicVideos.THUMBNAIL,
                MediaContract.MusicVideos.RUNTIME,
                MediaContract.MusicVideos.GENRES,
                MediaContract.MusicVideos.YEAR,
                MediaContract.MusicVideos.PLOT,
                MediaContract.MusicVideos.BAND,
                MediaContract.MusicVideos.VIDEO_WIDTH,
                MediaContract.MusicVideos.VIDEO_HEIGHT,
                MediaContract.MusicVideos.VIDEO_CODEC,
                MediaContract.MusicVideos.VIDEO_HDR,
        };

        String SORT = MediaDatabase.sortCommonTokens(MediaContract.MusicVideos.TITLE) + " COLLATE NOCASE ASC";

        int ID = 0;
        int MUSICVIDEOID = 1;
        int TITLE = 2;
        int ARTIST = 3;
        int ALBUM = 4;
        int THUMBNAIL = 5;
        int RUNTIME = 6;
        int GENRES = 7;
        int YEAR = 8;
        int PLOT = 9;
        int BAND = 10;
        int VIDEO_WIDTH = 11;
        int VIDEO_HEIGHT = 12;
        int VIDEO_CODEC = 13;
        int VIDEO_HDR = 14;
    }

    private static class MusicVideosAdapter extends MusicCursorListFragment.Adapter {

        private final HostManager hostManager;
        private final int artWidth, artHeight;
        private final Context context;

        public MusicVideosAdapter(Context context, MusicListTools tools) {
            super(tools);
            this.context = context;

            this.hostManager = HostManager.getInstance(context);

            // Get the art dimensions
            Resources resources = context.getResources();
            artHeight = resources.getDimensionPixelOffset(R.dimen.info_poster_width_square);
            artWidth = resources.getDimensionPixelOffset(R.dimen.info_poster_height_square);
        }

        @NonNull
        @Override
        public CursorViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            boolean wide = viewType == TYPE_WIDE;
            View view = LayoutInflater.from(context)
                                      .inflate(wide ? R.layout.item_video_wide : R.layout.item_music_generic, parent, false);
            return new ViewHolder(view, context, hostManager, wide ? WideView.pictureWidth(context) : artWidth,
                                  wide ? WideView.pictureHeight(context) : artHeight, this);
        }

        /** Rows waiting to be used again don't need to hold on to a big picture */
        @Override
        public void onViewRecycled(@NonNull CursorViewHolder holder) {
            ImageView art = ((ViewHolder) holder).artView;
            if (hostManager.getPicasso() != null) hostManager.getPicasso().cancelRequest(art);
            art.setImageDrawable(null);
        }

        private static final int TYPE_ROW = 0, TYPE_WIDE = 1;

        @Override
        public int getItemViewType(int position) {
            return WideView.isOn(context) ? TYPE_WIDE : TYPE_ROW;
        }

        protected int getSectionColumnIdx() { return MusicVideosListQuery.TITLE; }
    }

    /**
     * View holder pattern
     */
    public static class ViewHolder extends RecyclerViewCursorAdapter.CursorViewHolder {
        TextView titleView;
        TextView artistAlbumView;
        TextView durationGenresView, videoMark;
        ImageView artView, contextMenu;
        HostManager hostManager;
        int artWidth;
        int artHeight;
        Context context;

        AbstractInfoFragment.DataHolder dataHolder = new AbstractInfoFragment.DataHolder(0);
        final MusicCursorListFragment.Adapter adapter;

        ViewHolder(View itemView, Context context, HostManager hostManager, int artWidth, int artHeight,
                   MusicCursorListFragment.Adapter adapter) {
            super(itemView);
            this.adapter = adapter;
            this.context = context;
            this.hostManager = hostManager;
            this.artWidth = artWidth;
            this.artHeight = artHeight;
            titleView = itemView.findViewById(R.id.title);
            artistAlbumView = itemView.findViewById(R.id.details);
            durationGenresView = itemView.findViewById(R.id.other_info);
            artView = itemView.findViewById(R.id.art);
            videoMark = itemView.findViewById(R.id.video_mark);
            contextMenu = itemView.findViewById(R.id.list_context_menu);
        }
        @Override
        public void bindView(Cursor cursor) {
            dataHolder.setId(cursor.getInt(MusicVideosListQuery.MUSICVIDEOID));
            dataHolder.setTitle(cursor.getString(MusicVideosListQuery.TITLE));

            String artist = cursor.getString(MusicVideosListQuery.ARTIST),
                    album = cursor.getString(MusicVideosListQuery.ALBUM);
            // No dangling "|" (or "null") when there's no album
            String artistAlbum = TextUtils.isEmpty(album) ? artist :
                                 TextUtils.isEmpty(artist) ? album : artist + "  |  " + album;
            if (adapter.artistOnTop() && !TextUtils.isEmpty(artist)) {
                // Artist on top, title | album below
                titleView.setText(artist);
                artistAlbumView.setText(TextUtils.isEmpty(album) ? dataHolder.getTitle()
                                                                 : dataHolder.getTitle() + "  |  " + album);
            } else {
                titleView.setText(dataHolder.getTitle());
                artistAlbumView.setText(artistAlbum);
            }
            dataHolder.setUndertitle(artistAlbum);

            int runtime = cursor.getInt(MusicVideosListQuery.RUNTIME);
            String genres = cursor.getString(MusicVideosListQuery.GENRES);
            String durationGenres = runtime <= 0 ? genres :
                                    TextUtils.isEmpty(genres) ? UIUtils.formatTime(runtime) :
                                    UIUtils.formatTime(runtime) + "  |  " + genres;
            durationGenresView.setText(durationGenres);
            dataHolder.setDetails(durationGenres);

            VideoMark.show(videoMark, cursor.getInt(MusicVideosListQuery.VIDEO_WIDTH), cursor.getInt(MusicVideosListQuery.VIDEO_HEIGHT),
                           cursor.getString(MusicVideosListQuery.VIDEO_CODEC), cursor.getString(MusicVideosListQuery.VIDEO_HDR));
            String posterUrl = cursor.getString(MusicVideosListQuery.THUMBNAIL);
            dataHolder.setPosterUrl(posterUrl);
            UIUtils.loadImageWithCharacterAvatar(context, hostManager, posterUrl
                    , dataHolder.getTitle(), artView, artWidth, artHeight);
            contextMenu.setVisibility(View.GONE);
            artView.setTransitionName("music_video"+dataHolder.getId());
        }
    }
}
