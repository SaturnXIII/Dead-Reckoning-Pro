package nisargpatel.deadreckoning.view;

import android.graphics.Color;

import org.osmdroid.util.GeoPoint;

import java.util.List;

/**
 * Colours for barometric height relative to the start: blue = lowest, red = highest
 * (same scale on the map, in {@link ElevationProfileView} and in 3D).
 */
public final class AltitudeTrack {

    private static final int BANDS = 16;
    private static final double MIN_RANGE_M = 2.0;

    private AltitudeTrack() {}

    /** For each point the colour of its height, in a few steps so that neighbours share one. */
    static int[] colours(List<GeoPoint> points) {
        double lo = 0, hi = 0;
        for (GeoPoint p : points) {
            lo = Math.min(lo, height(p));
            hi = Math.max(hi, height(p));
        }
        if (hi - lo < MIN_RANGE_M) {
            double mid = (hi + lo) / 2.0;
            lo = mid - MIN_RANGE_M / 2.0;
            hi = mid + MIN_RANGE_M / 2.0;
        }
        int[] colours = new int[points.size()];
        for (int i = 0; i < colours.length; i++) {
            int band = (int) ((height(points.get(i)) - lo) / (hi - lo) * BANDS);
            colours[i] = colorAt((Math.min(band, BANDS - 1) + 0.5f) / BANDS);
        }
        return colours;
    }

    private static double height(GeoPoint p) {
        return Double.isNaN(p.getAltitude()) ? 0 : p.getAltitude();
    }

    /** t = 0 → lowest (blue) … t = 1 → highest (red). */
    public static int colorAt(float t) {
        if (t < 0) t = 0;
        if (t > 1) t = 1;
        float hue = 240f * (1f - t);
        return Color.HSVToColor(new float[]{hue, 0.95f, 0.9f});
    }

    /** True if the track has a noticeable altitude change worth showing. */
    public static boolean hasAltitudeVariation(List<GeoPoint> points) {
        if (points == null || points.size() < 2) return false;
        double lo = Double.MAX_VALUE;
        double hi = -Double.MAX_VALUE;
        for (GeoPoint p : points) {
            lo = Math.min(lo, height(p));
            hi = Math.max(hi, height(p));
        }
        return hi - lo >= 0.5;
    }
}
