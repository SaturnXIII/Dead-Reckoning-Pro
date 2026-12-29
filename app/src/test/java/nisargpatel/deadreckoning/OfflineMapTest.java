package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.osmdroid.tileprovider.MapTileProviderBase;
import org.osmdroid.util.MapTileIndex;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;

import nisargpatel.deadreckoning.map.MapSources;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class OfflineMapTest {

    private final Context context = ApplicationProvider.getApplicationContext();

    /** One tile, zoom 3, column 4, row 2 from the north: MBTiles counts rows from the south. */
    private File mbTiles(byte[] tile) {
        File file = new File(context.getCacheDir(), "map.mbtiles");
        file.delete();
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            db.execSQL("CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)");
            db.execSQL("CREATE TABLE metadata (name TEXT, value TEXT)");
            db.execSQL("INSERT INTO metadata VALUES ('bounds', '2.0,48.0,3.0,49.0')");
            ContentValues v = new ContentValues();
            v.put("zoom_level", 3);
            v.put("tile_column", 4);
            v.put("tile_row", 7 - 2);
            v.put("tile_data", tile);
            db.insertOrThrow("tiles", null, v);
        }
        return file;
    }

    private static int colour(MapTileProviderBase provider, int zoom, int x, int y) throws InterruptedException {
        Drawable d = null;
        for (int i = 0; i < 100 && d == null; i++) { // read in the background
            d = provider.getMapTile(MapTileIndex.getTileIndex(zoom, x, y));
            Thread.sleep(20);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        assertNotNull("tile " + zoom + "/" + x + "/" + y, d);
        Bitmap b = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, 256, 256);
        d.draw(new Canvas(b));
        return b.getPixel(128, 128);
    }

    @Test
    public void tilesAreReadAndEnlarged() throws Exception {
        Bitmap half = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        half.eraseColor(Color.RED);
        half.setPixels(filled(128 * 256), 0, 256, 0, 128, 256, 128);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        half.compress(Bitmap.CompressFormat.PNG, 100, png);
        File target = new File(context.getFilesDir(), "imported.mbtiles");
        MapSources.importMbTiles(context, Uri.fromFile(mbTiles(png.toByteArray())), target);

        assertEquals(49, MapSources.bounds(target).getLatNorth(), 1e-9);
        assertEquals(2, MapSources.bounds(target).getLonWest(), 1e-9);
        MapTileProviderBase provider = MapSources.offline(context, target);
        colour(provider, 3, 4, 2);
        assertEquals("closer than the file goes, top", Color.RED, colour(provider, 4, 8, 4));
        assertEquals("closer than the file goes, bottom", Color.BLUE, colour(provider, 4, 8, 5));
        provider.detach();
    }

    private static int[] filled(int size) {
        int[] pixels = new int[size];
        java.util.Arrays.fill(pixels, Color.BLUE);
        return pixels;
    }

    @Test
    public void vectorTilesAreRefused() {
        File target = new File(context.getFilesDir(), "vector.mbtiles");
        Uri vector = Uri.fromFile(mbTiles(new byte[]{0x1f, (byte) 0x8b, 8, 0}));
        assertThrows(IOException.class, () -> MapSources.importMbTiles(context, vector, target));
        assertFalse(target.exists());
    }
}
