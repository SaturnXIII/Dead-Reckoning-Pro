package nisargpatel.deadreckoning.activity;

import android.os.Bundle;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.Lifecycle;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;

import nisargpatel.deadreckoning.R;

/** The four tabs. The map stays loaded behind the others. */
public class MainContainerActivity extends BaseActivity {

    private static final String KEY_TAB = "tab";
    private static final String MAP = "map", HISTORY = "history", CALIBRATION = "calibration", SETTINGS = "settings";

    private String shown = MAP;
    private MaterialToolbar toolbar;
    private final OnBackPressedCallback backToMap = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            ((BottomNavigationView) findViewById(R.id.bottomNavigation)).setSelectedItemId(R.id.nav_map);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main_container);
        toolbar = findViewById(R.id.toolbar);
        getOnBackPressedDispatcher().addCallback(this, backToMap);
        // After a theme change Android restores the fragments: adding them again would stack maps.
        if (getSupportFragmentManager().findFragmentByTag(MAP) == null) {
            getSupportFragmentManager().beginTransaction().add(R.id.fragmentContainer, new MapFragment(), MAP).commit();
        }
        if (state != null) shown = state.getString(KEY_TAB, MAP);
        showBar();

        BottomNavigationView nav = findViewById(R.id.bottomNavigation);
        nav.setSelectedItemId(HISTORY.equals(shown) ? R.id.nav_history
                : CALIBRATION.equals(shown) ? R.id.nav_calibrate
                : SETTINGS.equals(shown) ? R.id.nav_settings : R.id.nav_map);
        nav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            show(id == R.id.nav_history ? HISTORY : id == R.id.nav_calibrate ? CALIBRATION
                    : id == R.id.nav_settings ? SETTINGS : MAP);
            return true;
        });
    }

    private void show(String tab) {
        if (tab.equals(shown)) return;
        FragmentManager fm = getSupportFragmentManager();
        FragmentTransaction change = fm.beginTransaction().setTransition(FragmentTransaction.TRANSIT_FRAGMENT_FADE);
        Fragment old = fm.findFragmentByTag(shown);
        if (old != null) change.hide(old).setMaxLifecycle(old, Lifecycle.State.STARTED);
        Fragment next = fm.findFragmentByTag(tab);
        if (next == null) change.add(R.id.fragmentContainer, create(tab), tab);
        else change.show(next).setMaxLifecycle(next, Lifecycle.State.RESUMED);
        change.commit();
        shown = tab;
        showBar();
    }

    private static Fragment create(String tab) {
        return HISTORY.equals(tab) ? new HistoryFragment()
                : CALIBRATION.equals(tab) ? new CalibrationFragment() : new SettingsFragment();
    }

    private void showBar() {
        toolbar.setVisibility(MAP.equals(shown) ? View.GONE : View.VISIBLE);
        toolbar.setTitle(HISTORY.equals(shown) ? R.string.nav_history
                : CALIBRATION.equals(shown) ? R.string.nav_calibrate : R.string.nav_settings);
        backToMap.setEnabled(!MAP.equals(shown));
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(KEY_TAB, shown);
    }
}
