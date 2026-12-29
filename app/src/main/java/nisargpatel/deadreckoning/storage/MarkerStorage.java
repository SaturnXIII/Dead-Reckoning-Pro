package nisargpatel.deadreckoning.storage;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.model.Marker;

public class MarkerStorage {

    private static final String PREFS_NAME = "MarkerStorage";
    private static final String MARKERS_KEY = "markers";

    private final SharedPreferences prefs;
    private final Gson gson = new Gson();

    public MarkerStorage(Context context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public void saveMarker(Marker marker) {
        List<Marker> markers = getAllMarkers();
        markers.add(marker);
        store(markers);
    }

    public void updateMarker(Marker marker) {
        List<Marker> markers = getAllMarkers();
        for (int i = 0; i < markers.size(); i++) {
            if (markers.get(i).getId().equals(marker.getId())) markers.set(i, marker);
        }
        store(markers);
    }

    public void deleteMarker(String id) {
        List<Marker> markers = getAllMarkers();
        for (int i = markers.size() - 1; i >= 0; i--) if (markers.get(i).getId().equals(id)) markers.remove(i);
        store(markers);
    }

    private void store(List<Marker> markers) {
        prefs.edit().putString(MARKERS_KEY, gson.toJson(markers)).apply();
    }

    public List<Marker> getAllMarkers() {
        Type type = new TypeToken<ArrayList<Marker>>() {}.getType();
        List<Marker> markers = gson.fromJson(prefs.getString(MARKERS_KEY, "[]"), type);
        return markers != null ? markers : new ArrayList<>();
    }

    public void clearAllMarkers() {
        prefs.edit().remove(MARKERS_KEY).apply();
    }
}
