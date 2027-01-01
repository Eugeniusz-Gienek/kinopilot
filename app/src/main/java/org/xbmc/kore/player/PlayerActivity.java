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
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Rational;
import android.view.OrientationEventListener;
import android.view.Surface;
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
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.media3.ui.PlayerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;
import com.squareup.picasso.Picasso;
import com.squareup.picasso.Target;

import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.ui.generic.LibraryEditor;
import org.xbmc.kore.ui.sections.file.ListPictureChooser;
import org.xbmc.kore.ui.sections.remote.FileDetailsDialog;
import org.xbmc.kore.utils.MediaFavourites;
import org.xbmc.kore.utils.Utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * The phone's player screen, laid out like phones' video apps: upright, the picture (or music's artwork) on top and
 * what's playing, its buttons and the queue below; turned sideways, the picture alone. The full screen button puts a wide
 * video on its side whichever way the phone is held, another one stands it up again.
 * <p>
 * Double taps on the left or right half jump back or ahead 15 seconds (each further tap 15 more), dragging the picture
 * down goes to picture in picture (up: full screen). Videos have buttons and gestures of their own (see VideoControls,
 * VideoPicture and Touches), and a 4K video gets a 4K screen where the phone has one (see Panel). Music has PlayerView's
 * buttons. Playing itself happens in {@link PlayerService}, so music carries on when this is gone.
 */
@OptIn(markerClass = UnstableApi.class)
public class PlayerActivity extends org.xbmc.kore.ui.BaseActivity {
    static final String EXTRA_ITEMS = "items", EXTRA_START = "start", EXTRA_POSITION = "position";
    /** Where to start: ask (when there's somewhere to carry on from) */
    public static final long ASK = -1;

    private static final int TICK_MS = 250, JUMP_MS = 15_000;
    /** While the window shrinks into picture in picture, or comes back from there, a new size of the screen confuses
     * Android: the window ends up in the wrong place, or the size stays. So that waits until the window has arrived */
    private static final long CALM_SMALL_MS = 2000, CALM_BACK_MS = 1200;
    /** The same while the picture turns, only that it isn't as bad */
    private static final long CALM_TURN_MS = 700;
    /** Out of 4K first, then the window or the picture moves. But nobody waits longer than this for it */
    private static final long SHRINK_MS = 1500;
    /** While holding the picture */
    private static final float FAST = 2;

    private PlayerView view;
    /** The video's picture, the screen's size and what's over the video */
    VideoPicture picture;
    Panel panel;
    VideoControls controls;
    private Touches touches;
    /** Music's bar on top of its artwork */
    private View topBar;
    private View problem, queueButton, toKodi;
    private TextView title, subtitle, problemText;
    private View root, column, frame, details, detailsInner, topTitles, queueTitle;
    private View actionPicture, actionEdit, actionCuts, appBar;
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
    /** The full screen button was pressed: full screen whichever way the phone is held */
    private boolean pinned;
    /** Turned with the button: it lies or stands as told (null: a wide video lies, a tall one stands) */
    @Nullable private Boolean lying;
    /** Full screen was left while the phone is still on its side: upright all the same, until the phone is, too */
    private boolean leaving;
    private OrientationEventListener lean;
    /** What's going to play as soon as Kodi has said where it was left */
    @Nullable private PlayItem coming;
    /** Music's slider */
    private WaveTimeBar musicBar;
    /** The one everything about the picture belongs to, and whether there was a picture of it yet */
    private String shownFile;
    private boolean pictured;
    /** 4K for this video, chosen with the button (null: as set) */
    @Nullable private Boolean want4k;
    /** In front of everything: the small window never is */
    private boolean inFront;
    /** In the small window, as far as this screen is laid out for it */
    private boolean small;
    /** It has been in the small window since it was in front the last time */
    private boolean wasSmall;
    /** On the way out of 4K, because something else comes after that */
    private boolean shrinking;
    private long calmUntil;
    private int orientation;
    /** What the screen's pixels were when this was made. In 4K there are more of them */
    private int density;
    private long densityOddSince;
    /** While holding: the speed to go back to (0: not holding) */
    private float speedBefore;
    private Insets insets = Insets.NONE;
    static final String STATE_PINNED = "pinned", STATE_LYING = "lying";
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
        String chosen = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
                                                             .getString(Settings.KEY_PREF_SELECTED_LANGUAGE, null);
        language = TextUtils.isEmpty(chosen) ? null : chosen;
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Beside the camera, too: the buttons keep clear of it by themselves
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(p);
        }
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
        actionCuts = findViewById(R.id.player_action_cuts);
        actionCuts.setOnClickListener(v -> showCuts());
        findViewById(R.id.player_action_full).setOnClickListener(v -> setPinned(true));
        findViewById(R.id.player_action_elsewhere).setOnClickListener(v -> openElsewhere());
        if (savedInstanceState != null) {
            pinned = savedInstanceState.getBoolean(STATE_PINNED);
            if (savedInstanceState.containsKey(STATE_LYING)) lying = savedInstanceState.getBoolean(STATE_LYING);
        }
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) root.post(this::applyLayout);
        });
        density = getResources().getConfiguration().densityDpi;
        orientation = getResources().getConfiguration().orientation;
        panel = new Panel(this);
        picture = new VideoPicture(view, () -> controls.say(R.string.player_bubble_cut));
        controls = new VideoControls(this, findViewById(R.id.player_over));
        touches = new Touches(fingers);
        listenToTouches();
        view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) view.post(() -> {
                picture.place(false);
                controls.update();
                updatePip();
            });
        });
        lean = new OrientationEventListener(this) {
            @Override
            public void onOrientationChanged(int degrees) {
                if (!leaving || degrees == ORIENTATION_UNKNOWN || !isUpright(degrees)) return;
                leaving = false;
                disable();
                turn();
            }
        };

        findViewById(R.id.player_close).setOnClickListener(v -> finish());
        queueButton.setOnClickListener(v -> showQueue());
        findViewById(R.id.player_problem_retry).setOnClickListener(v -> {
            problem.setVisibility(View.GONE);
            if (controller != null) {
                controller.prepare();
                controller.play();
            }
            controls.update();
        });
        findViewById(R.id.player_problem_skip).setOnClickListener(v -> {
            problem.setVisibility(View.GONE);
            if (controller != null && controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem();
                controller.prepare();
                controller.play();
            }
        });
        findViewById(R.id.player_problem_elsewhere).setOnClickListener(v -> openElsewhere());

        Drawable placeholder = ContextCompat.getDrawable(this, R.drawable.ic_round_headphones_24);
        view.setDefaultArtwork(placeholder);
        musicBar = view.findViewById(androidx.media3.ui.R.id.exo_progress);
        view.setShowNextButton(true);
        view.setShowPreviousButton(true);
        view.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility ->
                topBar.setVisibility(view.getUseController() ? visibility : View.GONE));
        view.setFullscreenButtonClickListener(this::setPinned);

        // Edge to edge: the picture, the bar and the controls keep clear of the status bar, cut-outs and navigation
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, all) -> {
            insets = all.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            applyLayout();
            return all;
        });
        // Already known, whatever the player is still busy with
        ArrayList<Bundle> list = getIntent().getParcelableArrayListExtra(EXTRA_ITEMS);
        int start = getIntent().getIntExtra(EXTRA_START, 0);
        if (list != null && start >= 0 && start < list.size()) coming = PlayItem.fromBundle(list.get(start));
        if (coming != null) controls.names(coming.title, coming.subtitle);
        updateControls();
    }

    /** The phone stands, or nearly: this counts from how it's held when its sensor says 0 */
    private boolean isUpright(int degrees) {
        int rotation = display().getRotation();
        boolean standing = getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
        // Most tablets lie when they're at 0
        boolean liesAtZero = (rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_180) != standing;
        int from = (liesAtZero ? degrees + 90 : degrees) % 180;
        return Math.min(from, 180 - from) <= 30;
    }

    @SuppressWarnings("deprecation")
    private android.view.Display display() {
        return getWindowManager().getDefaultDisplay();
    }

    @Override
    protected boolean drawsBehindSystemBars() {
        return true;
    }

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        getMenuInflater().inflate(R.menu.media_info, menu);
        target = menu.findItem(R.id.action_play_target);
        showTarget();
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull android.view.MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_play_target) {
            // Here it's about what plays: on the phone now, and on Kodi if somebody wants it there
            if (!ToKodi.can(this, controller)) PlayTarget.toggle(this, item, root);
            else PlayTarget.offer(this, controller, asKodi, root, this::showTarget);
            return true;
        }
        if (id == R.id.action_show_remote) {
            startActivity(new Intent(this, org.xbmc.kore.ui.sections.remote.RemoteActivity.class)
                                  .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Nullable private android.view.MenuItem target;

    private void showTarget() {
        PlayTarget.show(this, target, true, ToKodi.can(this, controller) || PlayTarget.phone(this));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_PINNED, pinned);
        if (lying != null) outState.putBoolean(STATE_LYING, lying);
    }

    /** The one chosen in the app's settings, if any */
    @Nullable
    private String language;
    private boolean speaking;

    /**
     * The app's language is lost when Android updates the configuration, like when the phone turns. This screen isn't made
     * again then, and isn't always told either: so it's looked at whenever a text is asked for.
     */
    @Override
    public Resources getResources() {
        Resources resources = super.getResources();
        if (language != null && !speaking && !Utils.getLocale(language).equals(resources.getConfiguration().locale)) {
            speaking = true;
            Utils.setLocale(this, language);
            speaking = false;
        }
        return resources;
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (newConfig.orientation != orientation) calm(CALM_TURN_MS);
        orientation = newConfig.orientation;
        controls.changed();
        applyLayout();
    }

    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        smallOrNot();
        wasSmall = false;
        // The setting may have changed meanwhile
        updatePip();
        updateControls();
        decidePanel();
        picture.bars.on(PlayerSettings.on(this, PlayerSettings.CUT_BARS));
        main.removeCallbacks(tick);
        main.post(tick);
        if (leaving) lean.enable();
    }

    @Override
    protected void onStart() {
        super.onStart();
        mine = ++starts;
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
            coming = null;
            if (!take(getIntent()) && controller.getMediaItemCount() == 0) {
                finish();
                return;
            }
            showItem();
            if (coming == null) sized(controller.getVideoSize());
        }, ContextCompat.getMainExecutor(this));
    }

    @Override
    protected void onPause() {
        super.onPause();
        inFront = shrinking = false;
        lean.disable();
        smallOrNot();
        updateControls();
        decidePanel();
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
        // Closed: already done in onPause
        if (!pausedOnClose && !isChangingConfigurations() && !soundGoesOn()) pauseVideo();
        panel.ask(false);
        SoundDelay.screen(this, false);
        fingers.hold(false);
        touches.forget();
        controls.gone();
        if (controller != null) controller.removeListener(listener);
        // Android can say this long after the next one has started: taking the player's surface away now would leave that
        // one with sound only. Without its controller this one can't
        boolean last = mine == starts;
        if (!last && future != null) MediaController.releaseFuture(future);
        view.setPlayer(null);
        if (last && future != null) MediaController.releaseFuture(future);
        controller = null;
        future = null;
        main.removeCallbacksAndMessages(null);
    }

    /** Which of these screens is the newest one */
    private static int starts;
    private int mine;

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
        coming = first;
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
        coming = null;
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
            controls.keep();
            controls.update();
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_ENDED) controls.show(true);
            else controls.update();
        }

        @Override
        public void onRenderedFirstFrame() {
            // Only now the size is this one's for sure: another video of the same size doesn't say it again
            pictured = true;
            if (controller != null) sized(controller.getVideoSize());
        }

        @Override
        public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
            sized(videoSize);
        }

        @Override
        public void onTimelineChanged(@NonNull androidx.media3.common.Timeline timeline, int reason) {
            // Another screen has sent it to Kodi, while this one is the small window
            if (timeline.isEmpty() && coming == null) {
                finish();
                return;
            }
            updateButtons();
            showQueueList();
        }

        @Override
        public void onPlayerErrorChanged(@Nullable PlaybackException error) {
            if (error != null) {
                showProblem(error);
                return;
            }
            // It goes on after all
            problem.setVisibility(View.GONE);
            controls.update();
        }

        @Override
        public void onTracksChanged(@NonNull androidx.media3.common.Tracks tracks) {
            showTech(tracks);
            checkTracks(tracks);
            controls.sheet.again();
            controls.update();
        }
    };

    private interface ItemAction {
        void run(PlayItem item);
    }

    @Nullable
    MediaController player() {
        return controller;
    }

    /** What's playing, or what's about to */
    @Nullable
    private PlayItem item() {
        return coming != null ? coming : controller == null ? null : PlayItem.of(controller.getCurrentMediaItem());
    }

    private boolean isVideo() {
        PlayItem item = item();
        return item != null && item.video;
    }

    void openElsewhere() {
        withItem(item -> PhonePlayer.openElsewhere(this, item));
    }

    /** A video whose beginning and end can be set: one that's there as a file */
    boolean hasCuts() {
        PlayItem item = controller == null ? null : PlayItem.of(controller.getCurrentMediaItem());
        return item != null && item.video && !KodiStream.isWeb(item.file) && PlayItem.hostOf(controller.getCurrentMediaItem()) >= 0;
    }

    void showCuts() {
        int host = controller == null ? -1 : PlayItem.hostOf(controller.getCurrentMediaItem());
        withItem(item -> CutsSheet.show(this, host, item.file, item.subtitle == null || item.subtitle.isEmpty() ? item.title : item.subtitle.split(" · ")[0] + " - " + item.title, false));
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
        PlayItem item = item();
        String file = item == null ? null : item.file;
        if (!Objects.equals(file, shownFile)) {
            shownFile = file;
            pictured = false;
            want4k = null;
            lying = null;
            picture.forget();
            controls.say((String) null);
        }
        updateControls();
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
        controls.names(item.title, item.subtitle);
        if (coming == null) {
            showTech(controller.getCurrentTracks());
            checkTracks(controller.getCurrentTracks());
        }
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
            MediaFavourites.isFavourite(this, file, is -> {
                if (!file.equals(favouriteAskedFor)) return;
                favourite = is;
                actionFavourite.setText(is ? R.string.menu_remove_favourite : R.string.menu_add_favourite);
            });
        }
        loadArt(item);
        if (controller.getPlayerError() != null) showProblem(controller.getPlayerError());
    }

    /** Something in it that this phone has no decoder for: said right there, not left to be wondered about */
    private void checkTracks(androidx.media3.common.Tracks tracks) {
        String says = null;
        for (int type : new int[]{androidx.media3.common.C.TRACK_TYPE_VIDEO, androidx.media3.common.C.TRACK_TYPE_AUDIO}) {
            if (says != null || !isVideo() || !tracks.containsType(type) || tracks.isTypeSupported(type, true)) continue;
            for (androidx.media3.common.Tracks.Group g : tracks.getGroups()) {
                if (g.getType() != type) continue;
                String codec = PlayerTech.codec(g.getTrackFormat(0).sampleMimeType);
                says = getString(type == androidx.media3.common.C.TRACK_TYPE_VIDEO ? R.string.player_no_picture : R.string.player_no_sound,
                                 codec == null ? getString(R.string.player_unknown_kind) : codec);
                break;
            }
        }
        controls.say(says);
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
        controls.update();
        // Its box is made for the screen's normal size
        decidePanel();
    }

    boolean hasProblem() {
        return problem.getVisibility() == View.VISIBLE;
    }

    /**
     * Kodi carries on from here: the phone stops and the remote shows Kodi
     */
    void sendToKodi() {
        if (controller != null) ToKodi.move(this, controller, false, asKodi);
    }

    private final ToKodi.Screen asKodi = new ToKodi.Screen() {
        @Override
        public void busy(boolean is) {
            toKodi.setEnabled(!is);
            controls.kodiBusy(is);
            if (target != null) target.setEnabled(!is);
        }

        @Override
        public void gone() {
            startActivity(new Intent(PlayerActivity.this, org.xbmc.kore.ui.sections.remote.RemoteActivity.class)
                                  .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        }
    };

    void showQueue() {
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

    /** What a video does when it's left for another app, or the screen locks: picture in picture (which a locked screen
     *  doesn't have), and without that a pause or its sound; or its sound in any case */
    static final String PREF_LEAVING = "pref_player_leaving", LEAVING_SMALL = "small", LEAVING_SMALL_SOUND = "small_sound", LEAVING_SOUND = "sound";
    /** Until 1.5.0 there was a setting for the locked screen only: "pause" or "sound" */
    private static final String PREF_SCREEN_LOCK = "pref_player_screen_lock";

    /** Also takes over what was chosen before there was one setting for both, so the settings show it, too */
    public static String whenLeaving(Context context) {
        android.content.SharedPreferences prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
        String before = prefs.getString(PREF_SCREEN_LOCK, null);
        if (before != null) {
            android.content.SharedPreferences.Editor e = prefs.edit().remove(PREF_SCREEN_LOCK);
            if ("sound".equals(before) && !prefs.contains(PREF_LEAVING)) e.putString(PREF_LEAVING, LEAVING_SMALL_SOUND);
            e.apply();
        }
        return prefs.getString(PREF_LEAVING, LEAVING_SMALL);
    }

    /** The video can't be seen any more: as set; but whoever closes the small window has seen enough */
    private boolean soundGoesOn() {
        return (screenLocked() || !wasSmall) && !LEAVING_SMALL.equals(whenLeaving(this));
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

    /**
     * Into the small window, or why not (switched off for the app in the phone's settings). The screen goes back to its
     * normal size first (see CALM_SMALL_MS)
     */
    void goSmall() {
        if (!pipPossible()) return;
        shrinkThen(() -> {
            // Once it's there, onPause takes care of the rest
            if (enterPip()) return;
            shrinking = false;
            decidePanel();
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.player_pip)
                    .setMessage(R.string.player_pip_off)
                    .setPositiveButton(R.string.player_pip_settings, (d, w) -> openPipSettings())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
    }

    private boolean enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        try {
            return enterPictureInPictureMode(pipParams());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Something that needs the screen in its normal size: now, or as soon as it's there */
    private void shrinkThen(Runnable then) {
        if (shrinking) return;
        shrinking = true;
        decidePanel();
        if (panel.isHigh()) shrinkThen(then, SystemClock.uptimeMillis() + SHRINK_MS);
        else then.run();
    }

    private void shrinkThen(Runnable then, long until) {
        boolean wasHigh = panel.isHigh();
        main.postDelayed(() -> {
            // Left some other way meanwhile
            if (!shrinking || isFinishing()) return;
            // Once more when it's done, for everything to be in its place
            if (wasHigh && SystemClock.uptimeMillis() < until) shrinkThen(then, until);
            else then.run();
        }, 120);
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

    /**
     * Android's own answer isn't enough: when the screen changes its size while the window shrinks or grows, it may never
     * tell that this is over, and says yes forever. But what's in front is never the small window
     */
    private boolean inPip() {
        return isInPictureInPictureMode() && !inFront;
    }

    /** Whoever hears of it first: Android doesn't always call onPictureInPictureModeChanged */
    private void smallOrNot() {
        if (small == inPip()) return;
        small = !small;
        if (small) wasSmall = true;
        calm(small ? CALM_SMALL_MS : CALM_BACK_MS);
        frame.animate().cancel();
        frame.setTranslationY(0);
        picture.small(small);
        updateControls();
        applyLayout();
        decidePanel();
    }

    private void calm(long ms) {
        calmUntil = Math.max(calmUntil, SystemClock.uptimeMillis() + ms);
    }

    /** A playing video goes into a small window when leaving (by itself where the system can) */
    private void updatePip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || controller == null || isFinishing()) return;
        try {
            setPictureInPictureParams(pipParams());
        } catch (RuntimeException ignored) {
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private PictureInPictureParams pipParams() {
        PictureInPictureParams.Builder b = new PictureInPictureParams.Builder();
        if (isVideo() && picture.isThere()) {
            // The system takes 1:2.39 to 2.39:1
            float ratio = Math.max(1 / 2.39f, Math.min(2.39f, picture.ratio()));
            b.setAspectRatio(new Rational(Math.round(ratio * 1000), 1000));
            // From where it is now, the window shrinks around the picture
            Rect at = new Rect();
            if (!inPip() && picture.where(at)) b.setSourceRectHint(at);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setAutoEnterEnabled(playingVideo() && !LEAVING_SOUND.equals(whenLeaving(this)));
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
            && playingVideo() && !LEAVING_SOUND.equals(whenLeaving(this))) {
            try {
                enterPictureInPictureMode(pipParams());
            } catch (RuntimeException ignored) {
            }
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, @NonNull Configuration newConfig) {
        super.onPictureInPictureModeChanged(inPip, newConfig);
        smallOrNot();
    }

    // ---- The video's picture

    private void sized(VideoSize size) {
        if (!isVideo()) return;
        picture.size(size);
        turn();
        decidePanel();
        whichVideo();
        updatePip();
        controls.update();
    }

    /** For the black bars that are a part of it: what's known about them from the last time */
    private void whichVideo() {
        if (pictured && shownFile != null && controller != null && isVideo() && picture.isThere())
            picture.bars.is(shownFile, Math.max(0, controller.getDuration()), picture.width(), picture.height());
    }

    /** So long the player can do without Kodi */
    private static final long EASY_MS = 6000;

    /** How loud it is where: on whichever slider is there now. It's made while it plays, when the player has enough for a while */
    void followWave() {
        MediaItem now = controller == null || coming != null ? null : controller.getCurrentMediaItem();
        PlayItem item = PlayItem.of(now);
        long length = controller == null ? 0 : controller.getDuration();
        Wave wave = null;
        if (item != null && length > 0 && !controller.isCurrentMediaItemLive() && !KodiStream.isWeb(item.file)
            && PlayerSettings.on(this, PlayerSettings.WAVE)) {
            HostInfo host = ResumePoints.host(this, PlayItem.hostOf(now));
            if (host != null) {
                android.net.ConnectivityManager net = getSystemService(android.net.ConnectivityManager.class);
                wave = Waves.of(this, host.getAddress() + "|" + item.file + "|" + length / 1000, android.net.Uri.parse(KodiStream.url(host, item.file)),
                                KodiStream.dataSources(this), new DefaultExtractorsFactory(), length, true, () -> net != null && net.isActiveNetworkMetered(), true);
            }
            long ahead = controller.getBufferedPosition() - controller.getCurrentPosition();
            if (controller.getPlaybackState() == Player.STATE_ENDED || controller.getPlaybackState() == Player.STATE_READY
                && (ahead >= EASY_MS || controller.getBufferedPosition() >= length - 1000)) Waves.easy();
        } else Waves.leave();
        controls.wave(item != null && item.video ? wave : null);
        if (musicBar != null) musicBar.wave(item == null || item.video ? null : wave);
        Cuts cuts = item == null || length <= 0 || !PlayerSettings.on(this, PlayerSettings.CUTS) ? Cuts.NONE : CutStore.of(this, item.file).cuts(length);
        controls.cuts(cuts, length);
        if (musicBar != null) musicBar.cuts(cuts, length);
    }

    /** A few times a second while it's visible */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            main.postDelayed(this, TICK_MS);
            checkDensity();
            followWave();
            if (!isVideo()) return;
            SoundDelay.screen(PlayerActivity.this, panel.isHigh());
            decidePanel();
            panel.insist();
            // In a queue the news of the first picture can come before the news that it's the next one's turn
            if (!pictured && controller != null && controller.isPlaying() && controller.getCurrentPosition() > 2000) {
                pictured = true;
                sized(controller.getVideoSize());
            }
            whichVideo();
            // Not while it's on its way to the small window or back
            if (controller != null && controller.isPlaying() && !inPip() && SystemClock.uptimeMillis() > calmUntil)
                picture.bars.look(controller.getCurrentPosition(), controller.getDuration(), SystemClock.uptimeMillis());
            controls.tick();
        }
    };

    // ---- The screen in 4K

    /** The phone can show more of this video than its screen does normally */
    boolean worth4k() {
        return isVideo() && picture.isThere() && panel.worthIt(picture.width(), picture.height());
    }

    boolean allows4k() {
        return want4k != null ? want4k : PlayerSettings.on(this, PlayerSettings.IN_4K);
    }

    void allow4k(boolean allow) {
        want4k = allow;
        decidePanel();
    }

    private void decidePanel() {
        boolean high = inFront && !shrinking && (pinned || sideways()) && allows4k() && worth4k() && !hasProblem();
        // Not yet: the tick comes back to it
        if ((high || small) && SystemClock.uptimeMillis() < calmUntil) return;
        panel.ask(high);
    }

    /** Still made of more pixels than what's below the video */
    private boolean still4k() {
        return panel.isHigh() && getResources().getConfiguration().densityDpi != density;
    }

    /** Everything's size was changed in the phone's settings meanwhile: that wasn't 4K, so the whole screen is made again */
    private void checkDensity() {
        if (getResources().getConfiguration().densityDpi == density || panel.isHigh()) densityOddSince = 0;
        else if (densityOddSince == 0) densityOddSince = SystemClock.uptimeMillis();
        else if (SystemClock.uptimeMillis() - densityOddSince > 2 * SHRINK_MS) {
            densityOddSince = 0;
            recreate();
        }
    }

    // ---- Upright with details, or full screen

    private void setPinned(boolean on) {
        if (!on) {
            leaveFull();
            return;
        }
        pinned = true;
        leaving = false;
        calm(CALM_TURN_MS);
        turn();
        applyLayout();
    }

    /** The button on the video */
    void fullOrNot() {
        setPinned(!fullScreen());
    }

    private void leaveFull() {
        shrinkThen(() -> {
            shrinking = pinned = false;
            lying = null;
            // The phone is on its side: without this nothing would happen
            if (isVideo() && sideways()) {
                leaving = true;
                lean.enable();
            }
            calm(CALM_TURN_MS);
            turn();
            applyLayout();
        });
    }

    /** The other way round from how it is now */
    void turnOver() {
        pinned = true;
        leaving = false;
        lying = !sideways();
        calm(CALM_TURN_MS);
        turn();
        applyLayout();
    }

    /** Full screen lies for a wide video and stands for a tall one. Otherwise it's however the phone is held */
    private void turn() {
        if (inPip()) return;
        int want = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        if (leaving) want = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        else if (pinned && isVideo()) {
            // Between two videos it stays as it is
            if (!picture.isThere()) return;
            want = (lying != null ? lying : picture.isWide()) ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                                               : ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT;
        }
        if (getRequestedOrientation() != want) setRequestedOrientation(want);
    }

    private boolean sideways() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private boolean fullScreen() {
        return inPip() || pinned || sideways() || still4k();
    }

    /** Music has PlayerView's own buttons and a bar on top, videos have more than that. The small window has none */
    private void updateControls() {
        PlayItem item = item();
        boolean video = item != null && item.video, music = item != null && !item.video && !inPip();
        view.setShowBuffering(music ? PlayerView.SHOW_BUFFERING_WHEN_PLAYING : PlayerView.SHOW_BUFFERING_NEVER);
        if (view.getUseController() != music) {
            view.setUseController(music);
            if (music) view.showController();
        }
        if (!music) topBar.setVisibility(View.GONE);
        controls.on(video && !inPip());
        controls.watchHeat(video && inFront);
    }

    /** Full screen: the picture alone (no bars); else the picture on top (16:9, music's artwork square) and details */
    private void applyLayout() {
        if (view == null) return;
        boolean pip = inPip(), full = fullScreen();
        PlayItem item = item();
        boolean video = item == null || item.video;
        android.widget.LinearLayout.LayoutParams lp = (android.widget.LinearLayout.LayoutParams) frame.getLayoutParams();
        // Just turned: it still has the size from before that
        boolean old = root.getWidth() > root.getHeight() != sideways();
        int width = (old ? root.getHeight() : root.getWidth()) - insets.left - insets.right;
        int height = old ? root.getWidth() : root.getHeight();
        int want = full || width <= 0 ? ViewGroup.LayoutParams.MATCH_PARENT
                                      : video ? width * 9 / 16 : Math.min(width, Math.round(height * 0.45f));
        if (lp.height != want) {
            lp.height = want;
            frame.setLayoutParams(lp);
        }
        details.setVisibility(full ? View.GONE : View.VISIBLE);
        View musicControls = view.findViewById(androidx.media3.ui.R.id.exo_controller);
        appBar.setVisibility(full ? View.GONE : View.VISIBLE);
        drawer.setDrawerLockMode(full ? androidx.drawerlayout.widget.DrawerLayout.LOCK_MODE_LOCKED_CLOSED
                                      : androidx.drawerlayout.widget.DrawerLayout.LOCK_MODE_UNLOCKED);
        if (full) {
            column.setPadding(0, 0, 0, 0);
            topBar.setPadding(insets.left + dp(4), insets.top, insets.right + dp(4), dp(16));
            if (musicControls != null) musicControls.setPadding(insets.left, 0, insets.right, insets.bottom);
        } else {
            column.setPadding(insets.left, 0, insets.right, 0);
            appBar.setPadding(0, insets.top, 0, 0);
            topBar.setPadding(dp(4), 0, dp(4), dp(16));
            if (musicControls != null) musicControls.setPadding(0, 0, 0, 0);
            detailsInner.setPadding(dp(16), dp(16), dp(16), dp(16) + insets.bottom);
        }
        if (!pip) controls.layout(full, insets);
        immersive(full && !pip);
        view.setFullscreenButtonState(pinned);
        updateButtons();
    }

    /**
     * On the picture: what's playing, picture in picture, play on Kodi, the queue. Below the picture (upright):
     * what can be done with the file on Kodi (only while that Kodi is the one the app talks to)
     */
    private void updateButtons() {
        if (controller == null) return;
        PlayItem item = PlayItem.of(controller.getCurrentMediaItem());
        boolean kodi = item != null && onThisKodi();
        boolean pip = item != null && item.video && pipPossible();
        topTitles.setVisibility(View.VISIBLE);
        queueButton.setVisibility(controller.getMediaItemCount() > 1 ? View.VISIBLE : View.GONE);
        toKodi.setVisibility(kodi ? View.VISIBLE : View.GONE);
        controls.buttons(pip, kodi, controller.getMediaItemCount() > 1);
        int onKodi = kodi ? View.VISIBLE : View.GONE;
        actionFavourite.setVisibility(onKodi);
        actionPicture.setVisibility(onKodi);
        actionEdit.setVisibility(onKodi);
        actionCuts.setVisibility(hasCuts() ? View.VISIBLE : View.GONE);
        showTarget();
    }

    /** What plays comes from the Kodi the app talks to now (its actions work on that one) */
    private boolean onThisKodi() {
        return ToKodi.can(this, controller);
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

    // ---- Fingers on the picture (see Touches)

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void listenToTouches() {
        view.setOnTouchListener(touches);
        // A tap, or a screen reader's click. PlayerView shows and hides music's buttons by itself
        view.setOnClickListener(v -> {
            if (!isVideo()) return;
            if (controls.sheet.isOpen()) controls.sheet.close();
            else controls.show(!controls.shown());
        });
    }

    /**
     * One tap: the controls (a moment later, as it could be a double tap). Double tap on the left or right half: back
     * or ahead 15 seconds, each further tap 15 more. Dragging the picture down: picture in picture (music: the player
     * goes, it plays on), or out of full screen when only the button holds it; up: full screen. Videos only: holding
     * plays it at double speed, two fingers zoom, and then one moves the picture
     */
    private final Touches.Does fingers = new Touches.Does() {
        @Override
        public void tap() {
            view.performClick();
        }

        @Override
        public void jump(boolean ahead, int times) {
            if (controller == null) return;
            long length = controller.getDuration(), at = controller.getCurrentPosition() + (ahead ? JUMP_MS : -JUMP_MS);
            if (length > 0) at = Math.min(at, length - 1000);
            controller.seekTo(Math.max(0, at));
            int seconds = times * JUMP_MS / 1000;
            if (isVideo()) {
                controls.sayJump(ahead, seconds);
                controls.update();
                return;
            }
            TextView shown = ahead ? seekForward : seekBack;
            shown.setText(getString(ahead ? R.string.player_jump_ahead : R.string.player_jump_back, seconds));
            shown.animate().cancel();
            shown.setAlpha(1f);
            shown.animate().alpha(0f).setStartDelay(600).setDuration(300).start();
        }

        @Override
        public void hold(boolean on) {
            if (on) {
                if (controller == null || !playingVideo() || inPip()) return;
                speedBefore = controller.getPlaybackParameters().speed;
                controller.setPlaybackSpeed(FAST);
                controls.show(false);
                controls.sayFast(true);
            } else if (speedBefore > 0) {
                if (controller != null) controller.setPlaybackSpeed(speedBefore);
                controls.sayFast(false);
                speedBefore = 0;
            }
        }

        @Override
        public void pinchStarts() {
            picture.zoom.start();
        }

        @Override
        public void pinch(float factor, float x, float y, float dx, float dy) {
            if (!isVideo() || !picture.isThere() || inPip()) return;
            boolean stepped = picture.zoom.pinch(factor, x, y, dx, dy);
            if (!stepped && picture.zoom.step() != Zoom.Step.FREE) return;
            controls.sayStep();
            picture.show(stepped);
        }

        @Override
        public void pinchEnds() {
            picture.zoom.end();
            picture.rememberBars();
            controls.update();
            updatePip();
        }

        @Override
        public boolean movable() {
            return isVideo() && picture.zoom.step() == Zoom.Step.FREE && !inPip();
        }

        @Override
        public void move(float dx, float dy) {
            picture.zoom.move(dx, dy);
            picture.show(false);
        }

        @Override
        public void drag(float down) {
            if (!inPip()) frame.setTranslationY(Math.max(-dp(80), Math.min(dp(160), down * 0.5f)));
        }

        @Override
        public void drop(float down) {
            frame.animate().translationY(0).setDuration(150).start();
            if (!inPip()) dragged(down);
        }
    };

    private void dragged(float down) {
        if (Math.abs(down) < dp(72)) return;
        if (down < 0) {
            if (!fullScreen()) setPinned(true);
        } else if (pinned && !sideways()) {
            setPinned(false);
        } else if (isVideo()) {
            goSmall();
        } else {
            finish();
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
