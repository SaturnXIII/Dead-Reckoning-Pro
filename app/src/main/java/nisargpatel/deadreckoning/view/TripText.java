package nisargpatel.deadreckoning.view;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.model.Trip;

/** How trips are written on every screen. */
public final class TripText {
    private TripText() {}

    /** The name the user gave, or the day and time of the walk. */
    public static String title(Context c, Trip trip) {
        return trip.getName() != null && !trip.getName().trim().isEmpty() ? trip.getName() : defaultTitle(c, trip);
    }

    public static String defaultTitle(Context c, Trip trip) {
        Calendar start = Calendar.getInstance();
        start.setTimeInMillis(trip.getStartTime());
        int hour = start.get(Calendar.HOUR_OF_DAY);
        int text = hour < 5 || hour >= 22 ? R.string.trip_night : hour < 12 ? R.string.trip_morning
                : hour < 18 ? R.string.trip_afternoon : R.string.trip_evening;
        return c.getString(text, date(c, "EEEE", trip.getStartTime()));
    }

    /** Starts with a capital, which French and Russian names of days and months do not have. */
    public static String date(Context c, String pattern, long time) {
        Locale locale = locale(c);
        String s = new SimpleDateFormat(pattern, locale).format(new Date(time));
        return s.substring(0, 1).toUpperCase(locale) + s.substring(1);
    }

    /** The language chosen in the app, which may not be the one of the phone. */
    @SuppressWarnings("deprecation")
    private static Locale locale(Context c) {
        return c.getResources().getConfiguration().locale;
    }

    public static String distance(Context c, double metres) {
        return metres < 1000 ? c.getString(R.string.whole_metres, metres) : c.getString(R.string.kilometres, metres / 1000);
    }

    /** 18:42 or 1:05:12. */
    public static String duration(long ms) {
        long s = ms / 1000;
        return s < 3600 ? String.format(Locale.US, "%d:%02d", s / 60, s % 60)
                : String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    public static String count(Context c, long n) {
        return c.getString(R.string.whole_number, n);
    }
}
