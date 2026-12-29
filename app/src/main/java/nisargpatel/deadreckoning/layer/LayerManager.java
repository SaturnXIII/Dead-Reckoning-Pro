package nisargpatel.deadreckoning.layer;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.util.Log;

import androidx.core.os.ConfigurationCompat;

import org.osmdroid.tileprovider.MapTileProviderBase;
import org.osmdroid.tileprovider.MapTileProviderBasic;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Overlay;
import org.osmdroid.views.overlay.Polyline;
import org.osmdroid.views.overlay.TilesOverlay;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import nisargpatel.deadreckoning.map.AreaTilesOverlay;
import nisargpatel.deadreckoning.map.MapSources;
import nisargpatel.deadreckoning.plan.Plan;
import nisargpatel.deadreckoning.plan.PlanOverlay;
import nisargpatel.deadreckoning.plan.PlanStore;
import nisargpatel.deadreckoning.preferences.AppSettings;
import nisargpatel.deadreckoning.storage.Gpx;
import nisargpatel.deadreckoning.storage.TripStorage;
import nisargpatel.deadreckoning.vector.VectorMap;
import nisargpatel.deadreckoning.vector.VectorOverlay;

/** Draws a {@link LayerStack} at the bottom of a map's overlays. */
public class LayerManager {

    private static final String TAG = "LayerManager";
    private static final double MAX_ZOOM = 23;
    private static final int[] ROUTE_COLOURS = {0xFF8E24AA, 0xFF00897B, 0xFFD81B60, 0xFF5E35B1, 0xFFEF6C00};
    private static final float[] INVERT = {-1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1, 0, 255, 0, 0, 0, 1, 0};

    private final MapView map;
    private final Context context;
    private final LayerStore store;
    private final PlanStore plans;
    private final boolean dark;
    private final Map<String, Overlay> drawn = new HashMap<>();
    private final Map<String, String> fileCredits = new HashMap<>();
    private final Set<String> darkFiles = new HashSet<>();
    private String attribution = "";
    private TrackOverlay track;

    public LayerManager(MapView map) {
        this.map = map;
        context = map.getContext();
        store = new LayerStore(context);
        plans = new PlanStore(context);
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = night == Configuration.UI_MODE_NIGHT_YES && new AppSettings(context).isDarkeningMap();
        // Every map is a layer, the built-in one included.
        map.getOverlayManager().getTilesOverlay().setEnabled(false);
        // setBackgroundColor would only colour the built-in tiles, which are off.
        map.setBackground(new ColorDrawable(night == Configuration.UI_MODE_NIGHT_YES ? 0xFF263238 : 0xFFECEFF1));
        map.setTilesScaledToDpi(true);
        map.setMultiTouchControls(true);
        map.setMinZoomLevel(2.0);
        map.setMaxZoomLevel(MAX_ZOOM);
    }

    /** The recorded track of this screen, drawn where the stack says. */
    public void setTrack(TrackOverlay track) {
        this.track = track;
    }

    /** Call again after any change; unchanged layers keep their loaded tiles. */
    public void apply(LayerStack stack) {
        map.getOverlays().removeAll(drawn.values());
        if (track != null) map.getOverlays().remove(track);
        Set<String> wanted = new HashSet<>();
        Set<String> credits = new java.util.LinkedHashSet<>();
        int at = 0;
        for (MapLayer layer : stack.layers) {
            if (!layer.visible) continue;
            if (layer.type == MapLayer.Type.TRACK) {
                if (track == null) continue; // this screen shows none
                track.setOpacity(layer.opacity);
                map.getOverlays().add(at++, track);
                continue;
            }
            wanted.add(layer.id);
            Overlay overlay = drawn.get(layer.id);
            // An image may have been moved or rescaled in the meantime.
            if (overlay == null || layer.type == MapLayer.Type.IMAGE) overlay = create(layer);
            if (overlay == null) {
                wanted.remove(layer.id);
                continue;
            }
            drawn.put(layer.id, overlay);
            setOpacity(layer, overlay);
            map.getOverlays().add(at++, overlay);
            if (layer.type == MapLayer.Type.ONLINE) credits.add(MapSources.online(layer.ref).attribution);
            if (fileCredits.containsKey(layer.id)) credits.add(fileCredits.get(layer.id));
        }
        for (String id : new HashSet<>(drawn.keySet())) {
            if (!wanted.contains(id)) drawn.remove(id).onDetach(map);
        }
        credits.remove("");
        attribution = android.text.TextUtils.join(" | ", credits);
        map.invalidate();
    }

    public String getAttribution() {
        return attribution;
    }

    /** Frees the layers that a detached map would not: those already taken off it. */
    public void clear() {
        drawn.clear();
    }

    public void setOpacity(MapLayer layer) {
        if (layer.type == MapLayer.Type.TRACK && track != null) track.setOpacity(layer.opacity);
        Overlay overlay = drawn.get(layer.id);
        if (overlay != null) setOpacity(layer, overlay);
        map.invalidate();
    }

    private Overlay create(MapLayer layer) {
        switch (layer.type) {
            case ONLINE:
                return tiles(new MapTileProviderBasic(context.getApplicationContext(),
                        MapSources.online(layer.ref).source), null);
            case OFFLINE:
                return offline(layer);
            case IMAGE:
                Plan plan = plans.get(layer.ref);
                return plan != null && plan.isPlaced() ? new PlanOverlay(map, plans, plan) : null;
            default:
                return route(layer);
        }
    }

    /** @param area where to draw, or null for no limit. */
    private Overlay tiles(MapTileProviderBase provider, BoundingBox area) {
        provider.getTileRequestCompleteHandlers().add(map.getTileRequestCompleteHandler());
        return new AreaTilesOverlay(provider, context, area);
    }

    private Overlay offline(MapLayer layer) {
        File file = store.file(layer);
        fileCredits.put(layer.id, MapSources.attribution(file));
        BoundingBox area = MapSources.isSavedArea(file) ? bounds(layer) : null;
        try {
            if (MapSources.isVector(file)) {
                Locale locale = ConfigurationCompat.getLocales(context.getResources().getConfiguration()).get(0);
                VectorOverlay overlay = new VectorOverlay(map,
                        new VectorMap(file, dark, locale == null ? "en" : locale.getLanguage()), area);
                return overlay;
            }
            if (MapSources.canDarken(file)) darkFiles.add(layer.id);
            return tiles(MapSources.offline(context, file), area);
        } catch (IOException e) {
            Log.w(TAG, "Offline map unreadable", e);
            return null;
        }
    }

    private Overlay route(MapLayer layer) {
        Polyline line = new Polyline(map);
        line.getOutlinePaint().setColor(ROUTE_COLOURS[(layer.id.hashCode() & 0x7fffffff) % ROUTE_COLOURS.length]);
        line.getOutlinePaint().setStrokeWidth(5 * context.getResources().getDisplayMetrics().density);
        line.getOutlinePaint().setStrokeCap(Paint.Cap.ROUND);
        line.setInfoWindow(null);
        TripStorage.IO.execute(() -> {
            try (InputStream in = new FileInputStream(store.file(layer))) {
                List<GeoPoint> points = Gpx.read(in);
                map.post(() -> {
                    line.setPoints(points);
                    map.invalidate();
                });
            } catch (IOException e) {
                Log.w(TAG, "Route unreadable", e);
            }
        });
        return line;
    }

    private void setOpacity(MapLayer layer, Overlay overlay) {
        if (overlay instanceof PlanOverlay) {
            ((PlanOverlay) overlay).setOpacity(layer.opacity);
        } else if (overlay instanceof Polyline) {
            ((Polyline) overlay).getOutlinePaint().setAlpha(255 * layer.opacity / 100);
        } else if (overlay instanceof TilesOverlay) {
            if (overlay instanceof VectorOverlay) ((VectorOverlay) overlay).setNamesOpacity(layer.opacity);
            boolean invert = dark && (layer.type == MapLayer.Type.ONLINE
                    ? MapSources.online(layer.ref).canDarken : darkFiles.contains(layer.id));
            ColorMatrix colours = invert ? new ColorMatrix(INVERT.clone()) : new ColorMatrix();
            colours.postConcat(new ColorMatrix(new float[]{1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0,
                    0, 0, 0, layer.opacity / 100f, 0}));
            ((TilesOverlay) overlay).setColorFilter(
                    invert || layer.opacity < 100 ? new ColorMatrixColorFilter(colours) : null);
        }
    }

    /** The area of a layer, or null when it covers the whole world or is not placed yet. */
    public BoundingBox bounds(MapLayer layer) {
        if (layer.type == MapLayer.Type.TRACK) return track == null ? null : track.getTrackBounds();
        if (layer.type == MapLayer.Type.OFFLINE) return MapSources.bounds(store.file(layer));
        if (layer.type == MapLayer.Type.IMAGE) {
            Plan plan = plans.get(layer.ref);
            return plan != null && plan.isPlaced() ? new PlanOverlay(map, plans, plan).getBounds() : null;
        }
        Overlay overlay = drawn.get(layer.id);
        if (overlay instanceof Polyline && !((Polyline) overlay).getActualPoints().isEmpty()) {
            return overlay.getBounds();
        }
        return null;
    }
}
