package nisargpatel.deadreckoning.layer;

import java.util.ArrayList;
import java.util.List;

/** The layers from bottom to top. Plain Java, so the rules can be tested. */
public class LayerStack {

    public final List<MapLayer> layers = new ArrayList<>();

    public MapLayer get(String id) {
        for (MapLayer l : layers) if (l.id.equals(id)) return l; // id may be null
        return null;
    }

    /** New maps go above the other maps but below the routes, which would vanish under them. */
    public void add(MapLayer layer) {
        int at = layers.size();
        if (at > 0 && layers.get(at - 1).type == MapLayer.Type.TRACK) at--; // one's own track stays on top
        if (layer.isMap()) while (at > 0 && !layers.get(at - 1).isMap()) at--;
        layers.add(at, layer);
    }

    public void move(String id, int by) {
        MapLayer layer = get(id);
        if (layer == null) return;
        int to = layers.indexOf(layer) + by;
        if (to < 0 || to >= layers.size()) return;
        layers.remove(layer);
        layers.add(to, layer);
    }

    /** Makes a layer the main map: at the bottom, opaque, in place of the map that was there. */
    public void setMain(String id) {
        MapLayer layer = get(id);
        if (layer == null || !layer.isMap()) return;
        MapLayer previous = getMain();
        for (MapLayer l : layers) {
            if (l != layer && (l == previous || l.type == MapLayer.Type.ONLINE)) l.visible = false;
        }
        layer.visible = true;
        layer.opacity = 100;
        layers.remove(layer);
        layers.add(0, layer);
    }

    /** The lowest visible map, or null. */
    public MapLayer getMain() {
        for (MapLayer l : layers) if (l.visible && l.isMap()) return l;
        return null;
    }
}
