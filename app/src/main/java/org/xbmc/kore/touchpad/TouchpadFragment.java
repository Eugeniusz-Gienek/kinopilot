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
package org.xbmc.kore.touchpad;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostInfo;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.ApiCallback;
import org.xbmc.kore.jsonrpc.ApiMethod;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.jsonrpc.method.Input;
import org.xbmc.kore.liveview.LiveView;
import org.xbmc.kore.liveview.LiveViewActivity;
import org.xbmc.kore.ui.sections.hosts.EditHostActivity;
import org.xbmc.kore.ui.sections.hosts.HostFragmentManualConfiguration;
import org.xbmc.kore.utils.NetUtils;
import org.xbmc.kore.utils.UIUtils;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The phone as Kodi's touchpad, with two buttons. It begins with Kodi's own pointer, which is there at once and needs no
 * add-on, and goes on with a real mouse if Live view has been set up for this Kodi.
 */
public class TouchpadFragment extends Fragment {
    private static final String PREF_POINTER = "pref_touchpad_pointer", PREF_SCROLLING = "pref_touchpad_scrolling";
    private static final int AS_IT_COMES = 50;
    /** So far a finger goes, in dp, for the pointer to cross the screen at the pace of the finger. The same on any phone or tablet */
    private static final float ACROSS = 400;
    private static final String PREF_KNOWN = "pref_touchpad_known";
    private static final String POINTER = "Window.IsVisible(Pointer.xml)";
    /** Kodi shows the pointer as soon as it moves, and hides it after five seconds without */
    private static final long SHOWS_MS = 800, HIDES_MS = 4000;
    private static final int LOOKS = 3;

    private final Handler main = new Handler(Looper.getMainLooper());
    private HostManager hosts;
    private HostInfo host;
    private PadView pad;
    private Gestures gestures;
    private View hint, problem;
    private TextView problemText;
    private Button problemDoes, problemAgain;

    @Nullable private Mouse mouse;
    private boolean real;
    /** Live view shows something else than Kodi, so its mouse is no help */
    private boolean onlyKodis;
    /** Counts up whenever it begins again: what older tries still say doesn't matter */
    private int round;
    /** Where the pointer is. It stays there for the next time */
    private static float x = 0.5f, y = 0.5f;
    private long movedAt;
    private boolean looking, seen;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        View all = inflater.inflate(R.layout.fragment_touchpad, container, false);
        pad = all.findViewById(R.id.touchpad_pad);
        hint = all.findViewById(R.id.touchpad_hint);
        problem = all.findViewById(R.id.touchpad_problem);
        problemText = all.findViewById(R.id.touchpad_problem_text);
        problemDoes = all.findViewById(R.id.touchpad_problem_does);
        problemAgain = all.findViewById(R.id.touchpad_problem_again);
        problemAgain.setOnClickListener(v -> begin());
        gestures = new Gestures(does);
        pad.setGestures(gestures);
        button(all.findViewById(R.id.touchpad_left), Gestures.LEFT);
        button(all.findViewById(R.id.touchpad_right), Gestures.RIGHT);
        small(all, R.id.touchpad_back, new Input.Back());
        small(all, R.id.touchpad_home, new Input.Home());
        small(all, R.id.touchpad_osd, new Input.ExecuteAction(Input.ExecuteAction.OSD));
        small(all, R.id.touchpad_info, new Input.ExecuteAction(Input.ExecuteAction.INFO));
        // As on the remote
        all.findViewById(R.id.touchpad_info).setOnLongClickListener(v -> {
            call(new Input.ExecuteAction(Input.ExecuteAction.PLAYERPROCESSINFO));
            return true;
        });
        small(all, R.id.touchpad_help, null).setOnClickListener(v -> help());
        View speeds = all.findViewById(R.id.touchpad_speeds);
        small(all, R.id.touchpad_speed, null).setOnClickListener(v ->
            speeds.setVisibility(speeds.isShown() ? View.GONE : View.VISIBLE));
        all.findViewById(R.id.touchpad_speeds_done).setOnClickListener(v -> speeds.setVisibility(View.GONE));
        Slider pointer = slider(all, R.id.touchpad_pointer, PREF_POINTER), scrolling = slider(all, R.id.touchpad_scrolling, PREF_SCROLLING);
        all.findViewById(R.id.touchpad_speeds_reset).setOnClickListener(v -> {
            pointer.setValue(AS_IT_COMES);
            scrolling.setValue(AS_IT_COMES);
        });
        hint.setVisibility(prefs().getBoolean(PREF_KNOWN, false) ? View.GONE : View.VISIBLE);
        all.findViewById(R.id.touchpad_hint_done).setOnClickListener(v -> {
            prefs().edit().putBoolean(PREF_KNOWN, true).apply();
            hint.setVisibility(View.GONE);
        });
        return all;
    }

    private android.content.SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(requireContext());
    }

    private void call(ApiMethod<String> what) {
        what.execute(hosts.getConnection(), new ApiCallback<String>() {
            @Override
            public void onSuccess(String result) { }

            @Override
            public void onError(int errorCode, String description) { }
        }, main);
    }

    private View small(View all, int id, @Nullable ApiMethod<String> does) {
        View b = all.findViewById(id);
        TooltipCompat.setTooltipText(b, b.getContentDescription());
        UIUtils.hapticOnPress(b);
        if (does != null) b.setOnClickListener(v -> call(does));
        return b;
    }

    private Slider slider(View all, int id, String pref) {
        Slider s = all.findViewById(id);
        s.setValue(Math.round(Math.max(0, Math.min(100, prefs().getInt(pref, AS_IT_COMES))) / 5f) * 5);
        s.addOnChangeListener((slider, value, byHand) -> {
            prefs().edit().putInt(pref, (int) value).apply();
            speeds();
        });
        return s;
    }

    /** From less than half to more than double */
    private static float times(int percent) {
        return (float) Math.pow(2.7, (percent - AS_IT_COMES) / 50.);
    }

    private void speeds() {
        gestures.setSpeeds(times(prefs().getInt(PREF_POINTER, AS_IT_COMES)), times(prefs().getInt(PREF_SCROLLING, AS_IT_COMES)));
    }

    /** It goes down and comes up with the finger, so another one can move the pointer meanwhile. Only these can be felt */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void button(View button, int which) {
        button.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    UIUtils.haptic(v);
                    v.setPressed(true);
                    does.button(which, true);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    does.button(which, false);
                    return true;
                default:
                    return true;
            }
        });
        // For those who don't see the screen, or use keys
        button.setOnClickListener(v -> {
            does.button(which, true);
            does.button(which, false);
        });
    }

    private final Gestures.Does does = new Gestures.Does() {
        @Override
        public void move(float dx, float dy) {
            x = Math.max(0, Math.min(1, x + dx / ACROSS));
            y = Math.max(0, Math.min(1, y + dy / ACROSS * 16 / 9));
            movedAt = android.os.SystemClock.uptimeMillis();
            if (mouse != null) mouse.move(x, y);
            if (!seen && !looking) {
                looking = true;
                int my = round;
                main.postDelayed(() -> look(my, 1), SHOWS_MS);
            }
        }

        @Override
        public void button(int which, boolean down) {
            if (mouse != null) mouse.button(which, down);
        }

        @Override
        public void scroll(int notches, boolean sideways) {
            if (mouse != null) mouse.scroll(notches, sideways);
        }

        @Override
        public void back() {
            ask(new GenericApiMethod("Input.Back"), r -> { });
        }

        @Override
        public void home() {
            ask(new GenericApiMethod("Input.Home"), r -> { });
        }
    };

    // ---- Connected to Kodi

    @Override
    public void onStart() {
        super.onStart();
        hosts = HostManager.getInstance(requireContext());
        speeds();
        onlyKodis = false;
        begin();
    }

    @Override
    public void onStop() {
        super.onStop();
        round++;
        main.removeCallbacksAndMessages(null);
        use(null, false);
    }

    private void use(@Nullable Mouse next, boolean isReal) {
        Mouse before = mouse;
        mouse = next;
        real = isReal;
        if (before != null) new Thread(before::stop, "TouchpadStop").start();
    }

    private void begin() {
        round++;
        main.removeCallbacksAndMessages(null);
        looking = seen = false;
        problem.setVisibility(View.GONE);
        host = hosts.getHostInfo();
        if (host == null) return;
        int my = round;
        HostInfo to = host;
        new Thread(() -> {
            try {
                InetAddress a = NetUtils.getInet4AddressByName(to.getAddress());
                int port = to.getEventServerPort() > 0 ? to.getEventServerPort() : HostInfo.DEFAULT_EVENT_SERVER_PORT;
                KodiMouse m = new KodiMouse(a, port, asks);
                main.post(() -> {
                    if (my == round && !real) use(m, false);
                    else m.stop();
                });
            } catch (java.io.IOException e) {
                main.post(() -> {
                    if (my == round && mouse == null) noKodi();
                });
            }
        }, "TouchpadStart").start();
        if (onlyKodis) return;
        LiveView.shared(requireContext(), hosts.getConnection(), host.getId(), (port, password) -> {
            if (my == round && isAdded()) tryReal(my, port, password);
        });
    }

    private void tryReal(int my, int port, String password) {
        RealMouse[] it = new RealMouse[1];
        it[0] = new RealMouse(host.getAddress(), port, password, new RealMouse.Listener() {
            @Override
            public void ready() {
                main.post(() -> {
                    if (my != round) {
                        it[0].stop();
                        return;
                    }
                    use(it[0], true);
                    seen = false;
                });
            }

            @Override
            public void gone(String why) {
                main.post(() -> {
                    // Then it's Kodi's own again
                    if (my == round && mouse == it[0]) {
                        real = false;
                        begin();
                    }
                });
            }
        });
        it[0].start();
    }

    private interface Then {
        void then(@Nullable JsonNode result);
    }

    private void ask(GenericApiMethod what, Then then) {
        what.execute(hosts.getConnection(), new ApiCallback<JsonNode>() {
            @Override
            public void onSuccess(JsonNode result) {
                then.then(result);
            }

            @Override
            public void onError(int errorCode, String description) {
                then.then(null);
            }
        }, main);
    }

    private final KodiMouse.Asks asks = new KodiMouse.Asks() {
        @Override
        public void labels(KodiMouse.Then then, String... labels) {
            ask(new GenericApiMethod("XBMC.GetInfoLabels").params("labels", labels), r -> {
                if (r == null) {
                    then.then(null);
                    return;
                }
                Map<String, String> all = new HashMap<>();
                for (Iterator<Map.Entry<String, JsonNode>> i = r.fields(); i.hasNext(); ) {
                    Map.Entry<String, JsonNode> e = i.next();
                    all.put(e.getKey(), e.getValue().asText(""));
                }
                then.then(all);
            });
        }

        @Override
        public void isActive(KodiMouse.Is is, String window) {
            String what = "Window.IsActive(" + window + ")";
            ask(new GenericApiMethod("XBMC.GetInfoBooleans").params("booleans", what),
                r -> is.is(r != null && r.path(what).asBoolean(false)));
        }
    };

    // ---- If the pointer doesn't come

    private void look(int my, int times) {
        if (my != round || !isAdded()) return;
        ask(new GenericApiMethod("XBMC.GetInfoBooleans").params("booleans", POINTER), r -> {
            if (my != round || !isAdded()) return;
            if (r == null) {
                looking = false;
                noKodi();
            } else if (r.path(POINTER).asBoolean(false)) {
                looking = false;
                seen = true;
                problem.setVisibility(View.GONE);
            } else if (times < LOOKS) {
                main.postDelayed(() -> look(my, times + 1), SHOWS_MS);
            } else {
                looking = false;
                // It may be hidden again by now. The next time it moves tells more
                if (android.os.SystemClock.uptimeMillis() - movedAt < HIDES_MS) why(my);
            }
        });
    }

    private void noKodi() {
        say(getString(R.string.touchpad_no_kodi, host.getName()), 0, null);
    }

    private void say(String what, int does, @Nullable Runnable it) {
        problemText.setText(what);
        problemDoes.setVisibility(it == null ? View.GONE : View.VISIBLE);
        if (it != null) {
            problemDoes.setText(does);
            problemDoes.setOnClickListener(v -> it.run());
        }
        problem.setVisibility(View.VISIBLE);
        hint.setVisibility(View.GONE);
    }

    /** Is it switched off in Kodi? */
    private void why(int my) {
        List<String> ids = new ArrayList<>(), names = new ArrayList<>();
        settings("system", "input", r -> {
            off(r, ids, names, "input.enablemouse");
            settings("services", "control", s -> {
                if (my != round || !isAdded()) return;
                if (!real) off(s, ids, names, "services.esenabled", "services.esallinterfaces");
                if (ids.isEmpty() && real) {
                    onlyKodis = true;
                    real = false;
                    begin();
                } else if (ids.isEmpty()) {
                    int port = host.getEventServerPort() > 0 ? host.getEventServerPort() : HostInfo.DEFAULT_EVENT_SERVER_PORT;
                    say(getString(R.string.touchpad_no_way, port), R.string.touchpad_edit_host, () -> startActivity(
                            new Intent(requireContext(), EditHostActivity.class).putExtra(HostFragmentManualConfiguration.HOST_ID, host.getId())));
                } else {
                    say(getString(R.string.touchpad_off), R.string.touchpad_turn_on, () -> turnOn(ids, names));
                }
            });
        });
    }

    private void settings(String section, String category, Then then) {
        ask(new GenericApiMethod("Settings.GetSettings").param("level", "expert")
                    .param("filter", GenericApiMethod.object().put("section", section).put("category", category)), then);
    }

    private static void off(@Nullable JsonNode settings, List<String> ids, List<String> names, String... wanted) {
        if (settings == null) return;
        for (String id : wanted)
            for (JsonNode s : settings.path("settings"))
                if (id.equals(s.path("id").asText()) && !s.path("value").asBoolean(true)) {
                    ids.add(id);
                    names.add(s.path("label").asText(id));
                }
    }

    /** That's somebody's Kodi, so it's said what exactly changes there */
    private void turnOn(List<String> ids, List<String> names) {
        StringBuilder all = new StringBuilder("\n");
        for (String n : names) all.append("\n• ").append(n);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.touchpad_turn_on_title)
                .setMessage(getString(R.string.touchpad_turn_on_about, all.toString()))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.touchpad_turn_on_yes, (d, w) -> turnOn(round, new ArrayList<>(ids), all.toString()))
                .show();
    }

    private void turnOn(int my, List<String> ids, String names) {
        if (my != round || !isAdded()) return;
        if (ids.isEmpty()) {
            // Its server starts again after that
            problem.setVisibility(View.GONE);
            main.postDelayed(this::begin, 1500);
            return;
        }
        String id = ids.remove(0);
        ask(new GenericApiMethod("Settings.SetSettingValue").param("setting", id).param("value", true), r -> {
            if (my != round || !isAdded()) return;
            if (r == null) say(getString(R.string.touchpad_not_changed, names), 0, null);
            else turnOn(my, ids, names);
        });
    }

    // ---- What fingers can do

    private void help() {
        Context c = requireContext();
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(c)
                .setTitle(R.string.touchpad)
                .setMessage(getString(R.string.touchpad_gestures) + "\n\n" + getString(real ? R.string.touchpad_is_real : R.string.touchpad_is_kodis))
                .setPositiveButton(R.string.live_view_got_it, null);
        if (!real) b.setNeutralButton(R.string.live_view, (d, w) -> startActivity(new Intent(c, LiveViewActivity.class)));
        b.show();
    }

    boolean isReal() {
        return real;
    }

    boolean isSeen() {
        return seen;
    }
}
