package nisargpatel.deadreckoning.geo;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class CoordinatesTest {

    private static void reads(String text, double lat, double lon) {
        double[] p = Coordinates.parse(text);
        if (p == null) throw new AssertionError("not understood: " + text);
        assertArrayEquals(text, new double[]{lat, lon}, p, 1e-4);
    }

    @Test
    public void decimalDegrees() {
        reads("45.7640, 4.8357", 45.7640, 4.8357);
        reads("45.7640,4.8357", 45.7640, 4.8357);
        reads("45.7640 4.8357", 45.7640, 4.8357);
        reads("  45.764;4.8357 ", 45.7640, 4.8357);
        reads("-33.8688, 151.2093", -33.8688, 151.2093);
        reads("45, 4", 45, 4);
        reads("geo:45.7640,4.8357?z=17", 45.7640, 4.8357);
    }

    @Test
    public void decimalComma() {
        reads("45,7640 4,8357", 45.7640, 4.8357);
        reads("45,7640, 4,8357", 45.7640, 4.8357);
    }

    @Test
    public void hemispheres() {
        reads("45.7640N, 4.8357E", 45.7640, 4.8357);
        reads("N 45.7640 E 4.8357", 45.7640, 4.8357);
        reads("S45.1 W4.2", -45.1, -4.2);
        reads("4.8357E 45.7640N", 45.7640, 4.8357);
        reads("45.1 s 4.2 w", -45.1, -4.2);
    }

    @Test
    public void degreesMinutesSeconds() {
        reads("45°45'50.4\"N 4°50'08.5\"E", 45.7640, 4.8357);
        reads("45 45 50.4 N 4 50 8.5 E", 45.7640, 4.8357);
        reads("45°45'50.4\"N 4°50'08.5\"E".replace('\'', '\u2032').replace('"', '\u2033'), 45.7640, 4.8357);
        reads("45°45.84'N 4°50.142'E", 45.7640, 4.8357);
        reads("45 45.84 4 50.142", 45.7640, 4.8357);
    }

    @Test
    public void refusesWhatItCannotRead() {
        assertNull(Coordinates.parse(null));
        assertNull(Coordinates.parse(""));
        assertNull(Coordinates.parse("45.7640"));
        assertNull("three numbers could be anything", Coordinates.parse("45 45 50"));
        assertNull("not a position", Coordinates.parse("Lat 45.1 Lon 4.2"));
        assertNull("out of the world", Coordinates.parse("95.0, 4.0"));
        assertNull(Coordinates.parse("45.0, 190.0"));
        assertNull("60 minutes", Coordinates.parse("45 60 4 50"));
        assertNull("two latitudes", Coordinates.parse("45.1N 4.2S"));
        assertNull(Coordinates.parse("N S 45.1 4.2"));
        assertNull("minutes of a fraction of a degree", Coordinates.parse("45.5 30 4.5 30"));
    }

    @Test
    public void writesWhatItCanRead() {
        assertEquals("45.76400, 4.83570", Coordinates.format(45.764, 4.8357));
        assertEquals("-0.00001, -33.86880", Coordinates.format(-0.00001, -33.8688));
        reads(Coordinates.format(-33.8688, 151.2093), -33.8688, 151.2093);
    }
}
