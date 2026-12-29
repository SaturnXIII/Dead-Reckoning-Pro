package nisargpatel.deadreckoning.layer;

import java.util.UUID;

/** One sheet in the stack drawn on the map. */
public class MapLayer {

    /** TRACK: the recording shown on the map; there is always exactly one. */
    public enum Type { ONLINE, OFFLINE, IMAGE, ROUTE, TRACK }

    public String id;
    public Type type;
    public String name;
    /** ONLINE: key of the source; IMAGE: id of the plan; otherwise the file name. */
    public String ref;
    public boolean visible = true;
    /** 0..100 */
    public int opacity = 100;

    public MapLayer() {} // Gson

    public MapLayer(Type type, String name, String ref) {
        this.id = UUID.randomUUID().toString();
        this.type = type;
        this.name = name;
        this.ref = ref;
    }

    /** Whether it can hide everything below it. */
    public boolean isMap() {
        return type != Type.ROUTE && type != Type.TRACK;
    }
}
