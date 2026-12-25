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
package org.xbmc.kore.ui.sections.playlists;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.ApiException;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.jsonrpc.method.Files;
import org.xbmc.kore.utils.LibraryUpdater;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * "Add to playlist": puts videos on Kore playlists (or takes them off). What Kodi's library has gets the playlist's
 * tag there (see {@link TagPlaylists}), any other video is remembered here ({@link PlaylistFiles}); either way it's on
 * the playlist, without a detour through the library.
 */
public final class PlaylistChooser {
    private PlaylistChooser() { }

    private static final Handler handler = new Handler(Looper.getMainLooper());

    /** A video to put on playlists */
    public static final class Item {
        final String file;
        /** What it is in Kodi's library when it can be tagged there, else null */
        final String libraryType;
        final int libraryId;

        public Item(String file, @Nullable String libraryType, int libraryId) {
            boolean taggable = TagPlaylists.supports(libraryType) && libraryId > 0;
            this.file = file;
            this.libraryType = taggable ? libraryType : null;
            this.libraryId = taggable ? libraryId : -1;
        }

        boolean taggable() { return libraryType != null; }
    }

    /**
     * From a file, wherever it's listed
     * @param libraryType What the listing said the file is in Kodi's library, or null if unknown / not in it
     * @param onChanged Called after the file's playlists changed
     */
    public static void forFile(final Context context, final String file, @Nullable String libraryType, int libraryId,
                               @Nullable String title, @Nullable final Runnable onChanged) {
        final String name = !TextUtils.isEmpty(title) ? title : fileName(file);
        if (libraryType != null && libraryId > 0) {
            choose(context, new Item(file, libraryType, libraryId), name, onChanged);
            return;
        }
        lookUp(context, file, new Found() {
            @Override
            public void onFound(@Nullable String type, int id) {
                choose(context, new Item(file, type, id), name, onChanged);
            }

            @Override
            public void onUnreachable() {
                Toast.makeText(context, R.string.playlist_error, Toast.LENGTH_LONG).show();
            }
        });
    }

    private interface Found {
        void onFound(@Nullable String libraryType, int id);

        /** No answer from Kodi at all */
        default void onUnreachable() { onFound(null, -1); }
    }

    /** Asks Kodi whether the file is in its video library */
    private static void lookUp(Context context, String file, final Found found) {
        new GenericApiMethod("Files.GetFileDetails").param("file", file).param("media", Files.Media.VIDEO)
                .params("properties", "title")
                .execute(HostManager.getInstance(context).getConnection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        JsonNode d = result.path("filedetails");
                        String type = d.path("type").asText(null);
                        int id = d.path("id").asInt(-1);
                        found.onFound("unknown".equals(type) ? null : type, id);
                    }

                    @Override
                    public void onError(int errorCode, String description) {
                        // Kodi's own "no such file" is an answer too
                        if (errorCode == ApiException.API_ERROR) found.onFound(null, -1);
                        else found.onUnreachable();
                    }
                }, handler);
    }

    /**
     * Updates the library from the file's folder; once Kodi is done, calls inLibrary if the file made it in, or
     * explains why not
     */
    public static void addToLibrary(final Context context, final String file, final String folder,
                                    @Nullable final Runnable inLibrary, @Nullable final Runnable afterScan) {
        LibraryUpdater.scanThen(context, Files.Media.VIDEO, folder, () -> {
            if (afterScan != null) afterScan.run();
            lookUp(context, file, (type, id) -> {
                if (type != null && id > 0) {
                    Toast.makeText(context.getApplicationContext(), R.string.library_added, Toast.LENGTH_SHORT).show();
                    try {
                        if (inLibrary != null) inLibrary.run();
                    } catch (RuntimeException e) {
                        // The screen it was asked from is gone
                    }
                } else {
                    explainNotAdded(context, file, folder);
                }
            });
        });
    }

    /**
     * Why Kodi didn't take the file. If its library has other videos from that folder, the folder is fine and it's
     * about the file: Kodi found no information for it, or it looked at it before its .nfo was there (Kodi
     * remembers a folder by its videos' names, sizes and dates, and skips it while those stay the same)
     */
    private static void explainNotAdded(final Context context, final String file, final String folder) {
        final String[] methods = {"VideoLibrary.GetMusicVideos", "VideoLibrary.GetMovies", "VideoLibrary.GetEpisodes"};
        final int[] left = {methods.length};
        final boolean[] known = {false};
        final Runnable answered = () -> {
            if (--left[0] > 0) return;
            if (!known[0]) {
                explain(context, file, R.string.library_not_added);
                return;
            }
            hasNfo(context, file, folder, nfo ->
                    explain(context, file, nfo ? R.string.library_not_added_seen : R.string.library_not_added_no_info));
        };
        for (String method : methods) {
            new GenericApiMethod(method)
                    .param("filter", GenericApiMethod.object().put("field", "path").put("operator", "startswith")
                                                     .put("value", folder))
                    .param("limits", GenericApiMethod.object().put("start", 0).put("end", 1))
                    .execute(HostManager.getInstance(context).getConnection(), new ApiCallback<JsonNode>() {
                        @Override
                        public void onSuccess(JsonNode result) {
                            if (result.path("limits").path("total").asInt(0) > 0) known[0] = true;
                            answered.run();
                        }

                        @Override
                        public void onError(int errorCode, String description) { answered.run(); }
                    }, handler);
        }
    }

    private interface Answer {
        void onAnswer(boolean yes);
    }

    /** Whether there's an .nfo of the same name next to the file */
    private static void hasNfo(Context context, String file, String folder, final Answer answer) {
        final String nfo = nfoName(file);
        new GenericApiMethod("Files.GetDirectory").param("directory", folder).param("media", Files.Media.FILES)
                .execute(HostManager.getInstance(context).getConnection(), new ApiCallback<JsonNode>() {
                    @Override
                    public void onSuccess(JsonNode result) {
                        for (JsonNode f : result.path("files")) {
                            if (nfo.equalsIgnoreCase(nameOf(f.path("file").asText("")))) {
                                answer.onAnswer(true);
                                return;
                            }
                        }
                        answer.onAnswer(false);
                    }

                    @Override
                    public void onError(int errorCode, String description) { answer.onAnswer(false); }
                }, handler);
    }

    /** The file's name, whichever way its path is written */
    @VisibleForTesting
    static String nameOf(String path) {
        return path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
    }

    /** "/x/TARJA - Jingle Bells.mkv" -> "TARJA - Jingle Bells.nfo" */
    @VisibleForTesting
    static String nfoName(String file) {
        String name = nameOf(file);
        int dot = name.lastIndexOf('.');
        return (dot > 0 ? name.substring(0, dot) : name) + ".nfo";
    }

    /** Says which file it's about: by the time Kodi is done with the library, something else is on the screen */
    private static void explain(Context context, String file, @StringRes int why) {
        String message = nameOf(file) + "\n\n" + context.getString(why);
        try {
            new MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.library_not_added_title)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        } catch (RuntimeException e) {
            // The screen is gone (the update took a while): a toast still gets the message across
            Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_LONG).show();
        }
    }

    private static void choose(final Context context, final Item item, final String title,
                               @Nullable final Runnable onChanged) {
        final AtomicReference<List<String>> names = new AtomicReference<>();
        final AtomicReference<List<String>> tags = new AtomicReference<>();
        final int[] left = {2};
        final Runnable both = () -> {
            if (--left[0] > 0) return;
            if (tags.get() == null) {
                Toast.makeText(context, R.string.playlist_error, Toast.LENGTH_LONG).show();
                return;
            }
            final Set<String> current = TagPlaylists.playlistsIn(tags.get());
            // Also what was put on before Kodi had it in its library
            current.addAll(PlaylistFiles.playlistsOf(context, item.file));
            final List<String> all = new ArrayList<>(names.get() != null ? names.get() : new ArrayList<>());
            for (String c : current) if (!all.contains(c)) all.add(c);
            final String heading = context.getString(R.string.playlist_choose_title, title);
            final Chosen save = selected -> save(context, item, tags.get(), current, selected, onChanged);
            if (all.isEmpty()) {
                askName(context, null, newName -> {
                    all.add(newName);
                    show(context, heading, all, new LinkedHashSet<>(all), save);
                });
            } else {
                show(context, heading, all, current, save);
            }
        };
        TagPlaylists.names(context, (result, error) -> {
            names.set(result);
            both.run();
        });
        if (item.taggable()) {
            TagPlaylists.itemTags(context, item.libraryType, item.libraryId, (result, error) -> {
                tags.set(result);
                both.run();
            });
        } else {
            tags.set(new ArrayList<>());
            both.run();
        }
    }

    private interface Chosen {
        void onChosen(Set<String> playlists);
    }

    /** The checklist of playlists */
    private static void show(final Context context, final String heading, final List<String> names,
                             final Set<String> ticked, final Chosen save) {
        final String[] labels = names.toArray(new String[0]);
        final boolean[] checked = new boolean[labels.length];
        for (int i = 0; i < labels.length; i++) checked[i] = ticked.contains(labels[i]);
        final Supplier<Set<String>> selection = () -> {
            Set<String> selected = new LinkedHashSet<>();
            for (int i = 0; i < labels.length; i++) if (checked[i]) selected.add(labels[i]);
            return selected;
        };
        new MaterialAlertDialogBuilder(context)
                .setTitle(heading)
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setNeutralButton(R.string.playlist_new, (d, w) ->
                        askName(context, names, newName -> {
                            List<String> more = new ArrayList<>(names);
                            if (!more.contains(newName)) more.add(newName);
                            // Keep what was ticked so far
                            Set<String> now = selection.get();
                            now.add(newName);
                            show(context, heading, more, now, save);
                        }))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.edit_save, (d, w) -> save.onChosen(selection.get()))
                .show();
    }

    private static void save(final Context context, final Item item, List<String> itemTags,
                             final Set<String> current, final Set<String> selected,
                             @Nullable final Runnable onChanged) {
        if (selected.equals(current)) return;
        final Context app = context.getApplicationContext();
        final Runnable saved = () -> {
            Set<String> added = new LinkedHashSet<>(selected);
            added.removeAll(current);
            Set<String> removed = new LinkedHashSet<>(current);
            removed.removeAll(selected);
            for (String name : selected) TagPlaylists.removePending(app, name);
            // One that's empty now is still a playlist (the list of playlists drops this note if it isn't empty)
            for (String name : removed) TagPlaylists.addPending(app, name);
            String message;
            if (added.size() == 1 && removed.isEmpty()) {
                message = addedMessage(app, added, !item.taggable());
            } else if (added.isEmpty() && removed.size() == 1) {
                message = app.getString(R.string.playlist_removed, removed.iterator().next());
            } else {
                message = app.getString(R.string.playlist_saved);
            }
            Toast.makeText(app, message, Toast.LENGTH_LONG).show();
            if (onChanged != null) onChanged.run();
        };
        if (!item.taggable()) {
            PlaylistFiles.set(app, item.file, selected);
            saved.run();
            return;
        }
        TagPlaylists.setItemTags(context, item.libraryType, item.libraryId,
                                 TagPlaylists.withPlaylists(itemTags, selected), (r, error) -> {
            if (error != null) {
                Toast.makeText(app, app.getString(R.string.library_error, error), Toast.LENGTH_LONG).show();
                return;
            }
            // Its tags say it all now
            PlaylistFiles.remove(app, item.file, null);
            saved.run();
        });
    }

    /** @param onPhone Whether (some of) it is remembered here only, which is worth knowing */
    private static String addedMessage(Context context, Set<String> playlists, boolean onPhone) {
        String message = playlists.size() == 1 ?
                         context.getString(R.string.playlist_added, playlists.iterator().next()) :
                         context.getString(R.string.playlist_saved);
        return onPhone ? message + "\n" + context.getString(R.string.playlist_added_on_phone) : message;
    }

    // ---- Many at once

    /**
     * Puts several videos on playlists; the ones they're on already stay as they are
     * @param onStart Called once there's something to do, as Kodi can take a moment with many
     * @param onDone Called when that's done
     */
    public static void forFiles(final Context context, final List<Item> items, final Runnable onStart,
                                final Runnable onDone) {
        if (items.isEmpty()) return;
        final Chosen add = playlists -> {
            if (playlists.isEmpty()) return;
            onStart.run();
            addAll(context.getApplicationContext(), items, playlists, onDone);
        };
        TagPlaylists.names(context, (names, error) -> {
            if (names == null || names.isEmpty()) {
                askName(context, null, newName -> add.onChosen(Collections.singleton(newName)));
                return;
            }
            show(context, context.getResources().getQuantityString(R.plurals.playlist_add_many, items.size(), items.size()),
                 names, Collections.emptySet(), add);
        });
    }

    private static void addAll(final Context app, List<Item> items, final Set<String> playlists, final Runnable onDone) {
        List<String> plain = new ArrayList<>();
        final ArrayDeque<Item> tagged = new ArrayDeque<>();
        for (Item item : items) {
            if (item.taggable()) tagged.add(item);
            else plain.add(item.file);
        }
        if (!plain.isEmpty()) PlaylistFiles.add(app, plain, playlists);
        final boolean onPhone = !plain.isEmpty();
        oneByOne(tagged, (item, next) -> TagPlaylists.addTo(app, item.libraryType, item.libraryId, playlists, next), error -> {
            if (error == null) for (String name : playlists) TagPlaylists.removePending(app, name);
            Toast.makeText(app, error != null ? app.getString(R.string.library_error, error) :
                                addedMessage(app, playlists, onPhone), Toast.LENGTH_LONG).show();
            onDone.run();
        });
    }

    /** Takes videos off a playlist */
    public static void remove(Context context, List<Item> items, final String playlist, final Runnable onDone) {
        final Context app = context.getApplicationContext();
        oneByOne(new ArrayDeque<>(items), (item, next) -> {
            // Both places: it may have been put on before Kodi had it in its library
            PlaylistFiles.remove(app, item.file, playlist);
            if (item.taggable()) TagPlaylists.removeFrom(app, item.libraryType, item.libraryId, playlist, next);
            else next.onDone(null, null);
        }, error -> {
            // An empty playlist is still a playlist
            TagPlaylists.addPending(app, playlist);
            Toast.makeText(app, error != null ? app.getString(R.string.library_error, error) :
                                app.getString(R.string.playlist_removed, playlist), Toast.LENGTH_SHORT).show();
            onDone.run();
        });
    }

    private interface Step {
        void run(Item item, TagPlaylists.Done<Void> next);
    }

    private interface AllDone {
        void onDone(@Nullable String error);
    }

    /** One after the other, Kodi's database doesn't get any faster from being asked all at once */
    private static void oneByOne(final ArrayDeque<Item> items, final Step step, final AllDone done) {
        final String[] firstError = {null};
        new Runnable() {
            @Override
            public void run() {
                Item item = items.poll();
                if (item == null) {
                    done.onDone(firstError[0]);
                    return;
                }
                step.run(item, (r, error) -> {
                    if (error != null && firstError[0] == null) firstError[0] = error;
                    // Posted, so that many files don't pile up on the stack
                    handler.post(this);
                });
            }
        }.run();
    }

    public interface NameCallback {
        void onName(String name);
    }

    /**
     * Asks for a playlist name
     * @param existing Names in use: typing one of them (any letter case) picks that playlist
     */
    public static void askName(final Context context, @Nullable final List<String> existing,
                               final NameCallback callback) {
        askName(context, R.string.playlist_new, null, existing, callback);
    }

    public static void askName(final Context context, int titleRes, @Nullable String initial,
                               @Nullable final List<String> existing, final NameCallback callback) {
        TextInputLayout layout = new TextInputLayout(context);
        layout.setHint(context.getString(R.string.playlist_name));
        final TextInputEditText input = new TextInputEditText(layout.getContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setSingleLine(true);
        if (initial != null) input.setText(initial);
        layout.addView(input);
        FrameLayout frame = new FrameLayout(context);
        int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24,
                                                  context.getResources().getDisplayMetrics());
        frame.setPadding(pad, pad / 3, pad, 0);
        frame.addView(layout);
        new MaterialAlertDialogBuilder(context)
                .setTitle(titleRes)
                .setView(frame)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String name = input.getText() == null ? "" : input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    if (existing != null) {
                        for (String e : existing) {
                            if (e.toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))) {
                                name = e;
                                break;
                            }
                        }
                    }
                    callback.onName(name);
                })
                .show();
    }

    private static String fileName(String path) {
        if (path == null) return "";
        String p = path;
        while (p.endsWith("/") || p.endsWith("\\")) p = p.substring(0, p.length() - 1);
        int cut = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        return cut >= 0 ? p.substring(cut + 1) : p;
    }
}
