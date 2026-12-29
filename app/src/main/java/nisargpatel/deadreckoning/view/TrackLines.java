package nisargpatel.deadreckoning.view;

import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;

import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Overlay;
import org.osmdroid.views.overlay.Polyline;

import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.layer.TrackOverlay;
import nisargpatel.deadreckoning.model.Trip;

/** A recorded track on a map: a line where GPS measured it, dots where steps estimated it. */
public final class TrackLines {

    public static final int MEASURED = 0xFF1976D2;
    public static final int ESTIMATED = 0xFFFF5722;
    private static final float WIDTH_DP = 5;

    private final MapView map;
    private final TrackOverlay overlay;
    private final float width;

    public TrackLines(MapView map, TrackOverlay overlay) {
        this.map = map;
        this.overlay = overlay;
        width = WIDTH_DP * map.getContext().getResources().getDisplayMetrics().density;
    }

    public void clear() {
        for (Overlay o : new ArrayList<>(overlay.getItems())) overlay.remove(o);
    }

    /** @param byHeight colours tell the height, when the trip has any. */
    public void show(Trip trip, boolean byHeight) {
        clear();
        List<GeoPoint> points = trip.getPathPoints();
        if (points.size() < 2) return;
        boolean[] estimated = trip.getEstimated();
        int[] heights = byHeight && AltitudeTrack.hasAltitudeVariation(points) ? AltitudeTrack.colours(points) : null;
        // A light edge keeps the track readable on orange roads and dark photos.
        add(points, Color.WHITE, width * 1.7f, false);
        int from = 0;
        for (int i = 2; i <= points.size(); i++) { // each point holds the look of the way to it
            if (i < points.size() && estimated[i] == estimated[i - 1]
                    && (heights == null || heights[i] == heights[i - 1])) continue;
            boolean dots = estimated[i - 1];
            add(points.subList(from, i), heights != null ? heights[i - 1] : dots ? ESTIMATED : MEASURED, width, dots);
            from = i - 1;
        }
    }

    private void add(List<GeoPoint> points, int colour, float stroke, boolean dots) {
        // Drawn as one path: dots would start again at every step otherwise.
        Polyline line = new Polyline(map, true, false);
        Paint paint = line.getOutlinePaint();
        paint.setColor(colour);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        if (dots) paint.setPathEffect(new DashPathEffect(new float[]{stroke * 0.05f, stroke * 1.7f}, 0));
        line.setInfoWindow(null);
        line.setPoints(new ArrayList<>(points));
        overlay.add(line);
    }
}
