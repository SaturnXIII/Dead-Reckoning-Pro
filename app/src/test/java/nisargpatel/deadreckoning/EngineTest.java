package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import nisargpatel.deadreckoning.geo.Geo;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.sensor.DeadReckoningEngine;

public class EngineTest {
    private static final double LAT = 48.0, LON = 2.0;

    private DeadReckoningEngine engine;

    @Before
    public void setUp() {
        engine = new DeadReckoningEngine(new Trip(), 0);
        engine.setAdaptiveStride(false);
        engine.setStrideLength(0.5);
    }

    private void fix(double north, long t) {
        double[] p = Geo.offset(LAT, LON, 0, north);
        engine.onGpsFix(p[0], p[1], 5, 1.5, t);
    }

    @Test
    public void calibratedStrideDrivesTheDistanceWithoutGps() {
        engine.setNoGps(true);
        engine.setPosition(LAT, LON, 0);
        for (int i = 1; i <= 100; i++) engine.onStep(i * 500L);
        engine.finish(60_000);
        assertEquals(50, engine.getTrip().getTotalDistance(), 0.01);
        assertEquals(100, engine.getTrip().getTotalSteps());
        assertEquals(101, engine.getTrip().getPathPoints().size());
        assertEquals(50, Geo.distance(LAT, LON, engine.getPosition()[0], engine.getPosition()[1]), 0.1);
    }

    @Test
    public void gpsTraceIsRecordedAndGivesTheDistanceWithoutAnyStep() {
        for (int i = 0; i <= 60; i++) fix(i * 20, i * 1000L); // in a car
        engine.finish(61_000);
        assertEquals(1200, engine.getTrip().getTotalDistance(), 1);
        assertEquals(61, engine.getTrip().getPathPoints().size());
        assertEquals(0, engine.getTrip().getTotalSteps());
    }

    @Test
    public void stepsAreNotCountedTwiceWhileGpsIsGood() {
        fix(0, 0);
        for (int i = 1; i <= 40; i++) {
            engine.onStep(i * 500L);
            if (i % 2 == 0) fix(i * 0.75, i * 500L); // GPS says 30 m, stride says 20 m
        }
        engine.finish(20_000);
        assertEquals(30, engine.getDistance(), 0.5);
    }

    @Test
    public void lostSignalSwitchesToDeadReckoningAndBackWithoutCountingTheJump() {
        fix(0, 0);
        fix(10, 1000);
        for (int i = 1; i <= 40; i++) engine.onStep(1000 + i * 500L);
        assertTrue(engine.isEstimating());
        assertEquals(10 + 20, engine.getDistance(), 0.5);
        assertTrue(engine.getUncertainty() > 6);
        fix(35, 22_000);
        assertFalse(engine.isEstimating());
        assertEquals("the correction is not walked distance", 30, engine.getDistance(), 0.5);
        assertEquals(35, engine.getY(), 0.1);
    }

    @Test
    public void tunnelWithoutStepsCountsTheStraightLine() {
        fix(0, 0);
        fix(20, 1000);
        fix(520, 30_000);
        assertEquals(520, engine.getDistance(), 1);
    }

    @Test
    public void standingStillDoesNotAccumulateJitter() {
        fix(0, 0);
        for (int i = 1; i < 100; i++) {
            double[] p = Geo.offset(LAT, LON, 0, i % 2);
            engine.onGpsFix(p[0], p[1], 8, 0, i * 1000L);
        }
        assertEquals(0, engine.getDistance(), 0.01);
    }

    @Test
    public void declinationAndManualTurnsChangeTheHeading() {
        engine.updateSensorHeading(0, 0);
        engine.setDeclination(3);
        assertEquals(3, engine.getHeading(), 1e-6);
        engine.turn(90);
        assertEquals(93, engine.getHeading(), 1e-6);
        engine.setNoGps(true);
        engine.setPosition(LAT, LON, 0);
        engine.onStep(500);
        assertTrue(engine.getX() > 0.49);
    }

    @Test
    public void strideIsLearnedFromGoodGps() {
        engine.setStrideLength(0.75);
        fix(0, 0);
        for (int i = 1; i <= 300; i++) {
            engine.onStep(i * 500L);
            if (i % 8 == 0) fix(i * 0.6, i * 500L);
        }
        assertTrue(engine.getBaseStride() < 0.7);
    }
}
