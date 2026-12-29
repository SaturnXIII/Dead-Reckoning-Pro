package nisargpatel.deadreckoning.activity;

import android.Manifest;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.preferences.AppSettings;
import nisargpatel.deadreckoning.preferences.StepCounterPreferences;
import nisargpatel.deadreckoning.sensor.StepDetector;
import nisargpatel.deadreckoning.service.LocationSource;

/** Stride length, step counting and sensor recording. */
public class CalibrationFragment extends Fragment implements SensorEventListener {

    private static final double MIN_DISTANCE_M = 20;

    private AppSettings settings;
    private SensorManager sensors;
    private LocationSource gps;
    private StepDetector detector;
    private boolean hardwareSteps;
    private boolean walking;
    private int steps;
    private double distance;
    private float accuracy;
    private Location last;

    private TextView textStride, textStatus, textProgress;
    private MaterialButton buttonWalk;

    private final ActivityResultLauncher<String[]> permissions = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (Permissions.hasLocation(requireContext())) startWalk();
            });

    private void onLocation(Location l) {
        if (!walking) return;
        accuracy = l.getAccuracy();
        if (accuracy <= 15) {
            if (last == null) {
                // Count steps and metres from the same moment.
                steps = 0;
                last = l;
            } else if (last.distanceTo(l) >= 4) {
                distance += last.distanceTo(l);
                last = l;
            }
        }
        showProgress();
    }

    public CalibrationFragment() {
        super(R.layout.fragment_calibration);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        Context context = requireContext();
        settings = new AppSettings(context);
        sensors = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        gps = new LocationSource(context, this::onLocation);

        textStride = view.findViewById(R.id.textCalculatedStride);
        textStatus = view.findViewById(R.id.textCalibrationStatus);
        textProgress = view.findViewById(R.id.textProgress);
        buttonWalk = view.findViewById(R.id.buttonStartCalibration);
        buttonWalk.setOnClickListener(v -> {
            if (walking) finishWalk();
            else startWalk();
        });
        view.findViewById(R.id.buttonSaveCalibration).setOnClickListener(v -> saveManual());
        view.findViewById(R.id.buttonResetCalibration).setOnClickListener(v -> reset());

        StepCounterPreferences prefs = new StepCounterPreferences(context);
        RadioGroup group = view.findViewById(R.id.radioGroupStepMode);
        StepCounterPreferences.StepMode mode = prefs.getStepMode();
        group.check(mode == StepCounterPreferences.StepMode.ANDROID ? R.id.radioAndroid
                : mode == StepCounterPreferences.StepMode.STATIC ? R.id.radioStatic : R.id.radioDynamic);
        group.setOnCheckedChangeListener((g, id) -> prefs.setStepMode(
                id == R.id.radioAndroid ? StepCounterPreferences.StepMode.ANDROID
                        : id == R.id.radioStatic ? StepCounterPreferences.StepMode.STATIC
                        : StepCounterPreferences.StepMode.DYNAMIC));
        view.findViewById(R.id.radioAndroid).setEnabled(sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null);

        SwitchMaterial adaptive = view.findViewById(R.id.switchAdaptive);
        adaptive.setChecked(settings.isAdaptiveStride());
        adaptive.setOnCheckedChangeListener((b, on) -> settings.setAdaptiveStride(on));
        SwitchMaterial record = view.findViewById(R.id.switchRecord);
        record.setChecked(settings.isRecordingSensors());
        record.setOnCheckedChangeListener((b, on) -> settings.setRecordingSensors(on));
    }

    private void showStride() {
        textStride.setText(getString(R.string.stride_value, settings.getStrideLength()));
        textStatus.setText(settings.isStrideCalibrated() ? R.string.calibrated : R.string.not_calibrated);
    }

    private void showProgress() {
        textProgress.setText(getString(R.string.calibration_progress, steps, distance, accuracy));
    }

    private void startWalk() {
        if (!Permissions.hasLocation(requireContext())) {
            permissions.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION});
            return;
        }
        walking = true;
        steps = 0;
        distance = 0;
        last = null;
        detector = new StepDetector();
        requireActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buttonWalk.setText(R.string.stop_calibration);
        Sensor step = sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR);
        hardwareSteps = step != null && !Permissions.missingForRecording(requireContext())
                .contains(Manifest.permission.ACTIVITY_RECOGNITION);
        sensors.registerListener(this, hardwareSteps ? step
                : sensors.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION), SensorManager.SENSOR_DELAY_GAME);
        gps.start();
        showProgress();
    }

    private void stopWalk() {
        walking = false;
        sensors.unregisterListener(this);
        gps.stop();
        requireActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buttonWalk.setText(R.string.start_calibration);
    }

    private void finishWalk() {
        stopWalk();
        if (steps > 0 && distance >= MIN_DISTANCE_M) store(distance / steps);
        else toast(R.string.calibration_too_short);
    }

    private void saveManual() {
        try {
            double metres = Double.parseDouble(text(R.id.inputKnownDistance).replace(',', '.'));
            int count = Integer.parseInt(text(R.id.inputKnownSteps));
            store(metres / count);
        } catch (NumberFormatException e) {
            toast(R.string.invalid_value);
        }
    }

    private String text(int id) {
        return String.valueOf(((EditText) requireView().findViewById(id)).getText()).trim();
    }

    private void store(double stride) {
        if (!(stride > 0.2 && stride < 2.0)) {
            toast(R.string.invalid_value);
            return;
        }
        settings.setStrideLength((float) stride, true);
        showStride();
        toast(R.string.calibration_saved);
    }

    private void reset() {
        new AlertDialog.Builder(requireContext())
                .setMessage(R.string.reset_confirmation)
                .setPositiveButton(R.string.yes, (d, w) -> {
                    settings.setStrideLength(0.75f, false);
                    showStride();
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    private void toast(int id) {
        Toast.makeText(requireContext(), id, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        boolean step = hardwareSteps || detector.detect(
                Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]),
                e.timestamp);
        if (step) {
            steps++;
            showProgress();
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    public void onResume() {
        super.onResume();
        showStride(); // GPS may have refined it during a recording
    }

    @Override
    public void onPause() {
        super.onPause();
        if (walking) stopWalk();
    }
}
