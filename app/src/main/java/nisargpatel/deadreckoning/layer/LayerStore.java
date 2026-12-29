package nisargpatel.deadreckoning.layer;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import nisargpatel.deadreckoning.map.MapSources;
import nisargpatel.deadreckoning.plan.PlanStore;

/** Keeps the layer stack and the files behind it. */
public class LayerStore {

    private static final String KEY = "stack";

    private final Context context;
    private final SharedPreferences prefs;
    private final Gson gson = new Gson();

    public LayerStore(Context context) {
        this.context = context.getApplicationContext();
        prefs = context.getSharedPreferences("MapLayers", Context.MODE_PRIVATE);
    }

    public LayerStack load() {
        LayerStack stack = null;
        try {
            stack = gson.fromJson(prefs.getString(KEY, null), LayerStack.class);
        } catch (JsonParseException ignored) {
            // start again with the default map
        }
        if (stack == null) {
            stack = new LayerStack();
            MapSources.Online osm = MapSources.ONLINE.get(0);
            stack.add(new MapLayer(MapLayer.Type.ONLINE, osm.name, osm.key));
        }
        boolean track = false;
        for (MapLayer l : stack.layers) track |= l.type == MapLayer.Type.TRACK;
        if (!track) {
            MapLayer layer = new MapLayer(MapLayer.Type.TRACK, "", "track");
            layer.id = "track"; // the same at every load, saved or not
            stack.layers.add(layer);
        }
        return stack;
    }

    public void save(LayerStack stack) {
        prefs.edit().putString(KEY, gson.toJson(stack)).apply();
    }

    public void add(MapLayer layer) {
        LayerStack stack = load();
        stack.add(layer);
        save(stack);
    }

    /** The layer the map should show when it opens next. */
    public void setFocus(String layerId) {
        prefs.edit().putString("focus", layerId).apply();
    }

    public String takeFocus() {
        String id = prefs.getString("focus", null);
        if (id != null) prefs.edit().remove("focus").apply();
        return id;
    }

    /** Removes a layer together with its imported data. */
    public void remove(LayerStack stack, MapLayer layer) {
        stack.layers.remove(layer);
        save(stack);
        if (layer.type == MapLayer.Type.IMAGE) new PlanStore(context).delete(layer.ref);
        else if (layer.type != MapLayer.Type.ONLINE) file(layer).delete();
    }

    void write(MapLayer layer, String text) throws IOException {
        File folder = folder();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create " + folder);
        try (OutputStream out = new FileOutputStream(file(layer))) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            file(layer).delete();
            throw e;
        }
    }

    public File file(MapLayer layer) {
        return new File(folder(), layer.ref);
    }

    public File folder() {
        return new File(context.getFilesDir(), "layers");
    }
}
