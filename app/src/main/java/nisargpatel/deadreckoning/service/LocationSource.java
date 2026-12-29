package nisargpatel.deadreckoning.service;

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.location.LocationListenerCompat;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailabilityLight;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import nisargpatel.deadreckoning.preferences.AppSettings;

/**
 * GPS positions once a second, on the main thread. Uses Google's location service when the phone
 * has it, and Android's own GPS otherwise (GrapheneOS, LineageOS...) or when the user prefers it.
 */
public final class LocationSource {

    public interface Listener {
        void onLocation(Location location);
    }

    private static final String TAG = "LocationSource";
    private static final long INTERVAL_MS = 1000;

    private final Context context;
    private final Listener listener;
    private FusedLocationProviderClient fused;
    private boolean running;

    private final LocationCallback fusedCallback = new LocationCallback() {
        @Override
        public void onLocationResult(@NonNull LocationResult result) {
            Location l = result.getLastLocation();
            if (running && l != null) listener.onLocation(l);
        }
    };
    private final LocationListenerCompat gpsListener = new LocationListenerCompat() {
        @Override
        public void onLocationChanged(@NonNull Location l) {
            if (running) listener.onLocation(l);
        }
    };

    public LocationSource(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    /** The caller has checked the location permission. */
    @SuppressLint("MissingPermission")
    public void start() {
        if (running) return;
        running = true;
        boolean google = !new AppSettings(context).isAndroidGpsPreferred()
                && GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context)
                == ConnectionResult.SUCCESS;
        if (!google) {
            startGps();
            return;
        }
        fused = LocationServices.getFusedLocationProviderClient(context);
        LocationRequest request = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
                .setMinUpdateIntervalMillis(INTERVAL_MS / 2)
                .build();
        fused.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
                .addOnFailureListener(e -> {
                    Log.w(TAG, "Google location failed, using Android's GPS", e);
                    if (running) startGps();
                });
    }

    @SuppressLint("MissingPermission")
    private void startGps() {
        LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, INTERVAL_MS, 0, gpsListener, Looper.getMainLooper());
        } catch (IllegalArgumentException | SecurityException e) {
            Log.w(TAG, "No GPS on this phone", e);
        }
    }

    public void stop() {
        if (!running) return;
        running = false;
        if (fused != null) fused.removeLocationUpdates(fusedCallback);
        fused = null;
        ((LocationManager) context.getSystemService(Context.LOCATION_SERVICE)).removeUpdates(gpsListener);
    }
}
