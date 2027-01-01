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
package org.xbmc.kore.ui.sections.remote;

import android.content.Intent;
import android.graphics.Point;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.PreferenceManager;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.PendingShare;
import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.databinding.ActivityRemoteBinding;
import org.xbmc.kore.host.HostConnectionObserver;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.method.Application;
import org.xbmc.kore.jsonrpc.method.AudioLibrary;
import org.xbmc.kore.jsonrpc.method.GUI;
import org.xbmc.kore.jsonrpc.method.Input;
import org.xbmc.kore.jsonrpc.method.System;
import org.xbmc.kore.jsonrpc.method.VideoLibrary;
import org.xbmc.kore.jsonrpc.method.XBMC;
import org.xbmc.kore.jsonrpc.type.ListType;
import org.xbmc.kore.jsonrpc.type.PlayerType;
import org.xbmc.kore.service.MediaSessionService;
import org.xbmc.kore.ui.BaseActivity;
import org.xbmc.kore.ui.generic.NavigationDrawerFragment;
import org.xbmc.kore.ui.generic.SendTextDialogFragment;
import org.xbmc.kore.ui.generic.VolumeControllerDialogFragmentListener;
import org.xbmc.kore.ui.sections.hosts.AddHostActivity;
import org.xbmc.kore.utils.LogUtils;
import org.xbmc.kore.utils.TabsAdapter;
import org.xbmc.kore.utils.UIUtils;

public class RemoteActivity
        extends BaseActivity
        implements HostConnectionObserver.PlayerEventsObserver,
                   NowPlayingFragment.NowPlayingListener,
                   SendTextDialogFragment.SendTextDialogListener {
    private static final String TAG = LogUtils.makeLogTag(RemoteActivity.class);

    /** Intent extra with the page to open on (PAGE_ constants), the remote pad by default */
    public static final String EXTRA_START_PAGE = "start_page";
    public static final int PAGE_NOW_PLAYING = 0;
    public static final int PAGE_REMOTE = 1;
    public static final int PAGE_PLAYLIST = 2;

    private static final int NOWPLAYING_FRAGMENT_ID = 1;
    private static final int REMOTE_FRAGMENT_ID = 2;
    private static final int PLAYLIST_FRAGMENT_ID = 3;

    /**
     * Host manager singleton
     */
    private HostManager hostManager = null;

    // The open Send text dialog came from Kodi's keyboard asking for text (not from the Send text button)
    private boolean kodiAsked;

    /**
     * To register for observing host events
     */
    private HostConnectionObserver hostConnectionObserver;

    private NavigationDrawerFragment navigationDrawerFragment;

    private ActivityRemoteBinding binding;

    private static Insets barInsets(WindowInsetsCompat windowInsets) {
        return windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
    }

    @Override
    protected boolean drawsBehindSystemBars() {
        // Insets are handled in onCreate
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) kodiAsked = savedInstanceState.getBoolean(KODI_ASKED, false);

       // Set default values for the preferences
        PreferenceManager.setDefaultValues(this, R.xml.preferences, false);

        hostManager = HostManager.getInstance(this);

        // Check if we have any hosts setup
        if (hostManager.getHostInfo() == null) {
            final Intent intent = new Intent(this, AddHostActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            finish();
            return;
        }

        binding = ActivityRemoteBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Set activity to full screen and protect the top app bar and the content from the system bars. In landscape
        // the navigation bar (and a camera cutout) can be at a side, so the sides count too.
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        ViewCompat.setOnApplyWindowInsetsListener(binding.defaultToolbar, (v, windowInsets) -> {
            Insets bars = barInsets(windowInsets);
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            mlp.topMargin = bars.top;
            mlp.leftMargin = bars.left;
            mlp.rightMargin = bars.right;
            v.setLayoutParams(mlp);
            return windowInsets;
        });

        OnApplyWindowInsetsListener contentInsetsListener = (v, windowInsets) -> {
            Insets bars = barInsets(windowInsets);
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            mlp.bottomMargin = bars.bottom;
            mlp.leftMargin = bars.left;
            mlp.rightMargin = bars.right;
            v.setLayoutParams(mlp);
            return windowInsets;
        };

        ViewCompat.setOnApplyWindowInsetsListener(binding.pager, contentInsetsListener);
        ViewCompat.setOnApplyWindowInsetsListener(binding.touchpad, contentInsetsListener);
        ViewCompat.setOnApplyWindowInsetsListener(binding.pagerIndicator, (v, windowInsets) -> {
            Insets bars = barInsets(windowInsets);
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            mlp.leftMargin = bars.left;
            mlp.rightMargin = bars.right;
            v.setLayoutParams(mlp);
            return windowInsets;
        });
        // The drawer ignores side margins, so its content is padded instead
        ViewCompat.setOnApplyWindowInsetsListener(binding.navigationDrawer, (v, windowInsets) -> {
            Insets bars = barInsets(windowInsets);
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            mlp.bottomMargin = bars.bottom;
            v.setLayoutParams(mlp);
            v.setPadding(bars.left, v.getPaddingTop(), bars.right, v.getPaddingBottom());
            return windowInsets;
        });

        // Set up the drawer.
        navigationDrawerFragment = (NavigationDrawerFragment) getSupportFragmentManager()
                .findFragmentById(R.id.navigation_drawer);
        if (navigationDrawerFragment != null)
            navigationDrawerFragment.setUp(R.id.navigation_drawer, findViewById(R.id.drawer_layout));

        // Set up pager and fragments
        TabsAdapter tabsAdapter = new TabsAdapter(this)
                .addTab(NowPlayingFragment.class, null, R.string.now_playing, NOWPLAYING_FRAGMENT_ID)
                .addTab(RemoteFragment.class, null, R.string.remote, REMOTE_FRAGMENT_ID)
                .addTab(PlaylistFragment.class, null, R.string.playlist, PLAYLIST_FRAGMENT_ID);

        binding.pager.setAdapter(tabsAdapter);
        // The page asked for, or the start screen setting
        binding.pager.setCurrentItem(StartScreen.remotePage(this, savedInstanceState,
                                                            getIntent().getIntExtra(EXTRA_START_PAGE, -1),
                                                            PAGE_NOW_PLAYING, PAGE_REMOTE, PAGE_PLAYLIST),
                                     false);
        binding.pager.setOffscreenPageLimit(2);
        binding.pager.registerOnPageChangeCallback(defaultOnPageChangeCallback);
        binding.pagerIndicator.setViewPager(binding.pager);

        setupActionBar();
        getOnBackPressedDispatcher().addCallback(this, touchpadBack);
        // It was there before the phone was turned
        if (touchpad() != null) showTouchpad(true);

        // Periodic Check of Kodi version
        hostManager.checkAndUpdateKodiVersion();

        // Start screen setting (Files, Movies...), opened on top of the remote
        StartScreen.openSection(this, savedInstanceState);
    }

    @Override
    public void onStart() {
        super.onStart();
    }

    @Override
    public void onResume() {
        super.onResume();
        hostConnectionObserver = hostManager.getHostConnectionObserver();
        hostConnectionObserver.registerPlayerObserver(this);
        // Force a refresh, specifically to update the time elapsed on the fragments
        hostConnectionObserver.refreshWhatsPlaying();
        hostConnectionObserver.refreshPlaylists();

        // A shared link may be waiting for its add-on (toolbar button)
        invalidateOptionsMenu();
        // Kodi's sound on the phone: the menu follows it; and if it ended with the app gone, the TV gets it back
        org.xbmc.kore.phoneaudio.PhoneAudio.addListener(phoneAudioListener);
        org.xbmc.kore.phoneaudio.PhoneAudio.restoreIfLeftOver(this);
        org.xbmc.kore.jobs.CastSaving.addListener(this, saveQueueListener);

        // Check whether we should keep the remote activity above the lockscreen
        boolean keepAboveLockscreen = PreferenceManager
            .getDefaultSharedPreferences(this)
            .getBoolean(Settings.KEY_PREF_KEEP_REMOTE_ABOVE_LOCKSCREEN,
                    Settings.DEFAULT_KEY_PREF_KEEP_REMOTE_ABOVE_LOCKSCREEN);
        if (keepAboveLockscreen) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        }

        // Check whether we should keep the screen on
        boolean keepScreenOn = PreferenceManager
                .getDefaultSharedPreferences(this)
                .getBoolean(Settings.KEY_PREF_KEEP_SCREEN_ON,
                            Settings.DEFAULT_KEY_PREF_KEEP_SCREEN_ON);
        if (keepScreenOn) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    /**
     * A shared link waiting for its Kodi add-on: a button in the toolbar, named after the add-on, opens what can be
     * done with it. Nothing covers the remote, and nothing is sent until the user says the add-on is ready.
     */
    private void setUpPendingShareButton(Menu menu) {
        MenuItem item = menu.findItem(R.id.action_pending_share);
        if (item == null) return;
        final PendingShare pending = PendingShare.get(this);
        item.setVisible(pending != null);
        if (pending == null) return;

        String title = getString(R.string.share_pending_title, pending.name);
        item.setTitle(title);
        MaterialButton button = (MaterialButton) item.getActionView();
        if (button == null) return;
        button.setText(pending.name);
        button.setIconResource(pending.queue ? R.drawable.ic_round_queue_24 : R.drawable.ic_round_play_arrow_24);
        button.setContentDescription(title);
        TooltipCompat.setTooltipText(button, title);
        button.setOnClickListener(v -> askAboutPendingShare(pending));
    }

    private void askAboutPendingShare(final PendingShare pending) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.share_pending_title, pending.name))
                .setMessage(getString(R.string.share_pending_message, pending.name))
                .setPositiveButton(pending.queue ? R.string.add_to_playlist : R.string.play,
                                   (dialog, which) -> sendPendingShare(pending))
                .setNegativeButton(R.string.share_pending_later, null)
                .setNeutralButton(R.string.share_pending_dismiss, (dialog, which) -> {
                    PendingShare.clear(this);
                    invalidateOptionsMenu();
                })
                .show();
    }

    private void sendPendingShare(final PendingShare pending) {
        pending.send(this, new PendingShare.Callback() {
            @Override
            public void onSent(boolean wasAlreadyPlaying) {
                invalidateOptionsMenu();
                Toast.makeText(RemoteActivity.this,
                               pending.queue && wasAlreadyPlaying ? R.string.item_added_to_playlist
                                                                  : R.string.item_sent_to_kodi,
                               Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onNotInstalled() {
                if (isFinishing()) return;
                new MaterialAlertDialogBuilder(RemoteActivity.this)
                        .setTitle(getString(R.string.share_pending_not_yet, pending.name))
                        .setMessage(R.string.share_pending_not_yet_message)
                        .setPositiveButton(R.string.share_addon_show_on_tv, (dialog, which) ->
                                pending.showOnTv(RemoteActivity.this, new ApiCallback<>() {
                                    @Override
                                    public void onSuccess(String result) { }

                                    @Override
                                    public void onError(int errorCode, String description) {
                                        Toast.makeText(RemoteActivity.this, description, Toast.LENGTH_LONG).show();
                                    }
                                }))
                        .setNegativeButton(R.string.share_pending_later, null)
                        .show();
            }

            @Override
            public void onError(String description) {
                Toast.makeText(RemoteActivity.this, description, Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void onPause() {
        super.onPause();
        org.xbmc.kore.phoneaudio.PhoneAudio.removeListener(phoneAudioListener);
        org.xbmc.kore.jobs.CastSaving.removeListener(saveQueueListener);
        if (hostConnectionObserver != null) hostConnectionObserver.unregisterPlayerObserver(this);
        hostConnectionObserver = null;
    }

    // YouTube Cast Receiver's saving queue, by the headphones: while saves run or wait, and for a while after
    private MenuItem saveQueueItem;
    private boolean saveQueueShown;
    private final android.graphics.drawable.Drawable[] saveQueueCircles = new android.graphics.drawable.Drawable[2];
    private final org.xbmc.kore.jobs.CastSaving.Listener saveQueueListener = (cast, queue) -> {
        boolean show = queue != null && queue.worthShowing(java.lang.System.currentTimeMillis());
        if (show != saveQueueShown) {
            saveQueueShown = show;
            invalidateOptionsMenu();
        } else {
            showSaveQueue();
        }
    };

    private void showSaveQueue() {
        if (saveQueueItem == null) return;
        saveQueueItem.setVisible(saveQueueShown);
        org.xbmc.kore.jobs.CastSaving.Queue queue = org.xbmc.kore.jobs.CastSaving.queue();
        org.xbmc.kore.jobs.CastSaving.Item running = queue == null ? null : queue.running();
        if (running != null) {
            saveQueueItem.setIcon(org.xbmc.kore.jobs.JobLine.progress(this, running.shownPercent(), 24,
                                                                       saveQueueCircles));
        } else {
            saveQueueItem.setIcon(R.drawable.ic_round_queue_24);
        }
    }

    private final org.xbmc.kore.phoneaudio.PhoneAudio.Listener phoneAudioListener = state -> {
        invalidateOptionsMenu();
        // Something to see and the window was closed (a problem, or it's starting after a wait): show it
        org.xbmc.kore.phoneaudio.PhoneAudioDialog.showIfNeeded(this);
    };

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (!navigationDrawerFragment.isDrawerOpen()) {
            // Only show items in the action bar relevant to this screen if the drawer is not showing.
            // Otherwise, let the drawer decide what to show in the action bar.
            getMenuInflater().inflate(R.menu.remote, menu);
            setUpPendingShareButton(menu);
            saveQueueItem = menu.findItem(R.id.action_save_queue);
            showSaveQueue();
            // Kodi's sound on the phone: the headphones in the toolbar, dimmed while it's off
            MenuItem panel = menu.findItem(R.id.action_phone_audio_panel);
            if (panel != null && panel.getIcon() != null) {
                panel.getIcon().mutate().setAlpha(org.xbmc.kore.phoneaudio.PhoneAudio.isActive() ? 255 : 150);
            }
            // A switch: in the accent colour while it's on
            MenuItem pad = menu.findItem(R.id.action_touchpad);
            if (pad != null && touchpadBack.isEnabled()) {
                androidx.core.view.MenuItemCompat.setIconTintList(pad, android.content.res.ColorStateList.valueOf(
                        com.google.android.material.color.MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, 0xFF888888)));
            }
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        // Handle action bar item clicks here.
        int itemId = item.getItemId();
        if (itemId == R.id.action_phone_audio_panel) {
            org.xbmc.kore.phoneaudio.PhoneAudioDialog.show(this);
            return true;
        } else if (itemId == R.id.action_touchpad) {
            showTouchpad(!touchpadBack.isEnabled());
            return true;
        } else if (itemId == R.id.action_save_queue) {
            org.xbmc.kore.jobs.SaveQueueDialog.show(this);
            return true;
        } else if (itemId == R.id.action_continue_on_phone) {
            org.xbmc.kore.player.Handoff.toPhone(this);
            return true;
        } else if (itemId == R.id.action_live_view) {
            startActivity(new android.content.Intent(this, org.xbmc.kore.liveview.LiveViewActivity.class));
            overridePendingTransition(R.anim.activity_enter, R.anim.activity_exit);
            return true;
        } else if (itemId == R.id.action_wake_up) {
            UIUtils.sendWolAsync(this, hostManager.getHostInfo());
            return true;
        } else if (itemId == R.id.action_quit) {
            Application.Quit actionQuit = new Application.Quit();
            // Fire and forget
            actionQuit.execute(hostManager.getConnection(), null, null);
            return true;
        } else if (itemId == R.id.action_suspend) {
            System.Suspend actionSuspend = new System.Suspend();
            // Fire and forget
            actionSuspend.execute(hostManager.getConnection(), null, null);
            return true;
        } else if (itemId == R.id.action_reboot) {
            System.Reboot actionReboot = new System.Reboot();
            // Fire and forget
            actionReboot.execute(hostManager.getConnection(), null, null);
            return true;
        } else if (itemId == R.id.action_shutdown) {
            System.Shutdown actionShutdown = new System.Shutdown();
            // Fire and forget
            actionShutdown.execute(hostManager.getConnection(), null, null);
            return true;
        } else if (itemId == R.id.send_text) {
            SendTextDialogFragment dialog =
                    SendTextDialogFragment.newInstance(getString(R.string.send_text));
            // Tagged, so it closes when Kodi's keyboard closes
            if (dialog.showReplacing(getSupportFragmentManager())) kodiAsked = false;
            return true;
        } else if (itemId == R.id.toggle_fullscreen) {
            GUI.SetFullscreen actionSetFullscreen = new GUI.SetFullscreen();
//                Input.ExecuteAction actionSetFullscreen = new Input.ExecuteAction(Input.ExecuteAction.TOGGLEFULLSCREEN);
            actionSetFullscreen.execute(hostManager.getConnection(), null, null);
            return true;
        } else if (itemId == R.id.clean_video_library) {
            VideoLibrary.Clean actionCleanVideo = new VideoLibrary.Clean();
            actionCleanVideo.execute(hostManager.getConnection(), null, null);
            return true;
        } else if (itemId == R.id.clean_audio_library) {
            AudioLibrary.Clean actionCleanAudio = new AudioLibrary.Clean();
            actionCleanAudio.execute(hostManager.getConnection(), null, null);
            return true;
        } else if (itemId == R.id.update_video_library) {
            VideoLibrary.Scan actionScanVideo = new VideoLibrary.Scan();
            actionScanVideo.execute(hostManager.getConnection(), null, null);
            return true;
        } else if (itemId == R.id.update_audio_library) {
            AudioLibrary.Scan actionScanAudio = new AudioLibrary.Scan();
            actionScanAudio.execute(hostManager.getConnection(), null, null);
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    /**
     * Override hardware volume keys and send to Kodi
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        boolean handled = false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            handled = VolumeControllerDialogFragmentListener.handleVolumeKeyEvent(this, event);

            // Show volume change dialog if the event was handled.
            // On every page. This used to skip the Now playing page, which used to have a volume bar but
            // doesn't anymore, so the volume changed there without any sign of it. And don't stack popups
            if (handled) {
                VolumeControllerDialogFragmentListener.showIfNotShown(getSupportFragmentManager());
            }
        }
        return handled || super.dispatchKeyEvent(event);
    }

    /**
     * Callbacks from Send text dialog
     */
    public void onSendTextFinished(String text, boolean done) {
        kodiAsked = false;
        Input.SendText action = new Input.SendText(text, done);
        // Show what Kodi answered
        action.execute(hostManager.getConnection(),
                       SendTextDialogFragment.reportResult(findViewById(android.R.id.content), text.length()),
                       new Handler(Looper.getMainLooper()));
    }

    public void onSendTextCancel() {
        // Kodi asked for the text and it was cancelled here: Kodi's keyboard is closed too, if it's still open
        // (it may have been closed on the TV meanwhile, then Back would go back a screen in Kodi instead)
        if (!kodiAsked) return;
        kodiAsked = false;
        new XBMC.GetInfoBooleans(KODI_KEYBOARD, KODI_NUMPAD).execute(
                hostManager.getConnection(), new ApiCallback<java.util.Map<String, Boolean>>() {
                    @Override
                    public void onSuccess(java.util.Map<String, Boolean> open) {
                        if (Boolean.TRUE.equals(open.get(KODI_KEYBOARD)) || Boolean.TRUE.equals(open.get(KODI_NUMPAD)))
                            new Input.Back().execute(hostManager.getConnection(), null, null);
                    }

                    @Override
                    public void onError(int errorCode, String description) {}
                }, new Handler(Looper.getMainLooper()));
    }

    private static final String KODI_ASKED = "kodi_asked";

    @Override
    protected void onSaveInstanceState(@androidx.annotation.NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(KODI_ASKED, kodiAsked);
    }

    private static final String KODI_KEYBOARD = "Window.IsActive(virtualkeyboard)";
    private static final String KODI_NUMPAD = "Window.IsActive(numericinput)";


    private void setupActionBar() {
        setToolbarTitle(binding.defaultToolbar, NOWPLAYING_FRAGMENT_ID);
        setSupportActionBar(binding.defaultToolbar);

        ActionBar actionBar = getSupportActionBar();
        if (actionBar == null) return;
        actionBar.setDisplayHomeAsUpEnabled(true);
    }

    // ---- The phone as a touchpad, instead of the pages

    private final androidx.activity.OnBackPressedCallback touchpadBack = new androidx.activity.OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            showTouchpad(false);
        }
    };

    private androidx.fragment.app.Fragment touchpad() {
        return getSupportFragmentManager().findFragmentById(R.id.touchpad);
    }

    private void showTouchpad(boolean show) {
        androidx.fragment.app.Fragment there = touchpad();
        androidx.fragment.app.FragmentTransaction t = getSupportFragmentManager().beginTransaction().setReorderingAllowed(true);
        if (show && there == null) t.add(R.id.touchpad, new org.xbmc.kore.touchpad.TouchpadFragment()).commit();
        else if (!show && there != null) t.remove(there).commit();
        touchpadBack.setEnabled(show);
        binding.touchpad.setVisibility(show ? View.VISIBLE : View.GONE);
        // Not gone: they keep their places
        binding.pager.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        binding.pagerIndicator.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        setToolbarTitle(binding.defaultToolbar, binding.pager.getCurrentItem());
        invalidateOptionsMenu();
    }

    private void setToolbarTitle(Toolbar toolbar, int position) {
        if (toolbar != null && touchpadBack.isEnabled()) {
            toolbar.setTitle(R.string.touchpad);
        } else if (toolbar != null) {
            switch (position) {
                case 0:
                    toolbar.setTitle(R.string.now_playing);
                    break;
                case 1:
                    toolbar.setTitle(R.string.remote);
                    break;
                case 2:
                    toolbar.setTitle(R.string.playlist);
                    break;
            }
        }
    }


    // Default page change listener, that doesn't scroll images
    ViewPager2.OnPageChangeCallback defaultOnPageChangeCallback = new ViewPager2.OnPageChangeCallback() {
        @Override
        public void onPageSelected(int position) {
            setToolbarTitle(binding.defaultToolbar, position);
        }
    };

    /**
     * Sets or clear the image background
     * @param url Image url
     */
    private void setImageViewBackground(String url) {
        if (url != null) {
            Point displaySize = new Point();
            getWindowManager().getDefaultDisplay().getSize(displaySize);

            UIUtils.loadImageIntoImageview(hostManager, url, binding.backgroundImage,
                    displaySize.x, displaySize.y / 2);

            final int pixelsPerPage = displaySize.x / 4;

            binding.backgroundImage.getViewTreeObserver()
                                   .addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    binding.backgroundImage.getViewTreeObserver().removeOnPreDrawListener(this);
                    // Position the image
                    int offsetX =  (binding.pager.getCurrentItem() - 1) * pixelsPerPage;
                    binding.backgroundImage.scrollTo(offsetX, 0);

                    binding.pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                        @Override
                        public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
                            int offsetX = (int) ((position - 1 + positionOffset) * pixelsPerPage);
                            binding.backgroundImage.scrollTo(offsetX, 0);
                        }

                        @Override
                        public void onPageSelected(int position) {
                            setToolbarTitle(binding.defaultToolbar, position);
                        }
                    });

                    return true;
                }
            });
        } else {
            binding.backgroundImage.setImageDrawable(null);
            binding.pager.registerOnPageChangeCallback(defaultOnPageChangeCallback);
        }
    }

    /**
     * HostConnectionObserver.PlayerEventsObserver interface callbacks
     */
    private String lastImageUrl = null;

    @Override
    public void onPlayerPropertyChanged(org.xbmc.kore.jsonrpc.notification.Player.NotificationsData notificationsData) {}

    public void onPlayerPlay(PlayerType.GetActivePlayersReturnType getActivePlayerResult,
                             PlayerType.PropertyValue getPropertiesResult,
                             ListType.ItemsAll getItemResult) {
        String imageUrl = (TextUtils.isEmpty(getItemResult.fanart)) ?
                          getItemResult.thumbnail : getItemResult.fanart;
        if ((imageUrl != null) && !imageUrl.equals(lastImageUrl)) {
            setImageViewBackground(imageUrl);
        }
        lastImageUrl = imageUrl;
        MediaSessionService.startIfNotRunning(this);
    }

    public void onPlayerPause(PlayerType.GetActivePlayersReturnType getActivePlayerResult,
                              PlayerType.PropertyValue getPropertiesResult,
                              ListType.ItemsAll getItemResult) {
        onPlayerPlay(getActivePlayerResult, getPropertiesResult, getItemResult);
    }

    public void onPlayerStop() {
        if (lastImageUrl != null) {
            setImageViewBackground(null);
        }
        lastImageUrl = null;
    }

    public void onPlayerNoResultsYet() { }

    public void onPlayerConnectionError(int errorCode, String description) {
        onPlayerStop();
    }

    public void onSystemQuit() {
        UIUtils.showSnackbar(findViewById(android.R.id.content), R.string.xbmc_quit);
        onPlayerStop();
    }

    public void onInputRequested(String title, String type, String value) {
        // The dialog starts with Kodi's value and fits the kind of input
        SendTextDialogFragment dialog =
                SendTextDialogFragment.newInstance(title, type, value);
        kodiAsked = dialog.showReplacing(getSupportFragmentManager());
    }

    @Override
    public void onInputFinished() {
        // Kodi's keyboard closed (on the TV, or after our text), close ours if it's still open
        kodiAsked = false;
        if (SendTextDialogFragment.dismissIfShown(getSupportFragmentManager())) {
            UIUtils.showSnackbar(findViewById(android.R.id.content), R.string.send_text_kodi_closed);
        }
    }

    public void onObserverStopObserving() {}

    /**
     * Switch to one of the PAGE_ pages
     */
    public void showPage(int page) {
        if (touchpadBack.isEnabled()) showTouchpad(false);
        binding.pager.setCurrentItem(page);
    }

    /**
     * Now playing fragment listener
     */
    public void SwitchToRemotePanel() {
        binding.pager.setCurrentItem(1);
    }
}
