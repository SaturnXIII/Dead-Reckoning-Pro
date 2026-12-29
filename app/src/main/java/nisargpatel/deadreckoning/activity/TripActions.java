package nisargpatel.deadreckoning.activity;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultCaller;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.service.TrackingClient;
import nisargpatel.deadreckoning.storage.TripStorage;
import nisargpatel.deadreckoning.view.TripText;

/** What can be done with a saved trip, from the list or from its page. */
final class TripActions {

    private static final String KEY_EXPORT_ID = "export_id";
    private static final String KEY_EXPORT_FORMAT = "export_format";

    interface Listener {
        void onRenamed();

        void onDeleted();
    }

    private final Host host;
    private final TrackingClient client;
    private final Listener listener;
    private final ActivityResultLauncher<Intent> createDocument;
    private String exportId;
    private String exportFormat;

    interface Host {
        /** Null once the screen is gone. */
        Activity activity();
    }

    /** Create it with the screen: Android wants to know early who receives a chosen file. */
    TripActions(ActivityResultCaller screen, Host host, TrackingClient client, Bundle state, Listener listener) {
        this.host = host;
        this.client = client;
        this.listener = listener;
        if (state != null) {
            exportId = state.getString(KEY_EXPORT_ID);
            exportFormat = state.getString(KEY_EXPORT_FORMAT);
        }
        createDocument = screen.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) save(result.getData().getData());
        });
    }

    void saveState(Bundle out) {
        out.putString(KEY_EXPORT_ID, exportId);
        out.putString(KEY_EXPORT_FORMAT, exportFormat);
    }

    void showAll(Trip trip) {
        Activity a = host.activity();
        String[] options = {a.getString(R.string.rename), a.getString(R.string.share_or_export), a.getString(R.string.delete)};
        new AlertDialog.Builder(a)
                .setTitle(TripText.title(a, trip))
                .setItems(options, (d, which) -> {
                    if (which == 0) askName(trip);
                    else if (which == 1) showExport(trip);
                    else confirmDelete(trip);
                })
                .show();
    }

    void showExport(Trip trip) {
        Activity a = host.activity();
        String[] options = {a.getString(R.string.share_gpx), a.getString(R.string.share_csv),
                a.getString(R.string.save_gpx), a.getString(R.string.save_csv)};
        new AlertDialog.Builder(a)
                .setTitle(R.string.share_or_export)
                .setItems(options, (d, which) -> {
                    String format = which % 2 == 0 ? "gpx" : "csv";
                    if (which < 2) share(trip, format);
                    else chooseFile(trip, format);
                })
                .show();
    }

    void askName(Trip trip) {
        Activity a = host.activity();
        EditText input = new EditText(a);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText(trip.getName());
        input.setHint(TripText.defaultTitle(a, trip));
        FrameLayout frame = new FrameLayout(a);
        int side = Math.round(20 * a.getResources().getDisplayMetrics().density);
        frame.setPadding(side, 0, side, 0);
        frame.addView(input);
        new AlertDialog.Builder(a)
                .setTitle(R.string.rename)
                .setView(frame)
                .setPositiveButton(R.string.save, (d, w) -> rename(trip, input.getText().toString()))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** An empty name brings back the day and time. */
    void rename(Trip trip, String text) {
        String name = text.trim().isEmpty() ? null : text.trim();
        trip.setName(name);
        if (isRunning(trip)) {
            client.get().renameTrip(name);
            listener.onRenamed();
            return;
        }
        TripStorage storage = new TripStorage(host.activity());
        TripStorage.IO.execute(() -> {
            try {
                storage.rename(trip.getId(), name);
                onScreen(listener::onRenamed);
            } catch (IOException e) {
                report(e);
            }
        });
    }

    void confirmDelete(Trip trip) {
        Activity a = host.activity();
        if (isRunning(trip)) {
            toast(a.getString(R.string.stop_first));
            return;
        }
        new AlertDialog.Builder(a)
                .setTitle(R.string.delete_trip)
                .setMessage(R.string.confirm_delete_trip)
                .setPositiveButton(R.string.delete, (d, w) -> delete(trip))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void delete(Trip trip) {
        // The map would go on showing the trip that was just recorded.
        if (client.get() != null && client.get().getEngine() != null
                && client.get().getEngine().getTrip().getId().equals(trip.getId())) client.get().forgetTrip();
        TripStorage storage = new TripStorage(host.activity());
        TripStorage.IO.execute(() -> {
            storage.deleteTrip(trip.getId());
            onScreen(listener::onDeleted);
        });
    }

    private boolean isRunning(Trip trip) {
        return client.get() != null && client.get().isRecording(trip.getId());
    }

    private static String fileName(Trip trip, String format) {
        return "trip_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date(trip.getStartTime())) + "." + format;
    }

    private static String mime(String format) {
        return "csv".equals(format) ? "text/csv" : "application/gpx+xml";
    }

    private static byte[] content(Trip trip, String format) {
        return ("csv".equals(format) ? trip.toCSV() : trip.toGPX()).getBytes(StandardCharsets.UTF_8);
    }

    private void share(Trip summary, String format) {
        Activity a = host.activity();
        TripStorage storage = new TripStorage(a);
        TripStorage.IO.execute(() -> {
            try {
                Trip trip = storage.getTrip(summary.getId());
                if (trip == null) throw new IOException("Trip not found");
                File dir = new File(a.getCacheDir(), "share");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
                File file = new File(dir, fileName(trip, format));
                try (OutputStream out = new FileOutputStream(file)) {
                    out.write(content(trip, format));
                }
                onScreen(() -> Sharing.share(host.activity(), file, mime(format), TripText.title(a, trip)));
            } catch (IOException e) {
                report(e);
            }
        });
    }

    private void chooseFile(Trip trip, String format) {
        exportId = trip.getId();
        exportFormat = format;
        try {
            createDocument.launch(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(mime(format))
                    .putExtra(Intent.EXTRA_TITLE, fileName(trip, format)));
        } catch (android.content.ActivityNotFoundException e) {
            report(e);
        }
    }

    private void save(Uri uri) {
        Activity a = host.activity();
        if (uri == null || a == null) return;
        TripStorage storage = new TripStorage(a);
        TripStorage.IO.execute(() -> {
            try (OutputStream out = a.getContentResolver().openOutputStream(uri)) {
                Trip trip = storage.getTrip(exportId);
                if (out == null || trip == null) throw new IOException("Cannot write the file");
                out.write(content(trip, exportFormat));
                out.flush();
                onScreen(() -> toast(a.getString(R.string.exported, fileName(trip, exportFormat))));
            } catch (IOException | SecurityException e) {
                report(e);
            }
        });
    }

    private void report(Exception e) {
        onScreen(() -> toast(host.activity().getString(R.string.error, e.getMessage())));
    }

    private void onScreen(Runnable r) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            Activity a = host.activity();
            if (a != null && !a.isFinishing() && !a.isDestroyed()) r.run();
        });
    }

    private void toast(String text) {
        Toast.makeText(host.activity(), text, Toast.LENGTH_LONG).show();
    }
}
