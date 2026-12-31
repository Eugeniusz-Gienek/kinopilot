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
package org.xbmc.kore.ui.viewgroups;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.GridLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.graphics.ColorUtils;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.preference.PreferenceManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.slider.Slider;

import org.xbmc.kore.R;

/**
 * Size and colour of the band names in lists, to play with: the list behind it isn't dimmed and follows at once, and so
 * does a sample in here. Everything is kept as soon as it's changed.
 */
public final class BandLookSheet extends BottomSheetDialogFragment {
    private static final String TAG = "band_look", OWN = "own";

    /** What's offered besides the theme's two: strong ones, shown as they can be read on the theme's background */
    static final int[] COLORS = {0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF00ACC1, 0xFF1E88E5, 0xFF8E24AA, 0xFFEC407A};
    private static final int[] NAMES = {R.string.color_red, R.string.color_orange, R.string.color_yellow, R.string.color_green,
                                        R.string.color_turquoise, R.string.color_blue, R.string.color_purple, R.string.color_pink};
    private static final int IN_A_ROW = 6;
    private static final float OWN_SATURATION = 0.85f;

    /** Whether the colour is mixed with the sliders, also while that happens to be one of the others */
    private boolean own;
    private TextView sampleName, sizeNow, colorNow;
    private Slider size, hue, lightness;
    private GridLayout colors;
    private View ownSliders;
    /** Set while the sliders are put where the settings are, rather than the other way round */
    private boolean showing;

    private final SharedPreferences.OnSharedPreferenceChangeListener lookListener = (prefs, key) -> {
        if (BandLook.isAbout(key) && getView() != null) showLook();
    };

    /** @param context A screen's */
    public static void show(@NonNull Context context) {
        while (!(context instanceof FragmentActivity) && context instanceof ContextWrapper) context = ((ContextWrapper) context).getBaseContext();
        if (!(context instanceof FragmentActivity)) return;
        FragmentManager fragments = ((FragmentActivity) context).getSupportFragmentManager();
        if (!fragments.isStateSaved() && fragments.findFragmentByTag(TAG) == null) new BandLookSheet().show(fragments, TAG);
    }

    /** One line for the settings screen */
    public static String summary(@NonNull Context context) {
        return context.getString(R.string.band_look_summary, BandLook.size(context), context.getString(nameOf(BandLook.color(context))));
    }

    @StringRes
    private static int nameOf(int choice) {
        if (choice == BandLook.THEME) return R.string.band_look_color_theme;
        if (choice == BandLook.TEXT) return R.string.band_look_color_text;
        for (int i = 0; i < COLORS.length; i++) if (COLORS[i] == choice) return NAMES[i];
        return R.string.band_look_color_own;
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return inflater.inflate(R.layout.band_look_sheet, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        sampleName = view.findViewById(R.id.band_look_sample_name);
        sizeNow = view.findViewById(R.id.band_look_size_now);
        colorNow = view.findViewById(R.id.band_look_color_now);
        size = view.findViewById(R.id.band_look_size);
        hue = view.findViewById(R.id.band_look_hue);
        lightness = view.findViewById(R.id.band_look_lightness);
        colors = view.findViewById(R.id.band_look_colors);
        ownSliders = view.findViewById(R.id.band_look_own);
        Context context = view.getContext();

        sampleName.setText(R.string.band_look_sample_band);
        own = state != null ? state.getBoolean(OWN) : nameOf(BandLook.color(context)) == R.string.band_look_color_own;

        addColor(BandLook.THEME);
        addColor(BandLook.TEXT);
        for (int color : COLORS) addColor(color);
        addColor(Swatch.OWN);

        size.addOnChangeListener((slider, value, byHand) -> {
            if (!showing) BandLook.setSize(context, Math.round(value));
        });
        Slider.OnChangeListener mix = (slider, value, byHand) -> {
            if (!showing) BandLook.setColor(context, mixed());
        };
        hue.addOnChangeListener(mix);
        lightness.addOnChangeListener(mix);
        view.findViewById(R.id.band_look_reset).setOnClickListener(v -> {
            own = false;
            BandLook.reset(context);
        });
        showLook();
        PreferenceManager.getDefaultSharedPreferences(context).registerOnSharedPreferenceChangeListener(lookListener);
    }

    @Override
    public void onDestroyView() {
        PreferenceManager.getDefaultSharedPreferences(requireContext()).unregisterOnSharedPreferenceChangeListener(lookListener);
        super.onDestroyView();
    }

    @Override
    public void onStart() {
        super.onStart();
        BottomSheetDialog dialog = (BottomSheetDialog) requireDialog();
        // All of it at once, and the list in its real colours
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        Window window = dialog.getWindow();
        if (window != null) window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean(OWN, own);
    }

    private int mixed() {
        return ColorUtils.HSLToColor(new float[] {hue.getValue(), OWN_SATURATION, lightness.getValue() / 100});
    }

    /** Puts everything where the settings are */
    private void showLook() {
        showing = true;
        Context context = requireContext();
        int sp = BandLook.size(context), color = BandLook.color(context);
        size.setValue(sp);
        sizeNow.setText(String.valueOf(sp));
        colorNow.setText(own ? R.string.band_look_color_own : nameOf(color));
        BandLook.apply(sampleName);
        ViewGroup.LayoutParams row = sampleName.getLayoutParams();
        row.height = BandLook.height(sampleName);
        sampleName.setLayoutParams(row);
        for (int i = 0; i < colors.getChildCount(); i++) {
            Swatch swatch = (Swatch) colors.getChildAt(i);
            swatch.setSelected(own ? swatch.choice == Swatch.OWN : swatch.choice == color);
        }
        ownSliders.setVisibility(own ? View.VISIBLE : View.GONE);
        if (own) {
            float[] hsl = new float[3];
            ColorUtils.colorToHSL(BandLook.shown(sampleName, color), hsl);
            // Only when it isn't what they say already: going there and back again rounds
            if (color != mixed()) {
                hue.setValue(step(hsl[0], hue));
                lightness.setValue(step(hsl[2] * 100, lightness));
            }
        }
        showing = false;
    }

    private static float step(float value, Slider of) {
        float to = Math.round(value / of.getStepSize()) * of.getStepSize();
        return Math.max(of.getValueFrom(), Math.min(of.getValueTo(), to));
    }

    private void addColor(int choice) {
        Context context = colors.getContext();
        Swatch swatch = new Swatch(context, choice);
        String name = context.getString(choice == Swatch.OWN ? R.string.band_look_color_own : nameOf(choice));
        swatch.setContentDescription(name);
        TooltipCompat.setTooltipText(swatch, name);
        swatch.setOnClickListener(v -> {
            own = choice == Swatch.OWN;
            // One's own starts from the one that was there
            if (own) {
                showLook();
                BandLook.setColor(context, mixed());
            } else {
                BandLook.setColor(context, choice);
            }
            showLook();
        });
        colors.setColumnCount(IN_A_ROW);
        GridLayout.LayoutParams place = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        place.width = 0;
        place.height = Swatch.dp(context, 48);
        colors.addView(swatch, place);
    }

    /** A colour to choose */
    private static final class Swatch extends View {
        /** Opaque colours, THEME and TEXT aren't this */
        static final int OWN = 2;

        final int choice;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Drawable check;

        Swatch(Context context, int choice) {
            super(context);
            this.choice = choice;
            setClickable(true);
            setFocusable(true);
            TypedValue touched = new TypedValue();
            context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, touched, true);
            setBackgroundResource(touched.resourceId);
            check = AppCompatResources.getDrawable(context, R.drawable.ic_round_check_24);
            if (check != null) check.mutate();
        }

        static int dp(Context c, int dp) {
            return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, c.getResources().getDisplayMetrics()));
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            float x = getWidth() / 2f, y = getHeight() / 2f, r = dp(getContext(), 16);
            int color = choice == OWN ? Color.WHITE : BandLook.shown(this, choice);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            if (choice == OWN) {
                paint.setShader(new SweepGradient(x, y, new int[] {0xFFFF5252, 0xFFFFEB3B, 0xFF4CAF50, 0xFF00BCD4, 0xFF3F51B5, 0xFFE040FB, 0xFFFF5252}, null));
            }
            canvas.drawCircle(x, y, r, paint);
            paint.setShader(null);
            if (!isSelected()) return;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 2));
            paint.setColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface));
            canvas.drawCircle(x, y, r + dp(getContext(), 4), paint);
            if (check == null) return;
            boolean dark = choice == OWN || ColorUtils.calculateLuminance(color) > 0.4;
            check.setTint(dark ? Color.BLACK : Color.WHITE);
            int half = dp(getContext(), 10);
            check.setBounds(Math.round(x) - half, Math.round(y) - half, Math.round(x) + half, Math.round(y) + half);
            check.draw(canvas);
        }

        @Override
        public void setSelected(boolean selected) {
            super.setSelected(selected);
            invalidate();
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(RadioButton.class.getName());
            info.setCheckable(true);
            info.setChecked(isSelected());
        }
    }
}
