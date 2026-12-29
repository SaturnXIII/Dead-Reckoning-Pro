package nisargpatel.deadreckoning.plan;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;

import org.osmdroid.util.GeoPoint;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.activity.BaseActivity;
import nisargpatel.deadreckoning.geo.Geo;
import nisargpatel.deadreckoning.layer.LayerStack;
import nisargpatel.deadreckoning.layer.LayerStore;
import nisargpatel.deadreckoning.layer.MapLayer;
import nisargpatel.deadreckoning.sensor.DeadReckoningEngine;
import nisargpatel.deadreckoning.service.TrackingClient;
import nisargpatel.deadreckoning.service.TrackingService;

/** One image: set its scale, measure on it, place it in the world and follow the recording. */
public class PlanActivity extends BaseActivity implements TrackingService.Listener {

    private enum Mode { BROWSE, SCALE, MEASURE, PLACE }

    private PlanStore store;
    private Plan plan;
    private PlanView view;
    private TextView hint;
    private TrackingClient client;
    private Mode mode = Mode.BROWSE;
    private final List<double[]> points = new ArrayList<>();

    private final ActivityResultLauncher<String> locationRequest = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) toast(getString(R.string.plan_no_location));
            });
    private double[] picked;
    private final ActivityResultLauncher<Intent> mapPoint = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null || picked == null) return;
                addPoint(picked[0], picked[1],
                        result.getData().getDoubleExtra(PointPickerActivity.LAT, 0),
                        result.getData().getDoubleExtra(PointPickerActivity.LON, 0));
            });

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new PlanStore(this);
        plan = store.get(getIntent().getStringExtra("plan_id"));
        if (plan == null) {
            finish();
            return;
        }
        setTitle(plan.name);
        client = new TrackingClient(this, this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        hint = new TextView(this);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        hint.setPadding(pad, pad, pad, pad);
        root.addView(hint);

        view = new PlanView(this);
        view.setPlan(store, plan);
        view.setOnTap(this::onTap);
        root.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        button(bar, R.string.plan_scale, () -> setMode(Mode.SCALE));
        button(bar, R.string.plan_measure, () -> {
            if (plan.hasScale()) setMode(Mode.MEASURE);
            else toast(getString(R.string.plan_scale_first));
        });
        button(bar, R.string.plan_place, () -> setMode(Mode.PLACE));
        button(bar, R.string.plan_on_map, this::showOnWorldMap);
        root.addView(bar);
        setContentView(root);

        if (state != null) picked = state.getDoubleArray("picked");
        // A new image first needs a known distance, otherwise nothing on it can be sized.
        setMode(plan.hasScale() ? Mode.BROWSE : Mode.SCALE);
    }

    private void button(LinearLayout bar, int text, Runnable action) {
        MaterialButton b = new MaterialButton(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(text);
        b.setTextSize(12);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(v -> action.run());
        bar.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void setMode(Mode next) {
        mode = next;
        points.clear();
        view.setMeasure(points, null);
        hint.setText(next == Mode.SCALE ? R.string.plan_hint_scale
                : next == Mode.MEASURE ? R.string.plan_hint_measure
                : next == Mode.PLACE ? R.string.plan_hint_place : R.string.plan_hint_browse);
    }

    private void onTap(double x, double y) {
        if (mode == Mode.SCALE || mode == Mode.MEASURE) {
            if (points.size() == 2) points.clear();
            points.add(new double[]{x, y});
            String label = null;
            if (points.size() == 2) {
                double[] a = points.get(0), b = points.get(1);
                if (mode == Mode.SCALE) askDistance(a, b);
                else label = getString(R.string.metres, Math.hypot(b[0] - a[0], b[1] - a[1]) * plan.metersPerPixel);
            }
            view.setMeasure(points, label);
        } else if (mode == Mode.PLACE) {
            place(x, y);
        } else {
            describe(x, y);
        }
    }

    private void askDistance(double[] a, double[] b) {
        EditText input = number(null);
        new AlertDialog.Builder(this)
                .setTitle(R.string.plan_distance_title)
                .setView(input)
                .setPositiveButton(R.string.save, (d, w) -> {
                    try {
                        plan.metersPerPixel = PlanGeometry.metersPerPixel(a[0], a[1], b[0], b[1], parse(input));
                        // Points that gave the previous scale would contradict this one.
                        while (plan.points.size() > 1) plan.points.remove(plan.points.size() - 1);
                        save();
                        setMode(Mode.BROWSE);
                        refresh();
                    } catch (IllegalArgumentException e) {
                        toast(getString(R.string.invalid_value));
                        setMode(Mode.SCALE);
                    }
                })
                .setNegativeButton(R.string.cancel, (d, w) -> setMode(Mode.SCALE))
                .show();
    }

    /** Asks where the tapped spot of the image is in the world. */
    private void place(double x, double y) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        boolean recording = client.isRecording();
        labels.add(getString(R.string.plan_pick_on_map));
        actions.add(() -> {
            picked = new double[]{x, y};
            double[] centre = plan.isPlaced() && !plan.approximate ? plan.geoAt(x, y) : currentPosition();
            Intent pick = new Intent(this, PointPickerActivity.class).putExtra(PointPickerActivity.WITHOUT_PLAN, plan.id);
            if (centre != null) {
                pick.putExtra(PointPickerActivity.LAT, centre[0]).putExtra(PointPickerActivity.LON, centre[1]);
            }
            mapPoint.launch(pick);
        });
        labels.add(getString(R.string.plan_use_location));
        actions.add(() -> {
            double[] here = currentPosition();
            if (here != null) addPoint(x, y, here[0], here[1]);
            else if (!hasLocation()) locationRequest.launch(Manifest.permission.ACCESS_FINE_LOCATION);
            else toast(getString(R.string.searching_gps));
        });
        labels.add(getString(R.string.plan_enter_coordinates));
        actions.add(() -> askCoordinates(x, y));
        if (recording && plan.isPlaced()) {
            labels.add(getString(R.string.plan_correct_track));
            actions.add(() -> {
                double[] g = plan.geoAt(x, y);
                client.get().setPosition(g[0], g[1]);
                setMode(Mode.BROWSE);
            });
        }
        labels.add(getString(R.string.plan_no_coordinates));
        actions.add(() -> setLocalAnchor(x, y));
        if (!plan.points.isEmpty()) {
            labels.add(getString(R.string.plan_clear_points, plan.points.size()));
            actions.add(() -> {
                plan.points.clear();
                save();
                refresh();
            });
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.plan_place_title)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void addPoint(double x, double y, double lat, double lon) {
        double error;
        try {
            error = plan.addPoint(x, y, lat, lon);
        } catch (IllegalArgumentException e) {
            toast(getString(R.string.plan_points_too_close));
            return;
        }
        save();
        refresh();
        if (!Double.isNaN(error)) {
            toast(getString(R.string.plan_placed, plan.points.size(), error));
            setMode(Mode.BROWSE);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.plan_one_point_title)
                .setMessage(R.string.plan_one_point)
                .setPositiveButton(R.string.plan_second_point, (d, w) -> setMode(Mode.PLACE))
                .setNegativeButton(R.string.plan_north_title, (d, w) -> askNorth())
                .show();
    }

    private void askCoordinates(double x, double y) {
        EditText input = new EditText(this);
        input.setHint("48.85660, 2.35220");
        new AlertDialog.Builder(this)
                .setTitle(R.string.plan_enter_coordinates)
                .setView(input)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String[] parts = input.getText().toString().trim().split("[,;\\s]+");
                    try {
                        double lat = Double.parseDouble(parts[0]);
                        double lon = Double.parseDouble(parts[1]);
                        if (!(Math.abs(lat) <= 90 && Math.abs(lon) <= 180)) throw new NumberFormatException();
                        addPoint(x, y, lat, lon);
                    } catch (RuntimeException e) {
                        toast(getString(R.string.invalid_value));
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void setLocalAnchor(double x, double y) {
        DeadReckoningEngine engine = client.isRecording() ? client.get().getEngine() : null;
        plan.anchorSet = true;
        plan.anchorGeo = false;
        plan.points.clear();
        plan.anchorX = x;
        plan.anchorY = y;
        plan.anchorLocalX = engine == null ? 0 : engine.getX();
        plan.anchorLocalY = engine == null ? 0 : engine.getY();
        plan.anchorTripId = engine == null ? null : engine.getTrip().getId();
        askNorth();
    }

    private void askNorth() {
        EditText input = number(String.valueOf(Math.round(plan.northDeg)));
        new AlertDialog.Builder(this)
                .setTitle(R.string.plan_north_title)
                .setView(input)
                .setPositiveButton(R.string.save, (d, w) -> {
                    double north = parse(input);
                    if (!Double.isNaN(north)) plan.northDeg = Geo.normalize(north);
                })
                .setOnDismissListener(d -> {
                    save();
                    setMode(Mode.BROWSE);
                    refresh();
                })
                .show();
    }

    private void describe(double x, double y) {
        if (!plan.hasScale()) return;
        StringBuilder text = new StringBuilder();
        double[] me = myPixel();
        if (me != null) {
            double[] m = PlanGeometry.toMetres(x, y, me[0], me[1], plan.northDeg, plan.metersPerPixel);
            text.append(getString(R.string.plan_from_me, Math.hypot(m[0], m[1]),
                    Geo.normalize(Math.toDegrees(Math.atan2(m[0], m[1])))));
        }
        if (plan.anchorSet && plan.anchorGeo) {
            double[] g = plan.geoAt(x, y);
            text.append(text.length() > 0 ? "\n" : "").append(getString(R.string.coordinates_value, g[0], g[1]));
        }
        hint.setText(text.length() > 0 ? text : getString(R.string.plan_hint_browse));
    }

    /** Where the recording (or the phone) is, in coordinates. */
    private double[] currentPosition() {
        if (client.isRecording()) return client.get().getEngine().getPosition();
        if (!hasLocation()) return null;
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        Location best = null;
        try {
            for (String provider : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
        } catch (SecurityException e) {
            return null;
        }
        return best == null ? null : new double[]{best.getLatitude(), best.getLongitude()};
    }

    private boolean hasLocation() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean localAnchorMatches(DeadReckoningEngine engine) {
        return plan.anchorTripId == null || plan.anchorTripId.equals(engine.getTrip().getId());
    }

    private double[] myPixel() {
        if (!plan.anchorSet || !plan.hasScale()) return null;
        if (plan.anchorGeo) {
            double[] p = currentPosition();
            return p == null ? null : plan.pixelOfGeo(p[0], p[1]);
        }
        if (!client.isRecording()) return null;
        DeadReckoningEngine e = client.get().getEngine();
        if (!localAnchorMatches(e)) return null;
        return PlanGeometry.toPixel(e.getX() - plan.anchorLocalX, e.getY() - plan.anchorLocalY,
                plan.anchorX, plan.anchorY, plan.northDeg, plan.metersPerPixel);
    }

    private void refresh() {
        DeadReckoningEngine engine = client.isRecording() ? client.get().getEngine() : null;
        // A "just here" anchor placed before Start belongs to the recording that follows.
        if (engine != null && plan.anchorSet && !plan.anchorGeo && plan.anchorTripId == null) {
            plan.anchorTripId = engine.getTrip().getId();
            save();
        }
        List<double[]> track = new ArrayList<>();
        if (engine != null && plan.anchorSet && !plan.anchorGeo && plan.hasScale() && localAnchorMatches(engine)) {
            for (double[] p : engine.getLocalPath()) {
                track.add(PlanGeometry.toPixel(p[0] - plan.anchorLocalX, p[1] - plan.anchorLocalY,
                        plan.anchorX, plan.anchorY, plan.northDeg, plan.metersPerPixel));
            }
        } else if (engine != null && plan.isPlaced()) {
            List<GeoPoint> path = engine.getTrip().getPathPoints();
            int stride = Math.max(1, path.size() / 2000);
            for (int i = 0; i < path.size(); i += stride) {
                track.add(plan.pixelOfGeo(path.get(i).getLatitude(), path.get(i).getLongitude()));
            }
        }
        double[] me = myPixel();
        double radius = engine != null && plan.hasScale() ? engine.getUncertainty() / plan.metersPerPixel : 0;
        List<double[]> marks = new ArrayList<>(plan.points);
        if (marks.isEmpty() && plan.anchorSet && !plan.approximate) marks.add(new double[]{plan.anchorX, plan.anchorY});
        view.setLocation(marks, me, radius, track);
    }

    /** As the main map; the map screen gives an image without coordinates a provisional place. */
    private void showOnWorldMap() {
        if (!plan.hasScale()) {
            toast(getString(R.string.plan_scale_first));
            return;
        }
        LayerStore layers = new LayerStore(this);
        LayerStack stack = layers.load();
        for (MapLayer layer : stack.layers) {
            if (plan.id.equals(layer.ref)) {
                stack.setMain(layer.id);
                layers.save(stack);
                layers.setFocus(layer.id);
                break;
            }
        }
        finish();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putDoubleArray("picked", picked);
    }

    private void save() {
        try {
            store.save(plan);
        } catch (IOException e) {
            toast(getString(R.string.error, e.getMessage()));
        }
    }

    private EditText number(String value) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(value);
        return input;
    }

    private static double parse(EditText input) {
        try {
            return Double.parseDouble(input.getText().toString().trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onTrackingChanged() {
        refresh();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (client != null) {
            client.connect();
            refresh();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (client != null) client.disconnect();
    }
}
