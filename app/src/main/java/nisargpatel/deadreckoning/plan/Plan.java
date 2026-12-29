package nisargpatel.deadreckoning.plan;

import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.geo.Geo;

/** An imported image: its scale and, optionally, where it lies. Pixels are in displayed (EXIF) orientation. */
public class Plan {
    public String id;
    public String name;
    public int rawWidth, rawHeight;
    /** Clockwise degrees to apply to the stored pixels: 0, 90, 180 or 270. */
    public int rotation;
    public int levels;
    public double metersPerPixel;
    public boolean anchorSet;
    public double anchorX, anchorY;
    public boolean anchorGeo;
    public double anchorLat, anchorLon;
    /** Without coordinates: the anchor is this point of a recording (null = start of the next one). */
    public double anchorLocalX, anchorLocalY;
    public String anchorTripId;
    public double northDeg;
    /** Placed somewhere only to be usable; the real coordinates are unknown. */
    public boolean approximate;
    /** Places recognised on the image: {x, y, lat, lon}. Two or more give scale and north. */
    public List<double[]> points = new ArrayList<>();

    public int width() {
        return rotation % 180 == 0 ? rawWidth : rawHeight;
    }

    public int height() {
        return rotation % 180 == 0 ? rawHeight : rawWidth;
    }

    public boolean hasScale() {
        return metersPerPixel > 0;
    }

    /** Can be drawn on the world map. */
    public boolean isPlaced() {
        return hasScale() && anchorSet && anchorGeo;
    }

    private void anchor(double x, double y, double lat, double lon) {
        anchorSet = true;
        anchorGeo = true;
        anchorX = x;
        anchorY = y;
        anchorLat = lat;
        anchorLon = lon;
    }

    /**
     * Adds a recognised place. From the second one on, scale and north follow from the points.
     * @return the mean error in metres, or NaN with a single point.
     */
    public double addPoint(double x, double y, double lat, double lon) {
        points.add(new double[]{x, y, lat, lon});
        if (points.size() == 1) {
            anchor(x, y, lat, lon);
            approximate = false;
            return Double.NaN;
        }
        double[][] rows = new double[points.size()][];
        for (int i = 0; i < rows.length; i++) {
            double[] p = points.get(i);
            double[] m = Geo.toLocal(points.get(0)[2], points.get(0)[3], p[2], p[3]);
            rows[i] = new double[]{p[0], p[1], m[0], m[1]};
        }
        double[] fit;
        try {
            fit = PlanGeometry.fit(rows);
        } catch (IllegalArgumentException e) {
            points.remove(points.size() - 1);
            throw e;
        }
        metersPerPixel = fit[0];
        northDeg = Geo.normalize(fit[1]);
        double[] g = Geo.offset(points.get(0)[2], points.get(0)[3], fit[4], fit[5]);
        anchor(fit[2], fit[3], g[0], g[1]);
        approximate = false;
        return fit[6];
    }

    /** Puts a plan without coordinates at a place of our choice, so it can serve as a map. */
    public void placeRoughly(double lat, double lon) {
        if (anchorSet) anchor(anchorX, anchorY, lat, lon);
        else anchor(width() / 2.0, height() / 2.0, lat, lon);
        approximate = true;
    }

    /** {lat, lon} of a pixel; only valid with a scale and a geographic anchor. */
    public double[] geoAt(double x, double y) {
        double[] m = PlanGeometry.toMetres(x, y, anchorX, anchorY, northDeg, metersPerPixel);
        return Geo.offset(anchorLat, anchorLon, m[0], m[1]);
    }

    public double[] pixelOfGeo(double lat, double lon) {
        double[] m = Geo.toLocal(anchorLat, anchorLon, lat, lon);
        return PlanGeometry.toPixel(m[0], m[1], anchorX, anchorY, northDeg, metersPerPixel);
    }
}
