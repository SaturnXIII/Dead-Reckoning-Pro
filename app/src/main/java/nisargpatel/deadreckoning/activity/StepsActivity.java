package nisargpatel.deadreckoning.activity;

import android.os.Bundle;

import nisargpatel.deadreckoning.R;

/** Live step counters, to compare the counting methods. */
public class StepsActivity extends BaseActivity {

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle(R.string.set_steps);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        if (state == null) {
            getSupportFragmentManager().beginTransaction().replace(android.R.id.content, new StepsFragment()).commit();
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }
}
