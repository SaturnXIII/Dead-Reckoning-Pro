package nisargpatel.deadreckoning.geo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Coordinates as the user writes them: 45.764, 4.8357 or 45°45'50"N 4°50'08"E. */
public final class Coordinates {

    private static final Pattern TOKEN = Pattern.compile("[NSEWnsew]|[+-]?\\d+(?:\\.\\d+)?");

    private Coordinates() {}

    /** Five decimals is about a metre: enough to write down or to send to someone. */
    public static String format(double lat, double lon) {
        return String.format(Locale.US, "%.5f, %.5f", lat, lon);
    }

    /** @return {lat, lon}, or null when the text is not a pair of coordinates. */
    public static double[] parse(String text) {
        if (text == null) return null;
        String s = clean(text);
        List<Object> tokens = new ArrayList<>();
        Matcher m = TOKEN.matcher(s);
        int end = 0;
        while (m.find()) {
            if (s.substring(end, m.start()).matches(".*[0-9a-zA-Z].*")) return null; // stray words
            end = m.end();
            String t = m.group();
            tokens.add(t.length() == 1 && Character.isLetter(t.charAt(0))
                    ? (Object) Character.toUpperCase(t.charAt(0)) : (Object) Double.valueOf(t));
        }
        if (s.substring(end).matches(".*[0-9a-zA-Z].*")) return null;
        List<Group> groups = group(tokens);
        if (groups == null || groups.size() != 2) return null;
        return degrees(groups.get(0), groups.get(1));
    }

    private static String clean(String text) {
        String s = text.trim();
        if (s.regionMatches(true, 0, "geo:", 0, 4)) s = s.substring(4);
        int cut = s.indexOf('?');
        if (cut >= 0) s = s.substring(0, cut);
        s = s.replace('\u2212', '-').replace('\u2032', '\'').replace('\u2033', '"')
                .replace('\u2019', '\'').replace('\u201d', '"');
        // A comma is either the decimal mark (45,76 4,83) or the separator (45.76, 4.83).
        int commas = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == ',') commas++;
        if (s.indexOf('.') < 0 && commas > 1) {
            s = commas % 2 == 1 ? replaceNth(s, commas / 2 + 1) : s.replace(',', '.');
        }
        return s.replace(',', ' ');
    }

    /** The nth comma separates the two coordinates; the others are decimal marks. */
    private static String replaceNth(String s, int n) {
        StringBuilder out = new StringBuilder(s);
        int seen = 0;
        for (int i = 0; i < out.length(); i++) {
            if (out.charAt(i) == ',' && ++seen != n) out.setCharAt(i, '.');
        }
        return out.toString();
    }

    private static class Group {
        final List<Double> numbers = new ArrayList<>();
        Character hemisphere;
    }

    /** Cuts the tokens into the two coordinates, wherever the hemisphere letters are. */
    private static List<Group> group(List<Object> tokens) {
        List<Group> groups = new ArrayList<>();
        Group current = new Group();
        boolean letters = false;
        for (Object token : tokens) letters |= token instanceof Character;
        if (!letters) { // "45 45.84 4 50.142" is cut in its middle, not every three numbers
            for (Object token : tokens) current.numbers.add((Double) token);
            return split(current);
        }
        for (Object token : tokens) {
            if (token instanceof Character) {
                char c = (Character) token;
                if (current.numbers.isEmpty()) {
                    if (current.hemisphere != null) return null; // two letters in a row
                    current.hemisphere = c; // written before its number
                } else if (current.hemisphere == null) {
                    current.hemisphere = c; // written after its number
                    groups.add(current);
                    current = new Group();
                } else { // this one opens the next coordinate
                    groups.add(current);
                    current = new Group();
                    current.hemisphere = c;
                }
            } else {
                if (current.numbers.size() == 3) {
                    groups.add(current);
                    current = new Group();
                }
                current.numbers.add((Double) token);
            }
        }
        if (!current.numbers.isEmpty() || current.hemisphere != null) groups.add(current);
        return groups;
    }

    /** Without any letter the numbers are one block: "45.76 4.83" or "45 45 50 4 50 8". */
    private static List<Group> split(Group all) {
        int n = all.numbers.size();
        if (all.hemisphere != null || n % 2 != 0) return null;
        List<Group> groups = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Group g = new Group();
            g.numbers.addAll(all.numbers.subList(i * n / 2, (i + 1) * n / 2));
            groups.add(g);
        }
        return groups;
    }

    private static double[] degrees(Group first, Group second) {
        boolean swapped = isLongitude(first.hemisphere) || isLatitude(second.hemisphere);
        Group latGroup = swapped ? second : first;
        Group lonGroup = swapped ? first : second;
        if (isLongitude(latGroup.hemisphere) || isLatitude(lonGroup.hemisphere)) return null;
        double lat = value(latGroup);
        double lon = value(lonGroup);
        if (Double.isNaN(lat) || Double.isNaN(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) return null;
        return new double[]{lat, lon};
    }

    private static boolean isLatitude(Character c) {
        return c != null && (c == 'N' || c == 'S');
    }

    private static boolean isLongitude(Character c) {
        return c != null && (c == 'E' || c == 'W');
    }

    private static double value(Group g) {
        if (g.numbers.isEmpty() || g.numbers.size() > 3) return Double.NaN;
        double sign = g.numbers.get(0) < 0 ? -1 : 1;
        double degrees = Math.abs(g.numbers.get(0));
        for (int i = 1; i < g.numbers.size(); i++) {
            double part = g.numbers.get(i);
            if (part < 0 || part >= 60) return Double.NaN;
            degrees += part / (i == 1 ? 60 : 3600);
        }
        for (int i = 0; i < g.numbers.size() - 1; i++) { // only the last part can have decimals
            if (g.numbers.get(i) != Math.floor(g.numbers.get(i))) return Double.NaN;
        }
        if (g.hemisphere != null && (g.hemisphere == 'S' || g.hemisphere == 'W')) sign = -sign;
        return sign * degrees;
    }
}
