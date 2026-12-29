package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.osmdroid.util.BoundingBox;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import nisargpatel.deadreckoning.layer.LayerStore;
import nisargpatel.deadreckoning.layer.MapLayer;
import nisargpatel.deadreckoning.map.MapSources;
import nisargpatel.deadreckoning.map.ZoneDownload;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ZoneDownloadTest {

    private static final BoundingBox LYON = new BoundingBox(45.78, 4.87, 45.74, 4.80);

    private final Context context = ApplicationProvider.getApplicationContext();
    private final LayerStore store = new LayerStore(context);

    /** Answers without a network. */
    private class Fake extends ZoneDownload {
        final Set<String> asked = Collections.synchronizedSet(new HashSet<>());
        volatile int repeated;
        volatile int failAfter = Integer.MAX_VALUE;
        volatile boolean covered = true;

        Fake(int zoom) {
            super(context, MapSources.online("ign"), LYON, zoom);
            retryWait = 1;
        }

        @Override
        protected byte[] fetch(String url) throws IOException {
            if (asked.size() >= failAfter) throw new IOException("no network");
            if (!asked.add(url)) repeated++;
            return covered || url.contains("TILEMATRIX=6&") ? new byte[]{1, 2, 3} : null;
        }

        State await() throws InterruptedException {
            for (int i = 0; i < 1000 && getState() == State.RUNNING; i++) {
                Thread.sleep(5);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
            }
            return getState();
        }
    }

    private File[] files() {
        File[] files = store.folder().listFiles();
        return files == null ? new File[0] : files;
    }

    private static int count(File file, String where) {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor c = db.rawQuery("SELECT count(*) FROM tiles WHERE " + where, null)) {
            c.moveToFirst();
            return c.getInt(0);
        }
    }

    @Test
    public void anAreaBecomesALayer() throws Exception {
        Fake download = new Fake(14);
        download.start();
        assertEquals(ZoneDownload.State.DONE, download.await());
        MapLayer layer = store.load().layers.get(1);
        assertEquals(MapLayer.Type.OFFLINE, layer.type);
        assertEquals(layer.id, store.takeFocus());
        File file = store.file(layer);
        assertEquals(ZoneDownload.count(LYON, 14), count(file, "1"));
        assertEquals(download.asked.size(), count(file, "1"));
        // Lyon is in tile 14/8412/5843 (north) = row 10540 from the south.
        assertEquals(1, count(file, "zoom_level=14 AND tile_column=8412 AND tile_row=10540"));
        assertEquals(LYON.getLatNorth(), MapSources.bounds(file).getLatNorth(), 1e-5);
        assertEquals(LYON.getLonWest(), MapSources.bounds(file).getLonWest(), 1e-5);
        assertTrue(MapSources.attribution(file).contains("IGN"));
        assertTrue(MapSources.canDarken(file));
        assertNull(ZoneDownload.getCurrent());
    }

    @Test
    public void goesOnAfterAnInterruption() throws Exception {
        Fake download = new Fake(15);
        download.failAfter = 20;
        download.start();
        assertEquals(ZoneDownload.State.FAILED, download.await());
        assertNotNull(ZoneDownload.getCurrent());
        assertEquals("no unfinished layer", 2, store.load().layers.size());
        ZoneDownload.cleanUp(context);
        assertEquals("kept for the next try", 1, partCount());
        download.failAfter = Integer.MAX_VALUE;
        download.start();
        assertEquals(ZoneDownload.State.DONE, download.await());
        assertEquals(ZoneDownload.count(LYON, 15), count(store.file(store.load().layers.get(1)), "1"));
        assertTrue("loaded again: " + download.repeated, download.repeated <= 8); // those under way
    }

    @Test
    public void nothingIsLeftWithoutAMapOrAfterStopping() throws Exception {
        Fake outside = new Fake(14);
        outside.covered = false;
        outside.start();
        assertEquals(ZoneDownload.State.EMPTY, outside.await());
        assertEquals(0, files().length);

        Fake stopped = new Fake(15);
        stopped.failAfter = 5;
        stopped.start();
        stopped.await();
        stopped.cancel();
        assertEquals(0, files().length);
        assertEquals("the map and the track", 2, store.load().layers.size());
        assertNull(ZoneDownload.getCurrent());
    }

    @Test
    public void sizeOfAnArea() {
        assertTrue(ZoneDownload.count(LYON, 17) < 10_000);
        assertTrue(ZoneDownload.count(new BoundingBox(51, 9, 42, -5), 14) > 10_000);
        assertTrue(ZoneDownload.count(new BoundingBox(0, -179, -1, 179), 8) > 10_000);
        assertFalse(MapSources.online("osm").downloadable);
        assertFalse(MapSources.online("topo").downloadable);
    }

    private int partCount() {
        int n = 0;
        for (File f : files()) if (f.getName().endsWith(".part")) n++;
        return n;
    }
}
