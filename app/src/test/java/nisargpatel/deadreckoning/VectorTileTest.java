package nisargpatel.deadreckoning;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import nisargpatel.deadreckoning.vector.VectorTile;

/** The file is a real OpenFreeMap tile (© OpenMapTiles, data from OpenStreetMap), in the French countryside. */
public class VectorTileTest {

    private static final int ZOOM = 14, X = 8333, Y = 5796;

    private static byte[] file() throws IOException {
        try (InputStream in = VectorTileTest.class.getResourceAsStream("/openmaptiles_14_8333_5796.pbf.gz")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    @Test
    public void realTileIsRead() throws IOException {
        VectorTile tile = VectorTile.decode(file(), ZOOM, X, Y, "fr");
        assertTrue(tile.isKnownSchema());
        assertFalse(tile.shapes("transportation").isEmpty());
        assertFalse(tile.shapes("landcover").isEmpty());
        assertTrue(tile.shapes("no such layer").isEmpty());
        assertFalse(tile.getLabels().isEmpty());
        double world = 1 << ZOOM;
        for (VectorTile.Label l : tile.getLabels()) {
            assertFalse(l.text.isEmpty());
            // Tiles overlap a little, so names can be just outside.
            assertEquals(l.text, X + 0.5, l.x * world, 1.6);
            assertEquals(l.text, Y + 0.5, l.y * world, 1.6);
        }
    }

    @Test
    public void damagedTileIsAnErrorAndNotACrash() throws IOException {
        byte[] data = file();
        for (int size = 1; size < data.length; size += 97) {
            byte[] cut = java.util.Arrays.copyOf(data, size);
            assertThrows(IOException.class, () -> VectorTile.decode(cut, ZOOM, X, Y, "fr"));
        }
        assertFalse(VectorTile.decode(new byte[0], ZOOM, X, Y, "fr").isKnownSchema());
        assertThrows(IOException.class, () -> VectorTile.decode(new byte[]{0x1a, 0x7f, 1}, ZOOM, X, Y, "fr"));
    }
}
