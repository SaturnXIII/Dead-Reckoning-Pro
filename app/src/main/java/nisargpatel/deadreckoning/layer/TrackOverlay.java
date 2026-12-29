package nisargpatel.deadreckoning.layer;

import android.graphics.Canvas;
import android.graphics.Rect;

import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.Projection;
import org.osmdroid.views.overlay.FolderOverlay;
import org.osmdroid.views.overlay.Overlay;
import org.osmdroid.views.overlay.Polyline;

import java.util.ArrayList;
import java.util.List;

/** All the lines of a recorded track, as one layer. */
public class TrackOverlay extends FolderOverlay {

    private final Rect clip = new Rect();
    private int alpha = 255;

    public void setOpacity(int percent) {
        alpha = 255 * percent / 100;
    }

    /** The one a map calls; the folder would go straight to its lines. */
    @Override
    public void draw(Canvas canvas, MapView map, boolean shadow) {
        if (!shadow) draw(canvas, map.getProjection());
    }

    @Override
    public void draw(Canvas canvas, Projection projection) {
        if (alpha == 255 || !canvas.getClipBounds(clip)) {
            super.draw(canvas, projection);
            return;
        }
        // As a whole: where two lines meet, their colours would add up.
        canvas.saveLayerAlpha(clip.left, clip.top, clip.right, clip.bottom, alpha, Canvas.ALL_SAVE_FLAG);
        super.draw(canvas, projection);
        canvas.restore();
    }

    /** Null when nothing is drawn. */
    BoundingBox getTrackBounds() {
        List<GeoPoint> points = new ArrayList<>();
        for (Overlay o : getItems()) if (o instanceof Polyline) points.addAll(((Polyline) o).getActualPoints());
        return points.isEmpty() ? null : BoundingBox.fromGeoPoints(points);
    }
}
