package nisargpatel.deadreckoning.model;

import org.osmdroid.util.GeoPoint;
import nisargpatel.deadreckoning.geo.Geo;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

public class Trip {
    
    private static final int OUTLINE_POINTS = 120;

    private String id;
    private String name;
    private long startTime;
    private long endTime;
    private double totalDistance;
    private int totalSteps;
    private double startLatitude;
    private double startLongitude;
    private double endLatitude;
    private double endLongitude;
    private List<GeoPoint> pathPoints;
    private List<Long> pathTimestamps;
    private List<TurnEvent> turnEvents;
    private boolean isExported;
    private long pausedTime;
    /** Height above sea level of relative height 0, null if GPS never told. */
    private Double altitudeBase;
    /** Parts of the path worked out from steps: {first point, point after the last}. */
    private List<int[]> estimatedRanges;
    /** Only in summaries: a light drawing of the path, {metres east, metres north, 1 if estimated} per point. */
    private float[] outline;
    /** Set on list entries that were loaded without their points and must not be written back. */
    private transient boolean summary;
    
    public Trip() {
        this.id = UUID.randomUUID().toString();
        this.pathPoints = new ArrayList<>();
        this.pathTimestamps = new ArrayList<>();
        this.turnEvents = new ArrayList<>();
        this.startTime = System.currentTimeMillis();
    }
    
    public Trip(String name) {
        this();
        this.name = name;
    }
    
    private void ensureListsInitialized() {
        if (pathPoints == null) pathPoints = new ArrayList<>();
        if (pathTimestamps == null) pathTimestamps = new ArrayList<>();
        if (turnEvents == null) turnEvents = new ArrayList<>();
    }
    
    public void addPoint(GeoPoint point, long time) {
        ensureListsInitialized();
        if (point != null) {
            pathPoints.add(point);
            pathTimestamps.add(time);
        }
    }
    
    public void addPoint(GeoPoint point, long time, boolean estimated) {
        if (point == null) return;
        addPoint(point, time);
        if (!estimated) return;
        if (estimatedRanges == null) estimatedRanges = new ArrayList<>();
        int index = pathPoints.size() - 1, last = estimatedRanges.size() - 1;
        // New arrays: a snapshot of the trip may be on its way to the disk.
        if (last >= 0 && estimatedRanges.get(last)[1] == index) {
            estimatedRanges.set(last, new int[]{estimatedRanges.get(last)[0], index + 1});
        } else {
            estimatedRanges.add(new int[]{index, index + 1});
        }
    }

    /** For each point, whether the way to it was estimated from steps. Trips of older versions do not know. */
    public boolean[] getEstimated() {
        ensureListsInitialized();
        boolean[] result = new boolean[pathPoints.size()];
        if (estimatedRanges == null) return result;
        for (int[] range : estimatedRanges) {
            // The way on to the next GPS fix was not measured either.
            for (int i = Math.max(0, range[0]); i <= range[1] && i < result.length; i++) result[i] = true;
        }
        return result;
    }

    public void addTurnEvent(TurnEvent event) {
        ensureListsInitialized();
        if (event != null) {
            turnEvents.add(event);
        }
    }
    
    public void finish(long time) {
        this.endTime = time;
        updateEndpoints();
    }

    private void updateEndpoints() {
        ensureListsInitialized();
        if (!pathPoints.isEmpty()) {
            GeoPoint first = pathPoints.get(0);
            GeoPoint last = pathPoints.get(pathPoints.size() - 1);
            this.startLatitude = first.getLatitude();
            this.startLongitude = first.getLongitude();
            this.endLatitude = last.getLatitude();
            this.endLongitude = last.getLongitude();
        }
    }
    
    /** Independent copy, safe to write on another thread while recording goes on. */
    public Trip snapshot(long now) {
        updateEndpoints();
        Trip t = new Trip();
        t.id = id;
        t.name = name;
        t.startTime = startTime;
        t.endTime = endTime > 0 ? endTime : now;
        t.totalDistance = totalDistance;
        t.totalSteps = totalSteps;
        t.startLatitude = startLatitude;
        t.startLongitude = startLongitude;
        t.endLatitude = endLatitude;
        t.endLongitude = endLongitude;
        t.pathPoints = new ArrayList<>(pathPoints);
        t.pathTimestamps = new ArrayList<>(pathTimestamps);
        t.turnEvents = new ArrayList<>(turnEvents);
        t.isExported = isExported;
        t.pausedTime = pausedTime;
        t.altitudeBase = altitudeBase;
        t.estimatedRanges = estimatedRanges == null ? null : new ArrayList<>(estimatedRanges);
        return t;
    }

    /** The same trip without its points, quick to load for lists. */
    public Trip toSummary() {
        Trip t = snapshot(endTime);
        t.pathPoints = new ArrayList<>();
        t.pathTimestamps = new ArrayList<>();
        t.estimatedRanges = null;
        t.outline = makeOutline();
        t.summary = true;
        return t;
    }

    private float[] makeOutline() {
        int n = pathPoints.size(), kept = Math.min(n, OUTLINE_POINTS);
        float[] result = new float[3 * kept];
        if (n == 0) return result;
        boolean[] estimated = getEstimated();
        GeoPoint origin = pathPoints.get(0);
        int before = 0;
        for (int i = 0; i < kept; i++) {
            int index = kept == 1 ? 0 : (int) ((long) i * (n - 1) / (kept - 1));
            GeoPoint p = pathPoints.get(index);
            double[] local = Geo.toLocal(origin.getLatitude(), origin.getLongitude(), p.getLatitude(), p.getLongitude());
            int walked = 0; // of the points left out, most were estimated or not
            for (int j = before + 1; j <= index; j++) walked += estimated[j] ? 1 : -1;
            result[3 * i] = (float) local[0];
            result[3 * i + 1] = (float) local[1];
            result[3 * i + 2] = walked > 0 ? 1 : 0;
            before = index;
        }
        return result;
    }

    /** Null in a summary written by an older version. */
    public float[] getOutline() { return outline; }

    public boolean isSummary() { return summary; }
    public void setSummary(boolean summary) { this.summary = summary; }

    public void addPausedTime(long ms) { pausedTime += ms; }
    public long getPausedTime() { return pausedTime; }
    public void setAltitudeBase(double metres) { altitudeBase = metres; }

    /** Metres per second over the whole trip. */
    public double getAverageSpeed() {
        long ms = getDuration();
        return ms > 0 ? totalDistance / (ms / 1000.0) : 0;
    }

    /** Without the pauses. */
    public long getDuration() {
        return Math.max(0, getElapsed() - pausedTime);
    }

    private long getElapsed() {
        if (endTime > startTime) {
            return endTime - startTime;
        } else if (endTime == 0 && pathTimestamps != null && !pathTimestamps.isEmpty()) {
            return Math.max(0, pathTimestamps.get(pathTimestamps.size() - 1) - startTime);
        }
        return 0;
    }
    
    public String getFormattedDuration() {
        long duration = getDuration();
        long seconds = duration / 1000;
        long minutes = seconds / 60;
        long hours = minutes / 60;
        
        if (hours > 0) {
            return String.format(Locale.US, "%dh %dm %ds", hours, minutes % 60, seconds % 60);
        } else if (minutes > 0) {
            return String.format(Locale.US, "%dm %ds", minutes, seconds % 60);
        } else {
            return String.format(Locale.US, "%ds", seconds);
        }
    }
    
    private static String csvField(String text) {
        if (text == null) return "";
        // Quote, and stop spreadsheets from reading a name as a formula.
        String t = text.matches("^[=+\\-@].*") ? "'" + text : text;
        return "\"" + t.replace("\"", "\"\"") + "\"";
    }

    private long getTimestampForPoint(int index) {
        if (pathTimestamps != null && index < pathTimestamps.size()) {
            return pathTimestamps.get(index);
        }
        // Fallback for old data: estimate based on start time
        return startTime;
    }
    
    public String toCSV() {
        ensureListsInitialized();
        StringBuilder sb = new StringBuilder();
        sb.append("Trip ID,Name,Start Time,End Time,Duration,Distance (m),Steps,Start Lat,Start Lon,End Lat,End Lon\n");
        sb.append(String.format(Locale.US, "%s,%s,%d,%d,%s,%.2f,%d,%.6f,%.6f,%.6f,%.6f\n",
            id, csvField(name), startTime, endTime, getFormattedDuration(), totalDistance, totalSteps,
            startLatitude, startLongitude, endLatitude, endLongitude));
        
        sb.append("\nPath Points\n");
        sb.append("Latitude,Longitude,Altitude,Time\n");
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        for (int i = 0; i < pathPoints.size(); i++) {
            GeoPoint point = pathPoints.get(i);
            long time = getTimestampForPoint(i);
            double altitude = (Double.isNaN(point.getAltitude()) ? 0 : point.getAltitude())
                    + (altitudeBase != null ? altitudeBase : 0);
            sb.append(String.format(Locale.US, "%.6f,%.6f,%.2f,%s\n", 
                point.getLatitude(), point.getLongitude(), altitude, sdf.format(new Date(time))));
        }
        
        sb.append("\nTurn Events\n");
        sb.append("Turn Type,Heading Change,Step Count\n");
        for (TurnEvent event : turnEvents) {
            sb.append(String.format(Locale.US, "%s,%.1f,%d\n", 
                event.getType(), event.getHeadingChange(), event.getStepCount()));
        }
        
        return sb.toString();
    }
    
    public String toGPX() {
        ensureListsInitialized();
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<gpx version=\"1.1\" creator=\"DeadReckoningPro\" \n");
        sb.append("     xmlns=\"http://www.topografix.com/GPX/1/1\" \n");
        sb.append("     xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" \n");
        sb.append("     xsi:schemaLocation=\"http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd\">\n");
        
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        
        sb.append("  <metadata>\n");
        if (name != null && !name.isEmpty()) {
            sb.append(String.format("    <name>%s</name>\n", escapeXml(name)));
        }
        sb.append(String.format("    <time>%s</time>\n", sdf.format(new Date(startTime))));
        sb.append("  </metadata>\n");
        
        sb.append("  <trk>\n");
        String trkName = name != null && !name.isEmpty() ? name : "Trip " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(startTime));
        sb.append(String.format("    <name>%s</name>\n", escapeXml(trkName)));
        sb.append("    <trkseg>\n");
        
        for (int i = 0; i < pathPoints.size(); i++) {
            GeoPoint point = pathPoints.get(i);
            long time = getTimestampForPoint(i);
            double lat = point.getLatitude();
            double lon = point.getLongitude();
            sb.append(String.format(Locale.US, "      <trkpt lat=\"%.6f\" lon=\"%.6f\">\n", lat, lon));
            // Without GPS height only the difference to the start is known, which <ele> cannot say.
            if (altitudeBase != null && !Double.isNaN(point.getAltitude())) {
                sb.append(String.format(Locale.US, "        <ele>%.2f</ele>\n", altitudeBase + point.getAltitude()));
            }
            sb.append(String.format("        <time>%s</time>\n", sdf.format(new Date(time))));
            sb.append("      </trkpt>\n");
        }
        
        sb.append("    </trkseg>\n");
        sb.append("  </trk>\n");
        sb.append("</gpx>");
        
        return sb.toString();
    }
    
    private String escapeXml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;")
                   .replace("<", "&lt;")
                   .replace(">", "&gt;")
                   .replace("\"", "&quot;")
                   .replace("'", "&apos;");
    }
    
    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    
    public long getStartTime() { return startTime; }
    public void setStartTime(long startTime) { this.startTime = startTime; }
    
    public long getEndTime() { return endTime; }
    public void setEndTime(long endTime) { this.endTime = endTime; }
    
    public double getTotalDistance() { return totalDistance; }
    public void setTotalDistance(double totalDistance) { this.totalDistance = totalDistance; }
    
    public int getTotalSteps() { return totalSteps; }
    public void setTotalSteps(int totalSteps) { this.totalSteps = totalSteps; }
    
    public double getStartLatitude() { return startLatitude; }
    public void setStartLatitude(double lat) { this.startLatitude = lat; }
    
    public double getStartLongitude() { return startLongitude; }
    public void setStartLongitude(double lon) { this.startLongitude = lon; }
    
    public double getEndLatitude() { return endLatitude; }
    public void setEndLatitude(double lat) { this.endLatitude = lat; }
    
    public double getEndLongitude() { return endLongitude; }
    public void setEndLongitude(double lon) { this.endLongitude = lon; }
    
    public List<GeoPoint> getPathPoints() { 
        ensureListsInitialized();
        return pathPoints; 
    }
    public void setPathPoints(List<GeoPoint> pathPoints) { this.pathPoints = pathPoints; }
    
    public List<TurnEvent> getTurnEvents() { 
        ensureListsInitialized();
        return turnEvents; 
    }
    public void setTurnEvents(List<TurnEvent> turnEvents) { this.turnEvents = turnEvents; }
    
    public boolean isExported() { return isExported; }
    public void setExported(boolean exported) { isExported = exported; }
}
