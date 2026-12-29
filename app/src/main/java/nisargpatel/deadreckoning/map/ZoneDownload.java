package nisargpatel.deadreckoning.map;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.osmdroid.config.Configuration;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.MapTileIndex;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.layer.LayerStore;
import nisargpatel.deadreckoning.layer.MapLayer;

/** Saves an area of an online map as an MBTiles file, which then is an offline layer. */
public class ZoneDownload {

    /** TOO_HEAVY: more than the map service allows in one download. */
    public enum State {RUNNING, FAILED, EMPTY, TOO_HEAVY, DONE, CANCELLED}

    /** Called on the main thread. */
    public interface Listener {
        void onDownloadChanged(ZoneDownload download);
    }

    /** About 15 minutes; it also keeps one user from loading the public server too much. */
    static final int MAX_TILES = 10_000;
    /** Set by https://openfreemap.org/tos/ for each download, with at most 4 connections. */
    static final int WORLD_MAX_TILES = 3_000;
    public static final long WORLD_MAX_BYTES = 50_000_000;
    private static final int MIN_ZOOM = 6;
    private static final int CONNECTIONS = 4;
    private static final int TRIES = 4;
    private static final String TAG = "ZoneDownload";
    private static final String PART = ".part";

    /** At most one at a time; it outlives a screen that is rebuilt. */
    private static ZoneDownload current;

    private final Context context;
    private final MapSources.Online map;
    private final BoundingBox area;
    private final int maxZoom;
    private final File file;
    private final int total;
    private final Handler main = new Handler(Looper.getMainLooper());
    protected long retryWait = 2000;

    private volatile State state = State.RUNNING;
    private volatile int done;
    private volatile long bytes;
    private volatile long lastReport;
    private Listener listener;

    public ZoneDownload(Context context, MapSources.Online map, BoundingBox area, int maxZoom) {
        this.context = context.getApplicationContext();
        this.map = map;
        this.area = area;
        this.maxZoom = maxZoom;
        total = count(area, maxZoom);
        file = new File(new LayerStore(context).folder(), UUID.randomUUID() + ".mbtiles" + PART);
    }

    // ---- size of an area -------------------------------------------------------------------

    static int column(double lon, int zoom) {
        int n = 1 << zoom;
        return Math.max(0, Math.min(n - 1, (int) Math.floor((lon + 180) / 360 * n)));
    }

    /** Counted from the north. */
    static int row(double lat, int zoom) {
        int n = 1 << zoom;
        double rad = Math.toRadians(Math.max(-85.05, Math.min(85.05, lat)));
        double y = (1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2;
        return Math.max(0, Math.min(n - 1, (int) Math.floor(y * n)));
    }

    public static int maxTiles(MapSources.Online map) {
        return map.vector ? WORLD_MAX_TILES : MAX_TILES;
    }

    private static long count(BoundingBox a, int from, int to) {
        long tiles = 0;
        for (int z = from; z <= to; z++) {
            tiles += (long) (column(a.getLonEast(), z) - column(a.getLonWest(), z) + 1)
                    * (row(a.getLatSouth(), z) - row(a.getLatNorth(), z) + 1);
        }
        return tiles;
    }

    public static int count(BoundingBox area, int maxZoom) {
        if (area.getLonWest() > area.getLonEast()) return Integer.MAX_VALUE; // across the date line
        return (int) Math.min(Integer.MAX_VALUE, count(area, MIN_ZOOM, maxZoom));
    }

    /**
     * From tiles measured in towns, countryside and mountains. Shapes vary a lot: a town is up to 50 times
     * heavier than fields, so for those this is the lowest or the highest size to expect.
     */
    public static long estimateBytes(MapSources.Online map, BoundingBox area, int maxZoom, boolean town) {
        long sum = 0;
        for (int z = MIN_ZOOM; z <= maxZoom; z++) {
            int kb;
            if (map.vector) kb = z < 12 ? 150 : town ? 300 : z < 14 ? 20 : 6;
            else if (!map.canDarken) kb = z < 16 ? 17 : z < 18 ? 14 : 11; // photos
            else kb = z < 16 ? 62 : z == 16 ? 38 : z == 17 ? 18 : z == 18 ? 9 : 7;
            sum += count(area, z, z) * kb * 1024;
        }
        return map.vector ? Math.min(sum, WORLD_MAX_BYTES) : sum;
    }

    // ---- control ---------------------------------------------------------------------------

    public static ZoneDownload getCurrent() {
        return current;
    }

    /** Starts, or goes on after a failure: tiles already stored are kept. */
    public void start() {
        current = this;
        state = State.RUNNING;
        new Thread(this::run, TAG).start();
        report();
    }

    public void cancel() {
        boolean idle = state != State.RUNNING;
        state = State.CANCELLED;
        if (current == this) current = null;
        if (idle) SQLiteDatabase.deleteDatabase(file); // otherwise the running thread does it
    }

    /** Removes what a download left when the app was killed. */
    public static void cleanUp(Context context) {
        if (current != null) return;
        File[] files = new LayerStore(context).folder().listFiles();
        if (files == null) return;
        for (File f : files) if (f.getName().endsWith(PART)) SQLiteDatabase.deleteDatabase(f);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public State getState() {
        return state;
    }

    public BoundingBox getArea() {
        return area;
    }

    public int getPercent() {
        return total == 0 ? 0 : (int) (100L * done / total);
    }

    public long getBytes() {
        return bytes;
    }

    private void report() {
        lastReport = System.currentTimeMillis();
        main.post(() -> {
            if (listener != null) listener.onDownloadChanged(this);
        });
    }

    // ---- work ------------------------------------------------------------------------------

    private void run() {
        State end;
        try {
            end = store();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Interrupted", e);
            end = State.FAILED;
        }
        State result = end;
        main.post(() -> finish(result));
    }

    private void finish(State result) {
        if (state == State.CANCELLED) {
            SQLiteDatabase.deleteDatabase(file);
            return;
        }
        if (result == State.DONE) {
            String name = file.getName().substring(0, file.getName().length() - PART.length());
            if (file.renameTo(new File(file.getParentFile(), name))) {
                LayerStore layers = new LayerStore(context);
                MapLayer layer = new MapLayer(MapLayer.Type.OFFLINE,
                        context.getString(R.string.zone_layer_name, map.name), name);
                layers.add(layer);
                layers.setFocus(layer.id);
            } else {
                result = State.FAILED;
            }
        }
        state = result;
        if (result == State.EMPTY || result == State.TOO_HEAVY) SQLiteDatabase.deleteDatabase(file);
        if (result != State.FAILED && current == this) current = null;
        report();
    }

    private State store() throws IOException {
        File folder = file.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create " + folder);
        ExecutorService pool = Executors.newFixedThreadPool(CONNECTIONS);
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            prepare(db);
            Set<Long> known = new HashSet<>();
            try (Cursor c = db.rawQuery("SELECT zoom_level, tile_column, tile_row FROM tiles", null)) {
                while (c.moveToNext()) {
                    int z = c.getInt(0);
                    known.add(MapTileIndex.getTileIndex(z, c.getInt(1), (1 << z) - 1 - c.getInt(2)));
                }
            }
            done = known.size();
            CompletionService<Object[]> tiles = new ExecutorCompletionService<>(pool);
            List<Long> wanted = new ArrayList<>();
            for (int z = MIN_ZOOM; z <= maxZoom; z++) {
                int first = wanted.size();
                for (int x = column(area.getLonWest(), z); x <= column(area.getLonEast(), z); x++) {
                    for (int y = row(area.getLatNorth(), z); y <= row(area.getLatSouth(), z); y++) {
                        long tile = MapTileIndex.getTileIndex(z, x, y);
                        if (!known.contains(tile)) wanted.add(tile);
                    }
                }
                // In a random order, the first tiles tell how heavy the others are.
                Collections.shuffle(wanted.subList(first, wanted.size()), new Random(z));
            }
            for (long tile : wanted) tiles.submit(() -> new Object[]{tile, load(tile)});
            if (!write(db, tiles, wanted.size())) return State.TOO_HEAVY;
            if (state == State.CANCELLED) return State.CANCELLED;
            // The overviews exist for the whole world: only the wanted detail tells.
            try (Cursor c = db.rawQuery("SELECT 1 FROM tiles WHERE zoom_level = " + maxZoom + " LIMIT 1", null)) {
                return c.moveToFirst() ? State.DONE : State.EMPTY;
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private void prepare(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS tiles"
                + " (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)");
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS tile_index ON tiles (zoom_level, tile_column, tile_row)");
        db.execSQL("CREATE TABLE IF NOT EXISTS metadata (name TEXT PRIMARY KEY, value TEXT)");
        String[][] metadata = {{"name", map.name}, {"attribution", map.attribution}, {MapSources.SOURCE, map.key},
                {"format", map.vector ? "pbf" : map.canDarken ? "png" : "jpg"},
                {"bounds", String.format(Locale.ROOT, "%.6f,%.6f,%.6f,%.6f",
                        area.getLonWest(), area.getLatSouth(), area.getLonEast(), area.getLatNorth())},
                {"minzoom", String.valueOf(MIN_ZOOM)}, {"maxzoom", String.valueOf(maxZoom)}};
        for (String[] m : metadata) db.execSQL("INSERT OR REPLACE INTO metadata VALUES (?, ?)", m);
    }

    /** All writing happens on this thread, many tiles at a time. False: this area is too heavy. */
    private boolean write(SQLiteDatabase db, CompletionService<Object[]> tiles, int waiting) throws IOException {
        db.beginTransaction();
        try {
            for (int i = 1; i <= waiting && state == State.RUNNING; i++) {
                Object[] result = tiles.take().get();
                byte[] data = (byte[]) result[1];
                if (data != null) {
                    long tile = (long) result[0];
                    int z = MapTileIndex.getZoom(tile);
                    ContentValues v = new ContentValues();
                    v.put("zoom_level", z);
                    v.put("tile_column", MapTileIndex.getX(tile));
                    v.put("tile_row", (1 << z) - 1 - MapTileIndex.getY(tile)); // counted from the south
                    v.put("tile_data", data);
                    db.insertOrThrow("tiles", null, v);
                    bytes += data.length;
                }
                done++;
                if (map.vector) {
                    // Known for sure at the end, guessed early to spare the network.
                    boolean measured = i > waiting / 10 + 40;
                    double expected = measured ? (double) bytes * total / done : bytes;
                    if (bytes > WORLD_MAX_BYTES || expected > WORLD_MAX_BYTES * 1.3) return false;
                }
                if (i % 100 == 0) {
                    db.setTransactionSuccessful();
                    db.endTransaction();
                    db.beginTransaction();
                }
                if (System.currentTimeMillis() - lastReport > 300) report();
            }
            return true;
        } catch (ExecutionException e) {
            throw new IOException(e.getCause());
        } catch (InterruptedException e) {
            throw new IOException(e);
        } finally {
            db.setTransactionSuccessful(); // what was received stays, for the next try
            db.endTransaction();
        }
    }

    /** Null when the map does not cover this place. */
    private byte[] load(long tile) throws IOException, InterruptedException {
        String url = map.source.getTileURLString(tile);
        for (int attempt = 1; ; attempt++) {
            if (state != State.RUNNING) throw new IOException("Stopped");
            try {
                return fetch(url);
            } catch (IOException e) {
                if (attempt == TRIES) throw e;
                Thread.sleep(retryWait * attempt);
            }
        }
    }

    protected byte[] fetch(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(15_000);
        c.setRequestProperty("User-Agent", Configuration.getInstance().getUserAgentValue());
        // Stored as received: that is how vector MBTiles files are.
        if (map.vector) c.setRequestProperty("Accept-Encoding", "gzip");
        int code = c.getResponseCode();
        if (code == HttpURLConnection.HTTP_NOT_FOUND) return null;
        String type = c.getContentType();
        // A Wi-Fi login page also answers 200.
        if (code != HttpURLConnection.HTTP_OK || type == null
                || !type.startsWith(map.vector ? "application/" : "image/")) {
            c.disconnect();
            throw new IOException("Answer " + code + " " + type);
        }
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }
}
