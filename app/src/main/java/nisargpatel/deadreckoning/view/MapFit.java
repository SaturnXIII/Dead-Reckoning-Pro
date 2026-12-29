package nisargpatel.deadreckoning.view;

import org.osmdroid.util.BoundingBox;
import org.osmdroid.views.MapView;

/** Shows a whole area on a map. */
public final class MapFit {
    private MapFit() {}

    public static void show(MapView map, BoundingBox area, int borderDp) {
        int border = Math.round(borderDp * map.getContext().getResources().getDisplayMetrics().density);
        boolean point = area.getLatitudeSpan() < 1e-4 && area.getLongitudeSpanWithDateLine() < 1e-4;
        // With no room inside the border, osmdroid works out a negative zoom and never comes back.
        if (point || Math.min(map.getWidth(), map.getHeight()) < 3 * border) {
            map.getController().setZoom(point ? 19.0 : 16.0);
            map.getController().setCenter(area.getCenterWithDateLine());
        } else {
            map.zoomToBoundingBox(area, false, border);
        }
    }
}
