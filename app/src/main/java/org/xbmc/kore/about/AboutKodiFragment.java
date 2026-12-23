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
package org.xbmc.kore.about;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.ui.sections.remote.TechDetails;
import org.xbmc.kore.ui.sections.remote.TechDetailsView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * About this Kodi: what Kodi tells about itself (version, profile, skin, add-ons), the machine it runs on (system,
 * processor, temperatures, memory), picture and sound, the network, its drive, the library, and how the app reaches
 * it. Values that change (load, temperatures, memory, uptime) are asked for again every few seconds while shown.
 */
public class AboutKodiFragment extends Fragment {
    private static final long REFRESH_MS = 3000;

    static final String FRIENDLY = "System.FriendlyName", BUILD = "System.BuildVersion", BUILT = "System.BuildDate",
            OS = "System.OSVersionInfo", PROFILE = "System.ProfileName", LANGUAGE = "System.Language",
            UPTIME = "System.Uptime", TOTAL_UPTIME = "System.TotalUptime", UPDATES = "System.AddonUpdateCount",
            CPU = "System.CPUFrequency", CPU_USAGE = "System.CpuUsage", CPU_TEMP = "System.CPUTemperature",
            GPU_TEMP = "System.GPUTemperature", FAN = "System.FanSpeed", MEM_TOTAL = "System.Memory(total)",
            MEM_USED = "System.Memory(used)", MEM_PERCENT = "System.Memory(used.percent)",
            SCREEN = "System.ScreenResolution", GRAPHICS = "System.VideoEncoderInfo",
            HDR = "System.SupportedHDRTypes", FPS = "System.FPS", IP = "Network.IPAddress", MAC = "Network.MacAddress",
            SUBNET = "Network.SubnetMask", GATEWAY = "Network.GatewayAddress", DNS1 = "Network.DNS1Address",
            DNS2 = "Network.DNS2Address", LINK = "Network.LinkState", INTERNET = "System.InternetState",
            SPACE_TOTAL = "System.TotalSpace", SPACE_FREE = "System.FreeSpace";

    private static final String[] LABELS = {FRIENDLY, BUILD, BUILT, OS, PROFILE, LANGUAGE, UPTIME, TOTAL_UPTIME,
            UPDATES, CPU, CPU_USAGE, CPU_TEMP, GPU_TEMP, FAN, MEM_TOTAL, MEM_USED, MEM_PERCENT, SCREEN, GRAPHICS,
            HDR, FPS, IP, MAC, SUBNET, GATEWAY, DNS1, DNS2, LINK, INTERNET, SPACE_TOTAL, SPACE_FREE};

    /** The library's sizes: what to ask, how it's shown */
    private static final String[][] LIBRARY = {
            {"VideoLibrary.GetMovies", "movies"}, {"VideoLibrary.GetTVShows", "tvshows"},
            {"VideoLibrary.GetEpisodes", "episodes"}, {"VideoLibrary.GetMusicVideos", "musicvideos"},
            {"AudioLibrary.GetArtists", "artists"}, {"AudioLibrary.GetAlbums", "albums"},
            {"AudioLibrary.GetSongs", "songs"}};
    private static final int[] LIBRARY_LABELS = {R.string.movies, R.string.tv_shows, R.string.about_episodes,
            R.string.section_music_videos, R.string.artists, R.string.albums, R.string.songs};

    private final Handler main = new Handler(Looper.getMainLooper());
    private TechDetailsView details;
    private TextView status;
    private boolean shown;
    /** What Kodi answered last, and what's asked only once */
    @Nullable private JsonNode labels;
    @Nullable private String jsonRpc, skin, audioOut;
    private final int[] counts = new int[LIBRARY.length];
    private int addons = -1;
    /**
     * Kodi works some values out in the background (system, processor, uptime, internet) and answers "Busy", in its
     * own language, while it does. That word is recognised as the same answer for several of them, and meanwhile the
     * last real value stays on screen
     */
    @Nullable private String busy;
    private final java.util.Map<String, String> known = new java.util.HashMap<>();
    private static final String[] SLOW = {OS, CPU, UPTIME, INTERNET};
    private static final Pattern ADDRESS = Pattern.compile("^[0-9a-fA-F:.]+(/\\d+)?$");

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        Context c = requireContext();
        ScrollView scroll = new ScrollView(c);
        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16, getResources().getDisplayMetrics());
        column.setPadding(0, 0, 0, pad * 5);
        status = new TextView(c);
        status.setPadding(pad, pad, pad, 0);
        status.setText(R.string.connecting);
        column.addView(status);
        details = new TechDetailsView(c);
        details.setVisibility(View.GONE);
        column.addView(details);
        scroll.addView(column);
        java.util.Arrays.fill(counts, -1);
        return scroll;
    }

    @Override
    public void onResume() {
        super.onResume();
        shown = true;
        HostConnection connection = HostManager.getInstance(requireContext()).getConnection();
        if (connection == null) {
            status.setText(R.string.no_xbmc_configured);
            return;
        }
        once(connection);
        refresh(connection);
    }

    @Override
    public void onPause() {
        super.onPause();
        shown = false;
        main.removeCallbacksAndMessages(null);
    }

    private void refresh(final HostConnection connection) {
        new GenericApiMethod("XBMC.GetInfoLabels").params("labels", LABELS).execute(connection, new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                if (!shown) return;
                labels = result;
                noticeBusy();
                status.setVisibility(View.GONE);
                show();
                again(connection);
            }

            @Override
            public void onError(int errorCode, String description) {
                if (!shown) return;
                status.setVisibility(View.VISIBLE);
                status.setText(getString(R.string.error_getting_properties, description));
                again(connection);
            }
        }, main);
    }

    private void again(HostConnection connection) {
        main.postDelayed(() -> {
            if (shown) refresh(connection);
        }, REFRESH_MS);
    }

    /** What doesn't change while looking: JSON-RPC's version, the skin, the sound output, the library, add-ons */
    private void once(HostConnection connection) {
        new GenericApiMethod("JSONRPC.Version").execute(connection, done(r -> {
            JsonNode v = r.path("version");
            jsonRpc = v.path("major").asInt() + "." + v.path("minor").asInt() + "." + v.path("patch").asInt();
        }), main);
        new GenericApiMethod("Settings.GetSettingValue").param("setting", "lookandfeel.skin")
                .execute(connection, done(r -> {
                    String id = r.path("value").asText("");
                    if (id.isEmpty()) return;
                    skin = id;
                    new GenericApiMethod("Addons.GetAddonDetails").param("addonid", id)
                            .params("properties", "name", "version")
                            .execute(connection, done(d -> {
                                JsonNode a = d.path("addon");
                                String name = a.path("name").asText(id);
                                String version = a.path("version").asText("");
                                skin = version.isEmpty() ? name : name + " " + version;
                            }), main);
                }), main);
        ObjectNode filter = GenericApiMethod.object().put("section", "system").put("category", "audio");
        new GenericApiMethod("Settings.GetSettings").param("filter", filter).execute(connection, done(r -> {
            for (JsonNode s : r.path("settings")) {
                if (!"audiooutput.audiodevice".equals(s.path("id").asText())) continue;
                String value = s.path("value").asText("");
                audioOut = value;
                for (JsonNode o : s.path("options")) {
                    if (value.equals(o.path("value").asText())) audioOut = o.path("label").asText(value);
                }
            }
        }), main);
        for (int n = 0; n < LIBRARY.length; n++) {
            final int i = n;
            new GenericApiMethod(LIBRARY[n][0]).param("limits", limits())
                    .execute(connection, done(r -> counts[i] = r.path("limits").path("total").asInt(-1)), main);
        }
        new GenericApiMethod("Addons.GetAddons").param("enabled", true).param("limits", limits())
                .execute(connection, done(r -> addons = r.path("limits").path("total").asInt(-1)), main);
    }

    private static ObjectNode limits() {
        return GenericApiMethod.object().put("start", 0).put("end", 1);
    }

    private interface Got {
        void got(JsonNode result);
    }

    /** An answer that fills in a bit of the page (a question Kodi can't answer just leaves it out) */
    private ApiCallback<JsonNode> done(Got got) {
        return new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                if (!isAdded()) return;
                got.got(result);
                if (labels != null) show();
            }

            @Override
            public void onError(int errorCode, String description) {
            }
        };
    }

    private String raw(String key) {
        return labels == null ? "" : labels.path(key).asText("").trim();
    }

    private void noticeBusy() {
        java.util.Map<String, Integer> seen = new java.util.HashMap<>();
        for (String key : SLOW) {
            String value = raw(key);
            if (value.isEmpty()) continue;
            Integer n = seen.get(value);
            seen.put(value, n == null ? 1 : n + 1);
            if (n != null) busy = value;
        }
    }

    private String v(String key) {
        String value = raw(key);
        if (value.equalsIgnoreCase("busy") || value.equals(busy)) {
            String last = known.get(key);
            return last == null ? "" : last;
        }
        // Unknown on this system
        if (value.equals("?") || value.equalsIgnoreCase("n/a")) return "";
        if (!value.isEmpty()) known.put(key, value);
        return value;
    }

    /** Network addresses only ("None" in Kodi's language for a second DNS server that isn't there is left out) */
    private String address(String key) {
        String value = v(key);
        return ADDRESS.matcher(value).matches() ? value : "";
    }

    /** "Link: Connected" without the "Link:" (the row says that already) */
    static String afterColon(String value) {
        int colon = value.indexOf(':');
        return colon > 0 && colon < value.length() - 1 && !value.substring(0, colon).matches(".*\\d.*")
               ? value.substring(colon + 1).trim() : value;
    }

    private void add(List<TechDetails.Row> rows, String key, @StringRes int label, @Nullable String value) {
        if (value == null || value.trim().isEmpty()) return;
        rows.add(new TechDetails.Row(key, getString(label), value.trim()));
    }

    private void section(List<TechDetails.Section> sections, @StringRes int title, List<TechDetails.Row> rows) {
        if (!rows.isEmpty()) sections.add(new TechDetails.Section(getString(title), rows));
    }

    private void show() {
        List<TechDetails.Section> sections = new ArrayList<>();

        List<TechDetails.Row> kodi = new ArrayList<>();
        add(kodi, "version", R.string.about_version, v(BUILD));
        add(kodi, "built", R.string.about_built, v(BUILT));
        add(kodi, "profile", R.string.about_profile, v(PROFILE));
        add(kodi, "language", R.string.about_language, v(LANGUAGE));
        add(kodi, "skin", R.string.about_skin, skin);
        if (addons >= 0) add(kodi, "addons", R.string.about_addons, getString(R.string.about_addons_value, addons));
        String updates = v(UPDATES);
        if (!updates.isEmpty() && !updates.equals("0")) add(kodi, "updates", R.string.about_updates, updates);
        add(kodi, "jsonrpc", R.string.about_jsonrpc, jsonRpc);
        add(kodi, "uptime", R.string.about_uptime, v(UPTIME));
        add(kodi, "totaluptime", R.string.about_total_uptime, v(TOTAL_UPTIME));
        section(sections, R.string.about_section_kodi, kodi);

        List<TechDetails.Row> system = new ArrayList<>();
        add(system, "os", R.string.about_os, v(OS));
        add(system, "cpu", R.string.about_cpu, v(CPU));
        add(system, "cpuusage", R.string.about_cpu_usage, v(CPU_USAGE));
        add(system, "cputemp", R.string.about_cpu_temp, v(CPU_TEMP));
        add(system, "gputemp", R.string.about_gpu_temp, v(GPU_TEMP));
        String fan = v(FAN);
        if (!fan.isEmpty() && !fan.startsWith("0")) add(system, "fan", R.string.about_fan, fan);
        if (!v(MEM_TOTAL).isEmpty()) {
            add(system, "memory", R.string.about_memory,
                getString(R.string.about_memory_value, v(MEM_USED), v(MEM_TOTAL), v(MEM_PERCENT)));
        }
        section(sections, R.string.about_section_system, system);

        List<TechDetails.Row> picture = new ArrayList<>();
        add(picture, "screen", R.string.about_screen, v(SCREEN));
        add(picture, "graphics", R.string.about_graphics, v(GRAPHICS));
        add(picture, "hdr", R.string.about_hdr, v(HDR));
        add(picture, "fps", R.string.about_fps, v(FPS));
        add(picture, "audioout", R.string.about_sound_output, audioOut);
        section(sections, R.string.about_section_picture_sound, picture);

        List<TechDetails.Row> network = new ArrayList<>();
        add(network, "ip", R.string.about_ip, v(IP));
        add(network, "mac", R.string.about_mac, v(MAC));
        add(network, "subnet", R.string.about_subnet, address(SUBNET));
        add(network, "gateway", R.string.about_gateway, address(GATEWAY));
        String dns = address(DNS1), dns2 = address(DNS2);
        if (!dns2.isEmpty() && !dns2.equals(dns)) dns = dns.isEmpty() ? dns2 : dns + ", " + dns2;
        add(network, "dns", R.string.about_dns, dns);
        add(network, "link", R.string.about_link, afterColon(v(LINK)));
        add(network, "internet", R.string.about_internet, v(INTERNET));
        section(sections, R.string.about_section_network, network);

        List<TechDetails.Row> storage = new ArrayList<>();
        add(storage, "drive", R.string.about_drive, drive(v(SPACE_TOTAL), v(SPACE_FREE), v(OS)));
        section(sections, R.string.about_section_storage, storage);

        List<TechDetails.Row> library = new ArrayList<>();
        for (int n = 0; n < LIBRARY.length; n++) {
            if (counts[n] >= 0) add(library, LIBRARY[n][1], LIBRARY_LABELS[n], String.valueOf(counts[n]));
        }
        section(sections, R.string.about_section_library, library);

        List<TechDetails.Row> connection = new ArrayList<>();
        HostInfo host = HostManager.getInstance(requireContext()).getHostInfo();
        if (host != null) {
            add(connection, "address", R.string.about_address,
                getString(R.string.about_address_value, host.getAddress(), host.getHttpPort(), host.getTcpPort()));
        }
        section(sections, R.string.about_section_connection, connection);

        String name = v(FRIENDLY);
        details.setTitle(name.isEmpty() ? "Kodi" : name);
        details.setSections(sections);
    }

    private static final Pattern NUMBER = Pattern.compile("(\\d+)");

    /**
     * Kodi tells the space of its system drive only ("/" on Linux, C: on Windows). On LibreELEC that's the read-only
     * system image, always full, so that is said instead of numbers that would mislead
     */
    @Nullable
    private String drive(String total, String free, String os) {
        long totalMb = number(total), freeMb = number(free);
        if (totalMb <= 0 || freeMb < 0) return null;
        if (freeMb == 0 && os.toLowerCase(Locale.ROOT).contains("libreelec")) {
            return getString(R.string.about_drive_libreelec);
        }
        int used = (int) Math.round(100.0 * (totalMb - freeMb) / totalMb);
        return getString(R.string.about_drive_value, size(freeMb), size(totalMb), used);
    }

    static long number(String text) {
        Matcher m = NUMBER.matcher(text == null ? "" : text);
        return m.find() ? Long.parseLong(m.group(1)) : -1;
    }

    static String size(long mb) {
        if (mb >= 1024) return String.format(Locale.getDefault(), "%.1f GB", mb / 1024f);
        return mb + " MB";
    }
}
