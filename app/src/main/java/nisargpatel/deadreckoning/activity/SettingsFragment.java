package nisargpatel.deadreckoning.activity;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import org.osmdroid.tileprovider.modules.SqlTileWriter;

import java.io.File;
import java.util.List;

import nisargpatel.deadreckoning.BuildConfig;
import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.preferences.AppSettings;
import nisargpatel.deadreckoning.storage.TripStorage;
import nisargpatel.deadreckoning.update.Updates;

public class SettingsFragment extends PreferenceFragmentCompat {

    private final ActivityResultLauncher<String[]> permissions = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (Permissions.lacksImportant(requireContext()) && Permissions.isBlocked(requireActivity())) {
                    Permissions.openSystemSettings(requireContext());
                }
            });

    @Override
    public void onCreatePreferences(Bundle state, String root) {
        getPreferenceManager().setSharedPreferencesName(AppSettings.FILE);
        setPreferencesFromResource(R.xml.settings, root);

        find("theme").setOnPreferenceChangeListener((p, value) -> {
            AppCompatDelegate.setDefaultNightMode(AppSettings.nightMode((String) value));
            return true;
        });

        // AndroidX (or Android 13+) stores the language itself.
        ListPreference language = (ListPreference) find("language");
        LocaleListCompat chosen = AppCompatDelegate.getApplicationLocales();
        language.setValue(chosen.isEmpty() || chosen.get(0) == null ? "" : chosen.get(0).getLanguage());
        language.setOnPreferenceChangeListener((p, value) -> {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags((String) value));
            return true;
        });

        onClick("permissions", () -> {
            List<String> missing = Permissions.missingForRecording(requireContext());
            if (missing.isEmpty()) Permissions.openSystemSettings(requireContext());
            else permissions.launch(missing.toArray(new String[0]));
        });
        find("battery").setVisible(Build.VERSION.SDK_INT >= 23);
        onClick("battery", () -> {
            if (Build.VERSION.SDK_INT >= 23) {
                open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });
        onClick("steps", () -> open(new Intent(requireContext(), StepsActivity.class)));
        onClick("guide", () -> open(new Intent(requireContext(), GuideActivity.class)));
        onClick("source", () -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(Updates.SOURCE_CODE))));
        onClick("share_log", this::shareLog);
        onClick("clear_tiles", this::clearTiles);
        find("version").setSummary(BuildConfig.VERSION_NAME);
        onClick("update", this::checkUpdate);
    }

    @Override
    public void onResume() {
        super.onResume();
        Context c = requireContext();
        boolean steps = Build.VERSION.SDK_INT < 29 || Permissions.has(c, Manifest.permission.ACTIVITY_RECOGNITION);
        boolean notes = Build.VERSION.SDK_INT < 33 || Permissions.has(c, Manifest.permission.POST_NOTIFICATIONS);
        find("permissions").setSummary(getString(R.string.set_permissions_state,
                allowed(Permissions.hasLocation(c)), allowed(steps), allowed(notes)));
    }

    private String allowed(boolean yes) {
        return getString(yes ? R.string.set_allowed : R.string.set_refused);
    }

    private Preference find(String key) {
        Preference p = findPreference(key);
        if (p == null) throw new IllegalStateException(key);
        return p;
    }

    private void onClick(String key, Runnable action) {
        find(key).setOnPreferenceClickListener(p -> {
            action.run();
            return true;
        });
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException e) {
            toast(getString(R.string.error, e.getMessage()));
        }
    }

    private void checkUpdate() {
        Preference update = find("update");
        update.setEnabled(false);
        update.setSummary(R.string.update_checking);
        Updates.check(new Updates.Listener() {
            @Override
            public void onChecked(String tag) {
                if (!isAdded()) return;
                update.setEnabled(true);
                if (tag == null) {
                    update.setSummary(R.string.update_none);
                } else {
                    update.setSummary(getString(R.string.update_available, Updates.name(tag)));
                    if (isResumed()) Updates.propose(requireContext(), tag);
                }
            }

            @Override
            public void onFailed() {
                if (!isAdded()) return;
                update.setEnabled(true);
                update.setSummary(R.string.update_failed);
            }
        });
    }

    private void shareLog() {
        File[] logs = new File(requireContext().getExternalFilesDir(null), "sensorlogs").listFiles();
        File newest = null;
        if (logs != null) {
            for (File f : logs) if (newest == null || f.lastModified() > newest.lastModified()) newest = f;
        }
        if (newest == null) toast(getString(R.string.set_no_log));
        else Sharing.share(requireActivity(), newest, "text/csv", newest.getName());
    }

    private void clearTiles() {
        Activity activity = requireActivity();
        TripStorage.IO.execute(() -> {
            boolean cleared = new SqlTileWriter().purgeCache();
            activity.runOnUiThread(() -> Toast.makeText(activity,
                    cleared ? R.string.set_tiles_cleared : R.string.set_tiles_failed, Toast.LENGTH_SHORT).show());
        });
    }

    private void toast(String text) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show();
    }
}
