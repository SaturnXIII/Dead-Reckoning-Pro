package nisargpatel.deadreckoning.model;

public class TurnEvent {
    
    public enum TurnType {
        LEFT,
        RIGHT,
        SLIGHT_LEFT,
        SLIGHT_RIGHT,
        UTURN
    }
    
    private TurnType type;
    private double headingChange;
    private int stepCount;
    private long timestamp;
    private double latitude;
    private double longitude;
    
    public TurnEvent(TurnType type, double headingChange, int stepCount, double lat, double lon) {
        this.type = type;
        this.headingChange = Math.abs(headingChange);
        this.stepCount = stepCount;
        this.timestamp = System.currentTimeMillis();
        this.latitude = lat;
        this.longitude = lon;
    }
    
    /** @param headingDelta signed, positive = clockwise (to the right). */
    public static TurnType determineTurnType(double headingDelta) {
        double absDelta = Math.abs(headingDelta);
        
        if (absDelta >= 135) {
            return TurnType.UTURN;
        } else if (absDelta >= 45) {
            return headingDelta > 0 ? TurnType.RIGHT : TurnType.LEFT;
        } else if (absDelta >= 15) {
            return headingDelta > 0 ? TurnType.SLIGHT_RIGHT : TurnType.SLIGHT_LEFT;
        } else {
            return null;
        }
    }
    
    public String getType() {
        switch (type) {
            case LEFT: return "Left";
            case RIGHT: return "Right";
            case SLIGHT_LEFT: return "Slight left";
            case SLIGHT_RIGHT: return "Slight right";
            case UTURN: return "U-turn";
            default: return "Unknown";
        }
    }
    
    // Getters
    public TurnType getTypeEnum() { return type; }
    public double getHeadingChange() { return headingChange; }
    public int getStepCount() { return stepCount; }
    public long getTimestamp() { return timestamp; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
}
