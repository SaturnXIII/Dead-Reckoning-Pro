package nisargpatel.deadreckoning.map;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;

import org.osmdroid.tileprovider.MapTileProviderBase;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.views.Projection;
import org.osmdroid.views.overlay.TilesOverlay;

/** A map layer that can be limited to an area: around it, enlarged overview tiles would hide the maps below. */
public class AreaTilesOverlay extends TilesOverlay {

    private final BoundingBox area;

    /** @param area null for no limit. */
    public AreaTilesOverlay(MapTileProviderBase provider, Context context, BoundingBox area) {
        super(provider, context);
        this.area = area;
        setLoadingBackgroundColor(Color.TRANSPARENT);
        setLoadingLineColor(Color.TRANSPARENT);
    }

    @Override
    public final void draw(Canvas canvas, Projection projection) {
        canvas.save();
        if (area == null || canvas.clipRect((float) projection.getLongPixelXFromLongitude(area.getLonWest()),
                (float) projection.getLongPixelYFromLatitude(area.getLatNorth()),
                (float) projection.getLongPixelXFromLongitude(area.getLonEast()),
                (float) projection.getLongPixelYFromLatitude(area.getLatSouth()))) {
            drawInArea(canvas, projection);
        }
        canvas.restore();
    }

    protected void drawInArea(Canvas canvas, Projection projection) {
        super.draw(canvas, projection);
    }
}
