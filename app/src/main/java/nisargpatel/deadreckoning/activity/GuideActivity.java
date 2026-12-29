package nisargpatel.deadreckoning.activity;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.adapter.GuideAdapter;
import nisargpatel.deadreckoning.model.GuideItem;

public class GuideActivity extends BaseActivity {

    /** Set when the help opens by itself, before the first use. */
    public static final String FIRST = "first";

    private RecyclerView recyclerView;
    private GuideAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_guide);

        initViews();
        setupToolbar();
        loadGuideItems();
    }

    private void initViews() {
        recyclerView = findViewById(R.id.recyclerViewGuide);
        adapter = new GuideAdapter(new ArrayList<>());
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setAdapter(adapter);
    }

    private void setupToolbar() {
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        if (!getIntent().getBooleanExtra(FIRST, false)) return;
        toolbar.setTitle(R.string.guide_welcome);
        toolbar.setNavigationIcon(null);
        View start = findViewById(R.id.buttonGuideStart);
        start.setVisibility(View.VISIBLE);
        start.setOnClickListener(v -> finish());
        ViewGroup.MarginLayoutParams list = (ViewGroup.MarginLayoutParams) recyclerView.getLayoutParams();
        list.bottomMargin = (int) (88 * getResources().getDisplayMetrics().density); // above the button
        recyclerView.setLayoutParams(list);
    }

    private void loadGuideItems() {
        List<GuideItem> items = new ArrayList<>();

        items.add(new GuideItem(getString(R.string.guide_how_title), getString(R.string.guide_how),
                R.drawable.ic_directions_walk));
        items.add(new GuideItem(getString(R.string.guide_nogps_title), getString(R.string.guide_nogps),
                R.drawable.ic_gps));
        items.add(new GuideItem(getString(R.string.guide_plan_title), getString(R.string.guide_plan),
                R.drawable.ic_layers));
        items.add(new GuideItem(getString(R.string.guide_offline_title), getString(R.string.guide_offline),
                R.drawable.ic_map));
        items.add(new GuideItem(getString(R.string.guide_stride_title), getString(R.string.guide_stride),
                R.drawable.ic_settings));
        items.add(new GuideItem(getString(R.string.guide_history_title), getString(R.string.guide_history),
                R.drawable.ic_history));
        items.add(new GuideItem(getString(R.string.guide_about_title), getString(R.string.guide_about),
                R.drawable.ic_help));
        adapter.updateItems(items);
    }
}
