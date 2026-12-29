package nisargpatel.deadreckoning.activity;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;

import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.model.MarkerType;
import nisargpatel.deadreckoning.storage.MarkerStorage;

/** The user's markers on the map: a tap on one shows it, to change or delete it. */
class UserMarkers {

    private static final int PER_ROW = 6;

    private final Context context;
    private final MapView map;
    private final MarkerStorage storage;
    private final List<Marker> pins = new ArrayList<>();

    UserMarkers(MapView map) {
        this.map = map;
        context = map.getContext();
        storage = new MarkerStorage(context);
        for (nisargpatel.deadreckoning.model.Marker m : storage.getAllMarkers()) show(m);
    }

    /** A pin with a symbol in its head. */
    static Drawable icon(Context context, MarkerType type) {
        Drawable pin = ContextCompat.getDrawable(context, R.drawable.ic_marker);
        LayerDrawable icon = new LayerDrawable(new Drawable[]{pin, ContextCompat.getDrawable(context, type.icon)});
        float dp = context.getResources().getDisplayMetrics().density;
        // 18 dp around the centre of the head, in a pin of 35 x 45 dp.
        icon.setLayerInset(1, Math.round(8.5f * dp), Math.round(8.25f * dp), Math.round(8.5f * dp), Math.round(18.75f * dp));
        return icon;
    }

    private String nameOf(nisargpatel.deadreckoning.model.Marker m) {
        String label = m.getLabel();
        return label == null || label.isEmpty() ? context.getString(m.getType().name) : label;
    }

    private void show(nisargpatel.deadreckoning.model.Marker m) {
        Marker pin = new Marker(map);
        pin.setPosition(new GeoPoint(m.getLatitude(), m.getLongitude()));
        pin.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
        update(pin, m);
        pin.setOnMarkerClickListener((clicked, view) -> {
            open(clicked, m);
            return true;
        });
        map.getOverlays().add(pin);
        pins.add(pin);
        map.invalidate();
    }

    private void update(Marker pin, nisargpatel.deadreckoning.model.Marker m) {
        pin.setTitle(nameOf(m));
        pin.setIcon(icon(context, m.getType()));
        map.invalidate();
    }

    private void open(Marker pin, nisargpatel.deadreckoning.model.Marker m) {
        String type = context.getString(m.getType().name);
        new AlertDialog.Builder(context)
                .setTitle(nameOf(m))
                .setMessage(type.equals(nameOf(m)) ? null : type)
                .setView(PlaceView.of(context, m.getLatitude(), m.getLongitude()))
                .setPositiveButton(R.string.close, null)
                .setNegativeButton(R.string.marker_change, (d, w) -> edit(R.string.marker_change_title, m.getType(), m.getLabel(), pin.getPosition(), null, (t, label) -> {
                    m.setType(t);
                    m.setLabel(label);
                    storage.updateMarker(m);
                    update(pin, m);
                }))
                .setNeutralButton(R.string.delete, (d, w) -> {
                    storage.deleteMarker(m.getId());
                    map.getOverlays().remove(pin);
                    pins.remove(pin);
                    map.invalidate();
                    toast(R.string.marker_deleted);
                })
                .show();
    }

    /** Asks for the symbol and the name of a new marker. */
    void add(GeoPoint p, Runnable closed) {
        edit(R.string.add_marker, MarkerType.POINT, null, p, closed, (type, label) -> {
            nisargpatel.deadreckoning.model.Marker m =
                    new nisargpatel.deadreckoning.model.Marker(p.getLatitude(), p.getLongitude(), type, label);
            storage.saveMarker(m);
            show(m);
            toast(R.string.marker_added);
        });
    }

    private interface Edited {
        void save(MarkerType type, String label);
    }

    private void edit(int title, MarkerType current, String label, GeoPoint place, Runnable closed, Edited edited) {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_marker, null);
        EditText name = view.findViewById(R.id.editMarkerLabel);
        name.setText(label);
        View row = view.findViewById(R.id.rowPlace);
        if (place == null) row.setVisibility(View.GONE);
        else PlaceView.bind(row, place.getLatitude(), place.getLongitude());
        MarkerType[] selected = {current};
        fillTypes(view.findViewById(R.id.markerTypes), selected);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(view)
                .setPositiveButton(R.string.save, (d, w) -> edited.save(selected[0], name.getText().toString().trim()))
                .setNegativeButton(R.string.cancel, null)
                .create();
        if (closed != null) dialog.setOnDismissListener(d -> closed.run());
        dialog.show();
    }

    private void fillTypes(LinearLayout grid, MarkerType[] selected) {
        float dp = context.getResources().getDisplayMetrics().density;
        ColorStateList tint = ContextCompat.getColorStateList(context, R.color.marker_type_tint);
        List<View> cells = new ArrayList<>();
        LinearLayout row = null;
        for (MarkerType type : MarkerType.values()) {
            if (cells.size() % PER_ROW == 0) {
                row = new LinearLayout(context);
                grid.addView(row);
            }
            ImageView cell = new ImageView(context);
            cell.setImageResource(type.icon);
            cell.setImageTintList(tint);
            cell.setScaleType(ImageView.ScaleType.CENTER);
            cell.setBackgroundResource(R.drawable.marker_type_background);
            cell.setContentDescription(context.getString(type.name));
            cell.setSelected(type == selected[0]);
            cell.setOnClickListener(v -> {
                selected[0] = type;
                for (View c : cells) c.setSelected(c == v);
            });
            cells.add(cell);
            row.addView(cell, new LinearLayout.LayoutParams(0, Math.round(44 * dp), 1));
        }
    }

    void clear() {
        map.getOverlays().removeAll(pins);
        pins.clear();
        storage.clearAllMarkers();
        map.invalidate();
    }

    private void toast(int text) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
    }
}
