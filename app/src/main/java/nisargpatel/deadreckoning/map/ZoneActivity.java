package nisargpatel.deadreckoning.map;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;

import org.osmdroid.events.DelayedMapListener;
import org.osmdroid.events.MapListener;
import org.osmdroid.events.ScrollEvent;
import org.osmdroid.events.ZoomEvent;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;

import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.activity.BaseActivity;
import nisargpatel.deadreckoning.layer.LayerManager;
import nisargpatel.deadreckoning.layer.LayerStack;
import nisargpatel.deadreckoning.layer.MapLayer;

/** Choose an area by framing it, and keep it for use without a network. */
public class ZoneActivity extends BaseActivity implements ZoneDownload.Listener {

    public static final String LAT = "lat";
    public static final String LON = "lon";
    public static final String ZOOM = "zoom";
    private static final int[] DETAIL = {14, 16, 17, 18, 19};
    private static final int[] WORLD_DETAIL = {12, 14};

    private final List<MapSources.Online> maps = new ArrayList<>();
    private MapView map;
    private LayerManager layers;
    private Spinner mapChoice, detailChoice;
    private TextView info, credits;
    private ProgressBar progress;
    private MaterialButton button;
    private ZoneDownload download;
    private boolean worldDetail;

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(R.string.zone_title);
        setContentView(R.layout.activity_zone);
        map = findViewById(R.id.mapZone);
        mapChoice = findViewById(R.id.spinnerZoneMap);
        detailChoice = findViewById(R.id.spinnerZoneDetail);
        info = findViewById(R.id.textZoneInfo);
        credits = findViewById(R.id.textZoneCredits);
        progress = findViewById(R.id.progressZone);
        button = findViewById(R.id.buttonZone);
        layers = new LayerManager(map);
        ZoneDownload.cleanUp(this);

        List<String> names = new ArrayList<>();
        for (MapSources.Online o : MapSources.ONLINE) {
            if (!o.downloadable) continue;
            maps.add(o);
            names.add(o.name);
        }
        maps.add(0, MapSources.WORLD);
        names.add(0, getString(R.string.zone_world));
        fill(mapChoice, names.toArray(new String[0]));
        fillDetail();

        map.getController().setZoom(Math.max(6, getIntent().getDoubleExtra(ZOOM, 14)));
        map.getController().setCenter(new GeoPoint(getIntent().getDoubleExtra(LAT, 46.5),
                getIntent().getDoubleExtra(LON, 2.5)));
        map.addMapListener(new DelayedMapListener(new MapListener() {
            @Override
            public boolean onScroll(ScrollEvent event) {
                show();
                return false;
            }

            @Override
            public boolean onZoom(ZoomEvent event) {
                show();
                return false;
            }
        }, 150));
        map.addOnFirstLayoutListener((v, l, t, r, b) -> {
            if (download != null) map.zoomToBoundingBox(download.getArea(), false);
            show();
        });
        map.setOnTouchListener((v, e) -> download != null); // the area is fixed once it is loading
        button.setOnClickListener(v -> press());

        download = ZoneDownload.getCurrent();
        if (download != null) download.setListener(this);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (download == null) finish();
                else confirmStop(true);
            }
        });
        show();
    }

    private void fill(Spinner spinner, String[] items) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (parent == mapChoice) {
                    showMap();
                    if (chosenMap().vector != worldDetail) fillDetail();
                }
                show();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void fillDetail() {
        worldDetail = chosenMap().vector;
        fill(detailChoice, getResources().getStringArray(worldDetail ? R.array.zone_detail_world : R.array.zone_detail));
        detailChoice.setSelection(1);
    }

    private MapSources.Online chosenMap() {
        return maps.get(Math.max(0, mapChoice.getSelectedItemPosition()));
    }

    private int chosenZoom() {
        return (worldDetail ? WORLD_DETAIL : DETAIL)[Math.max(0, detailChoice.getSelectedItemPosition())];
    }

    private void showMap() {
        LayerStack stack = new LayerStack();
        // The world map is only drawn once saved; the online one shows the same data.
        MapSources.Online shown = chosenMap().vector ? MapSources.ONLINE.get(0) : chosenMap();
        MapLayer layer = new MapLayer(MapLayer.Type.ONLINE, shown.name, shown.key);
        layer.id = shown.key; // the same one again when nothing changed
        stack.add(layer);
        layers.apply(stack);
        credits.setText(layers.getAttribution());
    }

    private void press() {
        if (download == null) {
            long size = ZoneDownload.estimateBytes(chosenMap(), map.getBoundingBox(), chosenZoom(), true);
            if (getFilesDir().getUsableSpace() < size * 3 / 2 + 50_000_000) {
                Toast.makeText(this, R.string.zone_no_space, Toast.LENGTH_LONG).show();
                return;
            }
            download = new ZoneDownload(this, chosenMap(), map.getBoundingBox(), chosenZoom());
            download.setListener(this);
            download.start();
            show();
        } else if (download.getState() == ZoneDownload.State.FAILED) {
            download.start();
            show();
        } else {
            confirmStop(false);
        }
    }

    private void confirmStop(boolean leave) {
        new AlertDialog.Builder(this)
                .setMessage(R.string.zone_stop_confirm)
                .setPositiveButton(R.string.zone_stop, (d, w) -> {
                    if (download != null) download.cancel();
                    download = null;
                    if (leave) finish();
                    else show();
                })
                .setNegativeButton(R.string.zone_go_on, null)
                .show();
    }

    @Override
    public void onDownloadChanged(ZoneDownload changed) {
        if (changed != download || isFinishing()) return;
        if (changed.getState() == ZoneDownload.State.DONE) {
            Toast.makeText(this, R.string.zone_done, Toast.LENGTH_LONG).show();
            finish(); // the map then opens on the new layer
            return;
        }
        if (changed.getState() == ZoneDownload.State.EMPTY || changed.getState() == ZoneDownload.State.TOO_HEAVY) {
            download = null;
            new AlertDialog.Builder(this).setMessage(changed.getState() == ZoneDownload.State.EMPTY
                            ? R.string.zone_empty : R.string.zone_too_heavy).setPositiveButton(R.string.okay, null).show();
        }
        show();
    }

    private void show() {
        boolean active = download != null;
        boolean failed = active && download.getState() == ZoneDownload.State.FAILED;
        mapChoice.setEnabled(!active);
        detailChoice.setEnabled(!active);
        progress.setVisibility(active ? View.VISIBLE : View.GONE);
        if (active && !failed) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (active) {
            progress.setProgress(download.getPercent());
            info.setText(failed ? getString(R.string.zone_interrupted, download.getPercent())
                    : getString(R.string.zone_progress, download.getPercent(),
                    Formatter.formatShortFileSize(this, download.getBytes())));
            button.setText(failed ? R.string.zone_retry : R.string.zone_stop);
            button.setEnabled(true);
            return;
        }
        button.setText(R.string.zone_start);
        boolean ready = map.getWidth() > 0;
        boolean fits = ready && ZoneDownload.count(map.getBoundingBox(), chosenZoom()) 
                <= ZoneDownload.maxTiles(chosenMap());
        button.setEnabled(fits);
        if (!ready) info.setText("");
        else if (!fits) info.setText(R.string.zone_too_large);
        else if (chosenMap().vector) info.setText(getString(R.string.zone_size_range, size(false), size(true)));
        else info.setText(getString(R.string.zone_size, size(true)));
    }

    private String size(boolean town) {
        return Formatter.formatShortFileSize(this,
                ZoneDownload.estimateBytes(chosenMap(), map.getBoundingBox(), chosenZoom(), town));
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
    }

    @Override
    protected void onDestroy() {
        if (download != null) {
            download.setListener(null);
            if (isFinishing() && download.getState() != ZoneDownload.State.DONE) download.cancel();
        }
        super.onDestroy();
    }
}
