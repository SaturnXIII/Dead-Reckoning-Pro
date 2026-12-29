package nisargpatel.deadreckoning.service;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import nisargpatel.deadreckoning.model.Trip;

/** Connects a screen to the {@link TrackingService}: connect in onStart, disconnect in onStop. */
public class TrackingClient implements ServiceConnection {

    private final Context context;
    private final TrackingService.Listener listener;
    private TrackingService service;
    private boolean bound;

    public TrackingClient(Context context, TrackingService.Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    public void connect() {
        bound = context.bindService(new Intent(context, TrackingService.class), this, Context.BIND_AUTO_CREATE);
    }

    public void disconnect() {
        if (service != null) service.removeListener(listener);
        if (bound) context.unbindService(this);
        bound = false;
        service = null;
    }

    @Nullable
    public TrackingService get() {
        return service;
    }

    public boolean isRecording() {
        return service != null && service.isRecording();
    }

    public void start(double startLat, double startLon) {
        if (service == null) return;
        startForeground();
        service.startRecording(startLat, startLon);
    }

    public void resume(Trip trip) {
        if (service == null) return;
        startForeground();
        service.resumeRecording(trip);
    }

    private void startForeground() {
        // Android 14+ only accepts the service with location or physical activity allowed, and
        // crashes an app that asks for it and cannot deliver.
        if (Build.VERSION.SDK_INT < 34 || has(Manifest.permission.ACCESS_FINE_LOCATION)
                || has(Manifest.permission.ACTIVITY_RECOGNITION)) {
            try {
                ContextCompat.startForegroundService(context, new Intent(context, TrackingService.class));
            } catch (RuntimeException e) {
                Log.w("TrackingClient", "No foreground service", e); // recording still works on screen
            }
        }
    }

    private boolean has(String permission) {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder binder) {
        service = ((TrackingService.LocalBinder) binder).get();
        service.addListener(listener);
        listener.onTrackingChanged();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        service = null;
    }
}
