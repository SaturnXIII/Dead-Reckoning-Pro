package nisargpatel.deadreckoning.sensor;

import nisargpatel.deadreckoning.preferences.StepCounterPreferences.StepMode;
import nisargpatel.deadreckoning.stepcounting.StaticStepCounter;

/** Turns raw sensor samples into engine input. Shared by live recording and log replay. */
public class SensorPipeline {

    public static final int LINEAR_ACCELERATION = 1;
    public static final int ROTATION_VECTOR = 2;      // magnetic: used for north
    public static final int GAME_ROTATION_VECTOR = 3; // gyro based: smooth turns
    public static final int STEP_DETECTOR = 4;
    public static final int PRESSURE = 5;

    private static final long NORTH_ALIGN_NS = 5_000_000_000L;
    /** Afterwards north only follows the compass this slowly, against gyro drift on long walks. */
    private static final double NORTH_DRIFT_NS = 300e9;
    /** Moving the phone looks like steps to the software counters, but not for longer than this. */
    private static final long HANDLING_NO_STEPS_NS = 3_000_000_000L;
    private static final float PRESSURE_SMOOTHING = 0.1f;

    private final DeadReckoningEngine engine;
    private final StepMode mode;
    private final boolean hasGameRotation;
    private final OrientationTracker orientation = new OrientationTracker();
    private final StepDetector dynamicDetector = new StepDetector();
    private final StaticStepCounter staticDetector = new StaticStepCounter(2, 1.9);

    private long alignStart = -1;
    private long lastNorth = -1;
    private long handlingSince = -1;
    private float pressure = Float.NaN;
    private float referencePressure = Float.NaN;
    private boolean paused;

    public SensorPipeline(DeadReckoningEngine engine, StepMode mode, boolean hasGameRotation) {
        this.engine = engine;
        this.mode = mode;
        this.hasGameRotation = hasGameRotation;
    }

    public void setPaused(boolean value) {
        if (paused && !value && orientation.hasData()) {
            // The phone may have been moved while paused: keep the walking direction from before.
            orientation.requestReanchor(orientation.getHeading());
        }
        paused = value;
    }

    public boolean isHandlingPhone() {
        return orientation.hasData() && orientation.isHandling();
    }

    public void onSample(int type, long timestampNs, float[] v) {
        long ms = timestampNs / 1_000_000L;
        switch (type) {
            case LINEAR_ACCELERATION: {
                double m = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
                boolean dynamic = dynamicDetector.detect(m, timestampNs);
                boolean fixed = staticDetector.findStep(m);
                boolean shaken = handlingSince >= 0 && timestampNs - handlingSince < HANDLING_NO_STEPS_NS;
                if (!shaken && ((mode == StepMode.DYNAMIC && dynamic) || (mode == StepMode.STATIC && fixed))) step(ms);
                break;
            }
            case STEP_DETECTOR:
                if (mode == StepMode.ANDROID) step(ms);
                break;
            case GAME_ROTATION_VECTOR:
                rotation(v, timestampNs);
                break;
            case ROTATION_VECTOR:
                if (hasGameRotation) {
                    // North is taken during the first seconds, then almost frozen, so steel, rails
                    // and buildings can no longer bend the track.
                    boolean aligning = alignStart < 0 || timestampNs - alignStart < NORTH_ALIGN_NS;
                    double slow = lastNorth < 0 ? 0 : Math.max(0, timestampNs - lastNorth) / NORTH_DRIFT_NS;
                    lastNorth = timestampNs;
                    orientation.updateNorthReference(v, aligning ? 0.05 : Math.min(0.05, slow), aligning);
                } else {
                    rotation(v, timestampNs);
                }
                break;
            case PRESSURE:
                pressure(v[0]);
                break;
            default:
                break;
        }
    }

    private void rotation(float[] v, long timestampNs) {
        orientation.update(v, timestampNs);
        if (alignStart < 0) alignStart = timestampNs;
        if (!orientation.isHandling()) handlingSince = -1;
        else if (handlingSince < 0) handlingSince = timestampNs;
        engine.updateSensorHeading(orientation.getHeading(), timestampNs / 1_000_000L);
    }

    private void step(long ms) {
        if (!paused) engine.onStep(ms);
    }

    private void pressure(float hPa) {
        if (hPa <= 0) return;
        pressure = Float.isNaN(pressure) ? hPa : pressure + PRESSURE_SMOOTHING * (hPa - pressure);
        if (Float.isNaN(referencePressure)) referencePressure = pressure;
        // Same formula as SensorManager.getAltitude
        double coef = 1.0 / 5.255;
        double reference = Math.pow(referencePressure / 1013.25, coef);
        engine.setAltitude(44330.0 * (reference - Math.pow(pressure / 1013.25, coef)) / reference);
    }
}
