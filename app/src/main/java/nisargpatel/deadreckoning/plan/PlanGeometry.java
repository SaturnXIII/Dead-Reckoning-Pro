package nisargpatel.deadreckoning.plan;

/**
 * Image pixels (x right, y down) against metres (east, north). {@code northDeg} is the direction of
 * geographic north on the image, in degrees clockwise from "up".
 */
public final class PlanGeometry {
    public static final int TILE = 512;

    private PlanGeometry() {}

    public static double metersPerPixel(double x1, double y1, double x2, double y2, double metres) {
        double pixels = Math.hypot(x2 - x1, y2 - y1);
        if (pixels < 1 || !(metres > 0)) throw new IllegalArgumentException("Points too close or no length");
        return metres / pixels;
    }

    /** {x, y} of the point that lies {east, north} metres from the anchor pixel. */
    public static double[] toPixel(double east, double north, double ax, double ay, double northDeg, double mpp) {
        double r = Math.toRadians(northDeg);
        // Rotate the (right, up) vector clockwise by northDeg.
        double right = east * Math.cos(r) + north * Math.sin(r);
        double up = -east * Math.sin(r) + north * Math.cos(r);
        return new double[]{ax + right / mpp, ay - up / mpp};
    }

    /** {east, north} metres from the anchor pixel to (x, y). */
    public static double[] toMetres(double x, double y, double ax, double ay, double northDeg, double mpp) {
        double r = Math.toRadians(northDeg);
        double right = (x - ax) * mpp;
        double up = (ay - y) * mpp;
        return new double[]{right * Math.cos(r) - up * Math.sin(r), right * Math.sin(r) + up * Math.cos(r)};
    }

    /**
     * Places an image from points known on both sides, by least squares (turn, scale, shift).
     * Each row is {x, y, east, north}; the result is {metresPerPixel, northDeg, anchor x, y, east,
     * north, mean error in metres}.
     */
    public static double[] fit(double[][] points) {
        double cx = 0, cy = 0, ce = 0, cn = 0;
        int n = points.length;
        for (double[] p : points) {
            cx += p[0] / n;
            cy += p[1] / n;
            ce += p[2] / n;
            cn += p[3] / n;
        }
        double re = 0, im = 0, size = 0, metres = 0;
        for (double[] p : points) {
            double right = p[0] - cx, up = cy - p[1], east = p[2] - ce, north = p[3] - cn;
            re += right * east + up * north;
            im += right * north - up * east;
            size += right * right + up * up;
            metres += east * east + north * north;
        }
        double mpp = size > 0 ? Math.hypot(re, im) / size : 0;
        if (n < 2 || size < 100 || metres < 1 || !(mpp > 0)) throw new IllegalArgumentException("Points too close");
        double northDeg = Math.toDegrees(Math.atan2(im, re));
        double error = 0;
        for (double[] p : points) {
            double[] m = toMetres(p[0], p[1], cx, cy, northDeg, mpp);
            error += Math.hypot(m[0] + ce - p[2], m[1] + cn - p[3]) / n;
        }
        return new double[]{mpp, northDeg, cx, cy, ce, cn, error};
    }

    /** Pyramid levels needed until the image fits in one tile. */
    public static int levels(int width, int height) {
        int levels = 1;
        while ((Math.max(width, height) - 1 >> (levels - 1)) + 1 > TILE) levels++;
        return levels;
    }
}
