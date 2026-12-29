package nisargpatel.deadreckoning.vector;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * One map tile as shapes and names (Mapbox Vector Tile format, OpenMapTiles layers).
 * Plain Java, so it can be tested without Android.
 */
public final class VectorTile {

    public static final int POINT = 1, LINE = 2, POLYGON = 3;

    public static final class Shape {
        int type;
        String kind = "";
        String subclass = "";
        boolean tunnel, bridge, maritime;
        int adminLevel;
        /** x, y, x, y... in tile units. */
        short[] points = new short[0];
        /** Index in {@link #points} where each line or ring starts. */
        int[] starts = new int[0];
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;

        public String getKind() {
            return kind;
        }
    }

    /** A name on the map. Its place is a fraction of the world's width, from the north-west corner. */
    public static final class Label {
        public final String text;
        public final String layer, kind;
        public final int rank;
        public double x, y;
        /** Of the street, 0 for places. */
        public float angle;
        /** Of the street or river, same unit as x. */
        public double length;
        float width = -1; // measured by the overlay

        Label(String text, String layer, String kind, int rank) {
            this.text = text;
            this.layer = layer;
            this.kind = kind;
            this.rank = rank;
        }
    }

    private static final Set<String> SHAPES = new HashSet<>(Arrays.asList("landcover", "landuse", "park", "water",
            "waterway", "aeroway", "building", "transportation", "boundary"));
    private static final Set<String> NAMES = new HashSet<>(Arrays.asList("place", "water_name", "mountain_peak",
            "aerodrome_label", "transportation_name", "poi", "housenumber", "waterway"));

    int extent = 4096;
    private final Map<String, List<Shape>> shapes = new HashMap<>();
    final List<Label> labels = new ArrayList<>();
    private boolean known;

    private VectorTile() {}

    public List<Shape> shapes(String layer) {
        List<Shape> s = shapes.get(layer);
        return s == null ? Collections.emptyList() : s;
    }

    public List<Label> getLabels() {
        return labels;
    }

    /** Whether it uses the OpenMapTiles names, which the map style relies on. */
    public boolean isKnownSchema() {
        return known;
    }

    /** @param language of the names, such as "fr"; the local name is used when there is none. */
    public static VectorTile decode(byte[] data, int zoom, int x, int y, String language) throws IOException {
        try {
            VectorTile tile = new VectorTile();
            Pbf in = new Pbf(unzip(data));
            while (in.more()) {
                int field = in.tag();
                if (field == 3) tile.layer(in.message(), zoom, x, y, language);
                else in.skip();
            }
            return tile;
        } catch (RuntimeException e) {
            throw new IOException("Damaged vector tile", e);
        }
    }

    private static byte[] unzip(byte[] data) throws IOException {
        if (data.length < 2 || data[0] != 0x1f || (data[1] & 0xff) != 0x8b) return data;
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(data.length * 3);
            byte[] buffer = new byte[16 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    private void layer(Pbf in, int zoom, int x, int y, String language) {
        String name = "";
        int size = 4096;
        List<String> keys = new ArrayList<>();
        List<String> values = new ArrayList<>();
        List<Pbf> features = new ArrayList<>();
        while (in.more()) {
            switch (in.tag()) {
                case 1: name = in.string(); break;
                case 2: features.add(in.message()); break;
                case 3: keys.add(in.string()); break;
                case 4: values.add(value(in.message())); break;
                case 5: size = (int) in.varint(); break;
                default: in.skip();
            }
        }
        boolean shaped = SHAPES.contains(name), named = NAMES.contains(name);
        if (!shaped && !named) return;
        known = true;
        extent = size;
        List<Shape> list = new ArrayList<>(shaped ? features.size() : 0);
        String[] wanted = {"name:" + language, "name:latin", "name"};
        for (Pbf f : features) {
            Shape s = new Shape();
            String[] names = new String[3];
            int rank = 0;
            String ele = null;
            Pbf geometry = null;
            while (f.more()) {
                int field = f.tag();
                if (field == 2) {
                    Pbf tags = f.message();
                    while (tags.more()) {
                        String key = keys.get((int) tags.varint());
                        String value = values.get((int) tags.varint());
                        switch (key) {
                            case "class": s.kind = value; break;
                            case "subclass": s.subclass = value; break;
                            case "brunnel":
                                s.tunnel = value.equals("tunnel");
                                s.bridge = value.equals("bridge");
                                break;
                            case "maritime": s.maritime = value.equals("1"); break;
                            case "admin_level": s.adminLevel = number(value); break;
                            case "rank": rank = number(value); break;
                            case "ele": ele = value; break;
                            case "housenumber": names[2] = value; break;
                            default:
                                for (int i = 0; named && i < 3; i++) if (key.equals(wanted[i])) names[i] = value;
                        }
                    }
                } else if (field == 3) {
                    s.type = (int) f.varint();
                } else if (field == 4) {
                    geometry = f.message();
                } else {
                    f.skip();
                }
            }
            if (geometry == null) continue;
            geometry(geometry, s);
            if (s.starts.length == 0) continue;
            if (shaped) list.add(s);
            String text = names[0] != null ? names[0] : names[1] != null ? names[1] : names[2];
            if (!named || text == null || text.isEmpty()) continue;
            if (name.equals("mountain_peak")) text = "▲ " + text + (ele == null ? "" : " " + number(ele) + " m");
            Label label = new Label(text, name, s.kind, rank);
            place(label, s);
            double world = 1.0 / (1 << zoom);
            label.x = (x + label.x / extent) * world;
            label.y = (y + label.y / extent) * world;
            label.length = label.length / extent * world;
            labels.add(label);
        }
        if (shaped) shapes.put(name, list);
    }

    /** Points: where they are. Streets and rivers: the middle of the longest piece, and its direction. */
    private static void place(Label label, Shape s) {
        if (s.type != LINE) {
            label.x = s.type == POINT ? s.points[0] : (s.minX + s.maxX) / 2.0;
            label.y = s.type == POINT ? s.points[1] : (s.minY + s.maxY) / 2.0;
            return;
        }
        int from = 0, to = 0;
        for (int i = 0; i < s.starts.length; i++) {
            int a = s.starts[i], b = i + 1 < s.starts.length ? s.starts[i + 1] : s.points.length;
            double length = 0;
            for (int p = a; p + 3 < b; p += 2) length += distance(s, p, p + 2);
            if (length > label.length) {
                label.length = length;
                from = a;
                to = b;
            }
        }
        double left = label.length / 2;
        for (int p = from; p + 3 < to; p += 2) {
            double step = distance(s, p, p + 2);
            if (left > step) {
                left -= step;
                continue;
            }
            double t = step == 0 ? 0 : left / step;
            double dx = s.points[p + 2] - s.points[p], dy = s.points[p + 3] - s.points[p + 1];
            label.x = s.points[p] + t * dx;
            label.y = s.points[p + 1] + t * dy;
            label.angle = (float) Math.toDegrees(Math.atan2(dy, dx));
            return;
        }
    }

    private static double distance(Shape s, int a, int b) {
        return Math.hypot(s.points[b] - s.points[a], s.points[b + 1] - s.points[a + 1]);
    }

    private static void geometry(Pbf in, Shape s) {
        short[] points = new short[Math.max(2, in.left())]; // a coordinate takes at least one byte
        int[] starts = new int[4];
        int n = 0, parts = 0, x = 0, y = 0;
        while (in.more()) {
            int command = (int) in.varint();
            int count = command >>> 3;
            if ((command & 7) == 7) continue; // rings are closed when drawn
            boolean move = (command & 7) == 1;
            for (int i = 0; i < count; i++) {
                x += in.signed();
                y += in.signed();
                if (move) {
                    if (parts == starts.length) starts = Arrays.copyOf(starts, parts * 2);
                    starts[parts++] = n;
                }
                if (n + 2 > points.length) points = Arrays.copyOf(points, points.length * 2);
                points[n++] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, x));
                points[n++] = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, y));
                s.minX = Math.min(s.minX, x);
                s.minY = Math.min(s.minY, y);
                s.maxX = Math.max(s.maxX, x);
                s.maxY = Math.max(s.maxY, y);
            }
        }
        s.points = Arrays.copyOf(points, n);
        s.starts = Arrays.copyOf(starts, parts);
    }

    private static int number(String value) {
        try {
            return (int) Math.round(Double.parseDouble(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String value(Pbf in) {
        String value = "";
        while (in.more()) {
            switch (in.tag()) {
                case 1: value = in.string(); break;
                case 2: value = String.valueOf(Float.intBitsToFloat((int) in.fixed(4))); break;
                case 3: value = String.valueOf(Double.longBitsToDouble(in.fixed(8))); break;
                case 6: value = String.valueOf(in.signed()); break;
                case 4: case 5: case 7: value = String.valueOf(in.varint()); break;
                default: in.skip();
            }
        }
        return value;
    }

    /** Just enough of the protocol buffer format. */
    private static final class Pbf {
        private final byte[] data;
        private final int end;
        private int at, wire;

        Pbf(byte[] data) {
            this(data, 0, data.length);
        }

        private Pbf(byte[] data, int from, int to) {
            if (to > data.length || to < from) throw new IllegalArgumentException("Truncated");
            this.data = data;
            at = from;
            end = to;
        }

        boolean more() {
            return at < end;
        }

        int left() {
            return end - at;
        }

        int tag() {
            int key = (int) varint();
            wire = key & 7;
            return key >>> 3;
        }

        long varint() {
            long value = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                byte b = data[at++];
                value |= (long) (b & 0x7f) << shift;
                if (b >= 0) return value;
            }
            throw new IllegalArgumentException("Bad number");
        }

        int signed() {
            long v = varint();
            return (int) ((v >>> 1) ^ -(v & 1));
        }

        long fixed(int bytes) {
            long value = 0;
            for (int i = 0; i < bytes; i++) value |= (data[at++] & 0xffL) << (8 * i);
            return value;
        }

        Pbf message() {
            int size = (int) varint();
            Pbf part = new Pbf(data, at, at + size);
            at += size;
            return part;
        }

        String string() {
            Pbf part = message();
            return new String(data, part.at, part.end - part.at, StandardCharsets.UTF_8);
        }

        void skip() {
            if (wire == 0) varint();
            else if (wire == 1) at += 8;
            else if (wire == 2) message();
            else if (wire == 5) at += 4;
            else throw new IllegalArgumentException("Unknown field");
        }
    }
}
