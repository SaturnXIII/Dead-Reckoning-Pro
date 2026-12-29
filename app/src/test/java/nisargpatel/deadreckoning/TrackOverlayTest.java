package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Polyline;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Arrays;

import nisargpatel.deadreckoning.layer.TrackOverlay;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.view.TrackLines;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class TrackOverlayTest {

    @Test
    public void opacityAppliesToTheWholeTrack() {
        MapView map = new MapView(ApplicationProvider.getApplicationContext());
        map.getOverlayManager().getTilesOverlay().setEnabled(false);
        map.layout(0, 0, 200, 200);
        map.getController().setZoom(18.0);
        map.getController().setCenter(new GeoPoint(48.0, 2.0));
        TrackOverlay track = new TrackOverlay();
        for (int i = 0; i < 2; i++) { // two lines on top of each other must not add up
            Polyline line = new Polyline(map);
            line.getOutlinePaint().setColor(Color.BLUE);
            line.getOutlinePaint().setStrokeWidth(40);
            line.setPoints(Arrays.asList(new GeoPoint(48.0, 1.999), new GeoPoint(48.0, 2.001)));
            track.add(line);
        }
        map.getOverlays().add(track);
        assertEquals(255, alpha(map));
        track.setOpacity(50);
        assertEquals(127, alpha(map), 3);
        map.onDetach();
    }

    private static int alpha(MapView map) {
        Bitmap b = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888);
        map.draw(new Canvas(b));
        return Color.alpha(b.getPixel(100, 100));
    }

    @Test
    public void estimatedPartsAreDottedAndOrange() {
        MapView map = new MapView(ApplicationProvider.getApplicationContext());
        map.getOverlayManager().getTilesOverlay().setEnabled(false);
        map.layout(0, 0, 200, 200);
        map.getController().setZoom(18.0);
        map.getController().setCenter(new GeoPoint(48.0, 2.0));
        Trip trip = new Trip();
        for (int i = -40; i <= 40; i++) trip.addPoint(new GeoPoint(48.0, 2.0 + i * 1e-5), i, i > 0);
        TrackOverlay track = new TrackOverlay();
        map.getOverlays().add(track);
        new TrackLines(map, track).show(trip, false);
        Bitmap b = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888);
        map.draw(new Canvas(b));
        int blue = 0, orange = 0, gaps = 0;
        for (int x = 60; x < 95; x++) if (b.getPixel(x, 100) == TrackLines.MEASURED) blue++;
        for (int x = 105; x < 140; x++) {
            if (b.getPixel(x, 100) == TrackLines.ESTIMATED) orange++;
            if (b.getPixel(x, 100) == Color.WHITE) gaps++;
        }
        assertEquals("one line", 35, blue);
        assertTrue(orange + " orange, " + gaps + " between", orange > 5 && gaps > 5);
        map.onDetach();
    }
}

