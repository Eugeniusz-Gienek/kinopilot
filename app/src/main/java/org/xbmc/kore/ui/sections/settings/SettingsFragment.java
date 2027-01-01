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
package org.xbmc.kore.ui.sections.settings;

import static org.xbmc.kore.utils.Utils.getLocale;

import android.Manifest;
import android.annotation.TargetApi;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.app.TaskStackBuilder;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.TwoStatePreference;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.xbmc.kore.BuildConfig;
import org.xbmc.kore.R;
import org.xbmc.kore.Settings;
import org.xbmc.kore.host.HostManager;
import org.xbmc.kore.ui.sections.file.FolderArt;
import org.xbmc.kore.ui.generic.LibraryEditor;
import org.xbmc.kore.ui.generic.LibraryReport;
import org.xbmc.kore.service.MediaSessionService;
import org.xbmc.kore.ui.sections.file.FolderCache;
import org.xbmc.kore.ui.sections.remote.RemoteActivity;
import org.xbmc.kore.ui.viewgroups.BandLookSheet;
import org.xbmc.kore.utils.LogUtils;
import org.xbmc.kore.utils.PictureRefresh;
import org.xbmc.kore.utils.SettingsBackup;
import org.xbmc.kore.utils.UIUtils;
import org.xbmc.kore.utils.Utils;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Simple fragment to display preferences screen
 */
public class SettingsFragment extends PreferenceFragmentCompat
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static final String TAG = LogUtils.makeLogTag(SettingsFragment.class);

    private int hostId;
    /** Set while settings are imported: the changes mustn't restart the screen one by one */
    private boolean importing;
    private Context appContext;

    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final ActivityResultLauncher<String> exportLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), this::exportTo);
    private final ActivityResultLauncher<String[]> importLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::importFrom);
    private final ActivityResultLauncher<String> phonePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (!isGranted) {
                    UIUtils.showSnackbar(getListView(),
                                         R.string.read_phone_state_permission_denied);
                    TwoStatePreference pauseCallPreference = findPreference(Settings.KEY_PREF_PAUSE_DURING_CALLS);
                    if (pauseCallPreference != null) pauseCallPreference.setChecked(false);
                }
            });

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {

        appContext = requireContext().getApplicationContext();

        // Takes over the setting it replaced, before it's shown
        org.xbmc.kore.player.PlayerActivity.whenLeaving(appContext);
        // Load the preferences from an XML resource
        setPreferencesFromResource(R.xml.preferences, null);

        // Get the preference for side menu items and change its Id to include the current host
        Preference sideMenuItems = findPreference(Settings.KEY_PREF_NAV_DRAWER_ITEMS);
        Preference remoteBarItems = findPreference(Settings.KEY_PREF_REMOTE_BAR_ITEMS);
        hostId = HostManager.getInstance(requireContext()).getHostInfo().getId();
        if (sideMenuItems != null) sideMenuItems.setKey(Settings.getNavDrawerItemsPrefKey(hostId));
        // Live view came later than some Kodis' side menu: shown ticked there like the rest
        org.xbmc.kore.liveview.LiveView.offerInMenu(requireContext(), hostId);
        org.xbmc.kore.about.AboutKodi.offerInMenu(requireContext(), hostId);
        if (remoteBarItems != null) remoteBarItems.setKey(Settings.getRemoteBarItemsPrefKey(hostId));

        // HACK: After changing the key dynamically like above, we need to force the preference
        // to read its value. This can be done by calling onSetInitialValue, which is protected,
        // so, instead of subclassing MultiSelectListPreference and make it public, this little
        // hack changes its access mode.
        // Furthermore, only do this if nothing is saved yet on the shared preferences,
        // otherwise the defaults won't be applied
        SharedPreferences sharedPreferences = getPreferenceManager().getSharedPreferences();
        if (sharedPreferences != null && sideMenuItems != null &&
            sharedPreferences.getStringSet(Settings.getNavDrawerItemsPrefKey(hostId), null) != null) {
            Class<? extends Preference> iterClass = sideMenuItems.getClass();
            try {
                Method m = iterClass.getDeclaredMethod("onSetInitialValue", Object.class);
                m.setAccessible(true);
                m.invoke(sideMenuItems, (Object)null);
            } catch (Exception e) {
                LogUtils.LOGD(TAG, "Error while setting default Nav Drawer shortcuts: " + e);
            }
        }
        if (sharedPreferences != null && remoteBarItems != null &&
            sharedPreferences.getStringSet(Settings.getRemoteBarItemsPrefKey(hostId), null) != null) {
            Class<? extends Preference> iterClass = remoteBarItems.getClass();
            try {
                Method m = iterClass.getDeclaredMethod("onSetInitialValue", Object.class);
                m.setAccessible(true);
                m.invoke(remoteBarItems, (Object)null);
            } catch (Exception e) {
                LogUtils.LOGD(TAG, "Error while setting default bottom bar shortcuts: " + e);
            }
        }

        // Check permission for phone state and set preference accordingly
        if (!hasPhonePermission()) {
            TwoStatePreference pauseCallPreference =
                    findPreference(Settings.KEY_PREF_PAUSE_DURING_CALLS);
            if (pauseCallPreference != null) pauseCallPreference.setChecked(false);
        }

        setupPreferences();
    }

    /** Shows what Kodi's library didn't get, if anything, with the counts */
    private void updateLibraryReport() {
        Preference report = findPreference(Settings.KEY_PREF_LIST_PICTURES_REPORT);
        if (report == null) return;
        int[] counts = LibraryReport.counts(requireContext());
        report.setVisible(counts != null);
        if (counts != null) {
            report.setSummary(getString(R.string.pref_list_pictures_report_summary, counts[0], counts[1],
                                        counts[2]));
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        updateLibraryReport();
        updatePhoneAudio();
        // Runs started elsewhere (the list's "Scan and try again", Files) change it while this is shown
        LibraryReport.setListener(() -> { if (isAdded()) updateLibraryReport(); });
        SharedPreferences sharedPreferences = getPreferenceScreen().getSharedPreferences();
        if (sharedPreferences != null)
            sharedPreferences.registerOnSharedPreferenceChangeListener(this);
    }

    private void updatePhoneAudio() {
        Preference phoneAudio = findPreference("pref_phone_audio");
        if (phoneAudio != null && isAdded()) {
            phoneAudio.setSummary(org.xbmc.kore.phoneaudio.PhoneAudioSettings.summary(requireContext()));
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        LibraryReport.setListener(null);
        SharedPreferences sharedPreferences = getPreferenceScreen().getSharedPreferences();
        if (sharedPreferences != null)
            sharedPreferences.unregisterOnSharedPreferenceChangeListener(this);
    }

    @TargetApi(Build.VERSION_CODES.O)
    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        if (importing || key == null) return;
        // Update summaries
        setupPreferences();
        Context ctx = requireContext();

        if (key.equals(Settings.KEY_PREF_THEME_COLOR) ||
            key.equals(Settings.KEY_PREF_THEME_VARIANT) ||
            key.equals(Settings.getNavDrawerItemsPrefKey(hostId)) ||
            key.equals((Settings.getRemoteBarItemsPrefKey(hostId)))) {
            // restart to apply new theme (actually build an entirely new task stack)
            TaskStackBuilder.create(ctx)
                            .addNextIntent(new Intent(ctx, RemoteActivity.class))
                            .addNextIntent(new Intent(ctx, SettingsActivity.class))
                            .startActivities();
        }

        // Just switched on: this is how it feels
        if (key.equals(Settings.KEY_PREF_HAPTIC_FEEDBACK)) UIUtils.haptic(getListView());

        // If the pause during call is selected, make sure we have permission to read phone state
        if (key.equals(Settings.KEY_PREF_PAUSE_DURING_CALLS) &&
            (sharedPreferences.getBoolean(Settings.KEY_PREF_PAUSE_DURING_CALLS, Settings.DEFAULT_PREF_PAUSE_DURING_CALLS))) {
            if (!hasPhonePermission()) {
                phonePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE);
            }
        }

        // If one of the settings that use the media session service are modified, restart it
        if (key.equals(Settings.KEY_PREF_PAUSE_DURING_CALLS)) {
            Intent intent = new Intent(getActivity(), MediaSessionService.class);
            ctx.stopService(intent);
            if (Utils.isOreoOrLater()) {
                ctx.startForegroundService(intent);
            } else {
                ctx.startService(intent);
            }
        }
    }

    private boolean hasPhonePermission() {
        return ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Sets up the preferences state and summaries
     */
    private void setupPreferences() {
        Context context = requireContext();

        // Theme preferences
        ListPreference themeColorPref = findPreference(Settings.KEY_PREF_THEME_COLOR);
        if (themeColorPref != null) {
            // Depending on the Android version we need to show different entries and values
            if (Utils.isSOrLater()) {
                themeColorPref.setEntries(R.array.theme_colors_array);
                themeColorPref.setEntryValues(R.array.theme_colors_values_array);
            } else {
                themeColorPref.setEntries(R.array.theme_colors_array_pre_S);
                themeColorPref.setEntryValues(R.array.theme_colors_values_array_pre_S);
            }
            themeColorPref.setSummary(themeColorPref.getEntry());
        }
        ListPreference themeVariantPref = findPreference(Settings.KEY_PREF_THEME_VARIANT);
        if (themeVariantPref != null) themeVariantPref.setSummary(themeVariantPref.getEntry());

        // Language preference
        ListPreference languagePref = findPreference(Settings.KEY_PREF_LANGUAGE);
        if (languagePref != null) {
            Locale currentLocale = getCurrentLocale();
            languagePref.setSummary(currentLocale.getDisplayLanguage(currentLocale));
            languagePref.setOnPreferenceClickListener(preference -> {
                setupLanguagePreference((ListPreference) preference);
                return true;
            });
        }

        // Use hardware volume keys
        ListPreference useHWVolKeysPref = findPreference(Settings.KEY_PREF_USE_HW_VOL_KEYS);
        if (useHWVolKeysPref != null) {
            useHWVolKeysPref.setSummary(useHWVolKeysPref.getEntry());
        }

        // Preferred YouTube addon
        ListPreference preferredYouTubeAddonPref = findPreference(Settings.KEY_PREF_YOUTUBE_ADDON_ID);
        if (preferredYouTubeAddonPref != null) {
            preferredYouTubeAddonPref.setSummary(preferredYouTubeAddonPref.getEntry());
        }

        // Clear the Files folder cache
        Preference clearFolderCache = findPreference(Settings.KEY_PREF_CLEAR_FOLDER_CACHE);
        if (clearFolderCache != null) {
            clearFolderCache.setOnPreferenceClickListener(preference -> {
                FolderCache.clear(context);
                android.widget.Toast.makeText(context, R.string.folder_cache_cleared, android.widget.Toast.LENGTH_SHORT).show();
                return true;
            });
        }

        // Pictures in lists picked before they went to Kodi's library too
        Preference sendPictures = findPreference(Settings.KEY_PREF_LIST_PICTURES_SEND_NOW);
        if (sendPictures != null) {
            sendPictures.setOnPreferenceClickListener(preference -> {
                HostManager hostManager = HostManager.getInstance(context);
                if (hostManager.getHostInfo() == null) return true;
                LibraryEditor.sendThumbs(context, FolderArt.filePicturesOnKodi(context,
                                                                               hostManager.getHostInfo().getId()),
                                         () -> { if (isAdded()) updateLibraryReport(); });
                return true;
            });
        }

        // What Kodi's library didn't get, from the sends so far
        Preference report = findPreference(Settings.KEY_PREF_LIST_PICTURES_REPORT);
        if (report != null) {
            report.setOnPreferenceClickListener(preference -> {
                LibraryReport.show(context);
                return true;
            });
        }

        Preference clearPictures = findPreference("pref_clear_picture_cache");
        if (clearPictures != null) {
            clearPictures.setOnPreferenceClickListener(preference -> {
                PictureRefresh.refresh(context, null, () -> { });
                return true;
            });
        }

        // Kodi's sound on the phone: lip sync for this Kodi and the buffer, any time
        Preference phoneAudio = findPreference("pref_phone_audio");
        if (phoneAudio != null) {
            phoneAudio.setOnPreferenceClickListener(preference -> {
                org.xbmc.kore.phoneaudio.PhoneAudioSettings.show(requireContext(), this::updatePhoneAudio);
                return true;
            });
        }

        // How band names look, with a sample
        Preference bandLook = findPreference(Settings.KEY_PREF_BAND_NAMES_LOOK);
        if (bandLook != null) {
            bandLook.setSummary(BandLookSheet.summary(context));
            bandLook.setOnPreferenceClickListener(preference -> {
                BandLookSheet.show(requireContext());
                return true;
            });
        }

        // All music videos, and what isn't played of them
        Preference cuts = findPreference("pref_cuts_all");
        if (cuts != null) {
            cuts.setOnPreferenceClickListener(preference -> {
                startActivity(new Intent(context, org.xbmc.kore.player.CutListActivity.class));
                return true;
            });
        }

        // Settings export and import
        Preference exportSettings = findPreference(Settings.KEY_PREF_EXPORT_SETTINGS);
        if (exportSettings != null) {
            exportSettings.setOnPreferenceClickListener(preference -> {
                try {
                    exportLauncher.launch(SettingsBackup.fileName());
                } catch (ActivityNotFoundException e) {
                    showMessage(R.string.settings_export_failed, getString(R.string.settings_no_file_picker), false);
                }
                return true;
            });
        }
        Preference importSettings = findPreference(Settings.KEY_PREF_IMPORT_SETTINGS);
        if (importSettings != null) {
            importSettings.setOnPreferenceClickListener(preference -> {
                try {
                    // Any file: not every file manager knows that .json is JSON, the content is checked anyway
                    importLauncher.launch(new String[] {"*/*"});
                } catch (ActivityNotFoundException e) {
                    showMessage(R.string.settings_import_failed, getString(R.string.settings_no_file_picker), false);
                }
                return true;
            });
        }

        // About preference
        String nameAndVersion = context.getString(R.string.app_name);
        try {
            nameAndVersion += " " + context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        Preference aboutPreference = findPreference(Settings.KEY_PREF_ABOUT);
        if (aboutPreference != null) {
            aboutPreference.setSummary(nameAndVersion);
            aboutPreference.setOnPreferenceClickListener(preference -> {
                AboutDialogFragment aboutDialog = new AboutDialogFragment();
                aboutDialog.show(getParentFragmentManager(), null);
                return true;
            });
        }
    }

    private void setupLanguagePreference(final ListPreference languagePref) {
        Locale[] locales = getSupportedLocales();
        Arrays.sort(locales, (o1, o2) -> o1.getLanguage().compareToIgnoreCase(o2.getLanguage()));

        final Locale deviceLocale = getSystemLocale();

        String[] displayNames = new String[locales.length + 1];
        String[] entryValues = new String[locales.length + 1];
        displayNames[0] = deviceLocale.getDisplayName(deviceLocale);
        entryValues[0] = getLanguageCountryCode(deviceLocale);
        for(int index = 0; index < locales.length; index++) {
            Locale locale = locales[index];
            displayNames[index + 1] = locale.getDisplayName(locale);
            entryValues[index + 1] = getLanguageCountryCode(locale);
        }

        languagePref.setEntries(displayNames);
        languagePref.setEntryValues(entryValues);
        languagePref.setOnPreferenceChangeListener((preference, o) -> {
            languagePref.setValue(o.toString());
            updatePreferredLanguage(o.toString());
            return true;
        });
    }

    private String getLanguageCountryCode(Locale locale) {
        String result = locale.getLanguage();
        if (!locale.getCountry().isEmpty()) {
            result += "-" + locale.getCountry();
        }
        return result;
    }

    /**
     * Gets all the supported {@link Locale} from the build configuration (defined in build.gradle)
     */
    private Locale[] getSupportedLocales() {
        Locale[] locales = new Locale[BuildConfig.SUPPORTED_LOCALES.length];
        for (int index = 0; index < BuildConfig.SUPPORTED_LOCALES.length; index++) {
            locales[index] = getLocale(BuildConfig.SUPPORTED_LOCALES[index]);
        }
        return locales;
    }

    private void updatePreferredLanguage(String localeName) {
        SharedPreferences sharedPreferences = getPreferenceManager().getSharedPreferences();
        if (sharedPreferences != null)
            sharedPreferences.edit()
                             .putString(Settings.KEY_PREF_SELECTED_LANGUAGE, localeName)
                             .apply();

        // Restart app to apply locale change
        Intent i = requireContext().getPackageManager().getLaunchIntentForPackage(requireContext().getPackageName() );
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(i);
    }

    // ---- Settings export and import ----

    private void exportTo(@Nullable Uri uri) {
        if (uri == null) return;
        final Context app = appContext;
        io.execute(() -> {
            try {
                SettingsBackup.Exported exported = SettingsBackup.export(app, uri);
                mainHandler.post(() -> showMessage(R.string.settings_exported_title,
                        counts(exported.settings, exported.hosts, exported.pictures) + "\n\n" +
                        app.getString(R.string.settings_exported_no_login), false));
            } catch (Exception e) {
                LogUtils.LOGW(TAG, "Settings export failed", e);
                mainHandler.post(() -> showMessage(R.string.settings_export_failed, describe(e), false));
            }
        });
    }

    private void importFrom(@Nullable Uri uri) {
        if (uri == null) return;
        final Context app = appContext;
        io.execute(() -> {
            try {
                SettingsBackup.Backup backup = SettingsBackup.read(app, uri);
                mainHandler.post(() -> confirmImport(backup));
            } catch (SettingsBackup.BackupException e) {
                mainHandler.post(() -> showMessage(R.string.settings_import_failed, app.getString(e.reason), false));
            } catch (Exception e) {
                LogUtils.LOGW(TAG, "Settings file couldn't be read", e);
                mainHandler.post(() -> showMessage(R.string.settings_import_failed, describe(e), false));
            }
        });
    }

    private void confirmImport(SettingsBackup.Backup backup) {
        if (!isAdded()) return;
        String message = counts(backup.settings, backup.hosts, backup.pictures) + "\n" +
                         getString(R.string.settings_import_new_hosts, backup.newHosts) + "\n\n" +
                         getString(R.string.settings_import_replaces);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.settings_import_confirm_title)
                .setMessage(message)
                .setPositiveButton(R.string.settings_import_action, (dialog, which) -> runImport(backup))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void runImport(SettingsBackup.Backup backup) {
        final Context app = appContext;
        importing = true;
        io.execute(() -> {
            try {
                SettingsBackup.Imported imported = SettingsBackup.apply(app, backup);
                String message = counts(imported.settings, imported.hosts, imported.pictures);
                if (!imported.needLogin.isEmpty()) {
                    message += "\n\n" + app.getString(R.string.settings_imported_need_login,
                                                       TextUtils.join(", ", imported.needLogin));
                }
                final String text = message + "\n\n" + app.getString(R.string.settings_imported_restart);
                mainHandler.post(() -> showMessage(R.string.settings_imported_title, text, true));
            } catch (Exception e) {
                LogUtils.LOGW(TAG, "Settings import failed", e);
                mainHandler.post(() -> showMessage(R.string.settings_import_failed, describe(e), true));
            }
        });
    }

    private String counts(int settings, int hosts, int pictures) {
        return appContext.getString(R.string.settings_backup_counts, settings, hosts, pictures);
    }

    private static String describe(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    /** Shows the outcome; after an import the app restarts when it's closed, so every screen uses the new settings */
    private void showMessage(@StringRes int title, String message, boolean restart) {
        if (!isAdded()) {
            Toast.makeText(appContext, title, Toast.LENGTH_LONG).show();
            if (restart) restartApp();
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setMessage(message)
                .setCancelable(!restart)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    if (restart) restartApp();
                })
                .show();
    }

    private void restartApp() {
        if (isAdded()) {
            Context ctx = requireContext();
            TaskStackBuilder.create(ctx)
                            .addNextIntent(new Intent(ctx, RemoteActivity.class))
                            .addNextIntent(new Intent(ctx, SettingsActivity.class))
                            .startActivities();
        } else {
            Intent launch = appContext.getPackageManager().getLaunchIntentForPackage(appContext.getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                appContext.startActivity(launch);
            }
        }
    }

    private Locale getSystemLocale() {
        return Resources.getSystem().getConfiguration().getLocales().get(0);
    }

    private Locale getCurrentLocale() {
        return getResources().getConfiguration().getLocales().get(0);
    }}
