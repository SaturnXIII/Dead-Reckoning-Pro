package nisargpatel.deadreckoning.service;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.activity.MainContainerActivity;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.preferences.AppSettings;
import nisargpatel.deadreckoning.preferences.StepCounterPreferences;
import nisargpatel.deadreckoning.preferences.TurnModePreferences;
import nisargpatel.deadreckoning.record.SensorLog;
import nisargpatel.deadreckoning.sensor.DeadReckoningEngine;
import nisargpatel.deadreckoning.sensor.SensorPipeline;
import nisargpatel.deadreckoning.storage.TripStorage;

/**
 * Owns the recording: sensors, GPS, engine and autosave. Screens only display it, so closing,
 * rotating or re-theming them does not touch a running track.
 */
public class TrackingService extends Service implements SensorEventListener {

    private static final String TAG = "TrackingService";
    private static final String CHANNEL_ID = "recording";
    private static final int NOTIFICATION_ID = 4711;
    private static final long MAX_WAKE_MS = 12L * 60 * 60 * 1000; // safety limit
    private static final long AUTOSAVE_MS = 30_000L;
    private static final long TICK_MS = 1000L;
    private static final long UI_MIN_INTERVAL_MS = 200L;
    private static final long CLOCK_TOLERANCE_NS = 2_000_000_000L;

    private static final String ACTION_PAUSE = "pause";
    private static final String ACTION_RESUME = "resume";
    private static final String ACTION_STOP = "stop";

    public interface Listener {
        void onTrackingChanged();

        /** Result of a save; {@code error} is null on success. */
        default void onTripSaved(IOException error) {}
    }

    public class LocalBinder extends Binder {
        public TrackingService get() {
            return TrackingService.this;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();

    private DeadReckoningEngine engine;
    private SensorPipeline pipeline;
    private TripStorage storage;
    private AppSettings settings;
    private SensorManager sensorManager;
    private LocationSource gps;
    private PowerManager.WakeLock wakeLock;
    private SensorLog log;
    private boolean recording;
    private boolean paused;
    private boolean gpsRunning;
    private boolean gpsWasGood;
    private boolean gpsLost;
    /** Some phones stamp sensor samples with another clock than GPS fixes: what to add, per sensor type. */
    private final long[] clockShift = new long[8];
    private final boolean[] clockKnown = new boolean[8];
    private boolean declinationSet;
    private Location lastLocation;
    private long lastAutosave;
    private long lastUi;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!recording) return;
            long now = SystemClock.elapsedRealtime();
            engine.tick(now);
            reportGps();
            if (now - lastAutosave >= AUTOSAVE_MS) {
                lastAutosave = now;
                autosave();
                updateNotification();
            }
            notifyListeners(true);
            handler.postDelayed(this, TICK_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        storage = new TripStorage(this);
        settings = new AppSettings(this);
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        gps = new LocationSource(this, this::onLocation);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return new LocalBinder();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (action != null) { // a button of the notification
            if (ACTION_STOP.equals(action)) stopRecording();
            else setPaused(ACTION_PAUSE.equals(action));
            if (!recording) stopSelf();
        } else if (!goForeground()) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public boolean isRecording() {
        return recording;
    }

    public boolean isPaused() {
        return paused;
    }

    /** Null before the first recording of this process. After a stop it keeps the last one. */
    @Nullable
    public DeadReckoningEngine getEngine() {
        return engine;
    }

    public boolean isHandlingPhone() {
        return recording && pipeline.isHandlingPhone();
    }

    @Nullable
    public Location getLastLocation() {
        return lastLocation;
    }

    /**
     * @param startLat,startLon where the user is, NaN to wait for GPS.
     */
    public void startRecording(double startLat, double startLon) {
        if (recording) return;
        long now = SystemClock.elapsedRealtime();
        engine = new DeadReckoningEngine(new Trip(), now);
        begin(now, startLat, startLon);
    }

    /** Goes on with a trip that was cut off when Android closed the app, or stopped too early. */
    public void resumeRecording(Trip trip) {
        if (recording) return;
        long now = SystemClock.elapsedRealtime();
        if (engine != null && engine.getTrip().getId().equals(trip.getId())) {
            engine.getTrip().setName(trip.getName());
            engine.reopen(now);
        } else {
            engine = DeadReckoningEngine.resume(trip, now, System.currentTimeMillis());
        }
        begin(now, Double.NaN, Double.NaN);
    }

    private void begin(long now, double startLat, double startLon) {
        engine.setLearnDirection(settings.isLearningDirection());
        engine.setStrideLength(settings.getStrideLength());
        engine.setAdaptiveStride(settings.isAdaptiveStride());
        engine.setCompassFollow(new TurnModePreferences(this).getTurnMode() == TurnModePreferences.TurnMode.AUTO);
        engine.setNoGps(settings.isNoGps() || !hasLocationPermission());
        declinationSet = false;
        lastLocation = null;
        gpsWasGood = false;
        gpsLost = false;
        java.util.Arrays.fill(clockKnown, false);
        if (!Double.isNaN(startLat)) {
            updateDeclination(startLat, startLon, 0);
            engine.setPosition(startLat, startLon, now);
        }

        Sensor magnetic = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        // Without a north reference fall back to the one magnetic sensor (if any).
        Sensor game = magnetic == null ? null
                : sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        Sensor detector = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR);
        StepCounterPreferences.StepMode mode = new StepCounterPreferences(this).getStepMode();
        if (mode == StepCounterPreferences.StepMode.ANDROID && (detector == null || !canUseStepDetector())) {
            mode = StepCounterPreferences.StepMode.DYNAMIC;
        }
        pipeline = new SensorPipeline(engine, mode, game != null);
        openLog();
        register(sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION));
        register(game);
        register(magnetic);
        register(sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE));
        if (mode == StepCounterPreferences.StepMode.ANDROID) register(detector);

        recording = true;
        paused = false;
        settings.setActiveTrip(engine.getTrip().getId());
        lastAutosave = now;
        acquireWakeLock();
        updateGps();
        handler.postDelayed(ticker, TICK_MS);
        notifyListeners(true);
    }

    private void register(Sensor sensor) {
        if (sensor != null) sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
    }

    public void setPaused(boolean value) {
        if (!recording || paused == value) return;
        paused = value;
        pipeline.setPaused(value);
        if (value) engine.pause(SystemClock.elapsedRealtime());
        else engine.unpause(SystemClock.elapsedRealtime());
        gpsWasGood = false; // switching GPS off for the pause is not a lost signal
        updateGps();
        updateNotification();
        notifyListeners(true);
    }

    public void stopRecording() {
        if (!recording) return;
        recording = false;
        paused = false;
        handler.removeCallbacks(ticker);
        sensorManager.unregisterListener(this);
        updateGps();
        closeLog();
        engine.finish(SystemClock.elapsedRealtime());
        // Keep what was learned from GPS, unless the user measured the stride themselves.
        if (!settings.isStrideCalibrated() && settings.isAdaptiveStride()) {
            settings.setStrideLength((float) engine.getBaseStride(), false);
        }
        storage.saveAsync(engine.getTrip().snapshot(System.currentTimeMillis()), error -> {
            if (error == null && !recording) settings.setActiveTrip(null);
            for (Listener l : listeners) l.onTripSaved(error);
        });
        releaseWakeLock();
        stopForegroundCompat();
        stopSelf();
        notifyListeners(true);
    }

    public void setNoGps(boolean off) {
        settings.setNoGps(off);
        if (recording) {
            engine.setNoGps(off || !hasLocationPermission());
            updateGps();
        }
        notifyListeners(true);
    }

    public void setCompassFollow(boolean follow) {
        if (recording) engine.setCompassFollow(follow);
    }

    public void turn(double degrees) {
        if (!recording || paused) return;
        engine.turn(degrees);
        notifyListeners(true);
    }

    public void setHeading(double degrees) {
        if (!recording) return;
        engine.setHeading(degrees);
        notifyListeners(true);
    }

    /** Correct the position of the running recording ("I am here"). */
    public void setPosition(double lat, double lon) {
        if (!recording) return;
        updateDeclination(lat, lon, 0);
        engine.setPosition(lat, lon, SystemClock.elapsedRealtime());
        notifyListeners(true);
    }

    public boolean isRecording(String tripId) {
        return recording && engine.getTrip().getId().equals(tripId);
    }

    /** Renames the running recording, whose autosave would undo a change in the file. */
    public void renameTrip(String name) {
        if (!recording) return;
        engine.getTrip().setName(name);
        autosave();
    }

    /** The last trip is no longer to be shown. */
    public void forgetTrip() {
        if (recording) return;
        engine = null;
        notifyListeners(true);
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean canUseStepDetector() {
        return Build.VERSION.SDK_INT < 29
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void updateGps() {
        boolean wanted = recording && !paused && !engine.isNoGps() && hasLocationPermission();
        if (wanted == gpsRunning) return;
        gpsRunning = wanted;
        if (wanted) gps.start();
        else gps.stop();
    }

    /** Tells a user who is not looking at the screen when GPS goes and comes back. */
    private void reportGps() {
        if (paused || engine.isNoGps()) return;
        boolean good = !engine.isEstimating();
        if (gpsWasGood && !good) {
            gpsLost = true;
            vibrate(0, 150, 150, 150);
        } else if (good && gpsLost) {
            gpsLost = false;
            vibrate(0, 400);
        }
        gpsWasGood = good;
    }

    @SuppressWarnings("deprecation")
    private void vibrate(long... pattern) {
        Vibrator vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (vibrator == null || !settings.isVibrating()) return;
        if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
        else vibrator.vibrate(pattern, -1);
    }

    private void onLocation(Location l) {
        if (!recording || paused || engine.isNoGps()) return;
        lastLocation = l;
        long ns = l.getElapsedRealtimeNanos();
        double accuracy = l.hasAccuracy() ? l.getAccuracy() : Double.MAX_VALUE;
        double speed = l.hasSpeed() ? l.getSpeed() : 0;
        if (log != null) {
            try {
                log.gps(ns, l.getLatitude(), l.getLongitude(), accuracy, speed);
            } catch (IOException e) {
                closeLog();
            }
        }
        if (accuracy <= DeadReckoningEngine.GPS_MAX_ACCURACY_M) {
            updateDeclination(l.getLatitude(), l.getLongitude(), l.getAltitude());
            if (Build.VERSION.SDK_INT >= 34 && l.hasMslAltitude()) engine.onGpsAltitude(l.getMslAltitudeMeters());
            else if (l.hasAltitude()) engine.onGpsAltitude(l.getAltitude());
        }
        engine.onGpsFix(l.getLatitude(), l.getLongitude(), accuracy, speed, ns / 1_000_000L);
        reportGps();
        notifyListeners(true);
    }

    /** The compass shows magnetic north, the map true north. */
    private void updateDeclination(double lat, double lon, double altitude) {
        if (declinationSet) return;
        declinationSet = true;
        GeomagneticField field = new GeomagneticField((float) lat, (float) lon, (float) altitude,
                System.currentTimeMillis());
        engine.setDeclination(field.getDeclination());
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!recording) return;
        int type;
        switch (event.sensor.getType()) {
            case Sensor.TYPE_LINEAR_ACCELERATION: type = SensorPipeline.LINEAR_ACCELERATION; break;
            case Sensor.TYPE_ROTATION_VECTOR: type = SensorPipeline.ROTATION_VECTOR; break;
            case Sensor.TYPE_GAME_ROTATION_VECTOR: type = SensorPipeline.GAME_ROTATION_VECTOR; break;
            case Sensor.TYPE_STEP_DETECTOR: type = SensorPipeline.STEP_DETECTOR; break;
            case Sensor.TYPE_PRESSURE: type = SensorPipeline.PRESSURE; break;
            default: return;
        }
        if (!clockKnown[type]) {
            long shift = SystemClock.elapsedRealtimeNanos() - event.timestamp;
            clockShift[type] = Math.abs(shift) > CLOCK_TOLERANCE_NS ? shift : 0;
            clockKnown[type] = true;
        }
        long timestamp = event.timestamp + clockShift[type];
        float[] values = event.values.clone();
        if (log != null) {
            try {
                log.sample(type, timestamp, values);
            } catch (IOException e) {
                closeLog();
            }
        }
        int before = engine.getStepCount();
        pipeline.onSample(type, timestamp, values);
        notifyListeners(engine.getStepCount() != before);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void notifyListeners(boolean force) {
        long now = SystemClock.uptimeMillis();
        if (!force && now - lastUi < UI_MIN_INTERVAL_MS) return;
        lastUi = now;
        for (Listener l : listeners) l.onTrackingChanged();
    }

    private void autosave() {
        engine.updateTrip();
        storage.saveAsync(engine.getTrip().snapshot(System.currentTimeMillis()), error -> {
            if (error != null) {
                for (Listener l : listeners) l.onTripSaved(error);
            }
        });
    }

    private void openLog() {
        if (!settings.isRecordingSensors()) return;
        File dir = new File(getExternalFilesDir(null), "sensorlogs");
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
            log = new SensorLog(new FileWriter(new File(dir, System.currentTimeMillis() + ".csv")));
        } catch (IOException e) {
            Log.w(TAG, "Sensor log unavailable", e);
        }
    }

    private void closeLog() {
        if (log == null) return;
        try {
            log.close();
        } catch (IOException e) {
            Log.w(TAG, "Sensor log not closed", e);
        }
        log = null;
    }

    private void acquireWakeLock() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null) return;
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DeadReckoning:recording");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(MAX_WAKE_MS);
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }

    private boolean goForeground() {
        try {
            Notification n = buildNotification();
            if (Build.VERSION.SDK_INT >= 34) {
                // "location" needs the location permission; steps alone run as a "health" service.
                startForeground(NOTIFICATION_ID, n, hasLocationPermission()
                        ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                        : ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH);
            } else if (Build.VERSION.SDK_INT >= 29 && hasLocationPermission()) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(NOTIFICATION_ID, n);
            }
            return true;
        } catch (RuntimeException e) {
            // Recording still works while the app is on screen.
            Log.w(TAG, "No foreground service", e);
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        try {
            nm.notify(NOTIFICATION_ID, buildNotification());
        } catch (SecurityException e) {
            Log.w(TAG, "Notifications not allowed", e);
        }
    }

    private Notification buildNotification() {
        Context texts = ContextCompat.getContextForLanguage(this); // the language chosen in the app
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    texts.getString(R.string.recording_channel), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainContainerActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_directions_walk)
                .setContentTitle(texts.getString(paused ? R.string.recording_paused : R.string.recording_title))
                .setContentText(recording
                        ? texts.getString(R.string.recording_status, engine.getStepCount(), engine.getDistance())
                        : texts.getString(R.string.recording_text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, immutable()));
        if (recording) {
            builder.addAction(paused ? R.drawable.ic_play : R.drawable.ic_pause,
                    texts.getString(paused ? R.string.resume : R.string.pause),
                    action(paused ? ACTION_RESUME : ACTION_PAUSE));
            builder.addAction(R.drawable.ic_stop, texts.getString(R.string.stop), action(ACTION_STOP));
        }
        return builder.build();
    }

    private static int immutable() {
        return Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
    }

    private PendingIntent action(String name) {
        return PendingIntent.getService(this, 0, new Intent(this, TrackingService.class).setAction(name), immutable());
    }

    @Override
    public void onDestroy() {
        stopRecording();
        super.onDestroy();
    }
}
