package nisargpatel.deadreckoning.storage;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import nisargpatel.deadreckoning.model.Trip;

/** One JSON file per trip. Disk work of the app goes through the single {@link #IO} thread. */
public class TripStorage {

    private static final String PREFS_NAME = "TripStorage";
    private static final String TRIPS_KEY = "trips";
    private static final Object LOCK = new Object();
    public static final ExecutorService IO = Executors.newSingleThreadExecutor();

    public interface SaveCallback {
        /** Called on the main thread; {@code error} is null on success. */
        void onSaved(IOException error);
    }

    private final File tripsDir;
    private final Gson gson = new Gson();

    public TripStorage(Context context) {
        this(new File(context.getFilesDir(), "trips"));
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String json = prefs.getString(TRIPS_KEY, null);
        // Trips used to live together in one SharedPreferences string; move them over once.
        if (json != null && importLegacy(json)) {
            prefs.edit().remove(TRIPS_KEY).apply();
        }
    }

    public TripStorage(File directory) {
        tripsDir = directory;
    }

    /** @return true when every old trip is safely on disk, so the old data may be dropped. */
    public boolean importLegacy(String json) {
        synchronized (LOCK) {
            try {
                Type type = new TypeToken<ArrayList<Trip>>() {}.getType();
                List<Trip> old = gson.fromJson(json, type);
                if (old != null) {
                    for (Trip t : old) {
                        if (t != null && t.getId() != null) writeTripFile(t);
                    }
                }
                return true;
            } catch (IOException | RuntimeException e) {
                return false; // keep the old data untouched
            }
        }
    }

    private File fileFor(String id) {
        return new File(tripsDir, id.replaceAll("[^A-Za-z0-9_-]", "_") + ".json");
    }

    private File summaryFor(String id) {
        File trip = fileFor(id);
        return new File(tripsDir, trip.getName().replace(".json", ".summary"));
    }

    private void writeTripFile(Trip trip) throws IOException {
        if (trip.isSummary()) throw new IOException("Not a complete trip"); // would erase its points
        write(trip, fileFor(trip.getId()));
        write(trip.toSummary(), summaryFor(trip.getId()));
    }

    private void write(Trip trip, File target) throws IOException {
        if (!tripsDir.isDirectory() && !tripsDir.mkdirs()) {
            throw new IOException("Cannot create " + tripsDir);
        }
        File tmp = new File(tripsDir, target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp);
             Writer w = new OutputStreamWriter(out, StandardCharsets.UTF_8)) {
            gson.toJson(trip, w);
            w.flush();
            out.getFD().sync();
        } catch (RuntimeException e) {
            throw new IOException(e);
        }
        if (!tmp.renameTo(target)) throw new IOException("Cannot save trip " + trip.getId());
    }

    private Trip readTripFile(File f) {
        try (Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            return gson.fromJson(r, Trip.class);
        } catch (Exception e) {
            return null;
        }
    }

    public void save(Trip trip) throws IOException {
        if (trip == null || trip.getId() == null) return;
        synchronized (LOCK) {
            writeTripFile(trip);
        }
    }

    /** Writes in the background. The trip must not be modified any more (see Trip.snapshot). */
    public void saveAsync(Trip trip, SaveCallback callback) {
        IO.execute(() -> {
            IOException error = null;
            try {
                save(trip);
            } catch (IOException e) {
                error = e;
            }
            if (callback != null) {
                IOException result = error;
                new Handler(Looper.getMainLooper()).post(() -> callback.onSaved(result));
            }
        });
    }

    /** Newest first. */
    public List<Trip> getAllTrips() {
        List<Trip> trips = new ArrayList<>();
        synchronized (LOCK) {
            File[] files = tripsDir.listFiles((dir, name) -> name.endsWith(".json"));
            if (files != null) {
                for (File f : files) {
                    Trip t = readTripFile(f);
                    if (t != null && t.getId() != null) trips.add(t);
                }
            }
        }
        Collections.sort(trips, (a, b) -> Long.compare(b.getStartTime(), a.getStartTime()));
        return trips;
    }

    /** Newest first, without the points: listing many long trips stays quick. */
    public List<Trip> getSummaries() {
        List<Trip> trips = new ArrayList<>();
        synchronized (LOCK) {
            File[] files = tripsDir.listFiles((dir, name) -> name.endsWith(".json"));
            if (files != null) {
                for (File f : files) {
                    File s = new File(tripsDir, f.getName().replace(".json", ".summary"));
                    // The summary is written right after its trip; an older one is out of date.
                    Trip t = s.lastModified() >= f.lastModified() ? readTripFile(s) : null;
                    if (t == null || t.getId() == null || t.getOutline() == null) {
                        t = readTripFile(f);
                        if (t == null || t.getId() == null) continue;
                        t = t.toSummary();
                        try {
                            write(t, s);
                        } catch (IOException ignored) {
                            // made again next time
                        }
                    }
                    t.setSummary(true);
                    trips.add(t);
                }
            }
        }
        Collections.sort(trips, (a, b) -> Long.compare(b.getStartTime(), a.getStartTime()));
        return trips;
    }

    public void rename(String id, String name) throws IOException {
        synchronized (LOCK) {
            Trip trip = getTrip(id);
            if (trip == null) throw new IOException("Trip not found");
            trip.setName(name);
            writeTripFile(trip);
        }
    }

    public Trip getTrip(String id) {
        if (id == null) return null;
        synchronized (LOCK) {
            File f = fileFor(id);
            return f.exists() ? readTripFile(f) : null;
        }
    }

    public boolean exists(String id) {
        return fileFor(id).exists();
    }

    public boolean deleteTrip(String id) {
        if (id == null) return false;
        synchronized (LOCK) {
            summaryFor(id).delete();
            return fileFor(id).delete();
        }
    }
}
