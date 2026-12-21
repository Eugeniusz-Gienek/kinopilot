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

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.Fragment;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.phoneaudio.AddonOnTv;
import org.xbmc.kore.ui.BaseMediaActivity;

/**
 * Kodi's screen on the phone, used as a touchpad. Finds it by itself (see {@link ScreenFinder}); when Kodi doesn't
 * share it yet, says why and walks the person through getting there, carrying on by itself once it can.
 */
public class LiveViewFragment extends Fragment {
    private static final long WATCH_MS = 4000;
    private static final int RECONNECTS = 3;
    private static final String LE_REPOSITORY = "repository.libreelec.tv";
    /** Where to get the VNC servers suggested for Kodi on Windows and on Android */
    private static final String WINDOWS_SERVER_URL = "https://uvnc.com/";
    private static final String ANDROID_SERVER_URL = "https://github.com/bk138/droidVNC-NG";

    private final Handler main = new Handler(Looper.getMainLooper());
    private HostManager hostManager;
    private HostInfo host;

    private View root, statusScroll, hint, fullScreenButtons;
    private ScreenView screen;
    private LinearLayout status;
    private HorizontalScrollView keys;

    private RfbClient client;
    private ScreenFinder finder;
    /** Bumped whenever what's going on changes: callbacks of older attempts are ignored */
    private int attempt;
    private boolean live, started, keyboardOn, keyboardSeen, fullScreen;
    private int reconnects;
    /** What the guide on screen is about: a silent look that finds the same leaves it as it is */
    private String shownGuide;
    /** The quiet look under way: a new screen (or a new look) bumps it, so only one goes on at a time */
    private int watchRound;
    /** The person agreed to adding the repository (this visit) */
    private boolean repositoryAgreed;
    /** What was last found missing, to redraw its guide */
    private ScreenFinder.Found lastFound;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        root = inflater.inflate(R.layout.fragment_live_view, container, false);
        screen = root.findViewById(R.id.live_view_screen);
        statusScroll = root.findViewById(R.id.live_view_status_scroll);
        status = root.findViewById(R.id.live_view_status);
        hint = root.findViewById(R.id.live_view_hint);
        keys = root.findViewById(R.id.live_view_keys);
        fullScreenButtons = root.findViewById(R.id.live_view_full_screen_buttons);
        hostManager = HostManager.getInstance(requireContext());

        screen.setInput(new ScreenView.Input() {
            @Override
            public void pointer(int buttons, int x, int y) {
                RfbClient c = client;
                if (c != null && live) c.pointer(buttons, x, y);
            }

            @Override
            public void key(boolean down, int keysym) {
                RfbClient c = client;
                if (c != null && live) c.key(down, keysym);
            }
        });
        root.findViewById(R.id.live_view_hint_done).setOnClickListener(v -> {
            LiveView.setHintDone(requireContext());
            hint.setVisibility(View.GONE);
        });
        root.findViewById(R.id.live_view_exit_full_screen).setOnClickListener(v -> setFullScreen(false));
        root.findViewById(R.id.live_view_full_screen_kodi_back).setOnClickListener(this::kodiBack);
        buildKeys((LinearLayout) root.findViewById(R.id.live_view_keys_row));
        // The soft keyboard went away (back, or its own button): the keys row goes too
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (!keyboardOn) return;
            WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(v);
            boolean up = insets != null && insets.isVisible(WindowInsetsCompat.Type.ime());
            if (up) keyboardSeen = true;
            else if (keyboardSeen) setKeyboard(false);
        });
        setHasOptionsMenu(true);
        return root;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getActivity() instanceof BaseMediaActivity)
            ((BaseMediaActivity) getActivity()).setBackPressedListener(this::onBack);
        started = true;
        reconnects = 0;
        start();
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    public void onPause() {
        super.onPause();
        requireActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    public void onStop() {
        super.onStop();
        started = false;
        setKeyboard(false);
        stopAll();
    }

    private boolean onBack() {
        if (fullScreen) {
            setFullScreen(false);
            return true;
        }
        return false;
    }

    /** Drops the connection and anything waiting */
    private void stopAll() {
        attempt++;
        watchRound++;
        main.removeCallbacksAndMessages(null);
        if (finder != null) finder.cancel();
        finder = null;
        if (client != null) client.stop();
        client = null;
        live = false;
        screen.clear();
        invalidateMenu();
    }

    /** Looks for Kodi's screen from scratch */
    private void start() {
        stopAll();
        host = hostManager.getHostInfo();
        if (host == null) {
            showMessage(null, getString(R.string.live_view_no_host));
            return;
        }
        showProgress(R.string.live_view_finding);
        find(this::found);
    }

    private void find(ScreenFinder.Callback callback) {
        int my = attempt;
        finder = new ScreenFinder(requireContext(), hostManager.getConnection(), host.getAddress(), host.getId(),
                                  f -> {
                                      if (my == attempt && started) callback.found(f);
                                  });
        finder.start();
    }

    private void found(ScreenFinder.Found f) {
        switch (f.kind) {
            case ScreenFinder.Found.CONNECT:
                connect(f, f.password, false);
                break;
            case ScreenFinder.Found.ADDON_OFF:
                showAddonOff();
                break;
            case ScreenFinder.Found.SHARING_OFF:
                showSharingOff();
                break;
            case ScreenFinder.Found.ADDON_TROUBLE:
                showMessage(getString(R.string.live_view_trouble_title),
                            f.error == null || f.error.isEmpty() ? getString(R.string.live_view_trouble_unknown)
                                                                 : getString(R.string.live_view_trouble, f.error));
                break;
            case ScreenFinder.Found.NEED_ADDON:
                lastFound = f;
                showNeedAddon(f);
                break;
            default:
                showMessage(null, getString(R.string.live_view_no_kodi, String.valueOf(f.error)));
                break;
        }
    }

    // ---- Connected

    private final RfbClient.JpegDecoder jpeg = (data, length, pixels, offset, stride, w, h) -> {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, length, o);
        if (b == null) return false;
        try {
            if (b.getWidth() != w || b.getHeight() != h) return false;
            b.getPixels(pixels, offset, stride, 0, 0, w, h);
            return true;
        } finally {
            b.recycle();
        }
    };

    /**
     * @param typed The password was typed here: kept for this Kodi once it works
     */
    private void connect(ScreenFinder.Found f, String password, boolean typed) {
        stopAll();
        showProgress(R.string.live_view_connecting);
        int my = attempt;
        Context app = requireContext().getApplicationContext();
        int hostId = host.getId();
        RfbClient[] self = new RfbClient[1];
        self[0] = new RfbClient(host.getAddress(), f.port, password, jpeg, new RfbClient.Listener() {
            @Override
            public void onConnected(String name, int width, int height) {
                screen.resized(width, height);
                main.post(() -> {
                    if (my != attempt) return;
                    if (typed) LiveView.setPassword(app, hostId, password);
                    LiveView.setSeen(app, hostId, true);
                    showLive();
                });
            }

            @Override
            public void onResized(int width, int height) {
                screen.resized(width, height);
            }

            @Override
            public void onUpdate(int x, int y, int w, int h) {
                screen.updated(self[0].framebuffer(), x, y, w, h);
            }

            @Override
            public void onClosed(String error, boolean needsPassword) {
                main.post(() -> {
                    if (my == attempt && started) closed(f, password, error, needsPassword);
                });
            }
        });
        client = self[0];
        client.start();
    }

    private void showLive() {
        live = true;
        reconnects = 0;
        statusScroll.setVisibility(View.GONE);
        hint.setVisibility(LiveView.hintDone(requireContext()) ? View.GONE : View.VISIBLE);
        screen.requestFocus();
        invalidateMenu();
    }

    private void closed(ScreenFinder.Found f, String password, String error, boolean needsPassword) {
        boolean wasLive = live;
        live = false;
        client = null;
        screen.clear();
        invalidateMenu();
        setKeyboard(false);
        if (error == null) return;
        if (needsPassword) {
            // A kept password that stopped working is forgotten
            boolean wrong = password != null && !password.isEmpty();
            if (wrong && password.equals(LiveView.password(requireContext(), host.getId())))
                LiveView.setPassword(requireContext(), host.getId(), null);
            askPassword(f, wrong);
            return;
        }
        if (wasLive && reconnects < RECONNECTS) {
            reconnects++;
            showProgress(R.string.live_view_reconnecting);
            main.postDelayed(this::start, 2000);
            return;
        }
        if (error.startsWith(RfbClient.UNSUPPORTED_LOGIN)) {
            showMessage(null, getString(R.string.live_view_unsupported_login));
        } else {
            showMessage(null, getString(wasLive ? R.string.live_view_lost : R.string.live_view_failed, error));
        }
        addManualLink();
    }

    // ---- What's on screen when not connected

    private void showStatus() {
        watchRound++;
        shownGuide = null;
        hint.setVisibility(View.GONE);
        statusScroll.setVisibility(View.VISIBLE);
        status.removeAllViews();
    }

    private void showProgress(@StringRes int text) {
        showStatus();
        ProgressBar p = new ProgressBar(requireContext());
        status.addView(p, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = text(16);
        t.setText(text);
        t.setGravity(Gravity.CENTER);
        status.addView(t, wide(dp(16)));
    }

    private void showMessage(String title, String message) {
        showStatus();
        if (title != null) addTitle(title);
        addText(message);
        addButton(R.string.live_view_try_again, true, this::start);
    }

    private void addTitle(String title) {
        TextView t = text(20);
        t.setText(title);
        t.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge);
        status.addView(t, wide(0));
    }

    private TextView addText(CharSequence s) {
        TextView t = text(16);
        t.setText(s);
        t.setTextIsSelectable(true);
        status.addView(t, wide(dp(12)));
        return t;
    }

    private MaterialButton addButton(@StringRes int label, boolean filled, Runnable action) {
        MaterialButton b = new MaterialButton(requireContext(), null,
                                              filled ? com.google.android.material.R.attr.materialButtonStyle
                                                     : com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(label);
        if (action != null) b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                                                                     ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        status.addView(b, lp);
        return b;
    }

    private void addManualLink() {
        MaterialButton b = new MaterialButton(requireContext(), null,
                                              androidx.appcompat.R.attr.borderlessButtonStyle);
        b.setText(R.string.live_view_manual_link);
        b.setOnClickListener(v -> askManual());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                                                                     ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        status.addView(b, lp);
    }

    /** Back ▲ · / ◀ OK ▶ / · ▼ · like the remote's pad, for getting around on the TV */
    private void addPad() {
        LinearLayout grid = new LinearLayout(requireContext());
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setGravity(Gravity.CENTER_HORIZONTAL);
        grid.addView(padRow(tvKey(R.drawable.remote_back_white, R.string.back, "Input.Back"),
                            tvKey(R.drawable.remote_up_white, R.string.up, "Input.Up"), new View(requireContext())));
        grid.addView(padRow(tvKey(R.drawable.remote_left_white, R.string.left, "Input.Left"),
                            tvKey(R.drawable.remote_select_white, R.string.select, "Input.Select"),
                            tvKey(R.drawable.remote_right_white, R.string.right, "Input.Right")));
        grid.addView(padRow(new View(requireContext()),
                            tvKey(R.drawable.remote_down_white, R.string.down, "Input.Down"),
                            new View(requireContext())));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                                                                     ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        status.addView(grid, lp);
    }

    private LinearLayout padRow(View a, View b, View c) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        int size = dp(56);
        row.addView(a, new LinearLayout.LayoutParams(size, size));
        row.addView(b, new LinearLayout.LayoutParams(size, size));
        row.addView(c, new LinearLayout.LayoutParams(size, size));
        return row;
    }

    private ImageView tvKey(int icon, @StringRes int label, String method) {
        ImageView k = new ImageView(requireContext());
        k.setImageResource(icon);
        k.setContentDescription(getString(label));
        k.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int p = dp(12);
        k.setPadding(p, p, p, p);
        TypedValue ripple = new TypedValue();
        requireContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
        k.setBackgroundResource(ripple.resourceId);
        ImageViewCompat.setImageTintList(k, ColorStateList.valueOf(
                MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurfaceVariant)));
        k.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            new GenericApiMethod(method).execute(connection(), null, null);
        });
        return k;
    }

    private HostConnection connection() {
        return hostManager.getConnection();
    }

    /**
     * Keeps looking, quietly, while the person does something on the TV: carries on once Kodi shares its screen,
     * redraws the guide if what's missing changes
     */
    private void watch() {
        int my = attempt, round = ++watchRound;
        main.postDelayed(() -> {
            if (my != attempt || round != watchRound || !started) return;
            find(f -> {
                if (round != watchRound) return;
                if (f.kind == ScreenFinder.Found.CONNECT) found(f);
                else if (!guideKey(f).equals(shownGuide)) found(f);
                else watch();
            });
        }, WATCH_MS);
    }

    private static String guideKey(ScreenFinder.Found f) {
        return f.kind + ":" + f.repositoryThere + ":" + f.platform;
    }

    private void showGuide(String key) {
        showStatus();
        shownGuide = key;
    }

    private void showAddonOff() {
        ScreenFinder.Found f = new ScreenFinder.Found(ScreenFinder.Found.ADDON_OFF);
        showGuide(guideKey(f));
        addTitle(getString(R.string.live_view_addon_off_title));
        addText(getString(R.string.live_view_addon_off));
        addButton(R.string.live_view_turn_on, true, () -> {
            showProgress(R.string.live_view_starting);
            int my = attempt;
            new GenericApiMethod("Addons.SetAddonEnabled").param("addonid", LiveView.ADDON).param("enabled", true)
                    .execute(connection(), new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode result) {
                            if (my == attempt) main.postDelayed(LiveViewFragment.this::start, 1500);
                        }

                        @Override
                        public void onError(int errorCode, String description) {
                            if (my == attempt) showMessage(null, getString(R.string.live_view_no_kodi, description));
                        }
                    }, main);
        });
        watch();
    }

    private void showSharingOff() {
        showGuide(guideKey(new ScreenFinder.Found(ScreenFinder.Found.SHARING_OFF)));
        addTitle(getString(R.string.live_view_addon_off_title));
        TextView text = addText(getString(R.string.live_view_sharing_off));
        addButton(R.string.live_view_open_settings, true, () -> openAddonPage(
                new String[]{"addons://user/xbmc.service/"}, text, R.string.live_view_settings_page,
                R.string.live_view_settings_not_found));
        addPad();
        watch();
    }

    private void showNeedAddon(ScreenFinder.Found f) {
        showGuide(guideKey(f));
        addTitle(getString(R.string.live_view_need_addon_title));
        switch (f.platform) {
            case ScreenFinder.Found.WINDOWS:
                // No add-on for these: a VNC server on that machine, found on the usual port once it runs
                addText(getString(R.string.live_view_windows));
                addText(getString(R.string.live_view_windows_steps));
                addSendLink(WINDOWS_SERVER_URL);
                break;
            case ScreenFinder.Found.ANDROID:
                addText(getString(R.string.live_view_android));
                addText(getString(R.string.live_view_android_steps));
                addSendLink(ANDROID_SERVER_URL);
                break;
            case ScreenFinder.Found.MAC:
                addText(getString(R.string.live_view_mac));
                addText(getString(R.string.live_view_mac_steps));
                break;
            case ScreenFinder.Found.APPLE_MOBILE:
            case ScreenFinder.Found.NO_WAY:
                // Said plainly; still looking, for someone who knows a way
                addText(getString(f.platform == ScreenFinder.Found.APPLE_MOBILE ? R.string.live_view_apple_mobile
                                                                               : R.string.live_view_no_way));
                addManualLink();
                watch();
                return;
            default:
                showAddonGuide(f);
                return;
        }
        addText(getString(R.string.live_view_carries_on));
        addManualLink();
        watch();
    }

    /** LibreELEC and other Linux: the VNC Server add-on, from its repository (added only once the person agrees) */
    private void showAddonGuide(ScreenFinder.Found f) {
        addText(getString(R.string.live_view_need_addon));
        if (f.platform == ScreenFinder.Found.LINUX) {
            addText(getString(R.string.live_view_need_addon_linux));
            addText(getString(R.string.live_view_linux_desktop));
        }
        String[] repositories = {LiveView.REPOSITORY, LE_REPOSITORY};
        if (f.repositoryThere) {
            TextView text = addText(getString(R.string.live_view_install_text));
            addButton(R.string.live_view_install, true, () -> openAddonPage(
                    repositories, text, R.string.live_view_on_its_page, R.string.live_view_not_on_page));
        } else if (!repositoryAgreed) {
            addText(getString(R.string.live_view_repo_why));
            addButton(R.string.live_view_add_repo, true, this::askRepository);
            addManualLink();
            watch();
            return;
        } else {
            addText(getString(R.string.live_view_repo_intro));
            TextView address = addText(LiveView.REPOSITORY_URL);
            address.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
            MaterialButton copy = addButton(R.string.live_view_copy_address, false, null);
            copy.setOnClickListener(v -> {
                ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Kodi", LiveView.REPOSITORY_URL));
                copy.setText(R.string.live_view_address_copied);
            });
            addText(getString(R.string.live_view_repo_step1));
            addButton(R.string.live_view_open_file_manager, false, this::openFileManager);
            addButton(R.string.live_view_type_address, false, () ->
                    new GenericApiMethod("Input.SendText").param("text", LiveView.REPOSITORY_URL).param("done", true)
                            .execute(connection(), null, null));
            addText(getString(R.string.live_view_repo_step2));
            addButton(R.string.live_view_open_addons, false, () ->
                    new GenericApiMethod("GUI.ActivateWindow").param("window", "addonbrowser")
                            .execute(connection(), null, null));
            // Once the repository is in, the look done meanwhile brings the Install button
            addText(getString(R.string.live_view_repo_step3));
        }
        addPad();
        addText(getString(R.string.live_view_carries_on));
        addManualLink();
        watch();
    }

    private void openFileManager() {
        new GenericApiMethod("GUI.ActivateWindow").param("window", "filemanager").execute(connection(), null, null);
    }

    /**
     * Adding a repository to someone's Kodi isn't done unasked: what it means, then the steps (the first one
     * started on the TV right away)
     */
    private void askRepository() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.live_view_repo_confirm_title)
                .setMessage(R.string.live_view_repo_confirm)
                .setPositiveButton(R.string.live_view_repo_confirm_yes, (d, w) -> {
                    repositoryAgreed = true;
                    if (lastFound != null) showNeedAddon(lastFound);
                    openFileManager();
                })
                .setNegativeButton(R.string.live_view_not_now, null)
                .show();
    }

    /** Sends a download page on (to the computer Kodi runs on, say) */
    private void addSendLink(String url) {
        addButton(R.string.live_view_send_link, false, () -> {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url);
            startActivity(Intent.createChooser(send, getString(R.string.live_view_send_link)));
        });
    }

    /** Gets the add-on's page up on the TV and says what to press there */
    private void openAddonPage(String[] where, TextView say, @StringRes int onPage, @StringRes int notOnPage) {
        say.setText(R.string.live_view_opening_addon);
        int my = attempt;
        AddonOnTv.show(connection(), main, LiveView.ADDON, "xbmc.service", "kmsvnc", where,
                       () -> my == attempt && started,
                       onItsPage -> say.setText(onItsPage ? onPage : notOnPage));
    }

    // ---- Asking

    private EditText field(@StringRes int hint, int type, String value) {
        EditText e = new EditText(requireContext());
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        if (value != null) e.setText(value);
        return e;
    }

    private void askPassword(ScreenFinder.Found f, boolean wrong) {
        showStatus();
        addText(getString(R.string.live_view_need_password));
        addButton(R.string.live_view_enter_password, true, () -> askPassword(f, false));
        addManualLink();

        LinearLayout box = dialogBox();
        String message = wrong ? getString(R.string.live_view_password_wrong) :
                         f.passwordKept ? getString(R.string.live_view_password_kept) :
                         getString(R.string.live_view_password_asked);
        EditText password = field(R.string.live_view_password_hint,
                                  InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, null);
        box.addView(password);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.live_view_password_title)
                .setMessage(message)
                .setView(box)
                .setPositiveButton(R.string.live_view_connect,
                                   (d, w) -> connect(f, password.getText().toString(), true))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        password.requestFocus();
    }

    private void askManual() {
        if (host == null) return;
        LinearLayout box = dialogBox();
        int known = LiveView.manualPort(requireContext(), host.getId());
        EditText port = field(R.string.live_view_port, InputType.TYPE_CLASS_NUMBER,
                              String.valueOf(known > 0 ? known : LiveView.DEFAULT_PORT));
        EditText password = field(R.string.live_view_password_optional,
                                  InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                                  LiveView.password(requireContext(), host.getId()));
        box.addView(port);
        box.addView(password);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.live_view_manual)
                .setMessage(getString(R.string.live_view_manual_text, host.getAddress()))
                .setView(box)
                .setPositiveButton(R.string.live_view_connect, (d, w) -> {
                    int p;
                    try {
                        p = Integer.parseInt(port.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        p = LiveView.DEFAULT_PORT;
                    }
                    if (p <= 0 || p > 65535) p = LiveView.DEFAULT_PORT;
                    LiveView.setManualPort(requireContext(), host.getId(), p);
                    ScreenFinder.Found f = new ScreenFinder.Found(ScreenFinder.Found.CONNECT);
                    f.port = p;
                    String pw = password.getText().toString();
                    connect(f, pw.isEmpty() ? null : pw, true);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private LinearLayout dialogBox() {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        return box;
    }

    // ---- Keyboard, full screen, menu

    private void buildKeys(LinearLayout row) {
        Object[][] list = {
                {"Esc", Keysyms.ESCAPE, null}, {"Tab", Keysyms.TAB, null},
                {"←", Keysyms.LEFT, R.string.left}, {"↑", Keysyms.UP, R.string.up},
                {"↓", Keysyms.DOWN, R.string.down}, {"→", Keysyms.RIGHT, R.string.right},
                {getString(R.string.live_view_key_enter), Keysyms.RETURN, null},
                {"⌫", Keysyms.BACKSPACE, R.string.live_view_key_backspace},
        };
        for (Object[] k : list) {
            MaterialButton b = new MaterialButton(requireContext(), null,
                                                  androidx.appcompat.R.attr.borderlessButtonStyle);
            b.setText((String) k[0]);
            b.setMinWidth(dp(48));
            b.setMinimumWidth(dp(48));
            if (k[2] != null) b.setContentDescription(getString((Integer) k[2]));
            int sym = (Integer) k[1];
            b.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                screen.typeKey(sym);
            });
            row.addView(b);
        }
    }

    /**
     * Kodi's Back. With a mouse, Kodi closes a menu or dialog on a right click next to it (no control taking
     * it), never on a left one, so this is the plain way out
     */
    private void kodiBack(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        new GenericApiMethod("Input.Back").execute(connection(), null, null);
    }

    private void setKeyboard(boolean on) {
        if (screen == null) return;
        keyboardOn = on && live;
        keyboardSeen = false;
        keys.setVisibility(keyboardOn ? View.VISIBLE : View.GONE);
        InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm == null) return;
        if (keyboardOn) {
            screen.requestFocus();
            imm.restartInput(screen);
            imm.showSoftInput(screen, InputMethodManager.SHOW_IMPLICIT);
        } else {
            imm.hideSoftInputFromWindow(screen.getWindowToken(), 0);
        }
    }

    private void setFullScreen(boolean on) {
        fullScreen = on;
        View appBar = requireActivity().findViewById(R.id.top_app_bar_layout);
        if (appBar != null) appBar.setVisibility(on ? View.GONE : View.VISIBLE);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(requireActivity().getWindow(),
                                                                            requireActivity().getWindow()
                                                                                             .getDecorView());
        if (on) {
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            bars.show(WindowInsetsCompat.Type.systemBars());
        }
        fullScreenButtons.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void invalidateMenu() {
        if (getActivity() != null) getActivity().invalidateOptionsMenu();
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        inflater.inflate(R.menu.live_view, menu);
        super.onCreateOptionsMenu(menu, inflater);
    }

    @Override
    public void onPrepareOptionsMenu(@NonNull Menu menu) {
        super.onPrepareOptionsMenu(menu);
        for (int id : new int[]{R.id.action_live_view_kodi_back, R.id.action_live_view_keyboard,
                R.id.action_live_view_full_screen,
                R.id.action_live_view_fit, R.id.action_live_view_help}) {
            MenuItem item = menu.findItem(id);
            if (item != null) item.setVisible(live);
        }
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_live_view_kodi_back) {
            kodiBack(screen);
            return true;
        } else if (id == R.id.action_live_view_keyboard) {
            setKeyboard(!keyboardOn);
            return true;
        } else if (id == R.id.action_live_view_full_screen) {
            setFullScreen(true);
            return true;
        } else if (id == R.id.action_live_view_fit) {
            screen.fit();
            return true;
        } else if (id == R.id.action_live_view_help) {
            hint.setVisibility(View.VISIBLE);
            return true;
        } else if (id == R.id.action_live_view_manual) {
            askManual();
            return true;
        } else if (id == R.id.action_live_view_reconnect) {
            reconnects = 0;
            start();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---- Small helpers

    private TextView text(int sp) {
        TextView t = new TextView(requireContext());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    private LinearLayout.LayoutParams wide(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                                     ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = top;
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
