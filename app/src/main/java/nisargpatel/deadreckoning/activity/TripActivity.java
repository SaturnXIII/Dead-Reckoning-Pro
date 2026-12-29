package nisargpatel.deadreckoning.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.Menu;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;

import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.layer.LayerManager;
import nisargpatel.deadreckoning.layer.LayerStore;
import nisargpatel.deadreckoning.layer.TrackOverlay;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.preferences.AppSettings;
import nisargpatel.deadreckoning.service.TrackingClient;
import nisargpatel.deadreckoning.storage.TripStorage;
import nisargpatel.deadreckoning.view.AltitudeTrack;
import nisargpatel.deadreckoning.view.ElevationProfileView;
import nisargpatel.deadreckoning.view.MapFit;
import nisargpatel.deadreckoning.view.TrackLines;
import nisargpatel.deadreckoning.view.TripText;

/** One saved trip. Right after a recording it also asks for a name, and whether to keep it or go on. */
public class TripActivity extends BaseActivity implements TripActions.Listener {

    private static final String TRIP = "trip_id";
    private static final String FINISHED = "finished";

    private TrackingClient client;
    private TripActions actions;
    private MapView map;
    private MaterialToolbar toolbar;
    private EditText name;
    private boolean finished;
    /** Deleted or being recorded again: its file is no longer this screen's business. */
    private boolean gone;
    private Trip trip;

    static Intent intent(Context c, String tripId, boolean finished) {
        return new Intent(c, TripActivity.class).putExtra(TRIP, tripId).putExtra(FINISHED, finished);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_trip);
        finished = getIntent().getBooleanExtra(FINISHED, false);
        client = new TrackingClient(this, () -> {});
        actions = new TripActions(this, () -> this, client, state, this);
        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        name = findViewById(R.id.editTripName);
        map = findViewById(R.id.tripMap);
        LayerManager layers = new LayerManager(map);
        layers.apply(new LayerStore(this).load());
        ((TextView) findViewById(R.id.textAttribution)).setText(layers.getAttribution());

        String id = getIntent().getStringExtra(TRIP);
        TripStorage storage = new TripStorage(this);
        TripStorage.IO.execute(() -> {
            Trip t = storage.getTrip(id);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (t == null) {
                    Toast.makeText(this, R.string.no_trips, Toast.LENGTH_LONG).show();
                    finish();
                } else {
                    show(t);
                }
            });
        });
    }

    private void show(Trip t) {
        trip = t;
        showTitle();
        text(R.id.textDistance, TripText.distance(this, t.getTotalDistance()));
        text(R.id.textDuration, TripText.duration(t.getDuration()));
        text(R.id.textSteps, TripText.count(this, t.getTotalSteps()));
        text(R.id.textSpeed, getString(R.string.one_decimal, t.getAverageSpeed() * 3.6));

        boolean hasTrack = t.getPathPoints().size() > 1;
        findViewById(R.id.finishedName).setVisibility(finished ? View.VISIBLE : View.GONE);
        findViewById(R.id.finishedButtons).setVisibility(finished ? View.VISIBLE : View.GONE);
        findViewById(R.id.savedButtons).setVisibility(finished ? View.GONE : View.VISIBLE);
        findViewById(R.id.button3d).setVisibility(hasTrack ? View.VISIBLE : View.GONE);
        if (finished) {
            name.setHint(TripText.defaultTitle(this, t));
            if (name.length() == 0) name.setText(t.getName());
            findViewById(R.id.buttonKeep).setOnClickListener(v -> finish());
            findViewById(R.id.buttonGoOn).setOnClickListener(v -> goOn());
            findViewById(R.id.buttonDelete).setOnClickListener(v -> actions.confirmDelete(t));
        } else {
            findViewById(R.id.buttonShare).setOnClickListener(v -> actions.showExport(t));
            findViewById(R.id.button3d).setOnClickListener(v ->
                    startActivity(new Intent(this, Track3DActivity.class).putExtra("trip_id", t.getId())));
            showMenu();
            if (AltitudeTrack.hasAltitudeVariation(t.getPathPoints())) {
                ((ElevationProfileView) findViewById(R.id.elevationProfile)).setPoints(t.getPathPoints());
            }
        }
        if (t.getPathPoints().isEmpty()) {
            map.setVisibility(View.INVISIBLE);
            findViewById(R.id.textAttribution).setVisibility(View.GONE);
            findViewById(R.id.textNoPosition).setVisibility(View.VISIBLE);
        } else {
            drawTrack(t);
        }
    }

    private void showTitle() {
        toolbar.setTitle(finished ? getString(R.string.trip_finished) : TripText.title(this, trip));
        toolbar.setSubtitle(finished ? getString(R.string.trip_saved_info)
                : TripText.date(this, "d MMMM yyyy, HH:mm", trip.getStartTime()));
    }

    private void showMenu() {
        Menu menu = toolbar.getMenu();
        menu.clear();
        menu.add(R.string.rename).setOnMenuItemClickListener(i -> {
            actions.askName(trip);
            return true;
        });
        menu.add(R.string.trip_details).setOnMenuItemClickListener(i -> {
            showDetails();
            return true;
        });
        menu.add(R.string.delete).setOnMenuItemClickListener(i -> {
            actions.confirmDelete(trip);
            return true;
        });
    }

    private void showDetails() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.trip_details)
                .setMessage(getString(R.string.trip_details_format,
                        DateFormat.getDateTimeInstance().format(new Date(trip.getStartTime())),
                        trip.getFormattedDuration(), trip.getTotalDistance(), trip.getTotalSteps(),
                        trip.getTurnEvents().size(), trip.getStartLatitude(), trip.getStartLongitude(),
                        trip.getEndLatitude(), trip.getEndLongitude()))
                .setPositiveButton(R.string.close, null)
                .show();
    }

    private void drawTrack(Trip t) {
        List<GeoPoint> points = t.getPathPoints();
        TrackOverlay track = new TrackOverlay();
        map.getOverlays().add(track);
        boolean byHeight = new AppSettings(this).isTrackColouredByHeight();
        new TrackLines(map, track).show(t, byHeight);
        marker(points.get(0), R.string.start_marker, R.drawable.dot_start);
        marker(points.get(points.size() - 1), R.string.end_marker, R.drawable.dot_end);
        showLegend(t, byHeight && AltitudeTrack.hasAltitudeVariation(points));

        map.post(() -> MapFit.show(map, BoundingBox.fromGeoPoints(points), 32)); // laid out by then
    }

    private void showLegend(Trip t, boolean byHeight) {
        boolean measured = false, estimated = false;
        boolean[] parts = t.getEstimated();
        for (int i = 1; i < parts.length; i++) {
            if (parts[i]) estimated = true;
            else measured = true;
        }
        if (!estimated) return;
        SpannableStringBuilder legend = new SpannableStringBuilder();
        if (measured) legend.append(entry("● ", TrackLines.MEASURED, byHeight)).append(getString(R.string.legend_gps)).append("   ");
        legend.append(entry("•• ", TrackLines.ESTIMATED, byHeight)).append(getString(R.string.legend_estimated));
        TextView view = findViewById(R.id.textLegend);
        view.setText(legend);
        view.setVisibility(View.VISIBLE);
    }

    private static CharSequence entry(String mark, int colour, boolean byHeight) {
        SpannableStringBuilder s = new SpannableStringBuilder(mark);
        if (!byHeight) s.setSpan(new ForegroundColorSpan(colour), 0, s.length(), 0);
        return s;
    }

    private void marker(GeoPoint p, int title, int icon) {
        Marker m = new Marker(map);
        m.setPosition(p);
        m.setTitle(getString(title));
        m.setIcon(ContextCompat.getDrawable(this, icon));
        m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
        map.getOverlays().add(m);
    }

    private void text(int id, String text) {
        ((TextView) findViewById(id)).setText(text);
    }

    /** Stopped too early: the same trip goes on. */
    private void goOn() {
        if (client.get() == null || client.isRecording()) return;
        String typed = name.getText().toString().trim();
        trip.setName(typed.isEmpty() ? null : typed);
        gone = true;
        client.resume(trip);
        finish();
    }

    @Override
    protected void onStart() {
        super.onStart();
        client.connect();
    }

    @Override
    protected void onResume() {
        super.onResume();
        map.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        map.onPause();
        if (!finished || gone || trip == null) return;
        // However the screen is left, the trip is already saved: only its name may be new.
        String typed = name.getText().toString().trim();
        if (!typed.equals(trip.getName() == null ? "" : trip.getName())) actions.rename(trip, typed);
    }

    @Override
    protected void onStop() {
        super.onStop();
        client.disconnect();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        actions.saveState(out);
    }

    @Override
    protected void onDestroy() {
        map.onDetach();
        super.onDestroy();
    }

    @Override
    public void onRenamed() {
        showTitle();
    }

    @Override
    public void onDeleted() {
        gone = true;
        finish();
    }
}
