package nisargpatel.deadreckoning.update;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import org.osmdroid.config.Configuration;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import nisargpatel.deadreckoning.BuildConfig;
import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.preferences.AppSettings;

/** Asks GitHub for the last published version. The user downloads and installs it from its page. */
public final class Updates {

    public static final String SOURCE_CODE = "https://github.com/SaturnXIII/Dead-Reckoning-Pro";
    private static final long DAY_MS = 24 * 3600_000L;
    private static final long REMIND_MS = 7 * DAY_MS;
    /** v3.1 or 3.1.2. Other tags (build-1, betas) are not versions to propose. */
    private static final Pattern VERSION = Pattern.compile("v?(\\d{1,6}(?:\\.\\d{1,6}){0,3})");

    @VisibleForTesting
    public static String address = "https://api.github.com/repos/SaturnXIII/Dead-Reckoning-Pro/releases/latest";

    /** Called on the main thread. */
    public interface Listener {
        /** @param tag the newer version, or null when this one is up to date. */
        void onChecked(String tag);

        void onFailed();
    }

    private Updates() {}

    public static void check(Listener listener) {
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                String tag = lastTag();
                String newer = isNewer(tag, BuildConfig.VERSION_NAME) ? tag : null;
                main.post(() -> listener.onChecked(newer));
            } catch (IOException | RuntimeException e) { // offline, or an answer that is not GitHub's
                main.post(listener::onFailed);
            }
        }, "updates").start();
    }

    /** At most one request a day; says nothing without a newer version. */
    public static void checkDaily(AppSettings settings, Listener listener) {
        long now = System.currentTimeMillis();
        if (!settings.isCheckingUpdates() || isWithin(now, settings.getUpdateCheckTime(), DAY_MS)) return;
        settings.setUpdateCheckTime(now);
        check(listener);
    }

    /** "Later" is respected for a week, unless an even newer version comes out. */
    public static boolean shouldPropose(AppSettings settings, String tag) {
        return !tag.equals(settings.getPostponedUpdate())
                || !isWithin(System.currentTimeMillis(), settings.getPostponedUpdateTime(), REMIND_MS);
    }

    /** False too when the clock of the phone was set back. */
    private static boolean isWithin(long now, long since, long duration) {
        return now >= since && now - since < duration;
    }

    public static AlertDialog propose(Context context, String tag) {
        AppSettings settings = new AppSettings(context);
        return new AlertDialog.Builder(context)
                .setTitle(context.getString(R.string.update_available, name(tag)))
                .setMessage(context.getString(R.string.update_message, BuildConfig.VERSION_NAME))
                .setPositiveButton(R.string.update_open, (d, w) -> open(context, tag))
                .setNegativeButton(R.string.later, (d, w) -> settings.postponeUpdate(tag, System.currentTimeMillis()))
                .show();
    }

    private static void open(Context context, String tag) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_CODE + "/releases/tag/" + tag)));
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(context, context.getString(R.string.error, e.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    /** The version without the v of its tag. */
    public static String name(String tag) {
        return tag.startsWith("v") ? tag.substring(1) : tag;
    }

    static boolean isNewer(String tag, String installed) {
        Matcher a = VERSION.matcher(tag), b = VERSION.matcher(installed);
        if (!a.matches() || !b.matches()) return false;
        String[] theirs = a.group(1).split("\\."), ours = b.group(1).split("\\.");
        for (int i = 0; i < Math.max(theirs.length, ours.length); i++) {
            int t = i < theirs.length ? Integer.parseInt(theirs[i]) : 0;
            int o = i < ours.length ? Integer.parseInt(ours[i]) : 0;
            if (t != o) return t > o;
        }
        return false;
    }

    private static String lastTag() throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setConnectTimeout(10_000);
            c.setReadTimeout(10_000);
            c.setRequestProperty("User-Agent", Configuration.getInstance().getUserAgentValue());
            c.setRequestProperty("Accept", "application/vnd.github+json");
            if (c.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException("Answer " + c.getResponseCode());
            try (Reader in = new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8)) {
                JsonObject release = JsonParser.parseReader(in).getAsJsonObject();
                if (!release.has("tag_name")) throw new JsonParseException("no tag");
                return release.get("tag_name").getAsString();
            }
        } finally {
            c.disconnect();
        }
    }
}
