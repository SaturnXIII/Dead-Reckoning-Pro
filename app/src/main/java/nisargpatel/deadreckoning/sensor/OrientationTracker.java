package nisargpatel.deadreckoning.sensor;

/**
 * Walking-direction estimator built on Android's fused TYPE_ROTATION_VECTOR
 * (gyro + magnetometer + accelerometer fused by the OS).
 *
 * Works in any carry position:
 *  - phone held flat-ish: heading = direction the top of the phone points;
 *  - phone upright (pocket): heading = direction the back of the phone points.
 *
 * When the phone is re-positioned (taken out of / put into a pocket, turned in the hand)
 * a "handling" phase is detected and the heading is held. When the phone settles in its new
 * position, the heading is re-anchored so that the walking direction stays the same as before
 * the phone was moved. "Settled" is judged on the average position: a phone in a swinging hand
 * is settled, although it never holds still.
 */
public class OrientationTracker {

    // An orientation change larger than this (relative to the settled position) means handling.
    private static final double HANDLING_ANGLE_DEG = 40.0;
    // ...and it must last at least this long (filters out single jolts / stumbles).
    private static final long HANDLING_CONFIRM_NS = 300_000_000L;
    // The phone counts as settled when its average orientation stays within this angle...
    private static final double SETTLED_ANGLE_DEG = 20.0;
    // ...for this long (a full swing of the arm).
    private static final long SETTLE_TIME_NS = 1_200_000_000L;
    private static final double AVERAGE_TIME_NS = 1e9;
    // Heading used for re-anchoring is taken from this long before handling was confirmed.
    private static final long LOOKBACK_NS = 1_000_000_000L;
    private static final long HISTORY_STEP_NS = 15_000_000L;
    /** Beyond this the compass is disturbed rather than the gyro drifting. */
    private static final double DRIFT_LIMIT_DEG = 30;
    // An axis whose vertical component exceeds this is too steep to give a heading.
    private static final double AXIS_STEEP = 0.75;

    private static final int HISTORY = 128;

    private final float[] rotation = new float[9];
    private final float[] magRotation = new float[9];

    // Offset from the (gyro-based) rotation frame to magnetic north.
    private double northOffset = 0;
    private double northSin = 0;
    private double northCos = 1;
    private boolean northInit = false;

    private boolean hasData = false;
    private boolean useBackAxis = false;  // false: device Y axis (top); true: device -Z axis (back)
    private double carryOffset = 0;       // added to the raw axis azimuth
    private double heading = 0;           // output, 0..360

    // Settled orientation: "up" expressed in device coordinates.
    private final double[] refUp = new double[3];

    // Smoothed "up" (device coords) for settle detection.
    private final double[] avgUp = new double[3];
    private boolean hasAvg = false;
    private long lastUpdate;

    // While settling: average orientation at the start, and mean azimuth of both axes since then.
    private final double[] settleUp = new double[3];
    private final double[] settleSin = new double[2];
    private final double[] settleCos = new double[2];

    private boolean handling = false;
    private long deviationSince = -1;
    private long settledSince = -1;
    private double heldHeading = 0;

    private boolean reanchorRequested = false;
    private double reanchorTarget = 0;

    private final long[] histT = new long[HISTORY];
    private final double[] histH = new double[HISTORY];
    private int histPos = 0;
    private int histCount = 0;

    public boolean hasData() {
        return hasData;
    }

    public boolean isHandling() {
        return handling;
    }

    /** Heading of walking direction in degrees, 0..360 (0 = magnetic north). */
    public double getHeading() {
        return heading;
    }

    /** On the next sample, re-anchor so that the heading equals {@code target}. */
    public void requestReanchor(double target) {
        reanchorRequested = true;
        reanchorTarget = target;
    }

    public void reset() {
        hasData = false;
        hasAvg = false;
        handling = false;
        deviationSince = -1;
        settledSince = -1;
        carryOffset = 0;
        heading = 0;
        histCount = 0;
        histPos = 0;
        reanchorRequested = false;
    }

    public void update(float[] rotationVector, long timestamp) {
        rotationMatrix(rotation, rotationVector);

        // World "up" in device coordinates is the third row of the matrix.
        double[] up = {rotation[6], rotation[7], rotation[8]};

        if (!hasData) {
            hasData = true;
            updateAverage(up, timestamp);
            anchorTo(Double.NaN, false);
            pushHistory(timestamp, heading);
            return;
        }

        if (reanchorRequested) hasAvg = false;
        updateAverage(up, timestamp);

        if (reanchorRequested) {
            reanchorRequested = false;
            handling = false;
            deviationSince = -1;
            anchorTo(reanchorTarget, false);
            pushHistory(timestamp, heading);
            return;
        }

        if (!handling) {
            double dev = angleDeg(up, refUp);
            if (dev > HANDLING_ANGLE_DEG) {
                if (deviationSince < 0) deviationSince = timestamp;
                if (timestamp - deviationSince >= HANDLING_CONFIRM_NS) {
                    handling = true;
                    heldHeading = headingAt(timestamp - LOOKBACK_NS);
                    heading = heldHeading;
                    settledSince = -1;
                    return;
                }
            } else {
                deviationSince = -1;
            }
            heading = normalize(rawAzimuth() + carryOffset + northOffset);
            pushHistory(timestamp, heading);
        } else {
            // Holding the heading until the phone settles in its new position.
            if (settledSince < 0 || angleDeg(avgUp, settleUp) > SETTLED_ANGLE_DEG) {
                settledSince = timestamp;
                System.arraycopy(avgUp, 0, settleUp, 0, 3);
                settleSin[0] = settleSin[1] = settleCos[0] = settleCos[1] = 0;
            }
            for (int axis = 0; axis < 2; axis++) {
                double a = axisAzimuth(rotation, axis == 1);
                if (Double.isNaN(a)) continue;
                settleSin[axis] += Math.sin(Math.toRadians(a));
                settleCos[axis] += Math.cos(Math.toRadians(a));
            }
            if (timestamp - settledSince >= SETTLE_TIME_NS) {
                handling = false;
                deviationSince = -1;
                anchorTo(heldHeading, true);
                pushHistory(timestamp, heading);
            }
        }
    }

    /**
     * Take the average orientation as the settled one. If {@code targetHeading} is a number,
     * choose the offset so the output equals it; otherwise keep the raw azimuth (offset 0).
     */
    private void anchorTo(double targetHeading, boolean averagedAzimuth) {
        System.arraycopy(avgUp, 0, refUp, 0, 3);
        double length = Math.sqrt(avgUp[0] * avgUp[0] + avgUp[1] * avgUp[1] + avgUp[2] * avgUp[2]);

        // The vertical part of the device Y axis is the y component of "up".
        useBackAxis = Math.abs(avgUp[1]) > AXIS_STEEP * length;

        int axis = useBackAxis ? 1 : 0;
        double raw = averagedAzimuth
                ? Math.toDegrees(Math.atan2(settleSin[axis], settleCos[axis])) : rawAzimuth();
        if (Double.isNaN(targetHeading)) {
            carryOffset = 0;
            heading = normalize(raw + northOffset);
        } else {
            carryOffset = normalize(targetHeading - raw - northOffset);
            heading = normalize(targetHeading);
        }
    }

    /** Azimuth of the chosen device axis projected onto the horizontal plane. */
    private double rawAzimuth() {
        double a = axisAzimuth(rotation, useBackAxis);
        return Double.isNaN(a) ? heading - carryOffset - northOffset : a;
    }

    private static double axisAzimuth(float[] r, boolean back) {
        double east;
        double north;
        if (back) {
            // Back of the phone = -Z axis (column 2, negated).
            east = -r[2];
            north = -r[5];
        } else {
            // Top of the phone = +Y axis (column 1).
            east = r[1];
            north = r[4];
        }
        if (Math.abs(east) < 1e-6 && Math.abs(north) < 1e-6) {
            return Double.NaN;
        }
        return Math.toDegrees(Math.atan2(east, north));
    }

    /**
     * Magnetic rotation vector (TYPE_ROTATION_VECTOR) sample: moves the gyro-based frame towards
     * magnetic north by the share {@code gain}. Once aligned, readings far off are ignored.
     */
    public void updateNorthReference(float[] magneticRotationVector, double gain, boolean aligning) {
        if (!hasData || handling || (!aligning && !northInit)) return;
        rotationMatrix(magRotation, magneticRotationVector);
        double magAz = axisAzimuth(magRotation, useBackAxis);
        double gyroAz = axisAzimuth(rotation, useBackAxis);
        if (Double.isNaN(magAz) || Double.isNaN(gyroAz)) return;
        double d = Math.toRadians(magAz - gyroAz);
        if (!aligning) {
            boolean unsure = magneticRotationVector.length > 4 && magneticRotationVector[4] > 0.6f;
            double off = normalize(magAz - gyroAz - northOffset);
            if (unsure || Math.min(off, 360 - off) > DRIFT_LIMIT_DEG) return;
        }
        if (!northInit) {
            northSin = Math.sin(d);
            northCos = Math.cos(d);
            northInit = true;
        } else {
            northSin += gain * (Math.sin(d) - northSin);
            northCos += gain * (Math.cos(d) - northCos);
        }
        double newOffset = Math.toDegrees(Math.atan2(northSin, northCos));
        heading = normalize(heading + (newOffset - northOffset));
        northOffset = newOffset;
    }

    /** Same result as SensorManager.getRotationMatrixFromVector for a 3x3 matrix. */
    static void rotationMatrix(float[] r, float[] v) {
        float q1 = v[0], q2 = v[1], q3 = v[2];
        float q0;
        if (v.length >= 4) {
            q0 = v[3];
        } else {
            q0 = 1 - q1 * q1 - q2 * q2 - q3 * q3;
            q0 = q0 > 0 ? (float) Math.sqrt(q0) : 0;
        }
        r[0] = 1 - 2 * q2 * q2 - 2 * q3 * q3;
        r[1] = 2 * q1 * q2 - 2 * q3 * q0;
        r[2] = 2 * q1 * q3 + 2 * q2 * q0;
        r[3] = 2 * q1 * q2 + 2 * q3 * q0;
        r[4] = 1 - 2 * q1 * q1 - 2 * q3 * q3;
        r[5] = 2 * q2 * q3 - 2 * q1 * q0;
        r[6] = 2 * q1 * q3 - 2 * q2 * q0;
        r[7] = 2 * q2 * q3 + 2 * q1 * q0;
        r[8] = 1 - 2 * q1 * q1 - 2 * q2 * q2;
    }

    private void updateAverage(double[] up, long timestamp) {
        double a = hasAvg ? Math.min(1, Math.max(0, timestamp - lastUpdate) / AVERAGE_TIME_NS) : 1;
        hasAvg = true;
        lastUpdate = timestamp;
        for (int i = 0; i < 3; i++) avgUp[i] += a * (up[i] - avgUp[i]);
    }

    private void pushHistory(long t, double h) {
        // Fast sensors must not shorten the time the history covers.
        if (histCount > 0 && t - histT[(histPos + HISTORY - 1) % HISTORY] < HISTORY_STEP_NS) return;
        histT[histPos] = t;
        histH[histPos] = h;
        histPos = (histPos + 1) % HISTORY;
        if (histCount < HISTORY) histCount++;
    }

    /** Most recent recorded heading at or before time t (oldest available if none). */
    private double headingAt(long t) {
        if (histCount == 0) return heading;
        double best = heading;
        long bestT = Long.MIN_VALUE;
        double oldest = heading;
        long oldestT = Long.MAX_VALUE;
        for (int i = 0; i < histCount; i++) {
            long ht = histT[i];
            if (ht <= t && ht > bestT) {
                bestT = ht;
                best = histH[i];
            }
            if (ht < oldestT) {
                oldestT = ht;
                oldest = histH[i];
            }
        }
        return bestT == Long.MIN_VALUE ? oldest : best;
    }

    private static double angleDeg(double[] a, double[] b) {
        double na = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
        double nb = Math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]);
        if (na < 1e-9 || nb < 1e-9) return 0;
        double c = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (na * nb);
        if (c > 1) c = 1;
        if (c < -1) c = -1;
        return Math.toDegrees(Math.acos(c));
    }

    private static double normalize(double d) {
        double r = d % 360.0;
        if (r < 0) r += 360.0;
        return r;
    }
}
