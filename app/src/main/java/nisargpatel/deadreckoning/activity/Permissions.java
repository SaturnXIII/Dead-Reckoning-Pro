package nisargpatel.deadreckoning.activity;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

final class Permissions {
    private Permissions() {}

    static boolean has(Context c, String permission) {
        return ContextCompat.checkSelfPermission(c, permission) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasLocation(Context c) {
        return has(c, Manifest.permission.ACCESS_FINE_LOCATION);
    }

    /** What recording needs and does not have yet. */
    static List<String> missingForRecording(Context c) {
        List<String> missing = new ArrayList<>();
        if (!hasLocation(c)) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
            missing.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 29 && !has(c, Manifest.permission.ACTIVITY_RECOGNITION)) {
            missing.add(Manifest.permission.ACTIVITY_RECOGNITION);
        }
        if (Build.VERSION.SDK_INT >= 33 && !has(c, Manifest.permission.POST_NOTIFICATIONS)) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        return missing;
    }

    /** What the user has to know: without these no position or no steps. */
    static boolean lacksImportant(Context c) {
        return !hasLocation(c) || (Build.VERSION.SDK_INT >= 29 && !has(c, Manifest.permission.ACTIVITY_RECOGNITION));
    }

    /** Android stops showing its own question after two refusals; only its settings help then. */
    static boolean isBlocked(Activity a) {
        if (Build.VERSION.SDK_INT < 23) return false;
        if (!hasLocation(a) && !a.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
            return true;
        }
        return Build.VERSION.SDK_INT >= 29 && !has(a, Manifest.permission.ACTIVITY_RECOGNITION)
                && !a.shouldShowRequestPermissionRationale(Manifest.permission.ACTIVITY_RECOGNITION);
    }

    static void openSystemSettings(Context c) {
        c.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", c.getPackageName(), null)));
    }
}
