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

import android.app.PictureInPictureParams;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.media3.ui.PlayerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;
import com.squareup.picasso.Picasso;
import com.squareup.picasso.Target;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.ui.generic.LibraryEditor;
import org.xbmc.kore.ui.sections.file.ListPictureChooser;
import org.xbmc.kore.ui.sections.remote.FileDetailsDialog;
import org.xbmc.kore.utils.MediaFavourites;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The phone's player screen, laid out like phones' video apps: upright, the picture (or music's artwork) on top and
 * what's playing, its buttons and the queue below; turned sideways, the picture alone. The full screen button keeps it
 * full screen when turned upright again. Double taps on the left or right half jump back or ahead 15 seconds (each
 * further tap 15 more), dragging the picture down goes to picture in picture (up: full screen). Subtitles, audio tracks
 * and speed are in the player's controls. Playing itself happens in {@link PlayerService}, so music carries on when
 * this is gone.
 */
@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends org.xbmc.kore.ui.BaseActivity {
    static final String EXTRA_ITEMS = "items", EXTRA_START = "start", EXTRA_POSITION = "position";
    /** Where to start: ask (when there's somewhere to carry on from) */
    public static final long ASK = -1;

    private PlayerView view;
    private View topBar, problem, queueButton, toKodi, pipButton;
    private TextView title, subtitle, problemText;
    private View root, column, frame, details, detailsInner, topTitles, queueTitle;
    private View actionPicture, actionEdit, appBar;
    private androidx.drawerlayout.widget.DrawerLayout drawer;
    private android.widget.FrameLayout fileDetails;
    /** The file whose details (as Kodi knows them) are shown below */
    private String detailsFor;
    private com.google.android.material.button.MaterialButton actionFavourite;
    private TextView detailsTitle, detailsSubtitle, seekBack, seekForward, tech;
    /** The item shown is one of Kodi's favourites (as asked when it was shown) */
    private boolean favourite;
    private String favouriteAskedFor;
    private android.widget.LinearLayout queueList;
    /** The full screen button was pressed: full screen upright too */
    private boolean pinned;
    private Insets insets = Insets.NONE;
    static final String STATE_PINNED = "pinned";
    private ListenableFuture<MediaController> future;
    private MediaController controller;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Target artTarget;
    private String shownArt;

    /** Plays these on the phone, from the one at start */
    public static void start(Context context, List<PlayItem> items, int start, long positionMs) {
        ArrayList<Bundle> list = new ArrayList<>();
        for (PlayItem i : items) list.add(i.toBundle());
        Intent intent = new Intent(context, PlayerActivity.class)
                .putParcelableArrayListExtra(EXTRA_ITEMS, list)
                .putExtra(EXTRA_START, start)
                .putExtra(EXTRA_POSITION, positionMs)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_player);
        view = findViewById(R.id.player_view);
        topBar = findViewById(R.id.player_top_bar);
        title = findViewById(R.id.player_title);
        subtitle = findViewById(R.id.player_subtitle);
        problem = findViewById(R.id.player_problem);
        problemText = findViewById(R.id.player_problem_text);
        queueButton = findViewById(R.id.player_queue);
        toKodi = findViewById(R.id.player_to_kodi);
        toKodi.setOnClickListener(v -> sendToKodi());

        root = findViewById(R.id.player_root);
        column = findViewById(R.id.player_column);
        frame = findViewById(R.id.player_frame);
        details = findViewById(R.id.player_details);
        detailsInner = findViewById(R.id.player_details_inner);
        detailsTitle = findViewById(R.id.player_details_title);
        detailsSubtitle = findViewById(R.id.player_details_subtitle);
        topTitles = findViewById(R.id.player_top_titles);
        seekBack = findViewById(R.id.player_seek_back);
        seekForward = findViewById(R.id.player_seek_forward);
        queueTitle = findViewById(R.id.player_queue_title);
        queueList = findViewById(R.id.player_queue_list);
        tech = findViewById(R.id.player_tech);
        fileDetails = findViewById(R.id.player_file_details);
        // The app's top bar and drawer, as on the other screens
        appBar = findViewById(R.id.player_app_bar);
        drawer = findViewById(R.id.player_drawer);
        setSupportActionBar(findViewById(R.id.player_toolbar));
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(R.string.player_screen_title);
        }
        org.xbmc.kore.ui.generic.NavigationDrawerFragment navigation =
                (org.xbmc.kore.ui.generic.NavigationDrawerFragment) getSupportFragmentManager()
                        .findFragmentById(R.id.navigation_drawer);
        if (navigation != null) navigation.setUp(R.id.navigation_drawer, drawer);
        actionFavourite = findViewById(R.id.player_action_favourite);
        actionFavourite.setOnClickListener(v -> withItem(item -> {
            MediaFavourites.toggle(this, item.title, item.file, item.art, favourite);
            favourite = !favourite;
            actionFavourite.setText(favourite ? R.string.menu_remove_favourite : R.string.menu_add_favourite);
        }));
        actionPicture = findViewById(R.id.player_action_picture);
        actionPicture.setOnClickListener(v -> withItem(item -> ListPictureChooser.show(
                this, item.file, null, item.art, item.title, media(item), () -> { })));
        actionEdit = findViewById(R.id.player_action_edit);
        actionEdit.setOnClickListener(v -> withItem(item -> LibraryEditor.editFile(this, item.file, media(item))));
        findViewById(R.id.player_action_full).setOnClickListener(v -> setPinned(true));
        findViewById(R.id.player_action_elsewhere).setOnClickListener(v -> {
            PlayItem item = controller == null ? null : PlayItem.of(controller.getCurrentMediaItem());
            if (item != null) PhonePlayer.openElsewhere(this, item);
        });
        if (savedInstanceState != null) pinned = savedInstanceState.getBoolean(STATE_PINNED);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) root.post(this::applyLayout);
        });
        listenToTouches();

        findViewById(R.id.player_close).setOnClickListener(v -> finish());
        queueButton.setOnClickListener(v -> showQueue());
        pipButton = findViewById(R.id.player_pip);
        pipButton.setOnClickListener(v -> enterPip());
        findViewById(R.id.player_problem_retry).setOnClickListener(v -> {
            problem.setVisibility(View.GONE);
            if (controller != null) {
                controller.prepare();
                controller.play();
            }
        });
        findViewById(R.id.player_problem_skip).setOnClickListener(v -> {
            problem.setVisibility(View.GONE);
            if (controller != null && controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem();
                controller.prepare();
                controller.play();
            }
        });
        findViewById(R.id.player_problem_elsewhere).setOnClickListener(v -> {
            PlayItem item = controller == null ? null : PlayItem.of(controller.getCurrentMediaItem());
            if (item != null) PhonePlayer.openElsewhere(this, item);
        });

        Drawable placeholder = ContextCompat.getDrawable(this, R.drawable.ic_round_headphones_24);
        view.setDefaultArtwork(placeholder);
        view.setShowNextButton(true);
        view.setShowPreviousButton(true);
        view.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility ->
                topBar.setVisibility(isInPip() ? View.GONE : visibility));
        view.setFullscreenButtonClickListener(this::setPinned);

        // Edge to edge: the picture, the bar and the controls keep clear of the status bar, cut-outs and navigation
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, all) -> {
            insets = all.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            applyLayout();
            return all;
        });
    }

    @Override
    protected boolean drawsBehindSystemBars() {
        return true;
    }

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        getMenuInflater().inflate(R.menu.media_info, menu);
        PlayTarget.show(this, menu.findItem(R.id.action_play_target), true);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull android.view.MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_play_target) {
            PlayTarget.toggle(this, item, root);
            return true;
        }
        if (id == R.id.action_show_remote) {
            startActivity(new Intent(this, org.xbmc.kore.ui.sections.remote.RemoteActivity.class)
                                  .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_PINNED, pinned);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyLayout();
    }

    @Override
    protected void onStart() {
        super.onStart();
        SessionToken token = new SessionToken(this, new ComponentName(this, PlayerService.class));
        future = new MediaController.Builder(this, token).buildAsync();
        future.addListener(() -> {
            if (isFinishing() || isDestroyed()) return;
            try {
                controller = future.get();
            } catch (Exception e) {
                return;
            }
            controller.addListener(listener);
            view.setPlayer(controller);
            if (!take(getIntent()) && controller.getMediaItemCount() == 0) {
                finish();
                return;
            }
            showItem();
        }, ContextCompat.getMainExecutor(this));
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Closed: the video pauses right now. onStop can come as late as when the next video already plays,
        // and would pause that one instead
        if (isFinishing()) {
            pauseVideo();
            pausedOnClose = true;
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Stopped with the screen on: left without picture in picture, or its small window was closed, so the video
        // pauses. The screen locked: as set (paused, or its sound goes on). Closed: already done in onPause
        if (!pausedOnClose && !isChangingConfigurations() && (!screenLocked() || !soundWhenLocked(this))) pauseVideo();
        if (controller != null) controller.removeListener(listener);
        view.setPlayer(null);
        if (future != null) MediaController.releaseFuture(future);
        controller = null;
        future = null;
        main.removeCallbacksAndMessages(null);
    }

    // Paused in onPause because it was closing: onStop leaves the player alone
    private boolean pausedOnClose;

    private void pauseVideo() {
        if (controller == null) return;
        PlayItem item = PlayItem.of(controller.getCurrentMediaItem());
        if (item != null && item.video) controller.pause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (controller != null) {
            take(intent);
            showItem();
        }
    }

    /** New things to play from the intent, once: false when it brings none */
    private boolean take(Intent intent) {
        ArrayList<Bundle> list = intent == null ? null : intent.getParcelableArrayListExtra(EXTRA_ITEMS);
        if (list == null || list.isEmpty()) return false;
        intent.removeExtra(EXTRA_ITEMS);
        HostInfo host = HostManager.getInstance(this).getHostInfo();
        if (host == null) return false;
        int hostId = host.getId();
        List<PlayItem> items = new ArrayList<>();
        for (Bundle b : list) {
            PlayItem p = PlayItem.fromBundle(b);
            if (p != null) items.add(p);
        }
        if (items.isEmpty()) return false;
        int start = Math.max(0, Math.min(items.size() - 1, intent.getIntExtra(EXTRA_START, 0)));
        long position = intent.getLongExtra(EXTRA_POSITION, ASK);
        PlayItem first = items.get(start);
        problem.setVisibility(View.GONE);
        title.setText(first.title);
        subtitle.setText(first.subtitle);
        if (!first.video) {
            play(items, start, Math.max(0, position), host, hostId);
            return true;
        }
        // A video: its subtitle files, and where it was left
        Subtitles.find(host, ResumePoints.connection(host), first, main, () -> {
            if (controller == null) return;
            if (position != ASK) {
                play(items, start, position, host, hostId);
                return;
            }
            ResumePoints.get(this, hostId, first, main, at -> {
                if (controller == null) return;
                if (at <= 0) {
                    play(items, start, 0, host, hostId);
                    return;
                }
                new MaterialAlertDialogBuilder(this)
                        .setTitle(first.title)
                        .setItems(new CharSequence[]{getString(R.string.player_resume_from, time(at)),
                                          getString(R.string.player_from_start)},
                                  (d, which) -> play(items, start, which == 0 ? at : 0, host, hostId))
                        .setOnCancelListener(d -> play(items, start, at, host, hostId))
                        .show();
            });
        });
        return true;
    }

    private void play(List<PlayItem> items, int start, long position, HostInfo host, int hostId) {
        if (controller == null) return;
        List<MediaItem> media = new ArrayList<>();
        for (PlayItem p : items) media.add(p.toMediaItem(host, hostId));
        controller.setMediaItems(media, start, position);
        controller.prepare();
        controller.play();
    }

    static String time(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                         : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    // ---- What's playing

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            problem.setVisibility(View.GONE);
            showItem();
        }

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            PlayItem item = controller == null ? null : PlayItem.of(controller.getCurrentMediaItem());
            if (isPlaying && item != null && item.video)
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            updatePip();
        }

        @Override
        public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
            updatePip();
        }

        @Override
        public void onTimelineChanged(@NonNull androidx.media3.common.Timeline timeline, int reason) {
            updateButtons();
            showQueueList();
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            showProblem(error);
        }

        @Override
        public void onTracksChanged(@NonNull androidx.media3.common.Tracks tracks) {
            showTech(tracks);
        }
    };

    private interface ItemAction {
        void run(PlayItem item);
    }

    private void withItem(ItemAction action) {
        PlayItem item = controller == null ? null : PlayItem.of(controller.getCurrentMediaItem());
        if (item != null) action.run(item);
    }

    /** The Files tab's kind of media the item is */
    private static String media(PlayItem item) {
        return item.video ? org.xbmc.kore.jsonrpc.method.Files.Media.VIDEO
                          : org.xbmc.kore.jsonrpc.method.Files.Media.MUSIC;
    }

    /** What the phone plays, one line for the picture and one for the sound */
    private void showTech(androidx.media3.common.Tracks tracks) {
        String video = null, audio = null;
        for (androidx.media3.common.Tracks.Group group : tracks.getGroups()) {
            for (int n = 0; n < group.length; n++) {
                if (!group.isTrackSelected(n)) continue;
                androidx.media3.common.Format f = group.getTrackFormat(n);
                if (group.getType() == androidx.media3.common.C.TRACK_TYPE_VIDEO && video == null) {
                    video = PlayerTech.video(f);
                } else if (group.getType() == androidx.media3.common.C.TRACK_TYPE_AUDIO && audio == null) {
                    audio = PlayerTech.audio(f);
                }
            }
        }
        StringBuilder text = new StringBuilder();
        if (video != null) text.append(getString(R.string.player_tech_video, video));
        if (audio != null) {
            if (text.length() > 0) text.append('\n');
            text.append(getString(R.string.player_tech_audio, audio));
        }
        tech.setText(text);
        tech.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void showItem() {
        if (controller == null) return;
        PlayItem item = PlayItem.of(controller.getCurrentMediaItem());
        updateButtons();
        showQueueList();
        applyLayout();
        if (item == null) return;
        boolean noSubtitle = item.subtitle == null || item.subtitle.isEmpty();
        title.setText(item.title);
        subtitle.setText(item.subtitle);
        subtitle.setVisibility(noSubtitle ? View.GONE : View.VISIBLE);
        detailsTitle.setText(item.title);
        detailsSubtitle.setText(item.subtitle);
        detailsSubtitle.setVisibility(noSubtitle ? View.GONE : View.VISIBLE);
        showTech(controller.getCurrentTracks());
        if (!onThisKodi()) {
            fileDetails.removeAllViews();
            detailsFor = null;
        } else if (!item.file.equals(detailsFor)) {
            detailsFor = item.file;
            fileDetails.removeAllViews();
            fileDetails.addView(FileDetailsDialog.view(this, item.file, media(item)));
        }
        if (!item.file.equals(favouriteAskedFor)) {
            // Labelled Add or Remove as Kodi has it (Kodi's call toggles)
            favouriteAskedFor = item.file;
            favourite = false;
            actionFavourite.setText(R.string.menu_add_favourite);
            final String file = item.file;
            MediaFavourites.isFavourite(this, file, is -> {
                if (!file.equals(favouriteAskedFor)) return;
                favourite = is;
                actionFavourite.setText(is ? R.string.menu_remove_favourite : R.string.menu_add_favourite);
            });
        }
        loadArt(item);
        if (controller.getPlayerError() != null) showProblem(controller.getPlayerError());
    }

    /** Music shows its artwork (the player shows only what's inside the file, so it's fetched here, from Kodi) */
    private void loadArt(PlayItem item) {
        HostInfo host = HostManager.getInstance(this).getHostInfo();
        String url = item.art == null || host == null ? null : host.getImageUrl(item.art);
        if (url == null) {
            shownArt = null;
            view.setDefaultArtwork(ContextCompat.getDrawable(this, R.drawable.ic_round_headphones_24));
            return;
        }
        if (url.equals(shownArt)) return;
        shownArt = url;
        artTarget = new Target() {
            @Override
            public void onBitmapLoaded(Bitmap bitmap, Picasso.LoadedFrom from) {
                if (url.equals(shownArt)) view.setDefaultArtwork(new BitmapDrawable(getResources(), bitmap));
            }

            @Override
            public void onBitmapFailed(Exception e, Drawable errorDrawable) {
            }

            @Override
            public void onPrepareLoad(Drawable placeHolderDrawable) {
            }
        };
        HostManager.getInstance(this).getPicasso().load(url).into(artTarget);
    }

    private void showProblem(PlaybackException error) {
        int code = error.errorCode;
        String why;
        if (code == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
            || code == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
            || code == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
            || code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
            || code == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED) {
            why = getString(R.string.player_cant_format);
        } else if (code >= 2000 && code < 3000) {
            why = getString(R.string.player_cant_load, error.getErrorCodeName());
        } else {
            why = getString(R.string.player_cant_other, error.getErrorCodeName());
        }
        problemText.setText(why);
        findViewById(R.id.player_problem_skip).setVisibility(controller != null && controller.hasNextMediaItem()
                                                             ? View.VISIBLE : View.GONE);
        problem.setVisibility(View.VISIBLE);
    }

    /**
     * Kodi carries on from here: the phone stops and the remote shows Kodi; when Kodi plays something else it asks
     * first (cancelled, the phone plays on)
     */
    private void sendToKodi() {
        if (controller == null) return;
        List<PlayItem> queue = new ArrayList<>();
        int count = controller.getMediaItemCount(), index = 0, current = controller.getCurrentMediaItemIndex();
        for (int n = 0; n < count; n++) {
            PlayItem p = PlayItem.of(controller.getMediaItemAt(n));
            if (p == null) continue;
            if (n == current) index = queue.size();
            queue.add(p);
        }
        if (queue.isEmpty()) return;
        long at = Math.max(0, controller.getCurrentPosition());
        boolean wasPlaying = controller.isPlaying();
        controller.pause();
        toKodi.setEnabled(false);
        Handoff.toKodi(this, queue, index, at, trouble -> {
            toKodi.setEnabled(true);
            if (trouble == null) {
                if (controller != null) {
                    controller.stop();
                    controller.clearMediaItems();
                }
                startActivity(new Intent(this, org.xbmc.kore.ui.sections.remote.RemoteActivity.class)
                                      .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                finish();
            } else if (trouble.isEmpty()) {
                if (wasPlaying && controller != null) controller.play();
            } else if (!isFinishing()) {
                new MaterialAlertDialogBuilder(this)
                        .setMessage(getString(R.string.player_kodi_failed, trouble))
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            }
        });
    }

    private void showQueue() {
        if (controller == null) return;
        int count = controller.getMediaItemCount(), current = controller.getCurrentMediaItemIndex();
        List<String> names = new ArrayList<>();
        for (int n = 0; n < count; n++) {
            PlayItem p = PlayItem.of(controller.getMediaItemAt(n));
            String name = p == null ? "" : p.title;
            names.add((n == current ? "▶ " : "") + name);
        }
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        ListView list = new ListView(this);
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names));
        list.setOnItemClickListener((parent, v, position, id) -> {
            if (controller != null) {
                controller.seekTo(position, 0);
                controller.prepare();
                controller.play();
            }
            sheet.dismiss();
        });
        list.setSelection(Math.max(0, current - 2));
        sheet.setContentView(list);
        sheet.show();
    }

    // ---- Full screen, picture in picture

    private void immersive(boolean on) {
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (on) {
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            bars.show(WindowInsetsCompat.Type.systemBars());
        }
    }

    static final String PREF_SCREEN_LOCK = "pref_player_screen_lock";

    /** A video's sound goes on when the screen locks (the setting), else it pauses */
    static boolean soundWhenLocked(Context context) {
        return "sound".equals(androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                                                                    .getString(PREF_SCREEN_LOCK, "pause"));
    }

    private boolean screenLocked() {
        android.os.PowerManager power = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
        android.app.KeyguardManager keyguard = (android.app.KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        return (power != null && !power.isInteractive()) || (keyguard != null && keyguard.isKeyguardLocked());
    }

    /** The phone can show a small window at all */
    private boolean pipPossible() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
               && getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    /** The top bar's button: into the small window now, or why not (switched off for the app in the phone's settings) */
    private void enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        boolean entered;
        try {
            entered = enterPictureInPictureMode(pipParams());
        } catch (RuntimeException e) {
            entered = false;
        }
        if (entered) return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.player_pip)
                .setMessage(R.string.player_pip_off)
                .setPositiveButton(R.string.player_pip_settings, (d, w) -> openPipSettings())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void openPipSettings() {
        android.net.Uri app = android.net.Uri.fromParts("package", getPackageName(), null);
        try {
            startActivity(new Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", app));
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app));
            } catch (RuntimeException ignored) {
            }
        }
    }

    private boolean isInPip() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
    }

    /** A playing video goes into a small window when leaving (by itself where the system can) */
    private void updatePip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || controller == null) return;
        try {
            setPictureInPictureParams(pipParams());
        } catch (RuntimeException ignored) {
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private PictureInPictureParams pipParams() {
        PictureInPictureParams.Builder b = new PictureInPictureParams.Builder();
        VideoSize size = controller == null ? VideoSize.UNKNOWN : controller.getVideoSize();
        if (size.width > 0 && size.height > 0) {
            // The system takes 1:2.39 to 2.39:1
            float ratio = Math.max(1 / 2.39f, Math.min(2.39f, size.width * size.pixelWidthHeightRatio / size.height));
            b.setAspectRatio(new Rational(Math.round(ratio * 1000), 1000));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setAutoEnterEnabled(playingVideo());
            b.setSeamlessResizeEnabled(true);
        }
        return b.build();
    }

    private boolean playingVideo() {
        if (controller == null || !controller.isPlaying()) return false;
        PlayItem item = PlayItem.of(controller.getCurrentMediaItem());
        return item != null && item.video;
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.S
            && playingVideo()) {
            try {
                enterPictureInPictureMode(pipParams());
            } catch (RuntimeException ignored) {
            }
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, @NonNull Configuration newConfig) {
        super.onPictureInPictureModeChanged(inPip, newConfig);
        view.setUseController(!inPip);
        if (inPip) {
            view.hideController();
            topBar.setVisibility(View.GONE);
        }
        applyLayout();
    }

    // ---- Upright with details, or full screen

    private void setPinned(boolean on) {
        pinned = on;
        applyLayout();
    }

    private boolean sideways() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private boolean fullScreen() {
        return isInPip() || pinned || sideways();
    }

    /** Full screen: the picture alone (no bars); else the picture on top (16:9, music's artwork square) and details */
    private void applyLayout() {
        if (view == null) return;
        boolean pip = isInPip(), full = fullScreen();
        PlayItem item = controller == null ? null : PlayItem.of(controller.getCurrentMediaItem());
        boolean video = item == null || item.video;
        android.widget.LinearLayout.LayoutParams lp = (android.widget.LinearLayout.LayoutParams) frame.getLayoutParams();
        int width = root.getWidth() - insets.left - insets.right, height = root.getHeight();
        int want = full || width <= 0 ? ViewGroup.LayoutParams.MATCH_PARENT
                                      : video ? width * 9 / 16 : Math.min(width, Math.round(height * 0.45f));
        if (lp.height != want) {
            lp.height = want;
            frame.setLayoutParams(lp);
        }
        details.setVisibility(full ? View.GONE : View.VISIBLE);
        View controls = view.findViewById(androidx.media3.ui.R.id.exo_controller);
        appBar.setVisibility(full ? View.GONE : View.VISIBLE);
        drawer.setDrawerLockMode(full ? androidx.drawerlayout.widget.DrawerLayout.LOCK_MODE_LOCKED_CLOSED
                                      : androidx.drawerlayout.widget.DrawerLayout.LOCK_MODE_UNLOCKED);
        if (full) {
            column.setPadding(0, 0, 0, 0);
            topBar.setPadding(insets.left + dp(4), insets.top, insets.right + dp(4), dp(16));
            if (controls != null) controls.setPadding(insets.left, 0, insets.right, insets.bottom);
        } else {
            column.setPadding(insets.left, 0, insets.right, 0);
            appBar.setPadding(0, insets.top, 0, 0);
            topBar.setPadding(dp(4), 0, dp(4), dp(16));
            if (controls != null) controls.setPadding(0, 0, 0, 0);
            detailsInner.setPadding(dp(16), dp(16), dp(16), dp(16) + insets.bottom);
        }
        immersive(full && !pip);
        view.setFullscreenButtonState(pinned);
        updateButtons();
    }

    /**
     * The bar on the picture: what's playing, picture in picture, play on Kodi, the queue. Below the picture (upright):
     * what can be done with the file on Kodi (only while that Kodi is the one the app talks to)
     */
    private void updateButtons() {
        if (controller == null) return;
        PlayItem item = PlayItem.of(controller.getCurrentMediaItem());
        boolean kodi = item != null && onThisKodi();
        boolean pip = item != null && item.video && pipPossible();
        topTitles.setVisibility(View.VISIBLE);
        queueButton.setVisibility(controller.getMediaItemCount() > 1 ? View.VISIBLE : View.GONE);
        pipButton.setVisibility(pip ? View.VISIBLE : View.GONE);
        toKodi.setVisibility(kodi ? View.VISIBLE : View.GONE);
        int onKodi = kodi ? View.VISIBLE : View.GONE;
        actionFavourite.setVisibility(onKodi);
        actionPicture.setVisibility(onKodi);
        actionEdit.setVisibility(onKodi);
    }

    /** What plays comes from the Kodi the app talks to now (its actions work on that one) */
    private boolean onThisKodi() {
        HostInfo current = HostManager.getInstance(this).getHostInfo();
        return controller != null && current != null
               && PlayItem.hostOf(controller.getCurrentMediaItem()) == current.getId();
    }

    /** Upright, the queue is listed below: the one playing marked, a tap plays another */
    private void showQueueList() {
        queueList.removeAllViews();
        int count = controller == null ? 0 : controller.getMediaItemCount();
        queueTitle.setVisibility(count > 1 ? View.VISIBLE : View.GONE);
        if (count <= 1) return;
        int current = controller.getCurrentMediaItemIndex();
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        int accent = com.google.android.material.color.MaterialColors.getColor(queueList,
                                                                               androidx.appcompat.R.attr.colorPrimary);
        for (int n = 0; n < Math.min(count, 500); n++) {
            PlayItem p = PlayItem.of(controller.getMediaItemAt(n));
            if (p == null) continue;
            android.widget.LinearLayout row = new android.widget.LinearLayout(this);
            row.setOrientation(android.widget.LinearLayout.VERTICAL);
            row.setPadding(0, dp(10), 0, dp(10));
            row.setBackgroundResource(ripple.resourceId);
            TextView name = new TextView(this);
            name.setText(n == current ? "▶  " + p.title : p.title);
            name.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
            if (n == current) name.setTextColor(accent);
            row.addView(name);
            if (p.subtitle != null && !p.subtitle.isEmpty()) {
                TextView more = new TextView(this);
                more.setText(p.subtitle);
                more.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
                row.addView(more);
            }
            final int index = n;
            row.setOnClickListener(v -> {
                if (controller == null) return;
                controller.seekTo(index, 0);
                controller.prepare();
                controller.play();
            });
            queueList.addView(row);
        }
    }

    // ---- Taps and drags on the picture

    private static final long TAP_MS = 280, JUMP_MS = 15_000;
    private int taps;
    private boolean tapRight;
    private long lastTap;
    private final Runnable singleTap = () -> view.performClick();

    /**
     * One tap: the controls (a moment later, as it could be a double tap). Double tap on the left or right half: back
     * or ahead 15 seconds, each further tap 15 more. Dragging the picture down: picture in picture (music: the player
     * goes, it plays on), or out of full screen when only the button holds it; up: full screen
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void listenToTouches() {
        final int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        final float[] down = new float[2];
        final boolean[] dragging = {false};
        view.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    down[0] = e.getX();
                    down[1] = e.getY();
                    dragging[0] = false;
                    return true;
                case android.view.MotionEvent.ACTION_MOVE: {
                    float dx = e.getX() - down[0], dy = e.getY() - down[1];
                    if (!dragging[0] && Math.abs(dy) > slop * 2 && Math.abs(dy) > Math.abs(dx) && !isInPip()) {
                        dragging[0] = true;
                        main.removeCallbacks(singleTap);
                        taps = 0;
                    }
                    if (dragging[0]) frame.setTranslationY(Math.max(-dp(80), Math.min(dp(160), dy * 0.5f)));
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP: {
                    float dx = e.getX() - down[0], dy = e.getY() - down[1];
                    if (dragging[0]) {
                        frame.animate().translationY(0).setDuration(150).start();
                        dragged(dy);
                    } else if (Math.abs(dx) < slop && Math.abs(dy) < slop) {
                        tapped(e.getX() > v.getWidth() / 2f);
                    }
                    dragging[0] = false;
                    return true;
                }
                case android.view.MotionEvent.ACTION_CANCEL:
                    frame.animate().translationY(0).setDuration(150).start();
                    dragging[0] = false;
                    return true;
                default:
                    return true;
            }
        });
    }

    private void tapped(boolean right) {
        long now = android.os.SystemClock.uptimeMillis();
        boolean series = taps > 0 && now - lastTap < TAP_MS && right == tapRight;
        taps = series ? taps + 1 : 1;
        tapRight = right;
        lastTap = now;
        main.removeCallbacks(singleTap);
        if (taps == 1) {
            main.postDelayed(singleTap, TAP_MS);
            return;
        }
        if (controller == null) return;
        long duration = controller.getDuration(), at = controller.getCurrentPosition() + (right ? JUMP_MS : -JUMP_MS);
        if (duration > 0) at = Math.min(at, duration - 1000);
        controller.seekTo(Math.max(0, at));
        int seconds = (int) ((taps - 1) * JUMP_MS / 1000);
        TextView shown = right ? seekForward : seekBack;
        shown.setText(getString(right ? R.string.player_jump_ahead : R.string.player_jump_back, seconds));
        shown.animate().cancel();
        shown.setAlpha(1f);
        shown.animate().alpha(0f).setStartDelay(600).setDuration(300).start();
    }

    private void dragged(float dy) {
        if (Math.abs(dy) < dp(72)) return;
        PlayItem item = controller == null ? null : PlayItem.of(controller.getCurrentMediaItem());
        if (dy < 0) {
            if (!fullScreen()) setPinned(true);
        } else if (pinned && !sideways()) {
            setPinned(false);
        } else if (item != null && item.video) {
            enterPip();
        } else {
            finish();
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
