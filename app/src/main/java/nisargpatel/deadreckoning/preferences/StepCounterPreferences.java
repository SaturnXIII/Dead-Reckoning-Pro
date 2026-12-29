package nisargpatel.deadreckoning.preferences;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorManager;

public class StepCounterPreferences {

    private static final String PREFS_NAME = "StepCounterPrefs";
    private static final String KEY_STEP_MODE = "step_mode";

    public enum StepMode {
        DYNAMIC("dynamic"),
        ANDROID("android"),
        STATIC("static");

        private final String value;

        StepMode(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        public static StepMode fromValue(String value) {
            for (StepMode mode : values()) {
                if (mode.value.equals(value)) {
                    return mode;
                }
            }
            return DYNAMIC;
        }
    }

    private final SharedPreferences prefs;

    private final StepMode defaultMode;

    public StepCounterPreferences(Context context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        SensorManager sensors = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        boolean hardware = sensors != null && sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null;
        defaultMode = hardware ? StepMode.ANDROID : StepMode.DYNAMIC;
    }

    public StepMode getStepMode() {
        String value = prefs.getString(KEY_STEP_MODE, null);
        return value != null ? StepMode.fromValue(value) : defaultMode;
    }

    public void setStepMode(StepMode mode) {
        prefs.edit().putString(KEY_STEP_MODE, mode.getValue()).apply();
    }

    public boolean useDynamic() {
        return getStepMode() == StepMode.DYNAMIC;
    }

    public boolean useAndroid() {
        return getStepMode() == StepMode.ANDROID;
    }

    public boolean useStatic() {
        return getStepMode() == StepMode.STATIC;
    }
}
