package nisargpatel.deadreckoning.vector;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Draws the ground, the water, the buildings and the roads of a tile. Names come on top, see VectorOverlay. */
final class VectorRenderer {

    /** Pixels of a drawn tile: sharp on every phone without filling the memory. */
    static final int SIZE = 512;
    private static final float DP = SIZE / 256f;

    private final VectorStyle style;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float scale, left, top;
    private double zoom;

    VectorRenderer(VectorStyle style) {
        this.style = style;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
    }

    /** @param column of the drawn tile inside the source tile, which is enlarged 2^levels times. */
    synchronized Bitmap draw(VectorTile tile, int zoom, int levels, int column, int row) {
        this.zoom = zoom;
        scale = (float) SIZE * (1 << levels) / tile.extent;
        left = column * SIZE;
        top = row * SIZE;
        Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(style.land);

        ground(canvas, tile.shapes("landuse"));
        ground(canvas, tile.shapes("landcover"));
        areas(canvas, tile.shapes("water"), style.water);
        waterways(canvas, tile.shapes("waterway"));
        parks(canvas, tile.shapes("park"));
        aeroways(canvas, tile.shapes("aeroway"));
        if (zoom >= 14) buildings(canvas, tile.shapes("building"));
        roads(canvas, tile.shapes("transportation"));
        boundaries(canvas, tile.shapes("boundary"));
        return bitmap;
    }

    private boolean isOutside(VectorTile.Shape s, float margin) {
        return s.maxX * scale - left < -margin || s.minX * scale - left > SIZE + margin
                || s.maxY * scale - top < -margin || s.minY * scale - top > SIZE + margin;
    }

    private void add(Path path, VectorTile.Shape s) {
        for (int i = 0; i < s.starts.length; i++) {
            int from = s.starts[i], to = i + 1 < s.starts.length ? s.starts[i + 1] : s.points.length;
            for (int p = from; p < to; p += 2) {
                float x = s.points[p] * scale - left, y = s.points[p + 1] * scale - top;
                if (p == from) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            if (s.type == VectorTile.POLYGON) path.close();
        }
    }

    private Path path(Map<String, Path> paths, String key) {
        Path p = paths.get(key);
        if (p == null) paths.put(key, p = new Path());
        return p;
    }

    private void stroke(Canvas canvas, Path path, int colour, float dp, boolean round, float... dash) {
        if (path == null) return;
        line.setColor(colour);
        line.setStrokeWidth(Math.max(0.6f, dp * DP));
        line.setStrokeCap(round ? Paint.Cap.ROUND : Paint.Cap.BUTT);
        if (dash.length == 0) {
            line.setPathEffect(null);
        } else {
            float[] px = new float[dash.length];
            for (int i = 0; i < px.length; i++) px[i] = dash[i] * DP;
            line.setPathEffect(new DashPathEffect(px, 0));
        }
        canvas.drawPath(path, line);
    }

    private void ground(Canvas canvas, List<VectorTile.Shape> shapes) {
        for (VectorTile.Shape s : shapes) {
            int colour = style.ground(s.kind);
            if (colour == 0 || s.type != VectorTile.POLYGON || isOutside(s, 0)) continue;
            Path path = new Path();
            add(path, s);
            fill.setColor(colour);
            canvas.drawPath(path, fill);
        }
    }

    private void areas(Canvas canvas, List<VectorTile.Shape> shapes, int colour) {
        Path path = new Path();
        for (VectorTile.Shape s : shapes) {
            if (s.type == VectorTile.POLYGON && !s.tunnel && !isOutside(s, 0)) add(path, s);
        }
        fill.setColor(colour);
        canvas.drawPath(path, fill);
    }

    private void waterways(Canvas canvas, List<VectorTile.Shape> shapes) {
        Path large = new Path(), small = new Path();
        for (VectorTile.Shape s : shapes) {
            if (s.type != VectorTile.LINE || s.tunnel || isOutside(s, 8)) continue;
            add(s.kind.equals("river") || s.kind.equals("canal") ? large : small, s);
        }
        float width = VectorStyle.width("waterway", zoom);
        stroke(canvas, small, style.water, width * 0.7f, true);
        stroke(canvas, large, style.water, width * 1.5f, true);
    }

    private void parks(Canvas canvas, List<VectorTile.Shape> shapes) {
        Path path = new Path();
        for (VectorTile.Shape s : shapes) if (s.type == VectorTile.POLYGON && !isOutside(s, 8)) add(path, s);
        stroke(canvas, path, style.park, 1.1f, false, 6, 2);
    }

    private void aeroways(Canvas canvas, List<VectorTile.Shape> shapes) {
        int colour = style.ground("industrial");
        areas(canvas, shapes, colour);
        Path runways = new Path(), taxiways = new Path();
        for (VectorTile.Shape s : shapes) {
            if (s.type == VectorTile.LINE && !isOutside(s, 60)) add(s.kind.equals("runway") ? runways : taxiways, s);
        }
        stroke(canvas, taxiways, style.rail & 0x66FFFFFF, VectorStyle.width("tertiary", zoom), false);
        stroke(canvas, runways, style.rail & 0x99FFFFFF, VectorStyle.width("motorway", zoom) * 1.5f, false);
    }

    private void buildings(Canvas canvas, List<VectorTile.Shape> shapes) {
        Path path = new Path();
        for (VectorTile.Shape s : shapes) if (s.type == VectorTile.POLYGON && !isOutside(s, 2)) add(path, s);
        fill.setColor(style.building);
        canvas.drawPath(path, fill);
        if (zoom >= 15) stroke(canvas, path, style.buildingEdge, 0.5f, false);
    }

    private void roads(Canvas canvas, List<VectorTile.Shape> shapes) {
        for (int pass = 0; pass < 3; pass++) { // tunnels, ground, bridges
            Map<String, Path> lines = new HashMap<>();
            Map<String, Path> squares = new HashMap<>();
            for (VectorTile.Shape s : shapes) {
                if ((s.tunnel ? 0 : s.bridge ? 2 : 1) != pass || isOutside(s, 60)) continue;
                String kind = s.kind;
                if (kind.equals("path")) kind = pathKind(s.subclass);
                if (kind == null) continue;
                if (kind.equals("transit")) kind = "rail";
                add(path(s.type == VectorTile.POLYGON ? squares : lines, kind), s);
            }
            for (Path p : squares.values()) { // pedestrian squares, piers
                fill.setColor(style.road("minor"));
                canvas.drawPath(p, fill);
                stroke(canvas, p, style.casing, 0.4f, false);
            }
            float thin = VectorStyle.width("path", zoom);
            boolean tunnels = pass == 0;
            for (String kind : VectorStyle.ROADS) {
                float w = VectorStyle.width(kind, zoom);
                if (w < 0.8f) continue; // too thin for an edge
                float edge = w + 2 * Math.max(0.4f, w * 0.07f);
                if (tunnels) stroke(canvas, lines.get(kind), style.casing, edge, false, 3, 2);
                else stroke(canvas, lines.get(kind), style.casing, edge, pass == 1);
            }
            for (String kind : VectorStyle.ROADS) {
                int colour = style.road(kind);
                float w = VectorStyle.width(kind, zoom);
                if (w < 0.8f && colour == style.road("minor")) colour = style.casing; // white on white
                stroke(canvas, lines.get(kind), tunnels ? colour & 0x80FFFFFF : colour, w, true);
            }
            stroke(canvas, lines.get("track"), style.track, thin * 1.1f, false, 6, 2);
            stroke(canvas, lines.get("path"), style.path, thin, false, 3, 1.8f);
            stroke(canvas, lines.get("footway"), style.path & 0x99FFFFFF, thin * 0.8f, false, 2.5f, 1.8f);
            stroke(canvas, lines.get("steps"), style.path, thin * 2.2f, false, 0.8f, 0.8f);
            stroke(canvas, lines.get("cycleway"), style.cycle, thin, false, 4, 1.5f);
            float rail = VectorStyle.width("rail", zoom);
            if (!tunnels) {
                stroke(canvas, lines.get("rail"), style.rail, rail, false);
                if (zoom >= 14) stroke(canvas, lines.get("rail"), style.rail, rail * 3, false, 0.8f, 7);
            }
            stroke(canvas, lines.get("ferry"), style.waterText, 0.8f, false, 5, 4);
            stroke(canvas, lines.get("aerialway"), style.rail, 1f, false, 8, 2);
            stroke(canvas, lines.get("pier"), style.road("minor"), VectorStyle.width("service", zoom), false);
        }
    }

    /** Trails always; pavements and platforms, which run along every street, only from close by. Null: not drawn. */
    private String pathKind(String subclass) {
        switch (subclass) {
            case "cycleway": return zoom >= 14 ? "cycleway" : null;
            case "footway": return zoom >= 16 ? "footway" : null;
            case "steps": return zoom >= 16 ? "steps" : null;
            case "platform": case "corridor": return zoom >= 18 ? "footway" : null;
            case "pedestrian": return "minor";
            default: return "path";
        }
    }

    private void boundaries(Canvas canvas, List<VectorTile.Shape> shapes) {
        Path countries = new Path(), regions = new Path();
        for (VectorTile.Shape s : shapes) {
            if (s.maritime || s.type != VectorTile.LINE || isOutside(s, 8)) continue;
            if (s.adminLevel <= 2) add(countries, s);
            else if (s.adminLevel <= 4) add(regions, s);
        }
        stroke(canvas, regions, style.boundary & 0x99FFFFFF, 1, false, 5, 3);
        stroke(canvas, countries, style.boundary, 1.8f, false, 8, 2, 2, 2);
    }
}
