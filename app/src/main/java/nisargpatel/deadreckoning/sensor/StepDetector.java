package nisargpatel.deadreckoning.sensor;

/**
 * Adaptive step detector on linear-acceleration magnitude: light smoothing, a slow running mean
 * as baseline, and a step is counted when the signal rises clearly above the baseline and then
 * falls back to it.
 */
public class StepDetector {
    private static final double SMOOTH_ALPHA = 0.35;    // fast EMA (noise)
    private static final double BASELINE_ALPHA = 0.02;  // slow EMA (~1 s at 50 Hz)
    private static final double MIN_RISE = 0.4;         // m/s^2 above baseline to arm
    private static final double MIN_PEAK = 0.6;         // m/s^2
    private static final long STEP_MIN_TIME_NS = 300_000_000L;

    private double smooth;
    private double baseline;
    private boolean initialised;
    private boolean peakFound;
    private long lastStepTime;
    private int stepCount;

    public boolean detect(double magnitude, long timestampNs) {
        if (!initialised) {
            smooth = magnitude;
            baseline = magnitude;
            initialised = true;
            return false;
        }
        smooth += SMOOTH_ALPHA * (magnitude - smooth);
        baseline += BASELINE_ALPHA * (smooth - baseline);
        if (!peakFound) {
            peakFound = smooth - baseline > MIN_RISE && smooth > MIN_PEAK;
            return false;
        }
        if (smooth < baseline) {
            peakFound = false;
            if (stepCount == 0 || timestampNs - lastStepTime > STEP_MIN_TIME_NS) {
                lastStepTime = timestampNs;
                stepCount++;
                return true;
            }
        }
        return false;
    }

    public int getStepCount() {
        return stepCount;
    }
}
