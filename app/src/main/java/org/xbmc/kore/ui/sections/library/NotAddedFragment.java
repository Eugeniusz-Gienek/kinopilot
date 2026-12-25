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
package org.xbmc.kore.ui.sections.library;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.StyleRes;
import androidx.fragment.app.Fragment;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.phoneaudio.AddonOnTv;
import org.xbmc.kore.ui.sections.file.FileListView;
import org.xbmc.kore.ui.widgets.TvPad;
import org.xbmc.kore.utils.LibraryUpdater;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Kodi didn't take a video into its library: why, and every way there is to change that, with Kinopilot doing what it can.
 * For music videos that's the add-on that lets Kodi go by file names (see {@link FileNamesAddon}), from adding its repository
 * to using it for the folder; for any video an .nfo file, written here; and the providers that look things up. The page
 * keeps an eye on Kodi, whatever is done there or here, and says so once the video is in.
 */
public class NotAddedFragment extends Fragment {
    static final String FILE = "file", FOLDER = "folder", OTHERS = "others";
    private static final String FILM = "film", AGREED = "agreed";
    private static final long WATCH_MS = 4000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private String file, folder;
    private boolean film, repositoryAgreed;
    /** The .nfo is next to the video, null: not known yet */
    @Nullable private Boolean nfoThere;
    private LinearLayout page;
    /** The card of the add-on, and what it shows now */
    @Nullable private LinearLayout names;
    private String shown = "";
    @Nullable private TextInputEditText artist, title, year;
    private boolean started, busy, done;
    private int watching;

    private final ActivityResultLauncher<String> save =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/octet-stream"), this::write);

    @Override
    public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        file = requireArguments().getString(FILE);
        folder = requireArguments().getString(FOLDER);
        if (state != null) {
            film = state.getBoolean(FILM);
            repositoryAgreed = state.getBoolean(AGREED);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean(FILM, film);
        out.putBoolean(AGREED, repositoryAgreed);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        ScrollView scroll = new ScrollView(requireContext());
        page = new LinearLayout(requireContext());
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(16), dp(16), dp(96));
        scroll.addView(page);
        draw();
        return scroll;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        page = names = null;
        artist = title = year = null;
    }

    @Override
    public void onStart() {
        super.onStart();
        started = true;
        lookForNfo(null);
        watch(0);
    }

    @Override
    public void onStop() {
        super.onStop();
        started = false;
        watching++;
    }

    private HostConnection connection() {
        return HostManager.getInstance(requireContext()).getConnection();
    }

    // ---- What's on the page

    private void draw() {
        if (page == null) return;
        page.removeAllViews();
        names = null;
        shown = "";
        artist = title = year = null;
        if (done) {
            text(page, R.string.way_done_title, com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall);
            say(page, getString(R.string.way_done_text, NfoText.base(file)));
            button(page, R.string.way_done, true, () -> requireActivity().finish());
            return;
        }
        TextView name = say(page, file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1));
        name.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        int others = requireArguments().getInt(OTHERS);
        if (others > 0) say(page, getResources().getQuantityString(R.plurals.way_others, others, others));

        if (Boolean.TRUE.equals(nfoThere)) {
            LinearLayout card = card(R.string.way_nfo_title);
            say(card, getString(R.string.way_why_nfo));
            readButton(card);
        } else {
            say(page, getString(R.string.way_why));
        }

        MaterialButtonToggleGroup kind = new MaterialButtonToggleGroup(requireContext());
        kind.setSingleSelection(true);
        kind.setSelectionRequired(true);
        MaterialButton music = choice(R.string.way_music_video), movie = choice(R.string.way_film);
        kind.addView(music);
        kind.addView(movie);
        kind.check(film ? movie.getId() : music.getId());
        kind.addOnButtonCheckedListener((group, id, checked) -> {
            if (!checked || film == (id == movie.getId())) return;
            film = !film;
            draw();
            watch(0);
        });
        page.addView(kind, under(16));

        if (film) {
            say(card(R.string.way_film_title), getString(R.string.way_film_text));
        } else {
            LinearLayout card = card(R.string.way_names_title);
            say(card, getString(R.string.way_names_text));
            names = new LinearLayout(requireContext());
            names.setOrientation(LinearLayout.VERTICAL);
            card.addView(names);
            say(names, getString(R.string.way_asking));
        }
        if (!Boolean.TRUE.equals(nfoThere)) nfoCard();
        if (!film) say(card(R.string.way_online_title), getString(R.string.way_online_text));
        say(page, getString(R.string.way_without));
    }

    private void nfoCard() {
        LinearLayout card = card(R.string.way_nfo_title);
        say(card, getString(R.string.way_nfo_text));
        say(card, NfoText.fileName(file)).setTextIsSelectable(true);
        NfoText.Guess guess = film ? NfoText.film(file) : NfoText.musicVideo(file, FileListView.artistTitleFromFileName(NfoText.base(file)));
        if (!film) artist = field(card, R.string.way_artist, guess.artist, InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        title = field(card, R.string.way_title, guess.title, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (film) year = field(card, R.string.way_year, guess.year, 0);
        button(card, R.string.way_nfo_save, true, () -> {
            try {
                save.launch(NfoText.fileName(file));
            } catch (ActivityNotFoundException e) {
                copy();
            }
        });
        button(card, R.string.way_nfo_copy, false, this::copy);
        button(card, R.string.way_nfo_there, false, () -> lookForNfo(there -> {
            if (there) {
                draw();
                update(folder);
            } else {
                Toast.makeText(requireContext(), getString(R.string.way_nfo_missing, NfoText.fileName(file)), Toast.LENGTH_LONG).show();
            }
        }));
    }

    private static String value(@Nullable TextInputEditText field) {
        Editable text = field == null ? null : field.getText();
        return text == null ? "" : text.toString();
    }

    private String nfo() {
        return film ? NfoText.forFilm(value(title), value(year)) : NfoText.forMusicVideo(value(artist), value(title));
    }

    private void copy() {
        ClipboardManager board = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (board == null) return;
        board.setPrimaryClip(ClipData.newPlainText(NfoText.fileName(file), nfo()));
        Toast.makeText(requireContext(), R.string.way_nfo_copied, Toast.LENGTH_LONG).show();
    }

    private void write(@Nullable Uri where) {
        if (where == null || !isAdded()) return;
        try (OutputStream out = requireContext().getContentResolver().openOutputStream(where)) {
            if (out == null) throw new IOException();
            out.write(nfo().getBytes(StandardCharsets.UTF_8));
            Toast.makeText(requireContext(), R.string.way_nfo_saved, Toast.LENGTH_LONG).show();
        } catch (IOException | SecurityException e) {
            Toast.makeText(requireContext(), R.string.way_nfo_not_saved, Toast.LENGTH_LONG).show();
        }
    }

    private void readButton(LinearLayout card) {
        final TextView says = say(card, getString(R.string.way_read_how));
        button(card, R.string.way_read_now, true, () -> {
            says.setText(R.string.way_reading);
            InfoOnTv.read(connection(), main, folder, file, () -> started && !done, pressed -> {
                if (page == null || done) return;
                inLibrary(yes -> {
                    if (page == null || yes) return;
                    says.setText(pressed ? R.string.way_still_not : R.string.way_not_found_on_tv);
                    watch(0);
                });
            });
        });
    }

    // ---- The add-on's card

    private void showNames(FileNamesAddon.State state, String decides) {
        if (names == null || busy) return;
        String now = state + " " + decides + " " + repositoryAgreed;
        if (now.equals(shown)) return;
        shown = now;
        names.removeAllViews();
        final FileNamesAddon addon = new FileNamesAddon(connection(), main);
        switch (state) {
            case UNKNOWN_TO_KODI:
                if (repositoryAgreed) {
                    repositorySteps();
                } else {
                    say(names, getString(R.string.way_names_repository));
                    button(names, R.string.live_view_add_repo, true, this::askRepository);
                }
                break;
            case NOT_INSTALLED: {
                final TextView says = say(names, getString(R.string.way_names_install));
                button(names, R.string.live_view_install, true, () -> {
                    says.setText(R.string.way_names_opening);
                    AddonOnTv.show(connection(), main, FileNamesAddon.ID, FileNamesAddon.TYPE, "Music Videos by File Name",
                                   new String[]{FileNamesAddon.REPOSITORY}, () -> started && names != null,
                                   onItsPage -> says.setText(onItsPage ? R.string.way_names_on_page : R.string.way_names_not_on_page));
                });
                names.addView(new TvPad(requireContext()));
                break;
            }
            case SWITCHED_OFF:
                say(names, getString(R.string.way_names_off));
                button(names, R.string.live_view_turn_on, true, () -> {
                    working(R.string.way_asking);
                    addon.switchOn(() -> main.postDelayed(this::finished, 2000));
                });
                break;
            case SILENT:
                say(names, getString(R.string.way_names_silent));
                break;
            case LOCAL_ONLY:
            case OTHER_PROVIDER:
            case NO_CONTENT:
                say(names, getString(R.string.way_names_ready));
                button(names, R.string.way_names_use, true, () -> askToUse(addon, state, decides));
                break;
            case IN_USE:
                say(names, getString(R.string.way_names_in_use));
                button(names, R.string.way_names_again, true, () -> use(addon, decides));
                break;
            case FILMS:
                say(names, getString(R.string.way_names_films, visible(decides)));
                break;
            case ON_A_SERVER:
                say(names, getString(R.string.way_names_by_hand));
                break;
            default:
                say(names, getString(R.string.way_no_kodi));
        }
    }

    /** A network folder may have a password in it */
    private static String visible(String path) {
        return path.replaceFirst("//[^/@]*@", "//");
    }

    /** Adding a repository to someone's Kodi isn't done unasked: what it means, then the steps */
    private void askRepository() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.live_view_repo_confirm_title)
                .setMessage(R.string.way_repository_confirm)
                .setPositiveButton(R.string.live_view_repo_confirm_yes, (d, w) -> {
                    repositoryAgreed = true;
                    openFileManager();
                    showNames(FileNamesAddon.State.UNKNOWN_TO_KODI, folder);
                })
                .setNegativeButton(R.string.live_view_not_now, null)
                .show();
    }

    private void openFileManager() {
        new GenericApiMethod("GUI.ActivateWindow").param("window", "filemanager").execute(connection(), null, null);
    }

    private void repositorySteps() {
        say(names, getString(R.string.live_view_repo_intro));
        TextView address = say(names, FileNamesAddon.REPOSITORY_URL);
        address.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        address.setTextIsSelectable(true);
        say(names, getString(R.string.live_view_repo_step1));
        button(names, R.string.live_view_open_file_manager, false, this::openFileManager);
        button(names, R.string.live_view_type_address, false, () ->
                new GenericApiMethod("Input.SendText").param("text", FileNamesAddon.REPOSITORY_URL).param("done", true)
                        .execute(connection(), null, null));
        say(names, getString(R.string.live_view_repo_step2));
        button(names, R.string.live_view_open_addons, false, () ->
                new GenericApiMethod("GUI.ActivateWindow").param("window", "addonbrowser").execute(connection(), null, null));
        // Once the repository is in, the look taken meanwhile brings the Install button
        say(names, getString(R.string.live_view_repo_step3));
        names.addView(new TvPad(requireContext()));
    }

    private void askToUse(FileNamesAddon addon, FileNamesAddon.State state, String decides) {
        int what = state == FileNamesAddon.State.LOCAL_ONLY ? R.string.way_use_local :
                   state == FileNamesAddon.State.OTHER_PROVIDER ? R.string.way_use_other : R.string.way_use_none;
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.way_use_title)
                .setMessage(getString(what) + "\n\n" + visible(decides))
                .setPositiveButton(R.string.way_names_use, (d, w) -> use(addon, decides))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void use(FileNamesAddon addon, String decides) {
        working(R.string.way_working);
        addon.use(decides, (state, now) -> {
            if (!isAdded()) return;
            if (state == FileNamesAddon.State.IN_USE) update(now);
            else finished();
        });
    }

    private void working(@StringRes int what) {
        busy = true;
        if (names == null) return;
        names.removeAllViews();
        say(names, getString(what));
    }

    /** Not working on it any more: shows how things are now */
    private void finished() {
        busy = false;
        shown = "";
        if (page != null) watch(0);
    }

    // ---- Kodi

    /** Updates the library from a folder; the look taken all the time sees whether the video is in it then */
    private void update(String from) {
        working(R.string.way_working);
        LibraryUpdater.scanThen(requireContext(), Files.Media.VIDEO, from, () -> main.postDelayed(() -> inLibrary(yes -> {
            if (!yes && isAdded()) Toast.makeText(requireContext(), R.string.way_still_not, Toast.LENGTH_LONG).show();
            finished();
        }), 500));
        // Kodi may be busy with something else, and then this isn't called back
        main.postDelayed(() -> {
            if (busy) finished();
        }, 60_000);
    }

    /** Keeps looking: things change on the TV, too */
    private void watch(long in) {
        final int my = ++watching;
        main.postDelayed(() -> {
            if (my != watching || !started || done || page == null) return;
            inLibrary(yes -> {
                if (my != watching || page == null) return;
                if (yes) return;
                if (film || busy) {
                    watch(WATCH_MS);
                    return;
                }
                new FileNamesAddon(connection(), main).about(folder, (state, decides) -> {
                    if (my != watching || page == null) return;
                    showNames(state, decides);
                    watch(WATCH_MS);
                });
            });
        }, in);
    }

    private interface Answer {
        void onAnswer(boolean yes);
    }

    private void inLibrary(final Answer answer) {
        if (!isAdded()) return;
        new GenericApiMethod("Files.GetFileDetails").param("file", file).param("media", Files.Media.VIDEO).params("properties", "title")
                .execute(connection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        boolean in = result.path("filedetails").path("id").asInt(-1) > 0;
                        if (in && !done) {
                            done = true;
                            draw();
                        }
                        answer.onAnswer(in);
                    }

                    @Override
                    public void onError(int errorCode, String description) { answer.onAnswer(false); }
                }, main);
    }

    private void lookForNfo(@Nullable final Answer answer) {
        final String name = NfoText.fileName(file);
        new GenericApiMethod("Files.GetDirectory").param("directory", folder).param("media", Files.Media.FILES)
                .execute(connection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        boolean there = false;
                        for (JsonNode f : result.path("files")) {
                            String path = f.path("file").asText("");
                            there |= name.equalsIgnoreCase(path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1));
                        }
                        boolean changed = !Boolean.valueOf(there).equals(nfoThere);
                        nfoThere = there;
                        if (answer != null) {
                            if (isAdded()) answer.onAnswer(there);
                        } else if (there && changed) {
                            draw();
                            watch(0);
                        }
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        if (answer != null && isAdded()) answer.onAnswer(false);
                    }
                }, main);
    }

    // ---- Pieces

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams under(int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                                     ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(gap);
        return lp;
    }

    private void text(LinearLayout to, @StringRes int what, @StyleRes int style) {
        TextView t = new TextView(requireContext());
        t.setTextAppearance(style);
        t.setText(what);
        to.addView(t, under(0));
    }

    private TextView say(LinearLayout to, String what) {
        TextView t = new TextView(requireContext());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setText(what);
        to.addView(t, under(8));
        return t;
    }

    private LinearLayout card(@StringRes int heading) {
        MaterialCardView card = new MaterialCardView(requireContext());
        LinearLayout inside = new LinearLayout(requireContext());
        inside.setOrientation(LinearLayout.VERTICAL);
        inside.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.addView(inside);
        page.addView(card, under(16));
        text(inside, heading, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium);
        return inside;
    }

    private void button(LinearLayout to, @StringRes int label, boolean filled, Runnable action) {
        MaterialButton b = new MaterialButton(requireContext(), null,
                                              filled ? com.google.android.material.R.attr.materialButtonStyle
                                                     : com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(label);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = under(8);
        lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        to.addView(b, lp);
    }

    private MaterialButton choice(@StringRes int label) {
        MaterialButton b = new MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setId(View.generateViewId());
        b.setText(label);
        return b;
    }

    private TextInputEditText field(LinearLayout to, @StringRes int hint, String value, int type) {
        TextInputLayout layout = new TextInputLayout(requireContext());
        layout.setHint(getString(hint));
        TextInputEditText text = new TextInputEditText(layout.getContext());
        text.setInputType(hint == R.string.way_year ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT | type);
        text.setSingleLine(true);
        text.setText(value);
        layout.addView(text);
        to.addView(layout, under(8));
        return text;
    }
}
