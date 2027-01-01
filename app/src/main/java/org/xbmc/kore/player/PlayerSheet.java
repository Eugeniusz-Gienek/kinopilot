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

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.core.graphics.Insets;
import androidx.core.widget.NestedScrollView;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.materialswitch.MaterialSwitch;

import org.xbmc.kore.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Everything about a video that isn't worth a button of its own: tracks, sound delay, speed, repeating, technical
 * details. A box on the side while the video lies on the whole screen, and a sheet from below where that has no room.
 */
@OptIn(markerClass = UnstableApi.class)
final class PlayerSheet {
    private final PlayerActivity screen;
    private final VideoControls controls;
    private Context dark;
    /** On the side (made again with the controls), or from below */
    private View side;
    @Nullable private BottomSheetDialog below;
    private TextView title;
    private View back;
    private LinearLayout rows;
    private NestedScrollView scroll;
    /** What's in it: made again when something about it changes. Null: closed */
    @Nullable private Runnable now;

    private final OnBackPressedCallback onBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            close();
        }
    };

    PlayerSheet(PlayerActivity screen, VideoControls controls) {
        this.screen = screen;
        this.controls = controls;
        screen.getOnBackPressedDispatcher().addCallback(screen, onBack);
    }

    /** There's a new one for the side */
    void made(View side, Context dark) {
        this.side = side;
        this.dark = dark;
        Runnable was = now;
        if (was == null) return;
        close();
        open(was);
    }

    void layout(boolean whole, Insets insets) {
        VideoControls.edge(side, controls.dp(12), whole ? insets : Insets.NONE);
        // The phone was turned: it would be in the wrong place now
        if (now != null && (below == null) != controls.roomy()) close();
    }

    boolean isOpen() {
        return now != null;
    }

    void open(Runnable content) {
        boolean another = now != content;
        now = content;
        if (controls.roomy()) {
            bind(side);
            side.setVisibility(View.VISIBLE);
            onBack.setEnabled(true);
        } else if (below == null) {
            View v = LayoutInflater.from(dark).inflate(R.layout.player_sheet, null);
            bind(v);
            // It has its own
            v.setBackground(null);
            BottomSheetDialog d = new BottomSheetDialog(dark);
            d.setContentView(v);
            // All of it, also where the screen isn't high
            d.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
            d.getBehavior().setSkipCollapsed(true);
            d.setOnDismissListener(gone -> {
                if (below != d) return;
                below = null;
                close();
            });
            below = d;
            d.show();
        }
        content.run();
        if (another) scroll.scrollTo(0, 0);
    }

    private void bind(View box) {
        title = box.findViewById(R.id.sheet_title);
        back = box.findViewById(R.id.sheet_back);
        rows = box.findViewById(R.id.sheet_rows);
        scroll = box.findViewById(R.id.sheet_scroll);
        back.setOnClickListener(v -> open(this::everything));
        box.findViewById(R.id.sheet_close).setOnClickListener(v -> close());
    }

    void close() {
        if (now == null) return;
        now = null;
        onBack.setEnabled(false);
        side.setVisibility(View.GONE);
        BottomSheetDialog d = below;
        below = null;
        if (d != null) d.dismiss();
        controls.keep();
    }

    /** Tracks came or went, say */
    void again() {
        if (now != null) now.run();
    }

    // ---- What's in it

    private void begin(int name, boolean first) {
        title.setText(name);
        back.setVisibility(first ? View.GONE : View.VISIBLE);
        rows.removeAllViews();
    }

    private String text(int id, Object... with) {
        return screen.getString(id, with);
    }

    private void row(String name, @Nullable String detail, boolean checked, @Nullable Runnable does) {
        View row = LayoutInflater.from(dark).inflate(R.layout.player_sheet_row, rows, false);
        ((TextView) row.findViewById(R.id.row_title)).setText(name);
        TextView d = row.findViewById(R.id.row_detail);
        d.setText(detail);
        d.setVisibility(detail == null ? View.GONE : View.VISIBLE);
        row.findViewById(R.id.row_check).setVisibility(checked ? View.VISIBLE : View.INVISIBLE);
        if (does != null) row.setOnClickListener(v -> does.run());
        rows.addView(row);
    }

    private void toggle(int name, boolean on, Runnable switches) {
        row(text(name), text(on ? R.string.player_on : R.string.player_off), on, () -> {
            switches.run();
            everything();
        });
    }

    void everything() {
        MediaController player = screen.player();
        if (player == null) return;
        begin(R.string.player_settings, true);
        row(text(R.string.player_subtitles), selected(player, C.TRACK_TYPE_TEXT), false, () -> open(this::subtitles));
        row(text(R.string.player_sound_track), selected(player, C.TRACK_TYPE_AUDIO), false, () -> open(this::sound));
        row(text(R.string.player_sound_delay), delay(SoundDelay.now()), false, () -> open(this::soundDelay));
        row(text(R.string.player_speed), speed(player.getPlaybackParameters().speed), false, () -> open(this::speeds));
        row(text(R.string.player_repeat), text(repeat(player.getRepeatMode())), false, () -> open(this::repeating));
        if (player.getMediaItemCount() > 1) {
            boolean shuffled = player.getShuffleModeEnabled();
            toggle(R.string.player_shuffle, shuffled, () -> player.setShuffleModeEnabled(!shuffled));
        }
        boolean cut = PlayerSettings.on(screen, PlayerSettings.CUT_BARS);
        toggle(R.string.player_cut_bars, cut, () -> {
            PlayerSettings.set(screen, PlayerSettings.CUT_BARS, !cut);
            screen.picture.bars.on(!cut);
        });
        boolean wave = PlayerSettings.on(screen, PlayerSettings.WAVE);
        toggle(R.string.player_wave, wave, () -> {
            PlayerSettings.set(screen, PlayerSettings.WAVE, !wave);
            screen.followWave();
        });
        PlayItem item = PlayItem.of(player.getCurrentMediaItem());
        if (item != null && screen.hasCuts() && player.getDuration() > 0) {
            Cuts c = CutStore.of(screen, item.file).cuts(player.getDuration());
            row(text(R.string.cuts_menu), c.isEmpty() ? text(R.string.cuts_all_of_it) : CutsSheet.clock(c.begins()) + " – " + CutsSheet.clock(c.ends(player.getDuration())), false, () -> {
                close();
                screen.showCuts();
            });
        }
        row(text(R.string.player_details), null, false, () -> open(this::details));
    }

    /** What's chosen of a kind, in words */
    private String selected(Player player, int type) {
        boolean any = false;
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != type) continue;
            for (int n = 0; n < g.length; n++) {
                any = true;
                if (g.isTrackSelected(n)) return called(g.getTrackFormat(n), 0);
            }
        }
        return text(any ? R.string.player_off : R.string.player_none);
    }

    private String called(Format f, int number) {
        List<String> parts = new ArrayList<>();
        if (f.label != null && !f.label.isEmpty()) parts.add(f.label);
        String what = f.channelCount > 0 ? PlayerTech.audio(f) : PlayerTech.language(f.language);
        if (what != null && !what.isEmpty() && !what.equals(f.label)) parts.add(what);
        return parts.isEmpty() ? text(R.string.player_track_number, Math.max(1, number)) : String.join(" · ", parts);
    }

    void subtitles() {
        tracks(C.TRACK_TYPE_TEXT, R.string.player_subtitles);
    }

    private void sound() {
        tracks(C.TRACK_TYPE_AUDIO, R.string.player_sound_track);
    }

    private void tracks(int type, int name) {
        MediaController player = screen.player();
        if (player == null) return;
        begin(name, false);
        boolean some = false;
        int number = 0;
        List<Runnable> found = new ArrayList<>();
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != type) continue;
            for (int n = 0; n < g.length; n++) {
                int track = n;
                boolean can = g.isTrackSupported(n), on = g.isTrackSelected(n);
                some |= on;
                String called = called(g.getTrackFormat(n), ++number);
                found.add(() -> row(can ? called : text(R.string.player_track_unplayable, called), null, on, !can ? null : () -> {
                    player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                            .setTrackTypeDisabled(type, false)
                            .setOverrideForType(new TrackSelectionOverride(g.getMediaTrackGroup(), track)).build());
                    close();
                }));
            }
        }
        if (type == C.TRACK_TYPE_TEXT && number > 0)
            row(text(R.string.player_off), null, !some, () -> {
                player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                        .clearOverridesOfType(type).setTrackTypeDisabled(type, true).build());
                close();
            });
        for (Runnable r : found) r.run();
        if (number == 0) row(text(R.string.player_none), null, false, null);
    }

    private void speeds() {
        MediaController player = screen.player();
        if (player == null) return;
        begin(R.string.player_speed, false);
        float is = player.getPlaybackParameters().speed;
        for (float s : new float[]{0.25f, 0.5f, 0.75f, 1, 1.25f, 1.5f, 2})
            row(speed(s), null, Math.abs(is - s) < 0.01f, () -> {
                player.setPlaybackSpeed(s);
                close();
            });
    }

    private String speed(float s) {
        if (Math.abs(s - 1) < 0.01f) return text(R.string.player_normal_speed);
        return (s == (int) s ? String.valueOf((int) s) : String.format(Locale.getDefault(), "%.2f", s).replaceAll("0$", "")) + "×";
    }

    private static int repeat(int mode) {
        return mode == Player.REPEAT_MODE_ALL ? R.string.player_repeat_all : mode == Player.REPEAT_MODE_ONE ? R.string.player_repeat_one : R.string.player_off;
    }

    private void repeating() {
        MediaController player = screen.player();
        if (player == null) return;
        begin(R.string.player_repeat, false);
        for (int mode : new int[]{Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL, Player.REPEAT_MODE_ONE})
            row(text(repeat(mode)), null, player.getRepeatMode() == mode, () -> {
                player.setRepeatMode(mode);
                close();
            });
    }

    // ---- Sound that's late

    private String delay(int ms) {
        return ms == 0 ? text(R.string.player_delay_none) : text(R.string.player_delay_value, ms);
    }

    void soundDelay() {
        begin(R.string.player_sound_delay, false);
        View v = LayoutInflater.from(dark).inflate(R.layout.player_sheet_delay, rows, false);
        rows.addView(v);
        SoundDelay.Output to = SoundDelay.output(screen);
        // Only Bluetooth has a value for everything: a cable or the phone's speaker has none, unless it gets its own
        boolean own = !to.bluetooth || SoundDelay.hasOwn(screen, to);
        int is = SoundDelay.of(screen, to);
        ((TextView) v.findViewById(R.id.delay_output)).setText(text(R.string.player_output_now, name(to)));
        ((TextView) v.findViewById(R.id.delay_value)).setText(delay(SoundDelay.now()));
        LinearLayout buttons = v.findViewById(R.id.delay_buttons);
        for (int by : new int[]{-5 * SoundDelay.STEP, -SoundDelay.STEP, SoundDelay.STEP, 5 * SoundDelay.STEP}) {
            TextView b = new TextView(dark, null, 0, R.style.PlayerTextAction);
            b.setGravity(android.view.Gravity.CENTER);
            b.setTextSize(17);
            step(b, by, () -> SoundDelay.set(screen, to, is + by, own));
            buttons.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        MaterialSwitch mine = v.findViewById(R.id.delay_own);
        mine.setVisibility(to.bluetooth ? View.VISIBLE : View.GONE);
        mine.setText(text(R.string.player_delay_for_this, name(to)));
        mine.setChecked(own);
        mine.setOnCheckedChangeListener((x, on) -> {
            SoundDelay.setOwn(screen, to, on);
            soundDelay();
        });
        v.findViewById(R.id.delay_for_all).setVisibility(to.bluetooth && !own ? View.VISIBLE : View.GONE);
        // The screen's own delay, whatever the sound goes to
        boolean high = screen.panel.isHigh();
        v.findViewById(R.id.delay_4k).setVisibility(high ? View.VISIBLE : View.GONE);
        int extra = SoundDelay.inFullSize(screen);
        ((TextView) v.findViewById(R.id.delay_4k_value)).setText(
                extra == 0 ? text(R.string.player_delay_full_size_none) : text(R.string.player_delay_full_size, delay(extra)));
        step(v.findViewById(R.id.delay_4k_less), -SoundDelay.SMALL_STEP, () -> SoundDelay.setInFullSize(screen, extra - SoundDelay.SMALL_STEP));
        step(v.findViewById(R.id.delay_4k_more), SoundDelay.SMALL_STEP, () -> SoundDelay.setInFullSize(screen, extra + SoundDelay.SMALL_STEP));
        View reset = v.findViewById(R.id.delay_reset);
        reset.setVisibility(is == 0 && (!high || extra == SoundDelay.USUAL_IN_FULL_SIZE) ? View.GONE : View.VISIBLE);
        reset.setOnClickListener(x -> {
            SoundDelay.set(screen, to, 0, own);
            if (high) SoundDelay.setInFullSize(screen, SoundDelay.USUAL_IN_FULL_SIZE);
            soundDelay();
        });
    }

    private void step(TextView b, int by, Runnable does) {
        b.setText(String.format(Locale.getDefault(), "%+d", by));
        b.setOnClickListener(v -> {
            does.run();
            soundDelay();
        });
    }

    private String name(SoundDelay.Output to) {
        if (!to.name.isEmpty()) return to.name;
        boolean wired = to.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || to.type == AudioDeviceInfo.TYPE_WIRED_HEADSET;
        return text(wired ? R.string.player_output_wired : R.string.player_output_phone);
    }

    // ---- Technical details

    void details() {
        begin(R.string.player_details, false);
        TextView t = new TextView(dark);
        t.setPadding(controls.dp(16), 0, controls.dp(16), controls.dp(8));
        t.setTextColor(androidx.core.content.ContextCompat.getColor(screen, R.color.player_text));
        t.setTextSize(14);
        t.setLineSpacing(0, 1.15f);
        t.setText(String.join("\n", facts()));
        t.setTextIsSelectable(true);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        rows.addView(t);
        Now is = Now.INSTANCE;
        String mime = is.videoFormat == null ? null : is.videoFormat.sampleMimeType;
        boolean own = PlayerService.decodesOwn(mime);
        if (own || (Soft.decoder(mime) != null && is.videoDecoder != null && !is.videoDecoder.startsWith(Soft.NAME)))
            row(text(R.string.player_decode_own), text(R.string.player_decode_own_about), own, () -> {
                PlayerService.decodeOwn(mime, !own);
                close();
            });
    }

    @NonNull
    private List<String> facts() {
        Now is = Now.INSTANCE;
        VideoPicture picture = screen.picture;
        Panel panel = screen.panel;
        List<String> lines = new ArrayList<>();
        String unknown = text(R.string.player_unknown);
        lines.add(text(R.string.player_info_video, is.videoFormat == null ? unknown : PlayerTech.video(is.videoFormat)));
        Boolean hardware = Decoders.hardware(is.videoDecoder);
        if (hardware != null) {
            lines.add(text(R.string.player_info_decoder, text(hardware ? R.string.player_decoder_hardware : R.string.player_decoder_software), is.videoDecoder));
            if (!hardware && !PlayerService.decodesOwn(is.videoFormat == null ? null : is.videoFormat.sampleMimeType) && is.videoFormat != null && is.videoFormat.sampleMimeType != null)
                lines.add(text(Decoders.hasHardware(is.videoFormat.sampleMimeType) ? R.string.player_info_software_refused : R.string.player_info_software_no_hardware));
        }
        Bars cut = picture.bars.now();
        if (picture.isThere()) lines.add(text(R.string.player_info_shown, picture.shownWidth(), picture.shownHeight()));
        if (cut.any() && picture.zoom.step() != Zoom.Step.BARS)
            lines.add(text(R.string.player_info_bars_cut, picture.zoom.pictureW(), picture.zoom.pictureH()));
        else if (picture.bars.moving()) lines.add(text(R.string.player_info_bars_move));
        lines.add(text(panel.isHigh() ? R.string.player_info_panel_full
                       : picture.isThere() && panel.hasHigh() && !screen.worth4k() ? R.string.player_info_panel_enough
                       : R.string.player_info_panel, panel.now()));
        lines.add(text(R.string.player_info_dropped, is.dropped));
        OnTime.Said said = OnTime.said;
        lines.add(said == null ? text(OnTime.silent ? R.string.player_info_timing_silent : R.string.player_info_timing_not_yet)
                  : said.soonerMs == 0 ? text(R.string.player_info_timing, Math.round(said.lateMs))
                  : text(R.string.player_info_timing_corrected, Math.round(said.lateMs), Math.round(said.soonerMs)));
        lines.add(text(R.string.player_info_sound, (is.audioFormat == null ? unknown : PlayerTech.audio(is.audioFormat))
                                                     + (is.audioDecoder != null && is.audioDecoder.startsWith(Soft.NAME) ? " · " + is.audioDecoder : "")));
        lines.add(text(R.string.player_info_output, name(SoundDelay.output(screen)),
                       SoundDelay.now() == 0 ? text(R.string.player_delay_none_inside) : delay(SoundDelay.now())));
        return lines;
    }
}
