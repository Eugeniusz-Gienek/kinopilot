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
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * All music videos in Kodi's library with what's known about their beginnings and ends, and two buttons to ask SponsorBlock
 * about them all. What isn't clear can be cleared up right there.
 */
public final class CutListFragment extends Fragment implements CutSweep.Listener, CutStore.Changed, KodiSkips.Listener {
    private static final int ALL = 0, MARKED = 1, UNCLEAR = 2, NONE = 3, NEW = 4;
    private static final int[] CHIPS = {R.id.cut_list_all, R.id.cut_list_marked, R.id.cut_list_unclear, R.id.cut_list_none, R.id.cut_list_new},
            NAMES = {R.string.cuts_all_all, R.string.cuts_all_marked, R.string.cuts_all_unclear, R.string.cuts_all_none, R.string.cuts_all_new};
    private static final String SHOWS = "shows";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Rows rows = new Rows();
    /** Null: Kodi hasn't told yet */
    @Nullable private List<CutSweep.Clip> clips;
    private Map<String, CutStore.Known> known = new HashMap<>();
    private final List<CutSweep.Clip> shown = new ArrayList<>();
    private int shows = ALL;
    @Nullable private HostInfo host;
    private TextView says;
    private LinearProgressIndicator bar;
    private Button news, all, stop, again;
    private View chips, kodi;
    private TextView kodiSays;
    private LinearProgressIndicator kodiBar;
    private Button kodiSave, kodiRemove;
    /** Of those that are shown, the ones that can be asked about again */
    private final Set<String> these = new HashSet<>();
    private int marked, fresh;
    private final Chip[] filters = new Chip[CHIPS.length];
    /** Kodi's list is on its way, because somebody wants to know whether there's something new, and then there wasn't */
    private boolean looking, nothingNew;
    private boolean failed;
    private final Runnable refresh = this::refresh;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        RecyclerView list = (RecyclerView) inflater.inflate(R.layout.fragment_cut_list, container, false);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        View v = inflater.inflate(R.layout.cut_list_header, list, false);
        says = v.findViewById(R.id.cut_list_says);
        bar = v.findViewById(R.id.cut_list_bar);
        news = v.findViewById(R.id.cut_list_ask_new);
        all = v.findViewById(R.id.cut_list_ask_all);
        stop = v.findViewById(R.id.cut_list_stop);
        again = v.findViewById(R.id.cut_list_again);
        chips = v.findViewById(R.id.cut_list_chips);
        kodi = v.findViewById(R.id.cut_list_kodi);
        kodiSays = v.findViewById(R.id.cut_list_kodi_says);
        kodiBar = v.findViewById(R.id.cut_list_kodi_bar);
        kodiSave = v.findViewById(R.id.cut_list_kodi_save);
        kodiRemove = v.findViewById(R.id.cut_list_kodi_remove);
        kodiSave.setOnClickListener(x -> saveOnKodi());
        kodiRemove.setOnClickListener(x -> removeFromKodi());
        news.setOnClickListener(x -> {
            if (fresh > 0) ask(false, null);
            else lookForNew();
        });
        all.setOnClickListener(x -> ask(true, shows == ALL ? null : new HashSet<>(these)));
        stop.setOnClickListener(x -> {
            CutSweep.stop();
            stop.setEnabled(false);
        });
        again.setOnClickListener(x -> lookForNew());
        if (state != null) shows = state.getInt(SHOWS);
        for (int n = 0; n < CHIPS.length; n++) {
            int which = n;
            Chip chip = filters[n] = v.findViewById(CHIPS[n]);
            chip.setChecked(n == shows);
            chip.setOnClickListener(x -> {
                shows = which;
                refresh();
            });
        }
        list.setAdapter(new ConcatAdapter(new Head(v), rows));
        list.setItemAnimator(null);
        return list;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(SHOWS, shows);
    }

    @Override
    public void onStart() {
        super.onStart();
        host = HostManager.getInstance(requireContext()).getHostInfo();
        CutSweep.listen(this);
        CutStore.listen(this);
        KodiSkips.listen(this);
        if (host != null) KodiSkips.look(requireContext(), host);
        nothingNew = false;
        load();
    }

    @Override
    public void onStop() {
        super.onStop();
        CutSweep.leave(this);
        CutStore.leave(this);
        KodiSkips.leave(this);
        main.removeCallbacksAndMessages(null);
    }

    /** What Kodi has by now. If something of it hasn't been checked yet, that's done right away */
    private void lookForNew() {
        looking = true;
        nothingNew = false;
        load();
    }

    private void load() {
        HostInfo h = host;
        if (h == null) return;
        failed = false;
        refresh();
        new Thread(() -> {
            List<CutSweep.Clip> is = null;
            try {
                is = CutSweep.clips(h);
            } catch (Exception e) {
                android.util.Log.i("CutList", "No Kodi: " + e.getClass().getSimpleName());
            }
            List<CutSweep.Clip> them = is;
            main.post(() -> {
                failed = them == null;
                if (them != null) clips = them;
                boolean wanted = looking && !failed;
                looking = false;
                refresh();
                if (!wanted || !isAdded() || CutSweep.runs()) return;
                if (fresh > 0) {
                    ask(false, null);
                } else {
                    nothingNew = true;
                    refresh();
                }
            });
        }, "cut-list").start();
    }

    // ---- What's going on

    @Override
    public void changed() {
        later();
    }

    @Override
    public void changed(String file) {
        later();
    }

    /** They come quickly when it asks about all of them */
    private void later() {
        main.removeCallbacks(refresh);
        main.postDelayed(refresh, 100);
    }

    private static int kind(CutSweep.Clip c, CutStore.Known k) {
        if (!k.cuts(c.lengthMs).isEmpty()) return MARKED;
        if (k.own != null) return NONE;
        if (k.askedAt == 0) return NEW;
        return k.video == null ? UNCLEAR : NONE;
    }

    private void refresh() {
        if (!isAdded() || getView() == null) return;
        known = CutStore.all(requireContext());
        int[] count = new int[CHIPS.length];
        int asked = 0, never = 0;
        fresh = 0;
        long now = System.currentTimeMillis(), since = CutSweep.unfinished(requireContext());
        int before = shown.size();
        shown.clear();
        these.clear();
        if (clips != null) for (CutSweep.Clip c : clips) {
            CutStore.Known k = CutStore.in(known, c.file);
            int kind = kind(c, k);
            count[ALL]++;
            count[kind]++;
            if (c.isNew(k, now, since)) fresh++;
            if (k.askedAt > 0 && k.own == null) asked++;
            if (kind == NEW && !c.canBe()) never++;
            if (shows != ALL && shows != kind) continue;
            shown.add(c);
            if (k.own == null && c.canBe()) these.add(c.file);
        }
        marked = count[MARKED];
        for (int n = 0; n < CHIPS.length; n++) filters[n].setText(getString(NAMES[n], count[n]));
        // Not "everything has changed": that would take the buttons above away from under somebody's finger
        int both = Math.min(before, shown.size());
        if (before > both) rows.notifyItemRangeRemoved(both, before - both);
        if (shown.size() > both) rows.notifyItemRangeInserted(both, shown.size() - both);
        rows.notifyItemRangeChanged(0, both);

        boolean runs = CutSweep.runs();
        boolean loads = looking || clips == null && !failed;
        if (runs) nothingNew = false;
        bar.setVisibility(runs || loads ? View.VISIBLE : View.GONE);
        boolean unknown = !runs || CutSweep.total() == 0;
        if (bar.isIndeterminate() != unknown) {
            // It can't change from one to the other while it's seen
            bar.setVisibility(View.INVISIBLE);
            bar.setIndeterminate(unknown);
            if (runs || loads) bar.setVisibility(View.VISIBLE);
        }
        if (!unknown) {
            bar.setMax(CutSweep.total());
            bar.setProgressCompat(CutSweep.done(), false);
        }
        stop.setVisibility(runs ? View.VISIBLE : View.GONE);
        if (!runs) stop.setEnabled(true);
        // It's always there: without it nobody would know whether everything is done, or how to find out
        news.setVisibility(!runs && clips != null && !failed ? View.VISIBLE : View.GONE);
        news.setEnabled(!looking);
        boolean goesOn = since > 0 || !CutSweep.some() && (CutSweep.end() == CutSweep.End.STOPPED || CutSweep.end() == CutSweep.End.NO_ANSWER);
        news.setText(fresh == 0 ? getString(R.string.cuts_all_look) : getString(goesOn ? R.string.cuts_all_go_on : R.string.cuts_all_ask_new, fresh));
        all.setVisibility(!runs && asked > 0 && shows != NEW && (shows == ALL || !these.isEmpty()) ? View.VISIBLE : View.GONE);
        all.setText(shows == ALL ? getString(R.string.cuts_all_ask_all) : getString(R.string.cuts_all_ask_these, these.size()));
        again.setVisibility(!runs && failed ? View.VISIBLE : View.GONE);
        chips.setVisibility(count[ALL] > 0 ? View.VISIBLE : View.GONE);
        says.setText(text(runs, goesOn, never, count));
        refreshKodi();
    }

    // ---- Kodi does it by itself

    private void refreshKodi() {
        KodiSkips.There there = KodiSkips.there(host);
        boolean runs = KodiSkips.runs(), wanted = KodiSkips.wanted(requireContext(), host), can = there == KodiSkips.There.YES;
        kodi.setVisibility(runs || can || there == KodiSkips.There.TOO_OLD ? View.VISIBLE : View.GONE);
        kodiBar.setVisibility(runs ? View.VISIBLE : View.GONE);
        if (KodiSkips.total() > 0) {
            kodiBar.setMax(KodiSkips.total());
            kodiBar.setProgressCompat(KodiSkips.done(), false);
        }
        kodiSave.setVisibility(!runs && can && (wanted || marked > 0) ? View.VISIBLE : View.GONE);
        kodiSave.setText(wanted ? R.string.cuts_kodi_compare : R.string.cuts_kodi_save);
        kodiRemove.setVisibility(!runs && can && (wanted || KodiSkips.files() > 0) ? View.VISIBLE : View.GONE);
        kodiSays.setText(kodiText(runs, wanted, can));
    }

    private String kodiText(boolean runs, boolean wanted, boolean can) {
        if (runs) return KodiSkips.total() == 0 ? getString(R.string.cuts_all_begins) : getString(R.string.cuts_kodi_saving, KodiSkips.done(), KodiSkips.total());
        if (!can) return getString(R.string.cuts_kodi_old);
        StringBuilder b = new StringBuilder();
        KodiSkips.Sum s = KodiSkips.sum();
        KodiSkips.End end = KodiSkips.end();
        if (end == KodiSkips.End.NO_ANSWER || end == KodiSkips.End.NO_KODI) b.append(getString(R.string.cuts_kodi_no_answer)).append('\n');
        if (end == KodiSkips.End.REMOVED) b.append(getString(R.string.cuts_kodi_removed, s.removed)).append('\n');
        b.append(wanted ? getString(R.string.cuts_kodi_on, KodiSkips.files()) : getString(R.string.cuts_kodi_about));
        if (s.newer > 0) b.append('\n').append(getString(R.string.cuts_kodi_newer, s.newer));
        if (s.theirs > 0) b.append('\n').append(getString(R.string.cuts_kodi_theirs, s.theirs));
        if (s.failed > 0) b.append('\n').append(getString(R.string.cuts_kodi_failed, s.failed));
        return b.toString();
    }

    private void saveOnKodi() {
        HostInfo h = host;
        Context c = requireContext();
        if (h == null) return;
        if (KodiSkips.wanted(c, h)) {
            KodiSkips.save(c, h);
            return;
        }
        // It puts files next to the videos. Nobody should have to find out about that later
        new MaterialAlertDialogBuilder(c).setTitle(R.string.cuts_kodi_save_title).setMessage(getString(R.string.cuts_kodi_save_about, marked))
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.cuts_kodi_save, (d, w) -> KodiSkips.save(c, h)).show();
    }

    private void removeFromKodi() {
        HostInfo h = host;
        Context c = requireContext();
        if (h == null) return;
        new MaterialAlertDialogBuilder(c).setTitle(R.string.cuts_kodi_remove_title).setMessage(getString(R.string.cuts_kodi_remove_about, KodiSkips.files()))
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.cuts_kodi_remove, (d, w) -> KodiSkips.remove(c, h)).show();
    }

    private String text(boolean runs, boolean goesOn, int never, int[] count) {
        if (runs) return CutSweep.total() == 0 ? getString(R.string.cuts_all_begins) : getString(R.string.cuts_all_so_far, CutSweep.done(), CutSweep.total())
                + "\n" + (CutSweep.waits() ? getString(R.string.cuts_all_waits) : CutSweep.current() == null ? "" : CutSweep.current());
        if (host == null || failed) return getString(R.string.cuts_all_no_kodi);
        if (clips == null || looking) return getString(R.string.cuts_all_loads);
        if (clips.isEmpty()) return getString(R.string.cuts_all_no_clips);
        String how = "";
        boolean some = CutSweep.some();
        if (some && (CutSweep.end() == CutSweep.End.STOPPED || CutSweep.end() == CutSweep.End.NO_ANSWER)) how = getString(R.string.cuts_all_some, CutSweep.done(), CutSweep.total());
        else switch (CutSweep.end()) {
            case DONE: how = getString(R.string.cuts_all_done, CutSweep.done(), CutSweep.marked()); break;
            case STOPPED: how = getString(R.string.cuts_all_stopped, CutSweep.done(), CutSweep.total()); break;
            case NO_ANSWER: how = getString(R.string.cuts_all_no_answer, CutSweep.done(), CutSweep.total()); break;
            case NO_KODI: how = getString(R.string.cuts_all_no_kodi); break;
            default:
        }
        List<String> all = new ArrayList<>();
        if (nothingNew) all.add(getString(R.string.cuts_all_nothing_new));
        else if (!how.isEmpty()) all.add(how);
        all.add(getString(R.string.cuts_all_checked, count[ALL] - count[NEW], count[ALL], count[MARKED]));
        if (never > 0) all.add(getString(R.string.cuts_all_never, never));
        if (how.isEmpty() && fresh > 0) all.add(getString(goesOn ? R.string.cuts_all_unfinished : R.string.cuts_all_about));
        else if (count[UNCLEAR] > 0) all.add(getString(R.string.cuts_all_help) + (shows == UNCLEAR ? " " + getString(R.string.cuts_all_not_there, getString(R.string.cuts_whole)) : ""));
        return android.text.TextUtils.join("\n", all);
    }

    // ---- What somebody wants

    private void ask(boolean again, @Nullable Set<String> only) {
        HostInfo h = host;
        if (h == null) return;
        Context c = requireContext();
        if (!PlayerSettings.on(c, PlayerSettings.SPONSORBLOCK) || !PlayerSettings.on(c, PlayerSettings.CUTS)) {
            new MaterialAlertDialogBuilder(c).setTitle(R.string.cuts_all_off_title).setMessage(R.string.cuts_setting_sponsorblock_about)
                    .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.cuts_switch_on, (d, w) -> {
                        PlayerSettings.set(c, PlayerSettings.CUTS, true);
                        PlayerSettings.set(c, PlayerSettings.SPONSORBLOCK, true);
                        CutSweep.start(c, h, again, only);
                    }).show();
            return;
        }
        if (!again || only != null) {
            CutSweep.start(c, h, again, only);
            return;
        }
        new MaterialAlertDialogBuilder(c).setTitle(R.string.cuts_all_again_title).setMessage(R.string.cuts_all_again_about)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.cuts_all_ask_all, (d, w) -> CutSweep.start(c, h, true)).show();
    }

    private void open(CutSweep.Clip clip) {
        HostInfo h = host;
        if (h == null) return;
        Context c = requireContext();
        CutStore.Known k = CutStore.in(known, clip.file);
        long length = k.lengthMs > 0 ? k.lengthMs : clip.lengthMs;
        List<String> what = new ArrayList<>();
        List<Runnable> does = new ArrayList<>();
        if (k.own == null) {
            what.add(getString(R.string.cuts_all_this_again));
            does.add(() -> {
                note(clip, R.string.cuts_asking);
                CutFinder.ask(c, h, clip.file, length, r -> answered(clip, r));
            });
            what.add(getString(R.string.cuts_all_which));
            does.add(() -> choose(h, clip, length));
            what.add(getString(R.string.cuts_whole));
            does.add(() -> CutStore.keepOwn(c, clip.file, length, Cuts.NONE));
        } else {
            what.add(getString(R.string.cuts_all_not_mine));
            does.add(() -> CutStore.keepOwn(c, clip.file, length, null));
        }
        new MaterialAlertDialogBuilder(c).setTitle(clip.name).setItems(what.toArray(new String[0]), (d, n) -> does.get(n).run()).show();
    }

    private void choose(HostInfo h, CutSweep.Clip clip, long length) {
        Context c = requireContext();
        note(clip, R.string.cuts_asking);
        CutChooser.show(c, h, clip.file, length, () -> note(clip, 0), (video, on) -> {
            note(clip, R.string.cuts_asking);
            CutFinder.is(c, h, clip.file, length, video, on, r -> answered(clip, r));
        });
    }

    private void answered(CutSweep.Clip clip, CutFinder.Result r) {
        note(clip, r == CutFinder.Result.NO_ANSWER ? R.string.cuts_no_answer : 0);
    }

    /** What's going on with one of them right now, in its row */
    private final Map<String, Integer> notes = new HashMap<>();

    private void note(CutSweep.Clip clip, @StringRes int what) {
        if (what == 0) notes.remove(clip.file);
        else notes.put(clip.file, what);
        refresh();
    }

    private String status(CutSweep.Clip c) {
        Integer note = notes.get(c.file);
        if (note != null) return getString(note);
        CutStore.Known k = CutStore.in(known, c.file);
        Cuts cuts = k.cuts(c.lengthMs);
        if (!cuts.isEmpty()) {
            long length = k.lengthMs;
            String where = CutChooser.seconds(cuts.begins()) + " – " + CutChooser.seconds(cuts.ends(length)) + (cuts.between(length).isEmpty() ? "" : " " + getString(R.string.cuts_all_and_between));
            return getString(k.own != null ? R.string.cuts_all_is_mine : R.string.cuts_all_is_marked, where, CutChooser.seconds(cuts.length()));
        }
        if (k.own != null) return getString(R.string.cuts_whole_by_you);
        if (k.askedAt == 0) return getString(c.canBe() ? R.string.cuts_all_is_new : R.string.cuts_all_is_no_clip);
        return getString(k.video == null ? R.string.cuts_all_is_unclear : R.string.cuts_all_is_none);
    }

    /** One row with everything that's above the list */
    private static final class Head extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final View head;

        Head(View head) {
            this.head = head;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            RecyclerView.ViewHolder h = new RecyclerView.ViewHolder(head) { };
            // There's only this one, and it's written to while it's out of sight, too
            h.setIsRecyclable(false);
            return h;
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int n) { }

        @Override
        public int getItemCount() {
            return 1;
        }
    }

    private final class Rows extends RecyclerView.Adapter<Row> {
        @NonNull
        @Override
        public Row onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new Row(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_cuts_video, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Row row, int n) {
            CutSweep.Clip c = shown.get(n);
            row.name.setText(c.name);
            row.status.setText(status(c));
            row.itemView.setOnClickListener(v -> open(c));
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }

    private static final class Row extends RecyclerView.ViewHolder {
        final TextView name, status;

        Row(View v) {
            super(v);
            name = v.findViewById(android.R.id.text1);
            status = v.findViewById(android.R.id.text2);
            android.util.TypedValue ripple = new android.util.TypedValue();
            v.getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
            v.setBackgroundResource(ripple.resourceId);
            // In line with what's above it, and not as in a dialog
            int side = Math.round(16 * v.getResources().getDisplayMetrics().density);
            v.setPaddingRelative(side, v.getPaddingTop(), side, v.getPaddingBottom());
        }
    }
}
