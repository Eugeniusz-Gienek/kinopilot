/*
 * Copyright 2015 Synced Synapse. All rights reserved.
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
package org.xbmc.kore.ui.sections.addon;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.MenuItem;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.core.text.TextDirectionHeuristicsCompat;
import androidx.fragment.app.Fragment;

import org.xbmc.kore.R;
import org.xbmc.kore.host.HostConnection;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.jsonrpc.method.Input;
import org.xbmc.kore.ui.AbstractFragment;
import org.xbmc.kore.ui.BaseMediaActivity;
import org.xbmc.kore.ui.generic.SendTextDialogFragment;
import org.xbmc.kore.ui.sections.remote.RemoteActivity;
import org.xbmc.kore.utils.LogUtils;
import org.xbmc.kore.utils.UIUtils;

import java.lang.ref.WeakReference;

/**
 * Controls the presentation of Addons information (list, details)
 * All the information is presented by specific fragments
 */
public class AddonsActivity extends BaseMediaActivity
        implements AddonListFragment.OnAddonSelectedListener,
                   SendTextDialogFragment.SendTextDialogListener {
    private static final String TAG = LogUtils.makeLogTag(AddonsActivity.class);

    public static final String ADDONID = "addon_id";
    public static final String ADDONTITLE = "addon_title";
    
    private static final String DUMMY_INPUT = "kore_dummy_input";

    private String selectedAddonId;
    private String selectedAddonTitle;

    // Closes Kodi's keyboard if nothing was sent before the add-on's request times out. Kept outside the activity,
    // so turning the phone doesn't lose it
    private static final Handler inputTimeoutHandler = new Handler(Looper.getMainLooper());
    private static Runnable inputTimeout;
    private static WeakReference<AddonsActivity> current = new WeakReference<>(null);

    private static void startInputTimeout(Context context) {
        Context app = context.getApplicationContext();
        stopInputTimeout();
        inputTimeout = () -> {
            inputTimeout = null;
            sendDummy(app);
            AddonsActivity activity = current.get();
            if (activity != null && !activity.isFinishing()) {
                SendTextDialogFragment.dismissIfShown(activity.getSupportFragmentManager());
                UIUtils.showSnackbar(activity.findViewById(android.R.id.content), R.string.send_text_timeout);
            }
        };
        inputTimeoutHandler.postDelayed(inputTimeout, HostConnection.TCP_READ_TIMEOUT - 2000);
    }

    /** @return Whether Kodi's keyboard was still waiting for us */
    private static boolean stopInputTimeout() {
        if (inputTimeout == null) return false;
        inputTimeoutHandler.removeCallbacks(inputTimeout);
        inputTimeout = null;
        return true;
    }

    /** Closes Kodi's keyboard with a dummy text */
    private static void sendDummy(Context context) {
        HostManager hostManager = HostManager.getInstance(context);
        if (hostManager.getHostInfo() == null) return;
        // The add-on's request is still waiting for its answer over TCP. After the dummy that would be the results
        // for the dummy text, so it's ignored
        hostManager.getConnection().setIgnoreTcpResponse(true);
        HostConnection httpHostConnection = new HostConnection(hostManager.getHostInfo());
        httpHostConnection.setProtocol(HostConnection.PROTOCOL_HTTP);
        new Input.SendText(DUMMY_INPUT, true).execute(httpHostConnection, null, null);
    }

    @Override
    protected Fragment createFragment() {
        return new AddonListContainerFragment();
    }

    @Override
    protected String getActionBarTitle() {
        return TextUtils.isEmpty(selectedAddonTitle) ? getResources().getString(R.string.addons)
                                                     : selectedAddonTitle;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            selectedAddonId = savedInstanceState.getString(ADDONID, null);
            selectedAddonTitle = savedInstanceState.getString(ADDONTITLE, null);
        }
        super.onCreate(savedInstanceState);
        current = new WeakReference<>(this);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(ADDONID, selectedAddonId);
        outState.putString(ADDONTITLE, selectedAddonTitle);
    }

    @Override
    protected void onDestroy() {
        // Left while Kodi's keyboard still waits for text: it's closed now, not left on the TV
        if (isFinishing() && stopInputTimeout()) sendDummy(this);
        if (current.get() == this) current = new WeakReference<>(null);
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.action_show_remote) {
            // Starts remote
            Intent launchIntent = new Intent(this, RemoteActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(launchIntent);
            return true;
        } else if (itemId == android.R.id.home) {
            // Only respond to this if we are showing the details in portrait mode,
            // which can be checked by checking if selected movie != -1, in which case we
            // should go back to the previous fragment, which is the list.
            if (selectedAddonId != null) {
                selectedAddonId = null;
                selectedAddonTitle = null;
                updateActionBar(getActionBarTitle(), false);
                getSupportFragmentManager().popBackStack();
                return true;
            }
        }

        return super.onOptionsItemSelected(item);
    }

    @Override
    protected boolean handleBack() {
        // If we are showing details in portrait, clear selected and show action bar
        if (selectedAddonId != null) {
            selectedAddonId = null;
            selectedAddonTitle = null;
            updateActionBar(getActionBarTitle(), false);
        }
        return super.handleBack();
    }

    /**
     * Callback from list fragment when a addon is selected.
     * Switch fragment in portrait
     */
    public void onAddonSelected(AbstractFragment.DataHolder dataHolder, ImageView sharedImageView) {
        Bundle bundle = dataHolder.getBundle();
        selectedAddonId = bundle.getString(AddonInfoFragment.BUNDLE_KEY_ADDONID);
        selectedAddonTitle = dataHolder.getTitle();

        // Replace list fragment
        dataHolder.setSquarePoster(true);
        if (bundle.getBoolean(AddonInfoFragment.BUNDLE_KEY_BROWSABLE)) {
            showFragment(AddonTabsFragment.class, dataHolder.getBundle());
        } else {
            showFragment(AddonInfoFragment.class, dataHolder.getBundle());
        }

        updateActionBar(getActionBarTitle(), true);
    }

    @Override
    public void onInputRequested(String title, String type, String value) {
        // The dialog starts with Kodi's value and fits the kind of input
        final SendTextDialogFragment dialog =
                SendTextDialogFragment.newInstance(title, type, value);
        if (!dialog.showReplacing(getSupportFragmentManager())) return;
        // A new request restarts the wait
        startInputTimeout(this);
    }

    @Override
    public void onInputFinished() {
        // Kodi's keyboard closed (on the TV, or after our text), close ours if it's still open
        stopInputTimeout();
        if (SendTextDialogFragment.dismissIfShown(getSupportFragmentManager())) {
            UIUtils.showSnackbar(findViewById(android.R.id.content), R.string.send_text_kodi_closed);
        }
    }

    /**
     * Callbacks from Send text dialog
     */
    @Override
    public void onSendTextFinished(String text, boolean done) {
        stopInputTimeout();
        if (TextDirectionHeuristicsCompat.FIRSTSTRONG_LTR.isRtl(text, 0, text.length())) {
            text = new StringBuilder(text).reverse().toString();
        }
        sendTextInput(text, done);
    }

    @Override
    public void onSendTextCancel() {
        // Cancel or Back: Kodi's keyboard is closed right away
        if (stopInputTimeout()) sendDummy(this);
    }

    private void sendTextInput(String text, boolean done) {
        HostManager hostManager = HostManager.getInstance(this);
        hostManager.getConnection().setIgnoreTcpResponse(false);

        HostConnection httpHostConnection = new HostConnection(hostManager.getHostInfo());
        httpHostConnection.setProtocol(HostConnection.PROTOCOL_HTTP);

        Input.SendText action = new Input.SendText(text, done);
        // Show what Kodi answered
        action.execute(httpHostConnection,
                       SendTextDialogFragment.reportResult(findViewById(android.R.id.content), text.length()),
                       new Handler(Looper.getMainLooper()));
    }
}
