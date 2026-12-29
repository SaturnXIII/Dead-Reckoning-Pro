package nisargpatel.deadreckoning.plan;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;

import org.osmdroid.api.IGeoPoint;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.activity.BaseActivity;
import nisargpatel.deadreckoning.layer.LayerManager;
import nisargpatel.deadreckoning.layer.LayerStack;
import nisargpatel.deadreckoning.layer.LayerStore;
import nisargpatel.deadreckoning.layer.MapLayer;
import nisargpatel.deadreckoning.map.MapSources;

/** The user moves the map under a cross to the place they tapped on an image. */
public class PointPickerActivity extends BaseActivity {

    public static final String LAT = "lat";
    public static final String LON = "lon";
    /** The image being placed: it must not cover the map it is compared with. */
    public static final String WITHOUT_PLAN = "without_plan";
    /** What the point is being chosen for, when it is not a place on an image. */
    public static final String TITLE = "title";
    public static final String HINT = "hint";

    private MapView map;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(getIntent().getIntExtra(TITLE, R.string.plan_pick_on_map));
        FrameLayout root = new FrameLayout(this);
        map = new MapView(this);
        root.addView(map);

        int dp = (int) getResources().getDisplayMetrics().density;
        ImageView cross = new ImageView(this);
        cross.setImageResource(R.drawable.ic_crosshair);
        root.addView(cross, new FrameLayout.LayoutParams(48 * dp, 48 * dp, Gravity.CENTER));

        TextView hint = new TextView(this);
        hint.setText(getIntent().getIntExtra(HINT, R.string.plan_pick_hint));
        hint.setPadding(12 * dp, 12 * dp, 12 * dp, 12 * dp);
        hint.setBackgroundColor(androidx.core.content.ContextCompat.getColor(this, R.color.cardBackground));
        root.addView(hint, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        MaterialButton done = new MaterialButton(this);
        done.setText(R.string.plan_pick_done);
        done.setOnClickListener(v -> {
            IGeoPoint c = map.getMapCenter();
            setResult(RESULT_OK, new Intent().putExtra(LAT, c.getLatitude()).putExtra(LON, c.getLongitude()));
            finish();
        });
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = 16 * dp;
        root.addView(done, bottom);
        setContentView(root);

        LayerStack stack = new LayerStore(this).load();
        String without = getIntent().getStringExtra(WITHOUT_PLAN);
        for (MapLayer l : stack.layers) if (l.ref.equals(without)) l.visible = false;
        if (stack.getMain() == null) {
            // The image was the only map: compare it with the built-in one.
            MapSources.Online osm = MapSources.ONLINE.get(0);
            stack.layers.add(0, new MapLayer(MapLayer.Type.ONLINE, osm.name, osm.key));
        }
        new LayerManager(map).apply(stack);
        boolean known = getIntent().hasExtra(LAT);
        map.getController().setZoom(known ? 18.0 : 5.0);
        map.getController().setCenter(new GeoPoint(getIntent().getDoubleExtra(LAT, 46.5),
                getIntent().getDoubleExtra(LON, 2.5)));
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
}
