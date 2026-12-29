package nisargpatel.deadreckoning.map;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import org.osmdroid.tileprovider.IRegisterReceiver;
import org.osmdroid.tileprovider.MapTileProviderArray;
import org.osmdroid.tileprovider.MapTileProviderBase;
import org.osmdroid.tileprovider.modules.IArchiveFile;
import org.osmdroid.tileprovider.modules.MBTilesFileArchive;
import org.osmdroid.tileprovider.modules.MapTileApproximater;
import org.osmdroid.tileprovider.modules.MapTileFileArchiveProvider;
import org.osmdroid.tileprovider.modules.MapTileModuleProviderBase;
import org.osmdroid.tileprovider.tilesource.ITileSource;
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.tileprovider.tilesource.XYTileSource;
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.MapTileIndex;

import nisargpatel.deadreckoning.vector.VectorTile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;

/** Online maps, and MBTiles files imported by the user. */
public final class MapSources {

    public static final class Online {
        public final String key, name, attribution;
        public final OnlineTileSourceBase source;
        /** Photos look wrong with inverted colours. */
        public final boolean canDarken;
        /** Whether an area may be saved: the OpenStreetMap and OpenTopoMap servers do not want that. */
        public final boolean downloadable;
        /** Shapes instead of pictures: drawn by the app, only once saved. */
        public final boolean vector;

        Online(String key, String name, String attribution, OnlineTileSourceBase source, boolean canDarken,
               boolean downloadable, boolean vector) {
            this.key = key;
            this.name = name;
            this.attribution = attribution;
            this.source = source;
            this.canDarken = canDarken;
            this.downloadable = downloadable;
            this.vector = vector;
        }
    }

    public static final List<Online> ONLINE = Arrays.asList(
            new Online("osm", "OpenStreetMap", "© OpenStreetMap contributors", TileSourceFactory.MAPNIK, true, false, false),
            new Online("topo", "OpenTopoMap", "© OpenStreetMap contributors, SRTM | © OpenTopoMap (CC-BY-SA)",
                    TileSourceFactory.OpenTopo, true, false, false),
            new Online("ign", "Plan IGN (France)", "© IGN / Géoplateforme",
                    ign("ign-plan", "GEOGRAPHICALGRIDSYSTEMS.PLANIGNV2", "image/png"), true, true, false),
            new Online("ign-photo", "Photos aériennes IGN (France)", "© IGN / Géoplateforme",
                    ign("ign-photo", "ORTHOIMAGERY.ORTHOPHOTOS", "image/jpeg"), false, true, false));

    /**
     * The whole world from OpenStreetMap data. OpenFreeMap allows apps to save areas, within the limits
     * kept by {@link ZoneDownload}: https://openfreemap.org/tos/
     */
    public static final Online WORLD = new Online("world", "OpenStreetMap",
            "OpenFreeMap © OpenMapTiles Data from OpenStreetMap",
            new OnlineTileSourceBase("world", 0, 14, 256, "", new String[]{"https://tiles.openfreemap.org"}) {
                @Override
                public String getTileURLString(long tile) {
                    return getBaseUrl() + "/planet/latest/" + MapTileIndex.getZoom(tile) + "/"
                            + MapTileIndex.getX(tile) + "/" + MapTileIndex.getY(tile) + ".pbf";
                }
            }, false, true, true);

    /** Metadata of a saved area: the key of the online map it comes from. */
    static final String SOURCE = "source_key";

    private MapSources() {}

    public static Online online(String key) {
        for (Online o : ONLINE) if (o.key.equals(key)) return o;
        if (WORLD.key.equals(key)) return WORLD;
        return ONLINE.get(0);
    }

    private static OnlineTileSourceBase ign(String name, String layer, String format) {
        return new OnlineTileSourceBase(name, 0, 19, 256, "", new String[]{"https://data.geopf.fr/wmts"}) {
            @Override
            public String getTileURLString(long tile) {
                return getBaseUrl() + "?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&STYLE=normal&TILEMATRIXSET=PM"
                        + "&LAYER=" + layer + "&FORMAT=" + format
                        + "&TILEMATRIX=" + MapTileIndex.getZoom(tile)
                        + "&TILEROW=" + MapTileIndex.getY(tile)
                        + "&TILECOL=" + MapTileIndex.getX(tile);
            }
        };
    }

    /** Tiles of an MBTiles file; between and beyond its zoom levels they are enlarged. */
    public static MapTileProviderBase offline(Context context, File file) throws IOException {
        int min = 0, max = 22;
        try (SQLiteDatabase db = open(file);
             Cursor c = db.rawQuery("SELECT min(zoom_level), max(zoom_level) FROM tiles", null)) {
            if (c.moveToFirst()) {
                min = c.getInt(0);
                max = c.getInt(1);
            }
            ITileSource source = new XYTileSource(file.getName(), min, max, 256, ".png", new String[]{""});
            IRegisterReceiver receiver = new SimpleRegisterReceiver(context.getApplicationContext());
            MapTileFileArchiveProvider tiles = new MapTileFileArchiveProvider(receiver, source,
                    new IArchiveFile[]{MBTilesFileArchive.getDatabaseFileArchive(file)});
            MapTileApproximater enlarged = new MapTileApproximater();
            enlarged.addProvider(tiles);
            return new MapTileProviderArray(source, receiver, new MapTileModuleProviderBase[]{tiles, enlarged});
        } catch (RuntimeException e) {
            throw new IOException("Not an MBTiles file", e);
        }
    }

    /** Whether a file holds shapes, see {@link nisargpatel.deadreckoning.vector.VectorMap}. */
    public static boolean isVector(File file) {
        String format = metadata(file, "format");
        if (format != null) return format.equals("pbf");
        try (SQLiteDatabase db = open(file);
             Cursor c = db.rawQuery("SELECT tile_data FROM tiles LIMIT 1", null)) {
            byte[] tile = c.moveToFirst() ? c.getBlob(0) : new byte[0];
            return tile.length > 2 && tile[0] == 0x1f && (tile[1] & 0xff) == 0x8b; // gzip: never a picture
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The credits a file carries, or an empty text. */
    public static String attribution(File file) {
        String html = metadata(file, "attribution");
        return html == null ? "" : androidx.core.text.HtmlCompat.fromHtml(html, 0).toString().trim();
    }

    /** Whether a file was saved from an online map that can be darkened. */
    public static boolean canDarken(File file) {
        String key = metadata(file, SOURCE);
        return key != null && online(key).canDarken;
    }

    /** Whether a file was saved with {@link ZoneDownload}, so that it has exact bounds. */
    public static boolean isSavedArea(File file) {
        return metadata(file, SOURCE) != null;
    }

    private static String metadata(File file, String name) {
        try (SQLiteDatabase db = open(file);
             Cursor c = db.rawQuery("SELECT value FROM metadata WHERE name = ?", new String[]{name})) {
            return c.moveToFirst() ? c.getString(0) : null;
        } catch (RuntimeException e) {
            return null; // the table is optional
        }
    }

    /** The area the file says it covers, or null. */
    public static BoundingBox bounds(File file) {
        try (SQLiteDatabase db = open(file);
             Cursor c = db.rawQuery("SELECT value FROM metadata WHERE name = 'bounds'", null)) {
            if (!c.moveToFirst()) return null;
            String[] v = c.getString(0).split(",");
            return new BoundingBox(Double.parseDouble(v[3]), Double.parseDouble(v[2]),
                    Double.parseDouble(v[1]), Double.parseDouble(v[0]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static SQLiteDatabase open(File file) {
        return SQLiteDatabase.openDatabase(file.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }

    public static void copy(Context context, Uri from, File to) throws IOException {
        File folder = to.getParentFile();
        if (folder != null && !folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create " + folder);
        File tmp = new File(to.getPath() + ".tmp");
        try (InputStream in = context.getContentResolver().openInputStream(from);
             OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) throw new IOException("Cannot open the file");
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        } catch (IOException | RuntimeException e) {
            tmp.delete(); // an incomplete copy of a large map would only take up space
            throw e;
        }
        if (!tmp.renameTo(to)) throw new IOException("Cannot store " + to.getName());
    }

    /** Pictures, or vector tiles with the OpenMapTiles layers. */
    public static void importMbTiles(Context context, Uri uri, File target) throws IOException {
        copy(context, uri, target);
        try {
            checkMbTiles(target);
        } catch (IOException e) {
            target.delete();
            throw e;
        }
    }

    private static void checkMbTiles(File file) throws IOException {
        byte[] tile;
        try (SQLiteDatabase db = open(file);
             Cursor c = db.rawQuery("SELECT tile_data FROM tiles LIMIT 1", null)) {
            if (!c.moveToFirst()) throw new IOException("No tiles in this file");
            tile = c.getBlob(0);
        } catch (RuntimeException e) {
            throw new IOException("Not an MBTiles file", e);
        }
        if (isVector(file) && !VectorTile.decode(tile, 0, 0, 0, "en").isKnownSchema()) {
            throw new IOException("Only vector tiles with OpenMapTiles layers are supported");
        }
    }
}
