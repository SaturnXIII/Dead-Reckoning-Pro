package nisargpatel.deadreckoning.model;

import java.util.UUID;

public class Marker {
    private String id;
    private double latitude;
    private double longitude;
    private String label;
    private String type;
    /** Only read: markers of older versions have one instead of a type. */
    private String emoji;
    private long createdAt;

    public Marker() {
        this.id = UUID.randomUUID().toString();
        this.createdAt = System.currentTimeMillis();
    }

    public Marker(double latitude, double longitude, MarkerType type, String label) {
        this();
        this.latitude = latitude;
        this.longitude = longitude;
        this.label = label;
        this.type = type.name();
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public double getLatitude() {
        return latitude;
    }

    public void setLatitude(double latitude) {
        this.latitude = latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public void setLongitude(double longitude) {
        this.longitude = longitude;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public MarkerType getType() {
        return MarkerType.of(type, emoji);
    }

    public void setType(MarkerType type) {
        this.type = type.name();
        emoji = null;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }
}
