package nisargpatel.deadreckoning.preferences;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/** Stride length (shared with the calibration screen) and recording options. */
public class AppSettings {
    /** Also edited by the settings screen. */
    public static final String FILE = "AppSettings";

    private final SharedPreferences calibration;
    private final SharedPreferences settings;

    public AppSettings(Context context) {
        calibration = context.getSharedPreferences("CalibrationPrefs", Context.MODE_PRIVATE);
        settings = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public float getStrideLength() {
        return calibration.getFloat("stride_length", 0.75f);
    }

    public boolean isStrideCalibrated() {
        return calibration.getBoolean("is_calibrated", false);
    }

    public void setStrideLength(float metres, boolean calibrated) {
        calibration.edit().putFloat("stride_length", metres).putBoolean("is_calibrated", calibrated).apply();
    }

    public boolean isAdaptiveStride() {
        return settings.getBoolean("adaptive_stride", true);
    }

    public void setAdaptiveStride(boolean value) {
        settings.edit().putBoolean("adaptive_stride", value).apply();
    }

    public boolean isNoGps() {
        return settings.getBoolean("no_gps", false);
    }

    public void setNoGps(boolean value) {
        settings.edit().putBoolean("no_gps", value).apply();
    }

    public boolean isRecordingSensors() {
        return settings.getBoolean("record_sensors", false);
    }

    public void setRecordingSensors(boolean value) {
        settings.edit().putBoolean("record_sensors", value).apply();
    }

    /** Android's own GPS instead of Google's location service. */
    public boolean isAndroidGpsPreferred() {
        return settings.getBoolean("android_gps", false);
    }

    public boolean isLearningDirection() {
        return settings.getBoolean("learn_direction", true);
    }

    public boolean isVibrating() {
        return settings.getBoolean("vibrate", true);
    }

    public boolean isKeepingScreenOn() {
        return settings.getBoolean("keep_screen_on", false);
    }

    /** The map turns so that the walking direction is up. */
    public boolean isRotatingMap() {
        return settings.getBoolean("rotate_map", false);
    }

    /** The track shows heights by colour, instead of what was measured and what was estimated. */
    public boolean isTrackColouredByHeight() {
        return "height".equals(settings.getString("track_colour", "source"));
    }

    /** Online maps are shown in dark colours in the dark theme. */
    public boolean isDarkeningMap() {
        return settings.getBoolean("dark_map", true);
    }

    public String getTheme() {
        return settings.getString("theme", "system");
    }

    public static int nightMode(String theme) {
        return "light".equals(theme) ? AppCompatDelegate.MODE_NIGHT_NO
                : "dark".equals(theme) ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
    }

    /** Whether the help was opened by itself once, when the app was first opened. */
    public boolean wasGuideShown() {
        return settings.getBoolean("guide_shown", false);
    }

    public void setGuideShown() {
        settings.edit().putBoolean("guide_shown", true).apply();
    }

    /** Whether the permissions were explained and asked for once, when the app was first opened. */
    public boolean werePermissionsAsked() {
        return settings.getBoolean("permissions_asked", false);
    }

    public void setPermissionsAsked() {
        settings.edit().putBoolean("permissions_asked", true).apply();
    }

    /** Whether GitHub is asked once a day for a newer version. */
    public boolean isCheckingUpdates() {
        return settings.getBoolean("check_updates", true);
    }

    public long getUpdateCheckTime() {
        return settings.getLong("update_check_time", 0);
    }

    public void setUpdateCheckTime(long time) {
        settings.edit().putLong("update_check_time", time).apply();
    }

    /** The version for which the user chose "Later". */
    public String getPostponedUpdate() {
        return settings.getString("update_postponed", null);
    }

    public long getPostponedUpdateTime() {
        return settings.getLong("update_postponed_time", 0);
    }

    public void postponeUpdate(String tag, long time) {
        settings.edit().putString("update_postponed", tag).putLong("update_postponed_time", time).apply();
    }

    /** The recording in progress; still set at the next start if the app was killed. */
    public String getActiveTrip() {
        return settings.getString("active_trip", null);
    }

    public void setActiveTrip(String id) {
        settings.edit().putString("active_trip", id).apply();
    }
}
