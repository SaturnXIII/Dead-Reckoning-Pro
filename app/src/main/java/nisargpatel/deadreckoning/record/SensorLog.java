package nisargpatel.deadreckoning.record;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.Locale;

import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.preferences.StepCounterPreferences.StepMode;
import nisargpatel.deadreckoning.sensor.DeadReckoningEngine;
import nisargpatel.deadreckoning.sensor.SensorPipeline;

/**
 * Recorded sensor data, one sample per line, so settings can be compared without walking again.
 * {@code S,type,timestampNs,v0,v1,...} for sensors and {@code G,timestampNs,lat,lon,acc,speed}.
 */
public final class SensorLog implements Closeable {

    private final BufferedWriter out;

    public SensorLog(Writer writer) {
        out = new BufferedWriter(writer);
    }

    public void sample(int type, long timestampNs, float[] values) throws IOException {
        out.write("S," + type + "," + timestampNs);
        for (float v : values) out.write("," + v);
        out.write('\n');
    }

    public void gps(long timestampNs, double lat, double lon, double accuracy, double speed) throws IOException {
        out.write(String.format(Locale.US, "G,%d,%.7f,%.7f,%.1f,%.2f%n", timestampNs, lat, lon, accuracy, speed));
    }

    @Override
    public void close() throws IOException {
        out.close();
    }

    /** Runs a recorded log through the same code as a live recording. Bad lines are skipped. */
    public static DeadReckoningEngine replay(Reader reader, StepMode mode, double stride, boolean useGps)
            throws IOException {
        BufferedReader in = new BufferedReader(reader);
        DeadReckoningEngine engine = null;
        SensorPipeline pipeline = null;
        long last = 0;
        String line;
        while ((line = in.readLine()) != null) {
            String[] f = line.split(",");
            try {
                boolean sensor = "S".equals(f[0]);
                long ns = Long.parseLong(f[sensor ? 2 : 1]);
                if (engine == null) {
                    engine = new DeadReckoningEngine(new Trip(), ns / 1_000_000L);
                    engine.setStrideLength(stride);
                    engine.setNoGps(!useGps);
                    pipeline = new SensorPipeline(engine, mode, true);
                }
                last = Math.max(last, ns);
                if (sensor) {
                    float[] v = new float[f.length - 3];
                    for (int i = 0; i < v.length; i++) v[i] = Float.parseFloat(f[i + 3]);
                    pipeline.onSample(Integer.parseInt(f[1]), ns, v);
                } else {
                    engine.onGpsFix(Double.parseDouble(f[2]), Double.parseDouble(f[3]),
                            Double.parseDouble(f[4]), Double.parseDouble(f[5]), ns / 1_000_000L);
                }
            } catch (RuntimeException ignored) {
                // truncated or damaged line
            }
        }
        if (engine != null) engine.finish(last / 1_000_000L);
        return engine;
    }
}
