package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.osmdroid.util.GeoPoint;

import java.util.List;

import nisargpatel.deadreckoning.geo.Geo;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.preferences.StepCounterPreferences.StepMode;
import nisargpatel.deadreckoning.sensor.DeadReckoningEngine;
import nisargpatel.deadreckoning.sensor.SensorPipeline;

/** Simulated walks: how the phone is carried, pauses, lost and returning GPS. */
public class WalkTest {
    private static final double LAT = 48, LON = 2;
    private static final double STRIDE = 0.75;

    private DeadReckoningEngine engine;

    @Before
    public void setUp() {
        engine = new DeadReckoningEngine(new Trip(), 0);
        engine.setAdaptiveStride(false);
        engine.setStrideLength(STRIDE);
    }

    private void fix(double east, double north, double accuracy, double speed, long ms) {
        double[] p = Geo.offset(LAT, LON, east, north);
        engine.onGpsFix(p[0], p[1], accuracy, speed, ms);
    }

    /** Phone turned {@code yaw} degrees clockwise from north, top raised by {@code pitch}. */
    private static float[] phone(double yaw, double pitch) {
        double a = -Math.toRadians(yaw) / 2, b = Math.toRadians(pitch) / 2;
        return new float[]{(float) (Math.cos(a) * Math.sin(b)), (float) (Math.sin(a) * Math.sin(b)),
                (float) (Math.sin(a) * Math.cos(b)), (float) (Math.cos(a) * Math.cos(b))};
    }

    @Test
    public void stepsCountWithASwingingArm() {
        engine.setNoGps(true);
        engine.setPosition(LAT, LON, 0);
        SensorPipeline p = new SensorPipeline(engine, StepMode.ANDROID, false);
        int steps = 0;
        for (int i = 0; i < 120 * 50; i++) {
            double t = i / 50.0;
            // Started in the hand, then the arm hangs and swings.
            double pitch = t < 3 ? 20 : -70 + 35 * Math.sin(2 * Math.PI * 0.9 * t);
            p.onSample(SensorPipeline.ROTATION_VECTOR, (long) (t * 1e9), phone(0, pitch));
            if (i % 28 == 27) {
                steps++;
                p.onSample(SensorPipeline.STEP_DETECTOR, (long) (t * 1e9), new float[]{1});
            }
        }
        assertEquals(steps, engine.getStepCount());
        assertEquals(steps * STRIDE, engine.getY(), 5);
        assertEquals(0, engine.getX(), 5);
    }

    @Test
    public void gpsTeachesHowThePhoneIsCarried() {
        SensorPipeline p = new SensorPipeline(engine, StepMode.ANDROID, false);
        double north = 0;
        for (int i = 0; i < 900 * 50; i++) {
            double t = i / 50.0;
            p.onSample(SensorPipeline.ROTATION_VECTOR, (long) (t * 1e9), phone(90, 20)); // sideways in a pocket
            if (i % 25 == 24) {
                north += STRIDE;
                p.onSample(SensorPipeline.STEP_DETECTOR, (long) (t * 1e9), new float[]{1});
            }
            if (t < 600 && i % 50 == 0) fix(0, north, 5, 1.5, (long) (t * 1000));
        }
        assertTrue(engine.isEstimating());
        assertEquals(0, Math.hypot(engine.getX(), engine.getY() - north), 20);
        assertTrue("a carried phone is not a series of turns", engine.getTrip().getTurnEvents().isEmpty());
    }

    @Test
    public void slowGyroDriftFollowsTheCompass() {
        SensorPipeline p = new SensorPipeline(engine, StepMode.ANDROID, true);
        for (int i = 0; i < 3600 * 50; i++) {
            double t = i / 50.0;
            p.onSample(SensorPipeline.GAME_ROTATION_VECTOR, (long) (t * 1e9), phone(77 + t / 60 * 0.5, 20));
            p.onSample(SensorPipeline.ROTATION_VECTOR, (long) (t * 1e9), phone(0, 20));
        }
        assertEquals(0, Geo.angleDiff(engine.getHeading(), 0), 5);
    }

    @Test
    public void rideDuringAPauseIsNotWalked() {
        for (int i = 0; i <= 100; i++) fix(0, i * 1.4, 5, 1.4, i * 1000L);
        engine.pause(101_000);
        for (long t = 102_000; t < 700_000; t += 1000) engine.tick(t);
        engine.unpause(700_000);
        fix(0, 5140, 5, 1.4, 701_000);
        assertEquals(140, engine.getDistance(), 1);
        fix(0, 5150, 5, 1.4, 708_000);
        assertEquals(150, engine.getDistance(), 1);
        engine.finish(709_000);
        assertEquals(110_000, engine.getTrip().getDuration(), 1);
    }

    @Test
    public void stepsBeforeTheFirstFixDoNotSpoilTheStride() {
        engine.setAdaptiveStride(true);
        long t = 0;
        for (int i = 0; i < 100; i++) engine.onStep(t += 555);
        double north = 0;
        long next = t;
        while (north < 200) {
            engine.onStep(t += 555);
            north += STRIDE;
            if (t >= next) {
                fix(0, north, 5, 1.35, t);
                next += 1000;
            }
        }
        assertEquals(STRIDE, engine.getBaseStride(), 0.02);
    }

    @Test
    public void estimatedPartIsBentToTheReturningFix() {
        engine.setPosition(LAT, LON, 0);
        double east = 0, north = 0;
        double[][] truth = new double[300][];
        for (int i = 0; i < 300; i++) {
            double heading = i < 150 ? 20 : 100;
            engine.updateSensorHeading(heading + 40, i * 500L);
            east += STRIDE * Math.sin(Math.toRadians(heading));
            north += STRIDE * Math.cos(Math.toRadians(heading));
            truth[i] = new double[]{east, north};
            engine.onStep(i * 500L);
        }
        assertTrue(Math.hypot(engine.getX() - east, engine.getY() - north) > 80);
        fix(east, north, 5, 1.5, 151_000);
        List<double[]> path = engine.getLocalPath();
        for (int i = 0; i < 300; i++) {
            assertEquals(0, Math.hypot(path.get(i + 1)[0] - truth[i][0], path.get(i + 1)[1] - truth[i][1]), 2);
        }
    }

    @Test
    public void poorFixDoesNotReplaceABetterEstimate() {
        engine.setPosition(LAT, LON, 0);
        fix(18, 0, 20, 0, 1000); // "I am here" is good to 5 m, this fix to 20 m
        assertTrue(engine.isEstimating());
        assertEquals(0, engine.getX(), 0.1);
        fix(1, 1, 4, 0, 2000);
        assertFalse(engine.isEstimating());
        for (int i = 1; i < 5; i++) fix(1, 1, 4, 0, 2000 + i * 1000);
        engine.setPosition(LAT, LON, 7000);
        for (int i = 0; i < 20; i++) fix(12, 0, 15, 0, 8000 + i * 1000); // but it does not wait for ever
        assertFalse(engine.isEstimating());
    }

    @Test
    public void walkBeforeTheFirstFixIsKept() {
        for (int i = 1; i <= 40; i++) engine.onStep(i * 500L);
        assertEquals(40, engine.getLocalPath().size());
        fix(0, 0, 5, 1.4, 20_500);
        assertEquals(41, engine.getTrip().getPathPoints().size());
        assertEquals(LAT, engine.getPosition()[0], 1e-6);
    }

    @Test
    public void heightAboveSeaIsExportedOnlyWhenKnown() {
        engine.setAltitude(0);
        engine.setPosition(LAT, LON, 0);
        assertFalse(engine.getTrip().toGPX().contains("<ele>"));
        for (int i = 0; i < 50; i++) engine.onGpsAltitude(1000 + (i % 2 == 0 ? 5 : -5));
        engine.setAltitude(12);
        engine.onStep(500);
        String gpx = engine.getTrip().toGPX();
        assertTrue(gpx, gpx.contains("<ele>1000.00</ele>") && gpx.contains("<ele>1012.00</ele>"));
    }

    @Test
    public void interruptedTripGoesOn() {
        long start = 1_000_000;
        Trip trip = new Trip();
        trip.setStartTime(start);
        trip.addPoint(new GeoPoint(LAT, LON), start);
        trip.setTotalDistance(100);
        trip.setTotalSteps(130);
        trip.setEndTime(start + 60_000);
        DeadReckoningEngine e = DeadReckoningEngine.resume(trip, 5000, start + 360_000);
        e.setAdaptiveStride(false);
        e.setStrideLength(STRIDE);
        e.setNoGps(true);
        for (int i = 1; i <= 10; i++) e.onStep(5000 + i * 500L);
        e.finish(5000 + 10_000);
        assertEquals(140, trip.getTotalSteps());
        assertEquals(107.5, trip.getTotalDistance(), 1e-6);
        assertEquals(11, trip.getPathPoints().size());
        assertEquals("the gap is not walking time", 70_000, trip.getDuration());
    }

    @Test
    public void estimatedPartsAreRemembered() {
        for (int i = 0; i <= 10; i++) fix(0, i * 3, 5, 1.4, i * 1000L);
        for (int i = 1; i <= 20; i++) engine.onStep(20_000 + i * 500L); // no fix for more than 6 s
        fix(0, 45, 5, 1.4, 31_000);
        fix(0, 50, 5, 1.4, 32_000);
        boolean[] estimated = engine.getTrip().getEstimated();
        int n = estimated.length;
        assertFalse(estimated[10]);
        for (int i = 11; i < n - 1; i++) assertTrue("point " + i, estimated[i]); // up to the fix that ends it
        assertFalse(estimated[n - 1]);
        float[] outline = engine.getTrip().toSummary().getOutline();
        assertEquals(3 * n, outline.length);
        assertEquals(50, outline[outline.length - 2], 0.5);
        assertEquals(1, outline[3 * 15 + 2], 0);
    }

    @Test
    public void tripStoppedTooEarlyGoesOn() {
        engine.setNoGps(true);
        engine.setPosition(LAT, LON, 0);
        engine.setHeading(90); // learned or set on the way: must not be lost
        for (int i = 1; i <= 10; i++) engine.onStep(i * 1000L);
        assertEquals(10_000, engine.getDuration(10_000));
        engine.finish(10_000);
        engine.reopen(70_000);
        assertEquals(10_000, engine.getDuration(70_000));
        for (int i = 1; i <= 10; i++) engine.onStep(70_000 + i * 1000L);
        engine.pause(80_000);
        assertEquals(20_000, engine.getDuration(95_000));
        engine.finish(100_000);
        assertEquals(20 * STRIDE, engine.getTrip().getTotalDistance(), 1e-6);
        assertEquals(20 * STRIDE, engine.getX(), 0.1);
        assertEquals("neither the stop nor the pause was walked", 20_000, engine.getTrip().getDuration());
    }

    @Test
    public void turningThePhoneDoesNotTurnTheTrackWithManualTurns() {
        engine.setNoGps(true);
        engine.setCompassFollow(false);
        engine.setPosition(LAT, LON, 0);
        long t = 0;
        for (int i = 0; i < 40; i++) { // walks north, turning the phone more and more
            engine.updateSensorHeading(i * 9, t += 500);
            engine.onStep(t);
        }
        assertEquals(0, engine.getX(), 0.1);
        assertEquals(40 * STRIDE, engine.getY(), 0.1);
        engine.turn(90);
        for (int i = 0; i < 40; i++) {
            engine.updateSensorHeading(200 - i * 5, t += 500);
            engine.onStep(t);
        }
        assertEquals(40 * STRIDE, engine.getX(), 0.1);
        assertEquals(40 * STRIDE, engine.getY(), 0.1);
    }

    @Test
    public void switchingToManualTurnsOnTheWayKeepsTheDirection() {
        engine.setNoGps(true);
        engine.setPosition(LAT, LON, 0);
        long t = 0;
        for (int i = 0; i < 10; i++) {
            engine.updateSensorHeading(90, t += 500);
            engine.onStep(t);
        }
        engine.setCompassFollow(false);
        for (int i = 0; i < 10; i++) {
            engine.updateSensorHeading(250, t += 500);
            engine.onStep(t);
        }
        assertEquals(20 * STRIDE, engine.getX(), 0.1);
        engine.setCompassFollow(true);
        assertEquals("the compass leads again", 250, engine.getHeading(), 0.1);
    }

    @Test
    public void withManualTurnsEachLossOfGpsStartsFromTheCurrentDirection() {
        engine.setCompassFollow(false);
        long t = 0;
        double north = 0;
        for (int i = 0; i < 30; i++) { // north with GPS
            engine.updateSensorHeading(0, t += 1000);
            engine.onStep(t);
            north += 1.2;
            double[] p = Geo.offset(LAT, LON, 0, north);
            engine.onGpsFix(p[0], p[1], 4, 1.2, t);
        }
        for (int i = 0; i < 30; i++) { // signal lost, the phone turns
            engine.updateSensorHeading(i * 12, t += 1000);
            engine.onStep(t);
        }
        assertEquals("first loss: still north", 0, engine.getX(), 1.0);
        double y = engine.getY();
        double[] back = Geo.offset(LAT, LON, 0, y);
        engine.onGpsFix(back[0], back[1], 4, 1.2, t += 1000);
        double east = 0;
        for (int i = 0; i < 10; i++) { // now east with GPS
            engine.updateSensorHeading(90, t += 1000);
            engine.onStep(t);
            east += 1.2;
            double[] p = Geo.offset(LAT, LON, east, y);
            engine.onGpsFix(p[0], p[1], 4, 1.2, t);
        }
        double x = engine.getX();
        for (int i = 0; i < 20; i++) {
            engine.updateSensorHeading(90 + i * 12, t += 1000);
            engine.onStep(t);
        }
        assertTrue("second loss: east", engine.getX() > x + 18 * STRIDE * 0.8);
        assertEquals(y, engine.getY(), 1.0);
    }
}
