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
package org.xbmc.kore.utils;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.annotation.VisibleForTesting;
import androidx.preference.PreferenceManager;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.xbmc.kore.BuildConfig;
import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.ui.sections.file.FolderArt;
import org.xbmc.kore.ui.sections.playlists.TagPlaylists;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Exports the app's settings to a JSON file and imports them back, e.g. on a new phone.
 * <p>
 * The file holds the settings, the Kodi hosts and what is kept per host (side menu and remote bar items,
 * bookmarked add-ons, folder pictures, new playlists). Kodi usernames and passwords are never written to it:
 * after an import they have to be entered again. Host ids differ between phones, so whatever belongs to a host
 * moves to the id that host has on this phone. Hosts already on the phone (same address and port) are kept as
 * they are, with their passwords.
 */
public final class SettingsBackup {
    private SettingsBackup() { }

    public static final String FORMAT = "kinopilot-settings";
    public static final int VERSION = 1;
    /** Bigger files are refused, so a wrong pick can't run the app out of memory */
    static final int MAX_FILE_SIZE = 64 * 1024 * 1024;

    static final String KEY_FORMAT = "format", KEY_VERSION = "version", KEY_EXPORTED = "exported", KEY_APP = "app",
            KEY_HOSTS = "hosts", KEY_CURRENT_HOST = "currentHost", KEY_SETTINGS = "settings",
            KEY_PLAYLISTS = "playlists", KEY_FOLDER_ART = "folderArt";

    private static final ObjectMapper mapper = new ObjectMapper();

    /** Keys that belong to one Kodi host: the host id is group 2 */
    private static final Pattern[] HOST_KEYS = {
            Pattern.compile("^(pref_remote_bar_items|pref_nav_drawer_items|bookmarked)(\\d+)()$"),
            Pattern.compile("^(name_)(\\d+)(_.*)$", Pattern.DOTALL),
            // Playlists: the empty ones, and the files on them that aren't in Kodi's library
            Pattern.compile("^(pending_|files_)(\\d+)()$"),
            // Kodi's sound on the phone: lip sync per Kodi, and the videos waiting for their own audio offset back
            Pattern.compile("^(pref_phone_audio_(?:lip_trim|along_shift|ledger)_)(\\d+)()$"),
            // Live view added to a Kodi's side menu entries once
            Pattern.compile("^(pref_live_view_offered_)(\\d+)()$"),
            // About this Kodi added to a Kodi's side menu entries once
            Pattern.compile("^(pref_about_kodi_offered_)(\\d+)()$"),
            Pattern.compile("^()(\\d+)(\\|.*)$", Pattern.DOTALL),
    };

    /** A file that can't be imported, with the reason to show */
    public static final class BackupException extends Exception {
        @StringRes public final int reason;

        BackupException(@StringRes int reason) {
            super("Settings file rejected");
            this.reason = reason;
        }
    }

    /** What an export wrote */
    public static final class Exported {
        public int settings, hosts, pictures;
    }

    /** A checked file, ready to import */
    public static final class Backup {
        final JsonNode root;
        public final int settings, hosts, newHosts, pictures;

        Backup(JsonNode root, int settings, int hosts, int newHosts, int pictures) {
            this.root = root;
            this.settings = settings;
            this.hosts = hosts;
            this.newHosts = newHosts;
            this.pictures = pictures;
        }
    }

    /** What an import did */
    public static final class Imported {
        public int settings, hosts, pictures;
        /** Added hosts that had a username or password on the other phone */
        public final List<String> needLogin = new ArrayList<>();
    }

    /** A file name for an export made now */
    public static String fileName() {
        return "kinopilot-settings-" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + ".json";
    }

    // ---- Export ----

    /** Writes everything to the given file (call off the main thread) */
    public static Exported export(Context context, Uri uri) throws IOException {
        Exported exported = new Exported();
        ObjectNode root = mapper.createObjectNode();
        root.put(KEY_FORMAT, FORMAT);
        root.put(KEY_VERSION, VERSION);
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        root.put(KEY_EXPORTED, iso.format(new Date()));
        root.putObject(KEY_APP).put("id", BuildConfig.APPLICATION_ID).put("version", BuildConfig.VERSION_NAME);

        HostManager hostManager = HostManager.getInstance(context);
        Map<Integer, Integer> hostIds = new HashMap<>();
        ArrayNode hosts = root.putArray(KEY_HOSTS);
        for (HostInfo host : hostManager.getHosts(true)) {
            hosts.add(hostToJson(host));
            hostIds.put(host.getId(), host.getId());
        }
        exported.hosts = hostIds.size();
        HostInfo current = hostManager.getHostInfo();
        if (current != null) root.put(KEY_CURRENT_HOST, current.getId());

        // Leftovers of deleted hosts are left out
        Map<String, Object> settings =
                moveToHosts(withoutDeviceOnly(new HashMap<String, Object>(defaultPrefs(context).getAll())), hostIds);
        root.set(KEY_SETTINGS, typedToJson(settings));
        exported.settings = settings.size();
        root.set(KEY_PLAYLISTS,
                 typedToJson(moveToHosts(new HashMap<String, Object>(TagPlaylists.storage(context).getAll()), hostIds)));

        ObjectNode pictures = root.putObject(KEY_FOLDER_ART);
        // A phone picture shared by many files (set for a selection) goes along once
        Map<String, String> firstKeyOf = new HashMap<>();
        for (Map.Entry<String, String> e : new TreeMap<>(moveToHosts(FolderArt.allPictures(context), hostIds)).entrySet()) {
            String url = e.getValue();
            String first = firstKeyOf.get(url);
            if (first != null && ArtLoader.isLocal(url)) {
                pictures.putObject(e.getKey()).put("same", first);
                exported.pictures++;
                continue;
            }
            if (ArtLoader.isLocal(url)) {
                // A picture from the phone: the file itself goes along
                String path = Uri.parse(url).getPath();
                if (path == null) continue;
                byte[] jpeg;
                try {
                    jpeg = readAll(new FileInputStream(path), MAX_FILE_SIZE);
                } catch (IOException missing) {
                    continue;
                }
                pictures.putObject(e.getKey()).put("jpeg", Base64.encodeToString(jpeg, Base64.NO_WRAP));
                firstKeyOf.put(url, e.getKey());
            } else {
                pictures.putObject(e.getKey()).put("url", url);
            }
            exported.pictures++;
        }

        org.xbmc.kore.player.CutBackup.export(context, root);

        OutputStream out = openForWriting(context, uri);
        if (out == null) throw new IOException("Can't write " + uri);
        try {
            mapper.writerWithDefaultPrettyPrinter().writeValue(out, root);
        } finally {
            out.close();
        }
        return exported;
    }

    private static OutputStream openForWriting(Context context, Uri uri) throws IOException {
        try {
            // "wt" empties a file that's being overwritten, not every provider knows it
            return context.getContentResolver().openOutputStream(uri, "wt");
        } catch (IllegalArgumentException | UnsupportedOperationException | IOException e) {
            return context.getContentResolver().openOutputStream(uri, "w");
        }
    }

    private static ObjectNode hostToJson(HostInfo host) {
        ObjectNode node = mapper.createObjectNode();
        node.put("id", host.getId());
        node.put("name", host.getName());
        node.put("address", host.getAddress());
        node.put("protocol", host.getProtocol());
        node.put("httpPort", host.getHttpPort());
        node.put("tcpPort", host.getTcpPort());
        node.put("https", host.isHttps);
        node.put("macAddress", host.getMacAddress());
        node.put("wolPort", host.getWolPort());
        node.put("directShare", host.getShowAsDirectShareTarget());
        node.put("useEventServer", host.getUseEventServer());
        node.put("eventServerPort", host.getEventServerPort());
        node.put("kodiVersionMajor", host.getKodiVersionMajor());
        node.put("kodiVersionMinor", host.getKodiVersionMinor());
        node.put("kodiVersionRevision", host.getKodiVersionRevision());
        node.put("kodiVersionTag", host.getKodiVersionTag());
        // The username and password stay on this phone, the file only says whether there were any
        node.put("hasLogin", !TextUtils.isEmpty(host.getUsername()) || !TextUtils.isEmpty(host.getPassword()));
        return node;
    }

    // ---- Import ----

    /** Reads and checks a file (call off the main thread) */
    public static Backup read(Context context, Uri uri) throws IOException, BackupException {
        InputStream in = context.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("Can't read " + uri);
        byte[] data;
        try {
            data = readAll(in, MAX_FILE_SIZE);
        } catch (FileTooBig e) {
            throw new BackupException(R.string.settings_import_not_a_backup);
        }
        JsonNode root;
        try {
            root = mapper.readTree(data);
        } catch (IOException e) {
            throw new BackupException(R.string.settings_import_not_a_backup);
        }
        if (root == null || !root.isObject() || !FORMAT.equals(root.path(KEY_FORMAT).asText()))
            throw new BackupException(R.string.settings_import_not_a_backup);
        if (root.path(KEY_VERSION).asInt(0) > VERSION)
            throw new BackupException(R.string.settings_import_newer);

        int hosts = 0, newHosts = 0;
        List<HostInfo> existing = HostManager.getInstance(context).getHosts(true);
        for (JsonNode host : root.path(KEY_HOSTS)) {
            if (!isValidHost(host)) continue;
            hosts++;
            if (find(existing, host) == null) newHosts++;
        }
        return new Backup(root, typedFromJson(root.get(KEY_SETTINGS)).size(), hosts, newHosts,
                          root.path(KEY_FOLDER_ART).size());
    }

    /** Replaces the settings with the file's (call off the main thread). The app should restart afterwards. */
    public static Imported apply(Context context, Backup backup) throws IOException {
        Imported imported = new Imported();
        JsonNode root = backup.root;
        HostManager hostManager = HostManager.getInstance(context);

        // Hosts: the ones already here are kept, the others added without username and password
        List<HostInfo> existing = hostManager.getHosts(true);
        Map<Integer, Integer> hostIds = new HashMap<>();
        for (JsonNode node : root.path(KEY_HOSTS)) {
            if (!isValidHost(node)) continue;
            HostInfo host = find(existing, node);
            if (host == null) {
                host = hostManager.addHost(hostFromJson(node));
                if (host == null) continue;
                if (node.path("hasLogin").asBoolean(false)) imported.needLogin.add(host.getName());
            }
            hostIds.put(node.path("id").asInt(), host.getId());
            imported.hosts++;
        }

        Map<String, Object> settings = moveToHosts(withoutDeviceOnly(typedFromJson(root.get(KEY_SETTINGS))), hostIds);
        write(defaultPrefs(context), settings, hostIds.values());
        imported.settings = settings.size();
        write(TagPlaylists.storage(context), moveToHosts(typedFromJson(root.get(KEY_PLAYLISTS)), hostIds),
              hostIds.values());

        org.xbmc.kore.player.CutBackup.apply(context, root);

        // Folder pictures: the imported hosts get the file's, the other hosts keep theirs
        Map<String, String> pictures = new HashMap<>();
        for (Map.Entry<String, String> e : FolderArt.allPictures(context).entrySet()) {
            if (!hostIds.containsValue(hostIdOf(e.getKey()))) pictures.put(e.getKey(), e.getValue());
        }
        File dir = FolderArt.pictureDir(context);
        long stamp = System.currentTimeMillis();
        Iterator<Map.Entry<String, JsonNode>> art = root.path(KEY_FOLDER_ART).fields();
        while (art.hasNext()) {
            Map.Entry<String, JsonNode> e = art.next();
            int hostId = hostIdOf(e.getKey());
            if (!hostIds.containsKey(hostId)) continue;
            String key = withHostId(e.getKey(), hostIds.get(hostId));
            JsonNode value = e.getValue();
            if (value.path("url").isTextual()) {
                pictures.put(key, value.path("url").textValue());
            } else if (value.path("same").isTextual()) {
                // The same phone picture as an earlier entry
                String same = value.path("same").textValue();
                int sameHost = hostIdOf(same);
                String sameUrl = hostIds.containsKey(sameHost) ?
                                 pictures.get(withHostId(same, hostIds.get(sameHost))) : null;
                if (sameUrl == null) continue;
                pictures.put(key, sameUrl);
            } else if (value.path("jpeg").isTextual()) {
                byte[] jpeg;
                try {
                    jpeg = Base64.decode(value.path("jpeg").textValue(), Base64.DEFAULT);
                } catch (IllegalArgumentException broken) {
                    continue;
                }
                if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                File file = new File(dir, "imported-" + stamp + "-" + imported.pictures + ".jpg");
                try (OutputStream out = new FileOutputStream(file)) {
                    out.write(jpeg);
                }
                pictures.put(key, Uri.fromFile(file).toString());
            } else {
                continue;
            }
            imported.pictures++;
        }
        FolderArt.replaceAll(context, pictures);

        // The host that was in use on the other phone
        int current = root.path(KEY_CURRENT_HOST).asInt(-1);
        if (hostIds.containsKey(current)) {
            for (HostInfo host : hostManager.getHosts(true)) {
                if (host.getId() == hostIds.get(current)) {
                    hostManager.switchHost(host);
                    break;
                }
            }
        }
        return imported;
    }

    private static boolean isValidHost(JsonNode host) {
        return host.path("id").canConvertToInt() && !host.path("address").asText("").trim().isEmpty();
    }

    @Nullable
    private static HostInfo find(Collection<HostInfo> hosts, JsonNode node) {
        String address = node.path("address").asText("").trim();
        int port = node.path("httpPort").asInt(HostInfo.DEFAULT_HTTP_PORT);
        for (HostInfo host : hosts) {
            if (address.equalsIgnoreCase(host.getAddress()) && host.getHttpPort() == port) return host;
        }
        return null;
    }

    private static HostInfo hostFromJson(JsonNode node) {
        String address = node.path("address").asText().trim();
        String name = node.path("name").asText("");
        return new HostInfo(-1, name.trim().isEmpty() ? address : name, address,
                            node.path("protocol").asInt(1),
                            node.path("httpPort").asInt(HostInfo.DEFAULT_HTTP_PORT),
                            node.path("tcpPort").asInt(HostInfo.DEFAULT_TCP_PORT),
                            null, null,
                            node.path("macAddress").isTextual() ? node.path("macAddress").textValue() : null,
                            node.path("wolPort").asInt(HostInfo.DEFAULT_WOL_PORT),
                            node.path("directShare").asBoolean(true),
                            node.path("useEventServer").asBoolean(true),
                            node.path("eventServerPort").asInt(HostInfo.DEFAULT_EVENT_SERVER_PORT),
                            node.path("kodiVersionMajor").asInt(HostInfo.DEFAULT_KODI_VERSION_MAJOR),
                            node.path("kodiVersionMinor").asInt(HostInfo.DEFAULT_KODI_VERSION_MINOR),
                            node.path("kodiVersionRevision").asText(HostInfo.DEFAULT_KODI_VERSION_REVISION),
                            node.path("kodiVersionTag").asText(HostInfo.DEFAULT_KODI_VERSION_TAG),
                            0, node.path("https").asBoolean(false));
    }

    private static SharedPreferences defaultPrefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    private static final class FileTooBig extends IOException { }

    private static byte[] readAll(InputStream in, int max) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = input.read(buffer)) != -1) {
                if (out.size() + n > max) throw new FileTooBig();
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    // ---- The parts below don't need Android, they're unit tested ----

    /** Settings that only make sense on this phone: never exported, never replaced */
    @VisibleForTesting
    static boolean isDeviceOnly(String key) {
        // Local Files folders: Android's permission to read them stays on the phone that added them
        return Settings.KEY_PREF_CURRENT_HOST_ID.equals(key) || Settings.KEY_PREF_LOCAL_FOLDERS.equals(key);
    }

    @VisibleForTesting
    static <T> Map<String, T> withoutDeviceOnly(Map<String, T> values) {
        Map<String, T> out = new LinkedHashMap<>();
        for (Map.Entry<String, T> e : values.entrySet()) {
            if (!isDeviceOnly(e.getKey())) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /** The Kodi host a key belongs to, -1 for a key of the whole app */
    @VisibleForTesting
    static int hostIdOf(String key) {
        for (Pattern pattern : HOST_KEYS) {
            Matcher m = pattern.matcher(key);
            if (m.matches()) {
                try {
                    return Integer.parseInt(m.group(2));
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /** The same key, for another host id */
    @VisibleForTesting
    static String withHostId(String key, int hostId) {
        for (Pattern pattern : HOST_KEYS) {
            Matcher m = pattern.matcher(key);
            if (m.matches()) return m.group(1) + hostId + m.group(3);
        }
        return key;
    }

    /** Moves what belongs to a host to that host's new id, and drops what belongs to hosts not in the map */
    @VisibleForTesting
    static <T> Map<String, T> moveToHosts(Map<String, T> values, Map<Integer, Integer> hostIds) {
        Map<String, T> out = new LinkedHashMap<>();
        for (Map.Entry<String, T> e : values.entrySet()) {
            int hostId = hostIdOf(e.getKey());
            if (hostId < 0) {
                out.put(e.getKey(), e.getValue());
            } else {
                Integer newId = hostIds.get(hostId);
                if (newId != null) out.put(withHostId(e.getKey(), newId), e.getValue());
            }
        }
        return out;
    }

    /** Preference values with their types, as JSON */
    @VisibleForTesting
    static ObjectNode typedToJson(Map<String, ?> values) {
        ObjectNode out = mapper.createObjectNode();
        for (Map.Entry<String, ?> e : new TreeMap<>(values).entrySet()) {
            Object value = e.getValue();
            ObjectNode node = mapper.createObjectNode();
            if (value instanceof Boolean) {
                node.put("type", "boolean").put("value", (Boolean) value);
            } else if (value instanceof Integer) {
                node.put("type", "int").put("value", (Integer) value);
            } else if (value instanceof Long) {
                node.put("type", "long").put("value", (Long) value);
            } else if (value instanceof Float) {
                node.put("type", "float").put("value", (Float) value);
            } else if (value instanceof String) {
                node.put("type", "string").put("value", (String) value);
            } else if (value instanceof Set) {
                List<String> strings = new ArrayList<>();
                for (Object s : (Set<?>) value) strings.add(String.valueOf(s));
                Collections.sort(strings);
                ArrayNode array = node.put("type", "stringset").putArray("value");
                for (String s : strings) array.add(s);
            } else {
                continue;
            }
            out.set(e.getKey(), node);
        }
        return out;
    }

    /** Preference values from JSON; entries of unknown types (from a newer version) are skipped */
    @VisibleForTesting
    static Map<String, Object> typedFromJson(@Nullable JsonNode json) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (json == null || !json.isObject()) return out;
        Iterator<Map.Entry<String, JsonNode>> fields = json.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> e = fields.next();
            JsonNode value = e.getValue().get("value");
            if (value == null) continue;
            switch (e.getValue().path("type").asText("")) {
                case "boolean":
                    if (value.isBoolean()) out.put(e.getKey(), value.booleanValue());
                    break;
                case "int":
                    if (value.isIntegralNumber() && value.canConvertToInt()) out.put(e.getKey(), value.intValue());
                    break;
                case "long":
                    if (value.isIntegralNumber() && value.canConvertToLong()) out.put(e.getKey(), value.longValue());
                    break;
                case "float":
                    if (value.isNumber()) out.put(e.getKey(), value.floatValue());
                    break;
                case "string":
                    if (value.isTextual()) out.put(e.getKey(), value.textValue());
                    break;
                case "stringset":
                    if (value.isArray()) {
                        Set<String> set = new HashSet<>();
                        for (JsonNode s : value) if (s.isTextual()) set.add(s.textValue());
                        out.put(e.getKey(), set);
                    }
                    break;
                default:
                    break;
            }
        }
        return out;
    }

    /**
     * Replaces the app-wide values and those of the given hosts with the given ones; values of other hosts and
     * this phone's own values stay
     */
    @VisibleForTesting
    @SuppressWarnings("unchecked")
    @SuppressLint("ApplySharedPref")
    static void write(SharedPreferences prefs, Map<String, Object> values, Collection<Integer> replacedHosts) {
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : prefs.getAll().keySet()) {
            if (isDeviceOnly(key) || values.containsKey(key)) continue;
            int hostId = hostIdOf(key);
            if (hostId < 0 || replacedHosts.contains(hostId)) editor.remove(key);
        }
        for (Map.Entry<String, Object> e : values.entrySet()) {
            String key = e.getKey();
            Object value = e.getValue();
            if (isDeviceOnly(key)) continue;
            if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
            else if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Set) editor.putStringSet(key, new HashSet<>((Set<String>) value));
        }
        editor.commit();
    }
}
