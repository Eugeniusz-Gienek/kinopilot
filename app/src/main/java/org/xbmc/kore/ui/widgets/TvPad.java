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
package org.xbmc.kore.ui.widgets;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.StringRes;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.color.MaterialColors;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.GenericApiMethod;
import org.xbmc.kore.utils.UIUtils;

/** Back ▲ · / ◀ OK ▶ / · ▼ · like the remote's pad, for getting around on the TV while something here explains how */
public final class TvPad extends LinearLayout {
    public TvPad(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        addView(row(key(R.drawable.remote_back_white, R.string.back, "Input.Back"),
                    key(R.drawable.remote_up_white, R.string.up, "Input.Up"), new View(context)));
        addView(row(key(R.drawable.remote_left_white, R.string.left, "Input.Left"),
                    key(R.drawable.remote_select_white, R.string.select, "Input.Select"),
                    key(R.drawable.remote_right_white, R.string.right, "Input.Right")));
        addView(row(new View(context), key(R.drawable.remote_down_white, R.string.down, "Input.Down"), new View(context)));
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        setLayoutParams(lp);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout row(View... keys) {
        LinearLayout row = new LinearLayout(getContext());
        for (View key : keys) row.addView(key, new LayoutParams(dp(56), dp(56)));
        return row;
    }

    private ImageView key(int icon, @StringRes int label, String method) {
        ImageView k = new ImageView(getContext());
        k.setImageResource(icon);
        k.setContentDescription(getContext().getString(label));
        k.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int p = dp(12);
        k.setPadding(p, p, p, p);
        TypedValue ripple = new TypedValue();
        getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
        k.setBackgroundResource(ripple.resourceId);
        ImageViewCompat.setImageTintList(k, ColorStateList.valueOf(
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant)));
        k.setOnClickListener(v -> {
            UIUtils.haptic(v);
            new GenericApiMethod(method).execute(HostManager.getInstance(getContext()).getConnection(), null, null);
        });
        return k;
    }
}
