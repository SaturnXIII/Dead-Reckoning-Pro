package nisargpatel.deadreckoning.vector;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.util.LruCache;

import org.osmdroid.tileprovider.ExpirableBitmapDrawable;
import org.osmdroid.tileprovider.MapTileProviderArray;
import org.osmdroid.tileprovider.MapTileProviderBase;
import org.osmdroid.tileprovider.modules.MapTileModuleProviderBase;
import org.osmdroid.tileprovider.tilesource.ITileSource;
import org.osmdroid.tileprovider.tilesource.XYTileSource;
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver;
import org.osmdroid.util.MapTileIndex;
import org.osmdroid.views.MapView;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** An MBTiles file with vector tiles: drawn on the phone, so it is sharp at every zoom. */
public final class VectorMap {

    private static final int MAX_ZOOM = 23;
    private static final String TAG = "VectorMap";

    final VectorStyle style;
    private final SQLiteDatabase db;
    private final String name, language;
    private final int minZoom, maxZoom;
    private final VectorRenderer renderer;
    private final LruCache<Long, VectorTile> tiles = new LruCache<>(4); // a town takes several megabytes
    private final LruCache<Long, List<VectorTile.Label>> labels = new LruCache<>(80);
    private final Set<Long> loading = new HashSet<>();
    private final ExecutorService loader = Executors.newSingleThreadExecutor();

    public VectorMap(File file, boolean dark, String language) throws IOException {
        this.language = language;
        name = file.getName();
        style = new VectorStyle(dark);
        renderer = new VectorRenderer(style);
        try {
            db = SQLiteDatabase.openDatabase(file.getPath(), null,
                    SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
            try (Cursor c = db.rawQuery("SELECT min(zoom_level), max(zoom_level) FROM tiles", null)) {
                c.moveToFirst();
                minZoom = c.getInt(0);
                maxZoom = c.getInt(1);
            }
        } catch (RuntimeException e) {
            throw new IOException("Not an MBTiles file", e);
        }
    }

    int sourceZoom(double zoom) {
        return Math.max(minZoom, Math.min(maxZoom, (int) Math.floor(zoom)));
    }

    /** Null where the file has no map. Decoding one tile at a time keeps the memory low. */
    private synchronized VectorTile tile(int zoom, int x, int y) {
        long key = MapTileIndex.getTileIndex(zoom, x, y);
        VectorTile tile = tiles.get(key);
        if (tile != null) {
            if (labels.get(key) == null) labels.put(key, tile.labels);
            return tile;
        }
        byte[] data = null;
        if (db.isOpen()) {
            try (Cursor c = db.rawQuery("SELECT tile_data FROM tiles WHERE zoom_level = " + zoom
                    + " AND tile_column = " + x + " AND tile_row = " + ((1 << zoom) - 1 - y), null)) {
                if (c.moveToFirst()) data = c.getBlob(0);
            }
        }
        if (data != null) {
            try {
                tile = VectorTile.decode(data, zoom, x, y, language);
                tiles.put(key, tile);
            } catch (IOException e) {
                Log.w(TAG, "Tile " + zoom + "/" + x + "/" + y, e);
            }
        }
        labels.put(key, tile == null ? Collections.emptyList() : tile.labels);
        return tile;
    }

    /** Names of a source tile, or null while it is read; then onLoaded is called in the background. */
    List<VectorTile.Label> labels(int zoom, int x, int y, Runnable onLoaded) {
        long key = MapTileIndex.getTileIndex(zoom, x, y);
        List<VectorTile.Label> known = labels.get(key);
        if (known != null || loader.isShutdown()) return known;
        synchronized (loading) {
            if (!loading.add(key)) return null;
        }
        loader.execute(() -> {
            try {
                tile(zoom, x, y);
            } catch (RuntimeException e) {
                Log.w(TAG, "Names unreadable", e); // the map was closed meanwhile
            }
            synchronized (loading) {
                loading.remove(key);
            }
            onLoaded.run();
        });
        return null;
    }

    public Bitmap draw(int zoom, int x, int y) {
        int levels = Math.max(0, zoom - maxZoom);
        VectorTile tile = tile(zoom - levels, x >> levels, y >> levels);
        if (tile == null) return null;
        int mask = (1 << levels) - 1;
        return renderer.draw(tile, zoom, levels, x & mask, y & mask);
    }

    MapTileProviderBase provider(MapView map) {
        ITileSource source = new XYTileSource(name, minZoom, MAX_ZOOM, 256, "", new String[]{""});
        MapTileProviderBase provider = new MapTileProviderArray(source,
                new SimpleRegisterReceiver(map.getContext().getApplicationContext()),
                new MapTileModuleProviderBase[]{new Module()});
        provider.getTileRequestCompleteHandlers().add(map.getTileRequestCompleteHandler());
        return provider;
    }

    void close() {
        loader.shutdownNow();
        synchronized (this) {
            db.close();
        }
    }

    private final class Module extends MapTileModuleProviderBase {
        Module() {
            super(2, 40);
        }

        @Override
        protected String getName() {
            return TAG;
        }

        @Override
        protected String getThreadGroupName() {
            return TAG;
        }

        @Override
        public TileLoader getTileLoader() {
            return new TileLoader() {
                @Override
                public Drawable loadTile(long tile) {
                    try {
                        Bitmap b = draw(MapTileIndex.getZoom(tile), MapTileIndex.getX(tile), MapTileIndex.getY(tile));
                        return b == null ? null : new ExpirableBitmapDrawable(b);
                    } catch (RuntimeException e) {
                        Log.w(TAG, "Tile not drawn", e); // the map was closed meanwhile
                        return null;
                    }
                }
            };
        }

        @Override
        public boolean getUsesDataConnection() {
            return false;
        }

        @Override
        public int getMinimumZoomLevel() {
            return minZoom;
        }

        @Override
        public int getMaximumZoomLevel() {
            return MAX_ZOOM;
        }

        @Override
        public void setTileSource(ITileSource source) {}
    }
}
