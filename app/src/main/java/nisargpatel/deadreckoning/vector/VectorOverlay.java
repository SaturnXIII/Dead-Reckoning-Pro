package nisargpatel.deadreckoning.vector;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;

import org.osmdroid.util.BoundingBox;
import org.osmdroid.views.MapView;
import org.osmdroid.views.Projection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import nisargpatel.deadreckoning.map.AreaTilesOverlay;

/** A vector map with its names, which stay upright and never overlap, however the map is turned. */
public class VectorOverlay extends AreaTilesOverlay {

    private static final int MAX_NAMES = 140;

    private final VectorMap source;
    private final MapView map;
    private final float dp;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix turn = new Matrix();
    private final Matrix back = new Matrix();
    private final float[] point = new float[2];
    private int alpha = 255;

    /** One name that may be drawn in this frame. */
    private static final class Candidate implements Comparable<Candidate> {
        VectorTile.Label label;
        float x, y, angle;
        int order;

        @Override
        public int compareTo(Candidate other) {
            return Integer.compare(order, other.order);
        }
    }

    public VectorOverlay(MapView map, VectorMap source, BoundingBox area) {
        super(source.provider(map), map.getContext(), area);
        this.source = source;
        this.map = map;
        Context context = map.getContext();
        dp = context.getResources().getDisplayMetrics().scaledDensity;
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeJoin(Paint.Join.ROUND);
        halo.setStrokeWidth(2.6f * dp);
        text.setTextAlign(Paint.Align.CENTER);
        halo.setTextAlign(Paint.Align.CENTER);
    }

    public void setNamesOpacity(int percent) {
        alpha = 255 * percent / 100;
    }

    @Override
    protected void drawInArea(Canvas canvas, Projection projection) {
        super.drawInArea(canvas, projection);
        drawNames(canvas, projection);
    }

    private void drawNames(Canvas canvas, Projection projection) {
        double zoom = projection.getZoomLevel();
        double world = projection.getWorldMapSize();
        // Mercator is linear on the screen: one point and the size of the world are enough.
        double x0 = projection.getLongPixelXFromLongitude(0, false) - world / 2;
        double y0 = projection.getLongPixelYFromLatitude(0, false) - world / 2;
        float cx = projection.getWidth() / 2f, cy = projection.getHeight() / 2f;
        float turned = projection.getOrientation();
        turn.setRotate(turned, cx, cy);
        back.setRotate(-turned, cx, cy);

        int sourceZoom = source.sourceZoom(zoom);
        double reach = turned == 0 ? 0 : Math.hypot(cx, cy);
        double halfW = Math.max(cx, reach), halfH = Math.max(cy, reach);
        int n = 1 << sourceZoom;
        int left = tile((cx - halfW - x0) / world, n), right = tile((cx + halfW - x0) / world, n);
        int top = tile((cy - halfH - y0) / world, n), bottom = tile((cy + halfH - y0) / world, n);
        if ((right - left + 1) * (bottom - top + 1) > 60) return; // zoomed out beyond the file

        List<Candidate> candidates = new ArrayList<>();
        for (int x = left; x <= right; x++) {
            for (int y = top; y <= bottom; y++) {
                List<VectorTile.Label> labels = source.labels(sourceZoom, x, y, map::postInvalidate);
                if (labels != null) collect(labels, zoom, world, x0, y0, turned, candidates);
            }
        }
        Collections.sort(candidates);
        canvas.save();
        canvas.concat(back);
        List<RectF> taken = new ArrayList<>();
        List<Candidate> drawn = new ArrayList<>();
        for (Candidate c : candidates) {
            if (drawn.size() >= MAX_NAMES) break;
            draw(canvas, c, world, taken, drawn);
        }
        canvas.restore();
    }

    private static int tile(double fraction, int n) {
        return Math.max(0, Math.min(n - 1, (int) Math.floor(fraction * n)));
    }

    private void collect(List<VectorTile.Label> labels, double zoom, double world, double x0, double y0,
                         float turned, List<Candidate> out) {
        float margin = 60 * dp;
        for (VectorTile.Label l : labels) {
            int order = order(l, zoom);
            if (order < 0) continue;
            point[0] = (float) (l.x * world + x0);
            point[1] = (float) (l.y * world + y0);
            turn.mapPoints(point);
            if (point[0] < -margin || point[1] < -margin
                    || point[0] > map.getWidth() + margin || point[1] > map.getHeight() + margin) continue;
            Candidate c = new Candidate();
            c.label = l;
            c.x = point[0];
            c.y = point[1];
            c.order = order;
            if (l.length > 0) {
                float angle = (l.angle + turned) % 180; // readable from the left
                c.angle = angle > 90 ? angle - 180 : angle <= -90 ? angle + 180 : angle;
            }
            out.add(c);
        }
    }

    /** The most important first; -1 when the name is not for this zoom. */
    static int order(VectorTile.Label l, double zoom) {
        int rank = Math.min(99, Math.max(0, l.rank));
        switch (l.layer) {
            case "place":
                switch (l.kind) {
                    case "continent": return zoom < 4 ? 0 : -1;
                    case "country": return zoom < 9 ? 100 + rank : -1;
                    case "state": case "province": return zoom < 9 ? 3000 + rank : -1;
                    case "city": return 1000 + rank;
                    case "town": return 2000 + rank;
                    case "village": return 3000 + rank;
                    case "suburb": return zoom >= 11 ? 3500 + rank : -1;
                    case "island": return 3600 + rank;
                    case "hamlet": case "quarter": case "neighbourhood": return zoom >= 13 ? 4000 + rank : -1;
                    default: return zoom >= 14 ? 5000 + rank : -1;
                }
            case "water_name": return 2500 + rank;
            case "aerodrome_label": return zoom >= 10 ? 2700 + rank : -1;
            case "mountain_peak": return zoom >= 11 ? 2800 + rank : -1;
            case "transportation_name":
                switch (l.kind) {
                    case "motorway": case "trunk": case "primary": return zoom >= 13 ? 4300 : -1;
                    case "secondary": case "tertiary": return zoom >= 14 ? 4400 : -1;
                    case "minor": return zoom >= 15 ? 4500 : -1;
                    default: return zoom >= 16 ? 4600 : -1;
                }
            case "waterway": return zoom >= 13 ? 4700 : -1;
            case "poi":
                switch (l.kind) {
                    case "railway": return zoom >= (rank < 15 ? 14.5 : 16.5) ? 3800 + rank : -1;
                    case "hospital": case "castle": return zoom >= (rank < 5 ? 15 : 16.5) ? 5500 + rank : -1;
                    default: return zoom >= (rank < 20 ? 16.5 : 17.5) ? 6000 + rank : -1;
                }
            case "housenumber": return zoom >= 18 ? 9000 : -1;
            default: return -1;
        }
    }

    private static float size(VectorTile.Label l) {
        if (l.layer.equals("housenumber")) return 9.5f;
        if (!l.layer.equals("place")) return 11;
        switch (l.kind) {
            case "continent": case "country": return 16;
            case "city": return 17;
            case "town": return 14.5f;
            case "village": case "state": case "province": return 13;
            default: return 11.5f;
        }
    }

    private void draw(Canvas canvas, Candidate c, double world, List<RectF> taken, List<Candidate> drawn) {
        VectorTile.Label l = c.label;
        float size = size(l) * dp;
        text.setTextSize(size);
        text.setFakeBoldText(l.kind.equals("city") || l.kind.equals("country"));
        if (l.width < 0) l.width = text.measureText(l.text);
        if (l.length > 0 && l.length * world < l.width * 1.1) return; // the street is too short for its name

        double angle = Math.toRadians(c.angle);
        float halfW = (float) (Math.abs(Math.cos(angle)) * l.width + Math.abs(Math.sin(angle)) * size) / 2 + 3 * dp;
        float halfH = (float) (Math.abs(Math.sin(angle)) * l.width + Math.abs(Math.cos(angle)) * size) / 2 + 2 * dp;
        RectF box = new RectF(c.x - halfW, c.y - halfH, c.x + halfW, c.y + halfH);
        for (RectF other : taken) if (RectF.intersects(other, box)) return;
        for (Candidate other : drawn) { // a street goes on in the next tile with the same name
            if (other.label.text.equals(l.text) && Math.hypot(other.x - c.x, other.y - c.y) < 180 * dp) return;
        }
        taken.add(box);
        drawn.add(c);

        boolean water = l.layer.startsWith("water");
        text.setColor(water ? source.style.waterText
                : l.layer.equals("mountain_peak") ? source.style.natureText : source.style.text);
        text.setTextSkewX(water ? -0.2f : 0);
        text.setAlpha(alpha);
        halo.setColor(source.style.halo);
        halo.setAlpha(alpha * 230 / 255);
        halo.setTextSize(size);
        halo.setFakeBoldText(text.isFakeBoldText());
        halo.setTextSkewX(text.getTextSkewX());
        float baseline = c.y + size * 0.35f;
        canvas.save();
        if (c.angle != 0) canvas.rotate(c.angle, c.x, c.y);
        canvas.drawText(l.text, c.x, baseline, halo);
        canvas.drawText(l.text, c.x, baseline, text);
        canvas.restore();
    }

    @Override
    public void onDetach(MapView view) {
        super.onDetach(view);
        source.close();
    }
}
