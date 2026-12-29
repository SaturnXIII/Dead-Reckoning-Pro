package nisargpatel.deadreckoning;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.plan.PlanGeometry;
import nisargpatel.deadreckoning.preferences.StepCounterPreferences.StepMode;
import nisargpatel.deadreckoning.record.SensorLog;
import nisargpatel.deadreckoning.sensor.DeadReckoningEngine;
import nisargpatel.deadreckoning.sensor.SensorPipeline;
import nisargpatel.deadreckoning.sensor.StepDetector;
import nisargpatel.deadreckoning.storage.Gpx;
import nisargpatel.deadreckoning.storage.TripStorage;

public class LogicTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    /** 2 Hz walking signal sampled at 50 Hz. */
    private static double walking(int i) {
        return 2 + 1.8 * Math.sin(2 * Math.PI * 2 * i / 50.0);
    }

    @Test
    public void detectsWalkingSteps() {
        StepDetector d = new StepDetector();
        for (int i = 0; i < 500; i++) d.detect(walking(i), i * 20_000_000L);
        assertEquals(20, d.getStepCount(), 1);
        StepDetector still = new StepDetector();
        for (int i = 0; i < 500; i++) still.detect(0.05, i * 20_000_000L);
        assertEquals(0, still.getStepCount());
    }

    @Test
    public void recordedLogReplaysWithAnotherStride() throws IOException {
        StringWriter text = new StringWriter();
        try (SensorLog log = new SensorLog(text)) {
            for (int i = 0; i < 500; i++) {
                log.sample(SensorPipeline.LINEAR_ACCELERATION, i * 20_000_000L, new float[]{(float) walking(i), 0, 0});
            }
        }
        DeadReckoningEngine one = SensorLog.replay(new StringReader(text.toString()), StepMode.DYNAMIC, 0.5, false);
        DeadReckoningEngine two = SensorLog.replay(new StringReader(text + "S,1,broken\n"), StepMode.DYNAMIC, 1.0, false);
        assertTrue(one.getStepCount() > 15);
        assertEquals(one.getStepCount(), two.getStepCount());
        assertTrue(two.getDistance() > 1.7 * one.getDistance());
    }

    @Test
    public void oldTripsAreMigratedToFiles() {
        TripStorage storage = new TripStorage(folder.getRoot());
        String legacy = "[{\"id\":\"a\",\"startTime\":1000,\"endTime\":61000,\"totalDistance\":12.5,\"totalSteps\":17,"
                + "\"pathPoints\":[{\"mLatitude\":48.0,\"mLongitude\":2.0,\"mAltitude\":0.0}]},"
                + "{\"id\":\"b\",\"startTime\":2000}]";
        assertTrue(storage.importLegacy(legacy));
        assertEquals(2, storage.getAllTrips().size());
        assertEquals("b", storage.getAllTrips().get(0).getId());
        Trip a = storage.getTrip("a");
        assertEquals(12.5, a.getTotalDistance(), 0);
        assertEquals(48.0, a.getPathPoints().get(0).getLatitude(), 0);
        assertFalse(storage.importLegacy("not json"));
    }

    @Test(expected = IOException.class)
    public void failedSaveIsReported() throws IOException {
        new TripStorage(folder.newFile("not-a-directory")).save(new Trip());
    }

    @Test
    public void csvQuotesNames() {
        Trip t = new Trip("=1+1, \"x\"");
        assertTrue(t.toCSV().contains("\"'=1+1, \"\"x\"\"\""));
    }

    @Test
    public void readsGpxTracks() throws IOException {
        String gpx = "<?xml version=\"1.0\"?><gpx><wpt lat=\"1\" lon=\"1\"/><trk><trkseg>"
                + "<trkpt lat=\"48.1\" lon=\"2.1\"/><trkpt lat=\"bad\" lon=\"2\"/><trkpt lat=\"48.2\" lon=\"2.2\"/>"
                + "</trkseg></trk></gpx>";
        assertEquals(2, Gpx.read(new ByteArrayInputStream(gpx.getBytes(StandardCharsets.UTF_8))).size());
    }

    @Test
    public void planScaleAndNorth() {
        double mpp = PlanGeometry.metersPerPixel(0, 0, 100, 0, 50);
        assertEquals(0.5, mpp, 1e-9);
        // North points up: 10 m north is 20 px up.
        assertArrayEquals(new double[]{100, 80}, PlanGeometry.toPixel(0, 10, 100, 100, 0, mpp), 1e-6);
        // North points to the right of the image: 10 m north is 20 px right, 10 m east is 20 px down.
        assertArrayEquals(new double[]{120, 100}, PlanGeometry.toPixel(0, 10, 100, 100, 90, mpp), 1e-6);
        assertArrayEquals(new double[]{100, 120}, PlanGeometry.toPixel(10, 0, 100, 100, 90, mpp), 1e-6);
        double[] p = PlanGeometry.toPixel(3, -7, 100, 100, 33, mpp);
        assertArrayEquals(new double[]{3, -7}, PlanGeometry.toMetres(p[0], p[1], 100, 100, 33, mpp), 1e-6);
        assertEquals(1, PlanGeometry.levels(512, 100));
        assertEquals(2, PlanGeometry.levels(513, 100));
        assertEquals(7, PlanGeometry.levels(30000, 20000));
    }
}
