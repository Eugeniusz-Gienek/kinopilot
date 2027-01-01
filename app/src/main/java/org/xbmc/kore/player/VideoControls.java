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

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;
import androidx.preference.PreferenceManager;

import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;

import org.xbmc.kore.R;
import org.xbmc.kore.Settings;

import java.util.Arrays;
import java.util.Locale;

/**
 * What's over a video: its buttons, what the phone does with it (4K, which kind of decoder, how hot it is), a few words
 * in a bubble now and then, and the box with everything else (see PlayerSheet). Music keeps PlayerView's own buttons.
 * <p>
 * It's made again when the screen switches between its normal size and 4K: everything is made of more pixels then.
 */
@OptIn(markerClass = UnstableApi.class)
final class VideoControls {
    private static final int HIDE_MS = 3500, BUBBLE_MS = 900;
    private static final int TOP = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
    /** Narrower than this (in dp) there's no room for everything */
    private static final int ROOMY = 480;
    /** For the whole app: turning the phone isn't a reason to say it again */
    private static final Heat.Watch WATCH = new Heat.Watch();

    private final PlayerActivity screen;
    private final FrameLayout holder;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Heat.Meter meter;
    final PlayerSheet sheet;

    private View controls, top, middle, bottom, busy, banner, alert;
    private TextView title, subtitle, time, pill4k, pillDecoder, bubble, bannerText, alertText, heat, heatPinned;
    private ImageButton play, previous, next, fill, turn, subtitles, full, pip, toKodi, queue;
    private WaveBar bar;
    /** What it shows (null: a line) */
    @Nullable private Wave wave;
    private Cuts cuts = Cuts.NONE;
    private long cutLength = 1;
    private Context dark;
    private int density;

    /** It's a video, and not in the small window: otherwise nothing of this is there */
    private boolean on;
    /** The video has the whole screen */
    private boolean whole;
    private Insets insets = Insets.NONE;
    private boolean shown = true, dragging, kodiBusy;
    private boolean canPip, canKodi, hasQueue;
    private long hideAt;
    private String called = "", more = "";
    @Nullable private String bannerSays;
    @Nullable private Heat.Reading reading;
    private int level = Heat.FINE;

    VideoControls(PlayerActivity screen, FrameLayout holder) {
        this.screen = screen;
        this.holder = holder;
        sheet = new PlayerSheet(screen, this);
        meter = new Heat.Meter(screen, this::showHeat);
        make();
    }

    /** Light on dark, whatever the app's theme is, but in its colour */
    static Context dark(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String colour = prefs.getString(Settings.KEY_PREF_THEME_COLOR, Settings.DEFAULT_PREF_THEME_COLOR);
        Context dark = new ContextThemeWrapper(context, Settings.getThemeResourceId(colour, Settings.THEME_VARIANT_DARK));
        return Settings.THEME_COLOR_SYSTEM.equals(colour) ? DynamicColors.wrapContextIfAvailable(dark) : dark;
    }

    private void make() {
        density = screen.getResources().getConfiguration().densityDpi;
        dark = dark(screen);
        holder.removeAllViews();
        LayoutInflater.from(dark).inflate(R.layout.player_over, holder, true);
        controls = holder.findViewById(R.id.over_controls);
        top = holder.findViewById(R.id.over_top);
        middle = holder.findViewById(R.id.over_middle);
        bottom = holder.findViewById(R.id.over_bottom);
        busy = holder.findViewById(R.id.over_busy);
        title = holder.findViewById(R.id.over_title);
        subtitle = holder.findViewById(R.id.over_subtitle);
        time = holder.findViewById(R.id.over_time);
        bubble = holder.findViewById(R.id.over_bubble);
        bar = holder.findViewById(R.id.over_bar);
        bar.wave(wave);
        bar.cuts(cuts, cutLength);
        fill = holder.findViewById(R.id.over_fill);
        dragging = false;

        holder.findViewById(R.id.over_close).setOnClickListener(v -> screen.finish());
        pip = button(R.id.over_pip, screen::goSmall);
        toKodi = button(R.id.over_to_kodi, screen::sendToKodi);
        queue = button(R.id.over_queue, screen::showQueue);
        turn = button(R.id.over_turn, screen::turnOver);
        full = button(R.id.over_full, screen::fullOrNot);
        subtitles = button(R.id.over_subtitles, () -> sheet.open(sheet::subtitles));
        button(R.id.over_settings, () -> sheet.open(sheet::everything));
        fill.setOnClickListener(v -> {
            screen.picture.go(screen.picture.zoom.next());
            sayStep();
            show(true);
        });

        play = button(R.id.over_play, this::playOrPause);
        previous = button(R.id.over_previous, () -> with(Player::seekToPrevious));
        next = button(R.id.over_next, () -> with(Player::seekToNext));
        button(R.id.over_back, () -> with(Player::seekBack));
        button(R.id.over_ahead, () -> with(Player::seekForward));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (!fromUser) return;
                showTime(progress);
                // By a key or a screen reader: nobody lets go of it afterwards
                if (!dragging) with(p -> p.seekTo(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                // Only where it was let go: each place on the way would be another request to Kodi
                with(p -> p.seekTo(s.getProgress()));
                dragging = false;
                show(true);
            }
        });

        pill4k = holder.findViewById(R.id.over_4k);
        pill4k.setOnClickListener(v -> {
            screen.allow4k(!screen.allows4k());
            show(true);
        });
        pillDecoder = holder.findViewById(R.id.over_decoder);
        pillDecoder.setOnClickListener(v -> sheet.open(sheet::details));

        banner = holder.findViewById(R.id.over_banner);
        bannerText = holder.findViewById(R.id.over_banner_text);
        holder.findViewById(R.id.over_banner_elsewhere).setOnClickListener(v -> screen.openElsewhere());
        holder.findViewById(R.id.over_banner_close).setOnClickListener(v -> say((String) null));

        heat = holder.findViewById(R.id.over_heat);
        heatPinned = holder.findViewById(R.id.over_heat_pinned);
        for (View h : new View[]{heat, heatPinned}) h.setOnClickListener(v -> {
            boolean pin = !PlayerSettings.on(screen, PlayerSettings.HEAT_PINNED);
            PlayerSettings.set(screen, PlayerSettings.HEAT_PINNED, pin);
            showHeat(reading);
            say(pin ? R.string.player_heat_stays : R.string.player_heat_goes);
        });
        alert = holder.findViewById(R.id.over_alert);
        alertText = holder.findViewById(R.id.over_alert_text);
        holder.findViewById(R.id.over_alert_dismiss).setOnClickListener(v -> alert.setVisibility(View.GONE));
        holder.findViewById(R.id.over_alert_pause).setOnClickListener(v -> {
            alert.setVisibility(View.GONE);
            with(Player::pause);
        });

        sheet.made(holder.findViewById(R.id.over_sheet), dark);
        names(called, more);
        buttons(canPip, canKodi, hasQueue);
        kodiBusy(kodiBusy);
        say(bannerSays);
        if (reading != null) showHeat(reading);
        layout(whole, insets);
        controls.setVisibility(shown ? View.VISIBLE : View.GONE);
    }

    /** The screen's configuration changed: in 4K everything is made of more pixels, so all of this has to be, too */
    void changed() {
        if (screen.getResources().getConfiguration().densityDpi != density) make();
    }

    private ImageButton button(int id, Runnable does) {
        ImageButton b = holder.findViewById(id);
        b.setOnClickListener(v -> {
            does.run();
            keep();
        });
        return b;
    }

    private interface Doing {
        void with(MediaController player);
    }

    private void with(Doing does) {
        MediaController player = screen.player();
        if (player != null) does.with(player);
        update();
    }

    // ---- What's there

    void on(boolean on) {
        // It may have been playing for long: the buttons are there for a moment all the same
        if (on && !this.on) keep();
        this.on = on;
        holder.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) sheet.close();
        update();
    }

    void names(String title, String subtitle) {
        called = title;
        more = subtitle;
        this.title.setText(title);
        this.subtitle.setText(subtitle);
        this.subtitle.setVisibility(subtitle == null || subtitle.isEmpty() ? View.GONE : View.VISIBLE);
    }

    void wave(@Nullable Wave wave) {
        this.wave = wave;
        bar.wave(wave);
    }

    void cuts(Cuts cuts, long lengthMs) {
        this.cuts = cuts;
        cutLength = lengthMs;
        bar.cuts(cuts, lengthMs);
    }

    void buttons(boolean pip, boolean kodi, boolean queue) {
        canPip = pip;
        canKodi = kodi;
        hasQueue = queue;
        this.pip.setVisibility(pip ? View.VISIBLE : View.GONE);
        toKodi.setVisibility(kodi ? View.VISIBLE : View.GONE);
        this.queue.setVisibility(queue ? View.VISIBLE : View.GONE);
    }

    /** Kodi is being asked to carry on */
    void kodiBusy(boolean busy) {
        kodiBusy = busy;
        toKodi.setEnabled(!busy);
        toKodi.setAlpha(busy ? 0.4f : 1);
    }

    /** The whole screen (clear of what covers its edges), or the part of it above the details */
    void layout(boolean whole, Insets insets) {
        this.whole = whole;
        this.insets = insets;
        if (whole) {
            top.setPadding(insets.left + dp(12), insets.top + dp(4), insets.right + dp(12), dp(28));
            bottom.setPadding(insets.left + dp(12), dp(28), insets.right + dp(12), insets.bottom + dp(8));
        } else {
            top.setPadding(dp(4), 0, dp(4), dp(12));
            bottom.setPadding(dp(4), dp(8), dp(4), 0);
        }
        int size = dp(whole ? 68 : 56), beside = dp(whole ? 20 : 12);
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) play.getLayoutParams();
        if (p.width != size) {
            p.width = p.height = size;
            p.setMarginStart(beside);
            p.setMarginEnd(beside);
            play.setLayoutParams(p);
        }
        edge(heatPinned, dp(16), insets);
        sheet.layout(whole, insets);
        full.setImageResource(whole ? R.drawable.player_ic_fullscreen_exit : R.drawable.ic_round_fullscreen_24);
        full.setContentDescription(screen.getString(whole ? R.string.player_leave_full_screen : R.string.player_full_screen));
        update();
    }

    static void edge(View v, int margin, Insets insets) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
        p.setMargins(insets.left + margin, insets.top + margin, insets.right + margin, insets.bottom + margin);
        v.setLayoutParams(p);
    }

    /** There's room for a box on the side, and for buttons that aren't needed often */
    boolean roomy() {
        return whole && holder.getWidth() >= dp(ROOMY);
    }

    int dp(int v) {
        return Math.round(v * screen.getResources().getDisplayMetrics().density);
    }

    // ---- Coming and going

    boolean shown() {
        return shown;
    }

    void show(boolean show) {
        shown = show;
        keep();
        controls.setVisibility(show ? View.VISIBLE : View.GONE);
        showHeat(reading);
        update();
    }

    /** From now on for as long as usual */
    void keep() {
        hideAt = SystemClock.uptimeMillis() + HIDE_MS;
    }

    /** A few times a second */
    void tick() {
        if (!on) return;
        MediaController player = screen.player();
        if (shown && player != null && player.isPlaying() && !dragging && !sheet.isOpen() && !touchedByEar()
            && SystemClock.uptimeMillis() > hideAt) show(false);
        else update();
    }

    /** With a screen reader it takes longer than that to find a button */
    private boolean touchedByEar() {
        AccessibilityManager a = screen.getSystemService(AccessibilityManager.class);
        return a != null && a.isTouchExplorationEnabled();
    }

    private void playOrPause() {
        with(player -> {
            if (player.isPlaying()) {
                player.pause();
                return;
            }
            if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0);
            if (player.getPlaybackState() == Player.STATE_IDLE) player.prepare();
            player.play();
        });
    }

    void update() {
        if (!on) return;
        MediaController player = screen.player();
        int state = player == null ? Player.STATE_BUFFERING : player.getPlaybackState();
        boolean waiting = state == Player.STATE_BUFFERING && !screen.hasProblem();
        busy.setVisibility(waiting && !dragging ? View.VISIBLE : View.GONE);
        if (!shown) return;

        boolean playing = player != null && player.isPlaying(), ended = state == Player.STATE_ENDED;
        play.setImageResource(ended ? R.drawable.player_ic_replay : playing ? R.drawable.ic_round_pause_24 : R.drawable.ic_round_play_arrow_24);
        play.setContentDescription(screen.getString(ended ? R.string.player_play_again : playing ? R.string.player_pause : R.string.player_play));
        // Its place is kept: the others around it don't move
        play.setVisibility(waiting && !dragging ? View.INVISIBLE : View.VISIBLE);
        middle.setVisibility(screen.hasProblem() || banner.getVisibility() == View.VISIBLE || alert.getVisibility() == View.VISIBLE
                             ? View.GONE : View.VISIBLE);
        can(previous, player != null && player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS));
        can(next, player != null && player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT));
        if (!dragging && player != null) {
            long length = Math.max(0, player.getDuration());
            bar.setMax((int) Math.max(1, length));
            bar.setProgress((int) player.getCurrentPosition());
            bar.setSecondaryProgress((int) player.getBufferedPosition());
            showTime(player.getCurrentPosition());
        }

        VideoPicture picture = screen.picture;
        boolean there = picture.isThere();
        Zoom.Step after = picture.zoom.next(), now = picture.zoom.step();
        fill.setVisibility(whole && there ? View.VISIBLE : View.GONE);
        fill.setImageResource(after == Zoom.Step.FILLS || now == Zoom.Step.BARS ? R.drawable.player_ic_fill : R.drawable.player_ic_fit);
        fill.setContentDescription(screen.getString(after == Zoom.Step.FILLS ? R.string.player_fill_screen
                                                    : after == Zoom.Step.BARS ? R.string.player_bubble_bars : R.string.player_whole_picture));
        turn.setVisibility(whole && there ? View.VISIBLE : View.GONE);
        subtitles.setVisibility(player != null && player.getCurrentTracks().containsType(C.TRACK_TYPE_TEXT) ? View.VISIBLE : View.GONE);

        boolean high = screen.panel.isHigh(), allowed = screen.allows4k();
        pill4k.setVisibility(whole && screen.worth4k() ? View.VISIBLE : View.GONE);
        pill4k.setText(high ? R.string.player_pill_4k_on : allowed ? R.string.player_pill_4k_waiting : R.string.player_pill_4k_off);
        pill4k.setSelected(high);
        pill4k.setTextColor(high ? onAccent() : colour(R.color.player_text));
        Boolean hardware = Decoders.hardware(Now.INSTANCE.videoDecoder);
        pillDecoder.setVisibility(hardware == null || !roomy() ? View.GONE : View.VISIBLE);
        if (hardware != null) {
            pillDecoder.setText(hardware ? R.string.player_pill_hardware : R.string.player_pill_software);
            pillDecoder.setContentDescription(screen.getString(hardware ? R.string.player_decoder_hardware : R.string.player_decoder_software));
            pillDecoder.setTextColor(colour(hardware ? R.color.player_hardware : R.color.player_software));
        }
        heat.setVisibility(reading != null && reading.isThere() && (whole || level > Heat.FINE) ? View.VISIBLE : View.GONE);
    }

    private static void can(ImageButton b, boolean can) {
        b.setEnabled(can);
        b.setAlpha(can ? 1 : 0.35f);
    }

    private int colour(int id) {
        return ContextCompat.getColor(screen, id);
    }

    private int onAccent() {
        return MaterialColors.getColor(dark, com.google.android.material.R.attr.colorOnPrimary, 0xFF000000);
    }

    private void showTime(long at) {
        MediaController player = screen.player();
        time.setText(screen.getString(R.string.player_time_of, PlayerActivity.time(Math.max(0, at)),
                                      PlayerActivity.time(player == null ? 0 : Math.max(0, player.getDuration()))));
    }

    // ---- Said now and then

    /** Something in the video this phone can't play, for as long as it's not closed (null: nothing) */
    void say(@Nullable String problem) {
        bannerSays = problem;
        bannerText.setText(problem);
        banner.setVisibility(problem == null ? View.GONE : View.VISIBLE);
        update();
    }

    void say(int text) {
        bubble(screen.getString(text), TOP, BUBBLE_MS);
    }

    void sayStep() {
        VideoPicture p = screen.picture;
        int lost = Fit.lost(p.zoom.pictureW(), p.zoom.pictureH(), holder.getWidth(), holder.getHeight());
        Zoom.Step step = p.zoom.step();
        bubble(step == Zoom.Step.BARS ? screen.getString(R.string.player_bubble_bars)
               : step == Zoom.Step.WHOLE ? screen.getString(R.string.player_bubble_whole)
               : step == Zoom.Step.FREE ? screen.getString(R.string.player_bubble_zoom, p.zoom.scale())
               : lost > 0 ? screen.getString(R.string.player_bubble_fills_lost, lost)
               : screen.getString(R.string.player_bubble_fills), TOP, BUBBLE_MS);
    }

    @SuppressLint("RtlHardcoded") // The right half is ahead in every language
    void sayJump(boolean ahead, int seconds) {
        bubble(screen.getString(ahead ? R.string.player_jump_ahead : R.string.player_jump_back, seconds),
               Gravity.CENTER_VERTICAL | (ahead ? Gravity.RIGHT : Gravity.LEFT), BUBBLE_MS);
    }

    /** Twice as fast, for as long as the finger stays */
    void sayFast(boolean fast) {
        if (fast) {
            say(R.string.player_bubble_fast);
            main.removeCallbacks(bubbleGoes);
        } else bubbleGoes.run();
    }

    private void bubble(String text, int gravity, int ms) {
        bubble.setText(text);
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) bubble.getLayoutParams();
        p.gravity = gravity;
        p.topMargin = gravity == TOP ? insets.top * (whole ? 1 : 0) + dp(56) : 0;
        bubble.setLayoutParams(p);
        bubble.animate().cancel();
        bubble.setAlpha(1);
        // Not as a part of the animation: with those switched off in Android it would be gone at once
        main.removeCallbacks(bubbleGoes);
        main.postDelayed(bubbleGoes, ms);
    }

    private final Runnable bubbleGoes = () -> bubble.animate().alpha(0).setDuration(300).start();

    // ---- The temperature

    /** The player is in front, with a video or not */
    void watchHeat(boolean watch) {
        if (watch && PlayerSettings.on(screen, PlayerSettings.HEAT)) {
            meter.start();
            return;
        }
        meter.stop();
        if (watch) {
            // Switched off since
            reading = null;
            heatPinned.setVisibility(View.GONE);
            alert.setVisibility(View.GONE);
        }
    }

    void showHeat(@Nullable Heat.Reading r) {
        if (r == null) return;
        reading = r;
        level = Heat.level(r, Heat.WARN, Heat.ALERT);
        boolean pinned = PlayerSettings.on(screen, PlayerSettings.HEAT_PINNED);
        String says = Float.isNaN(r.battery)
                      ? screen.getString(level == Heat.HOT ? R.string.player_heat_hot : level == Heat.WARM ? R.string.player_heat_warm : R.string.player_heat_fine)
                      : degrees(r.battery);
        for (TextView t : new TextView[]{heat, heatPinned}) {
            t.setText(says);
            t.setContentDescription(screen.getString(R.string.player_heat_battery) + ": " + says);
            boolean marked = pinned && t == heat;
            t.setSelected(marked);
            t.setTextColor(marked ? onAccent() : colour(level == Heat.HOT ? R.color.player_danger : level == Heat.WARM ? R.color.player_software : R.color.player_text));
        }
        heatPinned.setVisibility(r.isThere() && pinned && !shown ? View.VISIBLE : View.GONE);
        // It's better now
        if (level < Heat.HOT) alert.setVisibility(View.GONE);
        // In the small window, or with music, there's nobody to tell. It's said later then, if it's still true
        if (!on) return;
        int news = WATCH.next(r, Heat.WARN, Heat.ALERT);
        if (news == Heat.HOT) {
            boolean software = Boolean.FALSE.equals(Decoders.hardware(Now.INSTANCE.videoDecoder));
            alertText.setText(screen.getString(R.string.player_heat_alert, says) + (software ? "\n" + screen.getString(R.string.player_heat_software) : ""));
            alert.setVisibility(View.VISIBLE);
        } else if (news != Heat.FINE) bubble(screen.getString(R.string.player_heat_warning, says), TOP, 4000);
    }

    /** Where people think in Fahrenheit, it's that */
    private static String degrees(float celsius) {
        boolean f = Arrays.asList("US", "BS", "BZ", "KY", "PW", "FM", "MH", "LR")
                .contains(Resources.getSystem().getConfiguration().getLocales().get(0).getCountry());
        return String.format(Locale.ROOT, "%d %s", Math.round(f ? celsius * 9 / 5 + 32 : celsius), f ? "°F" : "°C");
    }

    void gone() {
        main.removeCallbacksAndMessages(null);
        bubble.setAlpha(0);
        meter.stop();
    }
}
