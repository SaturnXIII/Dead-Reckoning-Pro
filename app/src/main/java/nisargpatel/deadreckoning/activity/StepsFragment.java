package nisargpatel.deadreckoning.activity;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.preferences.AppSettings;
import nisargpatel.deadreckoning.preferences.StepCounterPreferences;
import nisargpatel.deadreckoning.sensor.StepDetector;
import nisargpatel.deadreckoning.service.TrackingClient;
import nisargpatel.deadreckoning.service.TrackingService;
import nisargpatel.deadreckoning.stepcounting.StaticStepCounter;

/** Compares the three counting methods; while recording, shows the recording's totals. */
public class StepsFragment extends Fragment implements SensorEventListener, TrackingService.Listener {

    private TrackingClient client;
    private SensorManager sensors;
    private StepCounterPreferences.StepMode mode;
    private float stride;

    private StepDetector dynamic = new StepDetector();
    private final StaticStepCounter fixed = new StaticStepCounter(2, 1.9);
    private int android;

    private TextView textSteps, textDistance, textMode, textDynamic, textAndroid, textStatic, textAcc;
    private ProgressBar progress;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_steps, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle state) {
        super.onViewCreated(v, state);
        client = new TrackingClient(requireContext(), this);
        sensors = (SensorManager) requireContext().getSystemService(Context.SENSOR_SERVICE);
        textSteps = v.findViewById(R.id.textSteps);
        textDistance = v.findViewById(R.id.textDistance);
        textMode = v.findViewById(R.id.textModeUsed);
        textDynamic = v.findViewById(R.id.textDynamicCounter);
        textAndroid = v.findViewById(R.id.textAndroidCounter);
        textStatic = v.findViewById(R.id.textStaticCounter);
        textAcc = v.findViewById(R.id.textInstantAcc);
        progress = v.findViewById(R.id.progressAcc);
    }

    @Override
    public void onStart() {
        super.onStart();
        client.connect();
    }

    @Override
    public void onStop() {
        super.onStop();
        client.disconnect();
    }

    @Override
    public void onResume() {
        super.onResume();
        mode = new StepCounterPreferences(requireContext()).getStepMode();
        stride = new AppSettings(requireContext()).getStrideLength();
        int name = mode == StepCounterPreferences.StepMode.ANDROID ? R.string.android_mode
                : mode == StepCounterPreferences.StepMode.STATIC ? R.string.static_mode : R.string.dynamic_mode;
        textMode.setText(getString(R.string.mode_format, getString(name)));
        register(Sensor.TYPE_LINEAR_ACCELERATION);
        register(Sensor.TYPE_STEP_DETECTOR);
        update();
    }

    private void register(int type) {
        Sensor s = sensors.getDefaultSensor(type);
        if (s != null) sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME);
    }

    @Override
    public void onPause() {
        super.onPause();
        sensors.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_STEP_DETECTOR) {
            android++;
        } else {
            double m = Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
            dynamic.detect(m, e.timestamp);
            fixed.findStep(m);
            textAcc.setText(getString(R.string.acceleration, m));
            progress.setProgress((int) Math.min(m * 2, 20));
        }
        update();
    }

    private void update() {
        textDynamic.setText(String.valueOf(dynamic.getStepCount()));
        textStatic.setText(String.valueOf(fixed.getStepCount()));
        textAndroid.setText(String.valueOf(android));
        if (client.isRecording()) return;
        int steps = mode == StepCounterPreferences.StepMode.ANDROID ? android
                : mode == StepCounterPreferences.StepMode.STATIC ? fixed.getStepCount() : dynamic.getStepCount();
        textSteps.setText(String.valueOf(steps));
        textDistance.setText(getString(R.string.metres, (double) steps * stride));
    }

    @Override
    public void onTrackingChanged() {
        if (getView() == null || !client.isRecording()) return;
        textSteps.setText(String.valueOf(client.get().getEngine().getStepCount()));
        textDistance.setText(getString(R.string.metres, client.get().getEngine().getDistance()));
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
