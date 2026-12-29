package nisargpatel.deadreckoning.plan;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;

import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.Projection;
import org.osmdroid.views.overlay.Overlay;

import java.util.ArrayList;
import java.util.List;

/** A placed plan on the world map, in full sharpness. */
public class PlanOverlay extends Overlay {

    private final PlanTiles tiles;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final float[] corners;
    private final double[][] places = new double[3][];
    private final BoundingBox bounds;

    public PlanOverlay(MapView map, PlanStore store, Plan plan) {
        tiles = new PlanTiles(store, plan, map::postInvalidate);
        float w = plan.width(), h = plan.height();
        corners = new float[]{0, 0, w, 0, 0, h};
        List<GeoPoint> all = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            double[] g = plan.geoAt(i % 2 == 0 ? 0 : w, i < 2 ? 0 : h);
            if (i < 3) places[i] = g;
            all.add(new GeoPoint(g[0], g[1]));
        }
        bounds = BoundingBox.fromGeoPoints(all);
    }

    public void setOpacity(int percent) {
        paint.setAlpha(255 * percent / 100);
    }

    @Override
    public BoundingBox getBounds() {
        return bounds;
    }

    @Override
    public void draw(Canvas canvas, Projection projection) {
        float[] screen = new float[6];
        for (int i = 0; i < 3; i++) {
            screen[2 * i] = projection.getLongPixelXFromLongitude(places[i][1]);
            screen[2 * i + 1] = projection.getLongPixelYFromLatitude(places[i][0]);
        }
        if (matrix.setPolyToPoly(corners, 0, screen, 0, 3)) tiles.draw(canvas, matrix, paint);
    }
}
