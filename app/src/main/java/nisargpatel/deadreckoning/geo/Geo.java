package nisargpatel.deadreckoning.geo;

/** Small-distance geodesy, plain Java so it can be unit tested. */
public final class Geo {
    public static final double EARTH_RADIUS_M = 6371000;

    private Geo() {}

    /** Returns {lat, lon} of the point {@code east}/{@code north} metres away. */
    public static double[] offset(double lat, double lon, double east, double north) {
        double newLat = lat + Math.toDegrees(north / EARTH_RADIUS_M);
        double newLon = lon + Math.toDegrees(east / (EARTH_RADIUS_M * Math.cos(Math.toRadians(lat))));
        return new double[]{newLat, newLon};
    }

    /** Returns {east, north} metres from point 1 to point 2. */
    public static double[] toLocal(double lat1, double lon1, double lat2, double lon2) {
        double dLon = lon2 - lon1;
        if (dLon > 180) dLon -= 360;
        if (dLon < -180) dLon += 360;
        double east = Math.toRadians(dLon) * EARTH_RADIUS_M * Math.cos(Math.toRadians(lat1));
        double north = Math.toRadians(lat2 - lat1) * EARTH_RADIUS_M;
        return new double[]{east, north};
    }

    public static double distance(double lat1, double lon1, double lat2, double lon2) {
        double[] v = toLocal(lat1, lon1, lat2, lon2);
        return Math.hypot(v[0], v[1]);
    }

    /** Degrees clockwise from north, 0..360. */
    public static double bearing(double lat1, double lon1, double lat2, double lon2) {
        double[] v = toLocal(lat1, lon1, lat2, lon2);
        return normalize(Math.toDegrees(Math.atan2(v[0], v[1])));
    }

    public static double normalize(double deg) {
        double d = deg % 360.0;
        return d < 0 ? d + 360.0 : d;
    }

    /** Signed difference a-b in -180..180 (positive = clockwise). */
    public static double angleDiff(double a, double b) {
        double d = normalize(a - b);
        return d > 180 ? d - 360 : d;
    }
}
