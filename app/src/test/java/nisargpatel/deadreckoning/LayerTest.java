package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.osmdroid.util.GeoPoint;

import java.io.IOException;

import nisargpatel.deadreckoning.geo.Geo;
import nisargpatel.deadreckoning.layer.LayerStack;
import nisargpatel.deadreckoning.layer.MapLayer;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.plan.Plan;
import nisargpatel.deadreckoning.storage.TripStorage;

public class LayerTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static MapLayer layer(MapLayer.Type type) {
        return new MapLayer(type, type.name(), type.name());
    }

    @Test
    public void imageReplacesTheMainMapAndOthersLieOnTop() {
        LayerStack s = new LayerStack();
        MapLayer online = layer(MapLayer.Type.ONLINE), route = layer(MapLayer.Type.ROUTE);
        MapLayer one = layer(MapLayer.Type.IMAGE), two = layer(MapLayer.Type.IMAGE);
        s.add(online);
        s.add(route);
        s.add(one);
        s.add(two);
        assertSame("routes stay visible above maps", route, s.layers.get(3));
        assertSame(online, s.getMain());
        one.opacity = 40;
        s.setMain(one.id);
        assertSame(one, s.getMain());
        assertSame(one, s.layers.get(0));
        assertEquals(100, one.opacity);
        assertFalse(online.visible);
        assertTrue(two.visible);
        s.setMain(online.id);
        assertFalse("the former main map would hide the new one", one.visible);
        s.move(online.id, -1);
        assertSame(online, s.layers.get(0));
        s.setMain(route.id); // not a map
        assertSame(online, s.getMain());
        assertNull(s.get(null));
    }

    @Test
    public void ownTrackStaysOnTopAndIsNotAMap() {
        LayerStack s = new LayerStack();
        MapLayer track = layer(MapLayer.Type.TRACK), online = layer(MapLayer.Type.ONLINE);
        MapLayer route = layer(MapLayer.Type.ROUTE), offline = layer(MapLayer.Type.OFFLINE);
        s.layers.add(track);
        s.add(online);
        s.add(route);
        s.add(offline);
        assertEquals(java.util.Arrays.asList(online, offline, route, track), s.layers);
        track.visible = false;
        s.setMain(track.id);
        s.setMain(offline.id);
        assertSame(offline, s.getMain());
        assertFalse("hidden stays hidden", track.visible);
        assertTrue(route.visible);
    }

    @Test
    public void twoPointsPlaceAnImage() {
        // Truth: 0.5 m per pixel, north 30° clockwise from up.
        Plan truth = new Plan();
        truth.rawWidth = 4000;
        truth.rawHeight = 3000;
        truth.metersPerPixel = 0.5;
        truth.northDeg = 30;
        truth.placeRoughly(48.85, 2.35);

        Plan p = new Plan();
        p.rawWidth = 4000;
        p.rawHeight = 3000;
        double[] a = truth.geoAt(100, 200), b = truth.geoAt(3800, 2700);
        assertTrue(Double.isNaN(p.addPoint(100, 200, a[0], a[1])));
        assertFalse(p.isPlaced());
        assertEquals(0, p.addPoint(3800, 2700, b[0], b[1]), 0.1);
        assertTrue(p.isPlaced());
        assertEquals(0.5, p.metersPerPixel, 1e-3);
        assertEquals(30, p.northDeg, 0.05);
        double[] want = truth.geoAt(3000, 500), got = p.geoAt(3000, 500);
        assertEquals(0, Geo.distance(want[0], want[1], got[0], got[1]), 1);
        try {
            p.points.remove(1);
            p.addPoint(102, 201, a[0], a[1]);
            assertTrue("points on top of each other say nothing", false);
        } catch (IllegalArgumentException expected) {
            assertEquals(1, p.points.size());
        }
    }

    @Test
    public void summariesDoNotEraseTrips() throws IOException {
        TripStorage storage = new TripStorage(folder.getRoot());
        Trip t = new Trip("a");
        t.addPoint(new GeoPoint(48.0, 2.0), 1);
        storage.save(t);
        Trip summary = storage.getSummaries().get(0);
        assertTrue(summary.isSummary() && summary.getPathPoints().isEmpty());
        try {
            storage.save(summary);
            assertTrue("a summary must not replace its trip", false);
        } catch (IOException expected) {
            // refused
        }
        storage.rename(t.getId(), "b");
        assertEquals("b", storage.getSummaries().get(0).getName());
        assertEquals(1, storage.getTrip(t.getId()).getPathPoints().size());
        storage.deleteTrip(t.getId());
        assertEquals(0, storage.getSummaries().size());
        assertEquals(0, folder.getRoot().list().length);
    }
}
