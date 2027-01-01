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

import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.media3.extractor.DefaultExtractorsFactory;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.ui.sections.file.FileListView;

import java.util.Locale;

/**
 * Where the music begins and ends in the video that plays, on the phone or on Kodi: by hand, with the wave of its sound to
 * go by, and with what SponsorBlock knows. Nothing is jumped over as long as this is open.
 */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class CutsSheet extends BottomSheetDialogFragment {
    private static final String TAG = "cuts", FILE = "file", TITLE = "title", HOST = "host", ON_KODI = "on_kodi",
            BEGINS = "begins", ENDS = "ends", BETWEEN = "between", MINE = "mine";
    private static final long TICK_MS = 200, STEP_MS = 500, BEFORE_END_MS = 5000, ROOM_MS = 300, WORTH_MS = 1500;

    /** The one it's about, while it's open */
    @Nullable private static String open;

    static boolean isAbout(@Nullable String file) {
        return open != null && CutStore.same(open, file);
    }

    /** @param context A screen's */
    public static void show(@NonNull Context context, int hostId, @NonNull String file, @Nullable String title, boolean onKodi) {
        while (!(context instanceof FragmentActivity) && context instanceof ContextWrapper) context = ((ContextWrapper) context).getBaseContext();
        if (!(context instanceof FragmentActivity)) return;
        FragmentManager fragments = ((FragmentActivity) context).getSupportFragmentManager();
        if (fragments.isStateSaved() || fragments.findFragmentByTag(TAG) != null) return;
        Bundle b = new Bundle();
        b.putString(FILE, file);
        b.putString(TITLE, title);
        b.putInt(HOST, hostId);
        b.putBoolean(ON_KODI, onKodi);
        CutsSheet s = new CutsSheet();
        s.setArguments(b);
        s.show(fragments, TAG);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private String file;
    private HostInfo host;
    private CutsDeck deck;
    private CutsBar bar;
    private TextView beginsAt, endsAt, says;
    private Button does;
    private MaterialSwitch middle;
    private View save, whole;
    private long length, begins, ends;
    private Cuts between = Cuts.NONE;
    /** Somebody has moved something: nothing else does any more */
    private boolean mine, ready, suggested;
    @Nullable private Wave wave;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return inflater.inflate(R.layout.cuts_sheet, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle state) {
        super.onViewCreated(v, state);
        Bundle b = requireArguments();
        file = b.getString(FILE, "");
        host = ResumePoints.host(requireContext(), b.getInt(HOST));
        ((TextView) v.findViewById(R.id.cuts_video)).setText(b.getString(TITLE));
        bar = v.findViewById(R.id.cuts_bar);
        beginsAt = v.findViewById(R.id.cuts_begins_at);
        endsAt = v.findViewById(R.id.cuts_ends_at);
        says = v.findViewById(R.id.cuts_says);
        does = v.findViewById(R.id.cuts_does);
        middle = v.findViewById(R.id.cuts_middle);
        save = v.findViewById(R.id.cuts_save);
        whole = v.findViewById(R.id.cuts_whole);
        bar.listen(new CutsBar.Moves() {
            @Override
            public void moved(long from, long to) {
                set(from, to);
            }

            @Override
            public void touched(long ms) {
                deck.playFrom(ms);
            }
        });
        on(v, R.id.cuts_begins_play, () -> deck.playFrom(begins));
        on(v, R.id.cuts_begins_less, () -> set(begins - STEP_MS, ends));
        on(v, R.id.cuts_begins_more, () -> set(begins + STEP_MS, ends));
        on(v, R.id.cuts_begins_here, () -> {
            if (deck.at() >= 0) set(Math.min(deck.at(), ends - CutsBar.LEAST_MS), ends);
        });
        on(v, R.id.cuts_ends_play, () -> deck.playFrom(Math.max(0, ends - BEFORE_END_MS)));
        on(v, R.id.cuts_ends_less, () -> set(begins, ends - STEP_MS));
        on(v, R.id.cuts_ends_more, () -> set(begins, ends + STEP_MS));
        on(v, R.id.cuts_ends_here, () -> {
            if (deck.at() >= 0) set(begins, Math.max(deck.at(), begins + CutsBar.LEAST_MS));
        });
        on(v, R.id.cuts_by_sound, this::bySound);
        on(v, R.id.cuts_by_sponsorblock, this::askSponsorBlock);
        on(v, R.id.cuts_save, this::save);
        on(v, R.id.cuts_whole, () -> {
            CutStore.keepOwn(requireContext(), file, length, Cuts.NONE);
            dismiss();
        });
        middle.setOnCheckedChangeListener((x, on) -> show());
        if (state != null && state.getLong(ENDS) > 0) {
            begins = state.getLong(BEGINS);
            ends = state.getLong(ENDS);
            between = Cuts.parse(state.getString(BETWEEN));
            mine = state.getBoolean(MINE);
        }
        if (host == null) {
            dismiss();
            return;
        }
        deck = b.getBoolean(ON_KODI) ? new CutsDeck.OnKodi(HostManager.getInstance(requireContext()).getConnection(), main, file) : new CutsDeck.OnPhone(file);
        say(getString(R.string.cuts_waiting), 0, null);
        show();
    }

    private static void on(View all, int id, Runnable does) {
        View v = all.findViewById(id);
        if (v.getContentDescription() != null) TooltipCompat.setTooltipText(v, v.getContentDescription());
        v.setOnClickListener(x -> does.run());
    }

    @Override
    public void onStart() {
        super.onStart();
        open = file;
        main.post(tick);
        BottomSheetDialog d = (BottomSheetDialog) getDialog();
        if (d == null) return;
        d.getBehavior().setSkipCollapsed(true);
        d.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    @Override
    public void onStop() {
        super.onStop();
        main.removeCallbacks(tick);
        open = null;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (deck != null) deck.close();
        main.removeCallbacksAndMessages(null);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong(BEGINS, begins);
        out.putLong(ENDS, ends);
        out.putString(BETWEEN, between.toString());
        out.putBoolean(MINE, mine);
    }

    // ---- While it's open

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            main.postDelayed(this, TICK_MS);
            if (deck == null) return;
            if (!ready) {
                length = deck.length();
                if (length <= 0) return;
                ready();
            }
            bar.at(deck.at());
            listen();
        }
    };

    private void ready() {
        ready = true;
        CutStore.Known known = CutStore.of(requireContext(), file);
        if (ends <= 0) take(known.cuts(length));
        show();
        if (mine) begin();
        else if (known.own != null && !known.cuts(length).isEmpty()) say(getString(R.string.cuts_by_you), 0, null);
        else if (known.own != null) say(getString(R.string.cuts_whole_by_you), 0, null);
        else if (!known.cuts(length).isEmpty()) say(getString(R.string.cuts_by_others), 0, null);
        else begin();
        if (!PlayerSettings.on(requireContext(), PlayerSettings.CUTS)) say(getString(R.string.cuts_are_off), R.string.cuts_switch_on, () -> {
            PlayerSettings.set(requireContext(), PlayerSettings.CUTS, true);
            begin();
        });
    }

    private void begin() {
        say(getString(R.string.cuts_how), 0, null);
    }

    private void take(Cuts c) {
        begins = c.begins();
        ends = c.ends(length);
        between = c.between(length);
        middle.setChecked(true);
    }

    private void set(long from, long to) {
        if (!ready) return;
        mine = true;
        begins = Math.max(0, Math.min(from, length - CutsBar.LEAST_MS));
        ends = Math.min(length, Math.max(to, begins + CutsBar.LEAST_MS));
        show();
    }

    private Cuts chosen() {
        return Cuts.around(begins, ends, length, middle.isChecked() ? between : Cuts.NONE);
    }

    private void show() {
        beginsAt.setText(clock(begins));
        endsAt.setText(clock(ends));
        middle.setVisibility(between.isEmpty() ? View.GONE : View.VISIBLE);
        middle.setText(getString(R.string.cuts_in_between, clock(between.length())));
        save.setEnabled(ready);
        whole.setEnabled(ready);
        bar.show(wave, length, begins, ends, middle.isChecked() ? between : Cuts.NONE);
    }

    static String clock(long ms) {
        long tenths = Math.round(ms / 100.);
        return String.format(Locale.getDefault(), "%d:%02d%c%d", tenths / 600, tenths / 10 % 60, java.text.DecimalFormatSymbols.getInstance().getDecimalSeparator(), tenths % 10);
    }

    private void say(String what, int button, @Nullable Runnable it) {
        says.setText(what);
        does.setVisibility(it == null ? View.GONE : View.VISIBLE);
        if (it == null) return;
        does.setText(button);
        does.setOnClickListener(v -> it.run());
    }

    private void save() {
        CutStore.keepOwn(requireContext(), file, length, chosen());
        Toast.makeText(requireContext(), R.string.cuts_saved, Toast.LENGTH_SHORT).show();
        dismiss();
    }

    // ---- By its sound

    private void listen() {
        ConnectivityManager net = requireContext().getSystemService(ConnectivityManager.class);
        Wave w = Waves.of(requireContext(), host.getAddress() + "|" + file + "|" + length / 1000, Uri.parse(KodiStream.url(host, file)), KodiStream.dataSources(requireContext()),
                          new DefaultExtractorsFactory(), length, true, () -> net != null && net.isActiveNetworkMetered(), true);
        // The phone's player says itself when it can do without the network for a moment
        if (requireArguments().getBoolean(ON_KODI)) Waves.easy();
        if (w != wave) {
            wave = w;
            show();
        }
        if (suggested || w.state() == Wave.State.LISTENING) return;
        suggested = true;
        bar.invalidate();
        // Something to begin with, unless there's something already
        CutStore.Known known = CutStore.of(requireContext(), file);
        if (!mine && known.own == null && known.cuts(length).isEmpty()) bySound(false);
    }

    private void bySound() {
        if (!ready) return;
        if (wave != null && wave.state() == Wave.State.LISTENING) say(getString(R.string.cuts_listening), 0, null);
        else bySound(true);
    }

    private void bySound(boolean asked) {
        long[] music = wave == null ? null : wave.music(length);
        long from = music == null ? 0 : Math.max(0, music[0] - ROOM_MS), to = music == null ? length : Math.min(length, music[1] + ROOM_MS);
        boolean first = from >= WORTH_MS, last = length - to >= WORTH_MS;
        if (first || last) {
            begins = first ? from : 0;
            ends = last ? to : length;
            mine |= asked;
            show();
            say(getString(R.string.cuts_suggested), 0, null);
        } else if (asked) {
            say(getString(music == null ? R.string.cuts_no_wave : R.string.cuts_no_silence), 0, null);
        }
    }

    // ---- By those who have seen it before

    private void askSponsorBlock() {
        if (!ready) return;
        say(getString(R.string.cuts_asking), 0, null);
        CutFinder.ask(requireContext(), host, file, length, r -> answered(r, this::askSponsorBlock));
    }

    private void itIs(String video, @Nullable YouTube.Found on) {
        if (!ready) return;
        say(getString(R.string.cuts_asking), 0, null);
        CutFinder.is(requireContext(), host, file, length, video, on, r -> answered(r, () -> itIs(video, on)));
    }

    private void answered(CutFinder.Result r, Runnable again) {
        if (!isAdded() || getView() == null) return;
        switch (r) {
            case FOUND:
                take(CutStore.of(requireContext(), file).found);
                mine = true;
                show();
                say(getString(R.string.cuts_by_others), R.string.cuts_another_video, this::choose);
                break;
            case NOTHING:
                say(getString(R.string.cuts_nobody), R.string.cuts_another_video, this::choose);
                break;
            case WHICH_ONE:
                say(getString(R.string.cuts_which_one), R.string.cuts_choose, this::choose);
                break;
            default:
                say(getString(R.string.cuts_no_answer), R.string.live_view_try_again, again);
        }
    }

    /** What it could be, by what YouTube finds */
    private void choose() {
        does.setEnabled(false);
        CutFinder.choice(host, file, length, all -> {
            if (!isAdded() || getView() == null) return;
            does.setEnabled(true);
            if (all == null || all.isEmpty()) {
                askWhichOne();
                return;
            }
            Context c = requireContext();
            android.widget.ArrayAdapter<YouTube.Found> rows = new android.widget.ArrayAdapter<YouTube.Found>(c, R.layout.item_cuts_video, android.R.id.text1, all) {
                @NonNull
                @Override
                public View getView(int position, @Nullable View v, @NonNull ViewGroup parent) {
                    View row = super.getView(position, v, parent);
                    YouTube.Found f = all.get(position);
                    boolean same = Math.abs(f.lengthMs - length) <= CutStore.SAME_LENGTH_MS;
                    ((TextView) row.findViewById(android.R.id.text1)).setText(f.title);
                    ((TextView) row.findViewById(android.R.id.text2)).setText(f.by + " · " + seconds(f.lengthMs) + (same ? " · " + getString(R.string.cuts_as_long) : ""));
                    return row;
                }
            };
            new MaterialAlertDialogBuilder(c).setTitle(getString(R.string.cuts_choose_title, seconds(length)))
                    .setAdapter(rows, (d, n) -> itIs(all.get(n).id, all.get(n)))
                    .setNegativeButton(android.R.string.cancel, null).setNeutralButton(R.string.cuts_enter_link, (d, n) -> askWhichOne()).show();
        });
    }

    private static String seconds(long ms) {
        long s = Math.round(ms / 1000.);
        return String.format(Locale.getDefault(), "%d:%02d", s / 60, s % 60);
    }

    private void askWhichOne() {
        Context c = requireContext();
        EditText link = new EditText(c);
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        link.setHint("https://youtu.be/…");
        link.setSingleLine(true);
        FrameLayout room = new FrameLayout(c);
        int side = Math.round(24 * getResources().getDisplayMetrics().density);
        room.setPadding(side, side / 3, side, 0);
        room.addView(link);
        androidx.appcompat.app.AlertDialog d = new MaterialAlertDialogBuilder(c).setTitle(R.string.cuts_link_title).setMessage(R.string.cuts_link_about).setView(room)
                .setPositiveButton(R.string.cuts_link_use, null).setNegativeButton(android.R.string.cancel, null).setNeutralButton(R.string.cuts_link_look, null).create();
        d.setOnShowListener(x -> {
            d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
                String id = YouTube.idOfLink(link.getText().toString());
                if (id == null) {
                    link.setError(getString(R.string.cuts_link_wrong));
                    return;
                }
                d.dismiss();
                itIs(id, null);
            });
            // It stays open for when somebody comes back with the link
            d.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v -> lookOnYouTube());
        });
        d.show();
    }

    private void lookOnYouTube() {
        String name = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1).replaceFirst("\\.[A-Za-z0-9]{2,5}$", "");
        String[] parts = FileListView.artistTitleFromFileName(name + ".x");
        String what = parts == null ? name : parts[0] + " " + parts[1];
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results").buildUpon().appendQueryParameter("search_query", what).build()));
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, what));
            } catch (ActivityNotFoundException none) {
                Toast.makeText(requireContext(), R.string.cuts_no_browser, Toast.LENGTH_LONG).show();
            }
        }
    }
}
