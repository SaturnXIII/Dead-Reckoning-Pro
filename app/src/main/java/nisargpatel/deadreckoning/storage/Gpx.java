package nisargpatel.deadreckoning.storage;

import org.osmdroid.util.GeoPoint;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

/** Reads the track (or route, or waypoints) of a GPX file to follow it. */
public final class Gpx {
    public static final int MAX_POINTS = 100_000;

    private Gpx() {}

    public static List<GeoPoint> read(InputStream in) throws IOException {
        final List<GeoPoint> track = new ArrayList<>();
        final List<GeoPoint> waypoints = new ArrayList<>();
        DefaultHandler handler = new DefaultHandler() {
            @Override
            public void startElement(String uri, String local, String qName, Attributes a) throws SAXException {
                String tag = qName.substring(qName.indexOf(':') + 1);
                boolean isTrack = tag.equals("trkpt") || tag.equals("rtept");
                if (!isTrack && !tag.equals("wpt")) return;
                try {
                    double lat = Double.parseDouble(a.getValue("lat"));
                    double lon = Double.parseDouble(a.getValue("lon"));
                    if (!(Math.abs(lat) <= 90 && Math.abs(lon) <= 180)) return;
                    (isTrack ? track : waypoints).add(new GeoPoint(lat, lon));
                } catch (RuntimeException ignored) {
                    // point without usable coordinates
                }
                if (track.size() + waypoints.size() > MAX_POINTS) throw new SAXException("GPX too large");
            }

            @Override
            public InputSource resolveEntity(String publicId, String systemId) {
                return new InputSource(new StringReader("")); // never load external entities
            }
        };
        try {
            SAXParserFactory.newInstance().newSAXParser().parse(in, handler);
        } catch (SAXException | ParserConfigurationException e) {
            throw new IOException("Not a readable GPX file", e);
        }
        return track.isEmpty() ? waypoints : track;
    }
}
