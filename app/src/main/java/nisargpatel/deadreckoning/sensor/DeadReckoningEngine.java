package nisargpatel.deadreckoning.sensor;

import org.osmdroid.util.GeoPoint;

import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.geo.Geo;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.model.TurnEvent;

/**
 * Position, distance and track of one recording. It has no Android dependency: the service (or a
 * replay of a sensor log) feeds it steps, headings and GPS fixes.
 *
 * GPS rules: while fixes are good the track and the distance come from GPS, and steps are only
 * kept aside. When the signal is lost (or "No GPS" is on) those steps are committed and the
 * position is dead-reckoned until a good fix returns; the estimated stretch is then bent so that
 * it ends at that fix. Straight GPS stretches also teach the stride and how the phone is carried.
 *
 * All times are milliseconds on one monotonic clock.
 */
public class DeadReckoningEngine {

    public static final long GPS_LOSS_MS = 6000;
    public static final double GPS_MAX_ACCURACY_M = 25;
    public static final double UNCERTAINTY_PER_METRE = 0.10;
    /** While nothing has confirmed that the phone points where the user walks. */
    public static final double UNCERTAINTY_UNKNOWN_DIRECTION = 0.20;
    public static final double DEFAULT_STRIDE_M = 0.75;

    private static final double LEARN_ACCURACY_M = 10;
    private static final double DIRECTION_ACCURACY_M = 15;
    private static final double CHORD_M = 15;
    private static final double CHORD_GIVE_UP_M = 60;
    private static final double STRAIGHT = 0.9;
    private static final double WALKING_MAX_SPEED = 3.0;
    private static final int DIRECTION_KNOWN = 3;
    private static final int MAX_REJECTED_FIXES = 15;
    private static final double LEARN_SEGMENT_M = 50;
    private static final int LEARN_MIN_STEPS = 30;
    private static final double TURN_THRESHOLD_DEG = 25;
    private static final double MANUAL_POSITION_ACCURACY_M = 5;

    private static final class Pending {
        final double x, y, length, altitude;
        final long time;

        Pending(double x, double y, double length, double altitude, long time) {
            this.x = x;
            this.y = y;
            this.length = length;
            this.altitude = altitude;
            this.time = time;
        }
    }

    private final Trip trip;
    private final long startTimeMs;
    private long pausedAt = -1;

    // Local position in metres east/north of the origin.
    private double x, y;
    // Geographic position of the local origin, unknown until the first fix or manual point.
    private double originLat = Double.NaN, originLon = Double.NaN;

    private double distance;
    private int steps;
    private double altitude = Double.NaN;
    private double altitudeShift;
    private double altitudeBase;
    private int altitudeSamples;

    private boolean noGps;
    private boolean estimating = true;
    private boolean hasFix;
    private long lastFixTime;
    private double lastFixX, lastFixY;
    private double baseAccuracy = MANUAL_POSITION_ACCURACY_M;
    private double distanceSinceFix;
    private final List<Pending> pending = new ArrayList<>();
    /** Steps walked before any geographic position was known. */
    private final List<Pending> unplaced = new ArrayList<>();
    private boolean committedSinceFix;
    /** False after a pause or a manual position: the way to the next fix was not walked. */
    private boolean jumpCounts;
    private int rejectedFixes;

    // Estimated stretch since the last trusted position, to be bent when the next one arrives.
    private boolean segmentValid;
    private int segmentStart;
    private double segmentX, segmentY;

    private double baseStride = DEFAULT_STRIDE_M;
    private boolean adaptiveStride = true;
    private long lastStepTime = -1;
    private double stepInterval = Double.NaN;
    private double learnDistance, learnCadenceSum;
    private int learnSteps;

    // Current straight stretch under good GPS.
    private double chordX, chordY, chordPath, chordCadence, chordSin, chordCos;
    private int chordSteps;
    private int directionSamples;
    private boolean learnDirection = true;

    // Heading: sensor azimuth (magnetic) + declination + user correction.
    private double sensorHeading;
    private double declination;
    private double userOffset;
    private boolean compassFollow = true;
    private double manualHeading = Double.NaN;
    /** The manual direction was taken from the first step, not chosen: a GPS fix lets go of it. */
    private boolean headingHeld;
    private static final int HISTORY = 128;
    private static final long STEP_HEADING_WINDOW_MS = 1200;
    private final long[] headingTime = new long[HISTORY];
    private final double[] headingValue = new double[HISTORY];
    private int headingPos, headingCount;

    private double turnReference = Double.NaN;
    private int turnCandidateSteps;

    public DeadReckoningEngine(Trip trip, long startTimeMs) {
        this.trip = trip;
        this.startTimeMs = startTimeMs;
    }

    /** Goes on with a trip whose recording was cut off (the app was killed). */
    public static DeadReckoningEngine resume(Trip trip, long now, long wallNow) {
        DeadReckoningEngine e = new DeadReckoningEngine(trip, now - Math.max(0, wallNow - trip.getStartTime()));
        e.distance = trip.getTotalDistance();
        e.steps = trip.getTotalSteps();
        trip.addPausedTime(Math.max(0, wallNow - trip.getEndTime()));
        trip.setEndTime(0);
        List<GeoPoint> points = trip.getPathPoints();
        if (!points.isEmpty()) {
            GeoPoint last = points.get(points.size() - 1);
            e.originLat = last.getLatitude();
            e.originLon = last.getLongitude();
            e.altitudeShift = last.getAltitude();
        }
        return e;
    }

    // ---- configuration -------------------------------------------------------------------

    public void setStrideLength(double metres) {
        if (metres > 0.2 && metres < 2.0) baseStride = metres;
    }

    /** Stride without the cadence factor; this is what GPS learning updates. */
    public double getBaseStride() {
        return baseStride;
    }

    public void setAdaptiveStride(boolean adaptive) {
        adaptiveStride = adaptive;
    }

    /** Whether GPS may correct for the way the phone is carried. */
    public void setLearnDirection(boolean learn) {
        learnDirection = learn;
    }

    /** Magnetic declination in degrees, positive east. */
    public void setDeclination(double degrees) {
        declination = degrees;
    }

    public void setNoGps(boolean off) {
        if (off == noGps) return;
        noGps = off;
        if (off) loseSignal();
        // Turning GPS back on keeps estimating until a good fix really arrives.
    }

    public boolean isNoGps() {
        return noGps;
    }

    public void setAltitude(double metresAboveStart) {
        altitude = metresAboveStart + altitudeShift;
    }

    /** Height above sea level from GPS; averaged, it turns the barometer's relative height into a real one. */
    public void onGpsAltitude(double metres) {
        if (noGps || Double.isNaN(altitude) || Double.isNaN(metres)) return;
        altitudeSamples = Math.min(altitudeSamples + 1, 60);
        altitudeBase += (metres - altitude - altitudeBase) / altitudeSamples;
        trip.setAltitudeBase(altitudeBase);
    }

    public void pause(long now) {
        if (pausedAt >= 0) return;
        loseSignal();
        pausedAt = now;
        jumpCounts = false;
        segmentValid = false;
    }

    public void unpause(long now) {
        if (pausedAt < 0) return;
        trip.addPausedTime(Math.max(0, now - pausedAt));
        pausedAt = -1;
        lastStepTime = -1;
    }

    // ---- heading ---------------------------------------------------------------------------

    public void updateSensorHeading(double magneticDegrees, long now) {
        sensorHeading = magneticDegrees;
        headingTime[headingPos] = now;
        headingValue[headingPos] = magneticDegrees;
        headingPos = (headingPos + 1) % HISTORY;
        if (headingCount < HISTORY) headingCount++;
    }

    public double getHeading() {
        return correct(sensorHeading);
    }

    private boolean isManualHeading() {
        return !compassFollow && !Double.isNaN(manualHeading);
    }

    private double correct(double sensor) {
        if (isManualHeading()) return manualHeading;
        return Geo.normalize(sensor + declination + userOffset);
    }

    /** Circular mean of the last ~1.2 s so the sway of each stride does not zig-zag the track. */
    public double getStepHeading() {
        if (headingCount == 0 || isManualHeading()) return getHeading();
        long last = headingTime[(headingPos + HISTORY - 1) % HISTORY];
        double sin = 0, cos = 0;
        for (int i = 0; i < headingCount; i++) {
            if (last - headingTime[i] <= STEP_HEADING_WINDOW_MS) {
                double r = Math.toRadians(headingValue[i]);
                sin += Math.sin(r);
                cos += Math.cos(r);
            }
        }
        if (Math.abs(sin) < 1e-9 && Math.abs(cos) < 1e-9) return getHeading();
        return correct(Math.toDegrees(Math.atan2(sin, cos)));
    }

    public void setCompassFollow(boolean follow) {
        if (follow) manualHeading = Double.NaN;
        compassFollow = follow;
        if (lastStepTime >= 0 && pausedAt < 0) holdDirection();
    }

    /** With manual turns only the arrows change the direction: turning the phone must not. */
    private void holdDirection() {
        if (compassFollow || headingCount == 0 || !Double.isNaN(manualHeading)) return;
        manualHeading = getStepHeading();
        headingHeld = true;
    }

    /** GPS knows where the user is again: the direction is taken anew when the signal goes. */
    private void releaseDirection() {
        if (headingHeld) manualHeading = Double.NaN;
        headingHeld = false;
    }

    /** The walking direction is {@code degrees} (true north). */
    public void setHeading(double degrees) {
        if (compassFollow) {
            userOffset = Geo.normalize(userOffset + degrees - getHeading());
        } else {
            manualHeading = Geo.normalize(degrees);
            headingHeld = false;
        }
        turnReference = Geo.normalize(degrees);
        turnCandidateSteps = 0;
        directionSamples = DIRECTION_KNOWN;
        startChord();
    }

    /** Manual turn button: positive = right. */
    public void turn(double degrees) {
        setHeading(getHeading() + degrees);
        TurnEvent.TurnType type = TurnEvent.determineTurnType(degrees);
        if (type != null) addTurn(type, degrees);
    }

    // ---- movement --------------------------------------------------------------------------

    public void onStep(long now) {
        tick(now);
        steps++;
        double length = strideFor(now);
        holdDirection();
        double heading = Math.toRadians(getStepHeading());
        chordSteps++;
        chordCadence += length / baseStride;
        chordSin += Math.sin(heading);
        chordCos += Math.cos(heading);
        x += length * Math.sin(heading);
        y += length * Math.cos(heading);
        distanceSinceFix += length;
        detectTurn();

        Pending p = new Pending(x, y, length, altitude, wallTime(now));
        if (estimating) {
            commit(p);
        } else {
            pending.add(p);
        }
    }

    private double strideFor(long now) {
        if (lastStepTime >= 0) {
            long dt = now - lastStepTime;
            if (dt > 250 && dt < 2000) {
                stepInterval = Double.isNaN(stepInterval) ? dt : stepInterval + 0.3 * (dt - stepInterval);
            }
        }
        lastStepTime = now;
        return baseStride * cadenceFactor();
    }

    /** 1.0 at a normal 1.8 steps/s, longer strides when walking faster. */
    private double cadenceFactor() {
        if (!adaptiveStride || Double.isNaN(stepInterval)) return 1.0;
        double perSecond = 1000.0 / stepInterval;
        return Math.max(0.85, Math.min(1.2, 0.7 + perSecond / 6.0));
    }

    /** Call regularly so a lost signal is noticed even without steps. */
    public void tick(long now) {
        if (!estimating && now - lastFixTime > GPS_LOSS_MS) loseSignal();
    }

    private void loseSignal() {
        if (estimating) return;
        estimating = true;
        for (Pending p : pending) commit(p);
        pending.clear();
        startChord();
    }

    private void commit(Pending p) {
        distance += p.length;
        committedSinceFix = true;
        if (hasOrigin()) addPoint(p.x, p.y, p.altitude, p.time, true);
        else unplaced.add(p);
    }

    public void onGpsFix(double lat, double lon, double accuracy, double speed, long now) {
        if (noGps || accuracy > GPS_MAX_ACCURACY_M) return;
        tick(now);
        if (!hasOrigin()) placeOrigin(lat, lon);
        double[] local = Geo.toLocal(originLat, originLon, lat, lon);

        if (estimating) {
            // The first fixes after a loss are often poor: keep the estimate while it is the better one.
            boolean walkedOrPlaced = committedSinceFix || !jumpCounts;
            if (segmentValid && walkedOrPlaced && accuracy > getUncertainty()
                    && ++rejectedFixes < MAX_REJECTED_FIXES) {
                return;
            }
            // Without steps in between (car, tunnel) the straight line counts.
            if (hasFix && jumpCounts && !committedSinceFix) {
                distance += Math.hypot(local[0] - lastFixX, local[1] - lastFixY);
            }
            correctSegment(local[0], local[1], accuracy);
            moveTo(local, now);
            acceptFix(accuracy, now);
            startChord();
            return;
        }
        double moved = Math.hypot(local[0] - lastFixX, local[1] - lastFixY);
        double jitter = Math.max(2.0, accuracy * 0.6);
        if (moved < jitter && !(speed > 1.0 && moved > 1.0)) {
            // Standing still: keep the reference point so slow drift is not counted.
            lastFixTime = now;
            x = local[0];
            y = local[1];
            segmentX = x;
            segmentY = y;
            pending.clear();
            releaseDirection();
            return;
        }
        distance += moved;
        moveTo(local, now);
        acceptFix(accuracy, now);
        learn(moved, accuracy, speed);
    }

    private void moveTo(double[] local, long now) {
        x = local[0];
        y = local[1];
        addPoint(x, y, altitude, wallTime(now), false);
    }

    private void acceptFix(double accuracy, long now) {
        hasFix = true;
        estimating = false;
        lastFixTime = now;
        lastFixX = x;
        lastFixY = y;
        baseAccuracy = accuracy;
        jumpCounts = true;
        rejectedFixes = 0;
        pending.clear();
        releaseDirection();
        startSegment();
    }

    /** From here on the position is estimated relative to the current, trusted one. */
    private void startSegment() {
        segmentValid = true;
        segmentStart = trip.getPathPoints().size();
        segmentX = x;
        segmentY = y;
        distanceSinceFix = 0;
        committedSinceFix = false;
    }

    /**
     * The estimated stretch really ended at (tx, ty): turn and stretch it to fit, or spread the
     * error along it when it came back near its start. A jump that walking cannot explain is left.
     */
    private void correctSegment(double tx, double ty, double accuracy) {
        List<GeoPoint> points = trip.getPathPoints();
        if (!segmentValid || distanceSinceFix < 5 || segmentStart >= points.size()) return;
        double vx = x - segmentX, vy = y - segmentY;
        double wx = tx - segmentX, wy = ty - segmentY;
        double direct = Math.hypot(vx, vy);
        double ratio = direct > 0 ? Math.hypot(wx, wy) / direct : 0;
        if (direct > 0.5 * distanceSinceFix && ratio > 0.6 && ratio < 1.6) {
            double re = (wx * vx + wy * vy) / (direct * direct);
            double im = (wy * vx - wx * vy) / (direct * direct);
            for (int i = segmentStart; i < points.size(); i++) {
                double[] p = localOf(points.get(i));
                double px = p[0] - segmentX, py = p[1] - segmentY;
                replacePoint(i, segmentX + re * px - im * py, segmentY + re * py + im * px);
            }
            if (direct > 2 * CHORD_M && accuracy <= DIRECTION_ACCURACY_M) {
                adjustDirection(0.5 * -Math.toDegrees(Math.atan2(im, re)));
            }
        } else if (Math.hypot(wx - vx, wy - vy) < Math.max(30, 0.4 * distanceSinceFix)) {
            double total = 0, lastX = segmentX, lastY = segmentY;
            double[] along = new double[points.size() - segmentStart];
            for (int i = 0; i < along.length; i++) {
                double[] p = localOf(points.get(segmentStart + i));
                total += Math.hypot(p[0] - lastX, p[1] - lastY);
                along[i] = total;
                lastX = p[0];
                lastY = p[1];
            }
            for (int i = 0; i < along.length && total > 0; i++) {
                double[] p = localOf(points.get(segmentStart + i));
                double share = along[i] / total;
                replacePoint(segmentStart + i, p[0] + share * (wx - vx), p[1] + share * (wy - vy));
            }
        }
    }

    private double[] localOf(GeoPoint p) {
        return Geo.toLocal(originLat, originLon, p.getLatitude(), p.getLongitude());
    }

    private void replacePoint(int index, double px, double py) {
        double[] g = Geo.offset(originLat, originLon, px, py);
        // A new object: a snapshot of the trip may be on its way to the disk.
        trip.getPathPoints().set(index, new GeoPoint(g[0], g[1], trip.getPathPoints().get(index).getAltitude()));
    }

    private void startChord() {
        chordX = x;
        chordY = y;
        chordPath = chordCadence = chordSin = chordCos = 0;
        chordSteps = 0;
    }

    /** Compares straight stretches of good GPS with the steps and the compass. */
    private void learn(double moved, double accuracy, double speed) {
        if (accuracy > DIRECTION_ACCURACY_M || speed > WALKING_MAX_SPEED) {
            startChord();
            return;
        }
        chordPath += moved;
        double chord = Math.hypot(x - chordX, y - chordY);
        if (chord < Math.max(CHORD_M, 2 * accuracy)) {
            if (chordPath > CHORD_GIVE_UP_M) startChord();
            return;
        }
        if (chord > STRAIGHT * chordPath && chordSteps >= 8) {
            if (accuracy <= LEARN_ACCURACY_M) learnStride(chord);
            double agreement = Math.hypot(chordSin, chordCos) / chordSteps;
            if (headingCount > 0 && compassFollow && learnDirection && agreement > STRAIGHT) {
                double course = Math.toDegrees(Math.atan2(x - chordX, y - chordY));
                double compass = Math.toDegrees(Math.atan2(chordSin, chordCos));
                directionSamples++;
                adjustDirection(Geo.angleDiff(course, compass) * Math.max(0.25, 1.0 / (directionSamples + 1)));
            }
        }
        startChord();
    }

    /** The phone does not point exactly where the user walks (pocket, bag): correct for it. */
    private void adjustDirection(double degrees) {
        if (!compassFollow || !learnDirection) return;
        userOffset = Geo.normalize(userOffset + degrees);
        if (!Double.isNaN(turnReference)) turnReference = Geo.normalize(turnReference + degrees);
    }

    private void learnStride(double chord) {
        learnDistance += chord;
        learnSteps += chordSteps;
        learnCadenceSum += chordCadence;
        if (learnDistance < LEARN_SEGMENT_M || learnSteps < LEARN_MIN_STEPS) return;
        double measured = learnDistance / learnCadenceSum;
        if (measured > 0.4 && measured < 1.2) baseStride = 0.7 * baseStride + 0.3 * measured;
        learnDistance = learnCadenceSum = 0;
        learnSteps = 0;
    }

    /** The user says "I am here": start point without GPS, or a correction of the drift. */
    public void setPosition(double lat, double lon, long now) {
        loseSignal();
        if (!hasOrigin()) placeOrigin(lat, lon);
        double[] local = Geo.toLocal(originLat, originLon, lat, lon);
        correctSegment(local[0], local[1], MANUAL_POSITION_ACCURACY_M);
        moveTo(local, now);
        baseAccuracy = MANUAL_POSITION_ACCURACY_M;
        jumpCounts = false;
        rejectedFixes = 0;
        startSegment();
        startChord();
    }

    public void finish(long now) {
        for (Pending p : pending) commit(p);
        pending.clear();
        unpause(now);
        updateTrip();
        trip.finish(wallTime(now));
    }

    /** Goes on after {@link #finish}, as after a pause: what was learned since the start is kept. */
    public void reopen(long now) {
        loseSignal();
        jumpCounts = false;
        segmentValid = false;
        lastStepTime = -1;
        trip.addPausedTime(Math.max(0, wallTime(now) - trip.getEndTime()));
        trip.setEndTime(0);
    }

    /** Time walked so far in milliseconds, without the pauses. */
    public long getDuration(long now) {
        return Math.max(0, (pausedAt >= 0 ? pausedAt : now) - startTimeMs - trip.getPausedTime());
    }

    /** Copies the running totals into the trip (before every autosave). */
    public void updateTrip() {
        trip.setTotalDistance(distance);
        trip.setTotalSteps(steps);
    }

    // ---- internals -------------------------------------------------------------------------

    private long wallTime(long now) {
        return trip.getStartTime() + Math.max(0, now - startTimeMs);
    }

    private void placeOrigin(double lat, double lon) {
        double[] o = Geo.offset(lat, lon, -x, -y);
        originLat = o[0];
        originLon = o[1];
        for (Pending p : unplaced) addPoint(p.x, p.y, p.altitude, p.time, true);
        unplaced.clear();
    }

    private void addPoint(double px, double py, double alt, long time, boolean estimated) {
        if (!hasOrigin()) return;
        double[] p = Geo.offset(originLat, originLon, px, py);
        GeoPoint g = new GeoPoint(p[0], p[1]);
        if (!Double.isNaN(alt)) g.setAltitude(alt);
        trip.addPoint(g, time, estimated);
    }

    private void detectTurn() {
        double heading = getStepHeading();
        if (Double.isNaN(turnReference)) {
            turnReference = heading;
            return;
        }
        double delta = Geo.angleDiff(heading, turnReference);
        if (Math.abs(delta) >= TURN_THRESHOLD_DEG) {
            if (++turnCandidateSteps >= 3) {
                TurnEvent.TurnType type = TurnEvent.determineTurnType(delta);
                if (type != null) addTurn(type, delta);
                turnReference = heading;
                turnCandidateSteps = 0;
            }
        } else {
            turnCandidateSteps = 0;
            turnReference = Geo.normalize(turnReference + 0.1 * delta);
        }
    }

    private void addTurn(TurnEvent.TurnType type, double change) {
        double[] p = getPosition();
        trip.addTurnEvent(new TurnEvent(type, change, steps, p == null ? 0 : p[0], p == null ? 0 : p[1]));
    }

    // ---- state -----------------------------------------------------------------------------

    public Trip getTrip() { return trip; }
    public double getX() { return x; }
    public double getY() { return y; }
    public double getDistance() { return distance; }
    public int getStepCount() { return steps; }
    public double getAltitude() { return altitude; }
    public boolean hasOrigin() { return !Double.isNaN(originLat); }
    /** True while the position comes from steps and heading instead of GPS. */
    public boolean isEstimating() { return estimating; }

    /** {lat, lon} or null while no geographic position is known. */
    public double[] getPosition() {
        return hasOrigin() ? Geo.offset(originLat, originLon, x, y) : null;
    }

    /** The track as {east, north} metres in the same frame as {@link #getX} and {@link #getY}. */
    public List<double[]> getLocalPath() {
        List<double[]> path = new ArrayList<>();
        for (Pending p : unplaced) path.add(new double[]{p.x, p.y});
        if (hasOrigin()) {
            for (GeoPoint p : trip.getPathPoints()) path.add(localOf(p));
        }
        return path;
    }

    /** Radius in metres in which the real position probably lies. */
    public double getUncertainty() {
        return baseAccuracy + (estimating ? distanceSinceFix * (directionSamples >= DIRECTION_KNOWN
                ? UNCERTAINTY_PER_METRE : UNCERTAINTY_UNKNOWN_DIRECTION) : 0);
    }
}
