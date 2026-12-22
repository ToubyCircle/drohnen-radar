package de.drohnenradar;

import java.util.Locale;

/** Entfernungen und Richtungen samt Anzeige. */
final class Geo {
    private Geo() {}

    static double distance(double lat1, double lon1, double lat2, double lon2) {
        double a = Math.toRadians(lat1), b = Math.toRadians(lat2);
        double x = Math.sin((b - a) / 2), y = Math.sin(Math.toRadians(lon2 - lon1) / 2);
        return 2 * 6371000 * Math.asin(Math.min(1, Math.sqrt(x * x + Math.cos(a) * Math.cos(b) * y * y)));
    }

    /** Richtung von Punkt 1 zu Punkt 2 in Grad, 0 = Norden. */
    static double bearing(double lat1, double lon1, double lat2, double lon2) {
        double a = Math.toRadians(lat1), b = Math.toRadians(lat2), l = Math.toRadians(lon2 - lon1);
        double d = Math.toDegrees(Math.atan2(Math.sin(l) * Math.cos(b), Math.cos(a) * Math.sin(b) - Math.sin(a) * Math.cos(b) * Math.cos(l)));
        return (d + 360) % 360;
    }

    static String compass(double degrees) {
        String[] names = {"N", "NO", "O", "SO", "S", "SW", "W", "NW"};
        return names[(int) Math.round(degrees / 45) % 8];
    }

    static String metres(double m) {
        if (Double.isNaN(m)) return "–";
        return m < 1000 ? Math.round(m) + " m" : String.format(Locale.GERMAN, "%.1f km", m / 1000);
    }

    static String kmh(double metresPerSecond) {
        return Double.isNaN(metresPerSecond) ? "–" : Math.round(metresPerSecond * 3.6) + " km/h";
    }

    static String ago(long millis) {
        long s = Math.max(0, millis / 1000);
        return s < 3 ? "jetzt" : s < 90 ? "vor " + s + " s" : "vor " + s / 60 + " min";
    }
}
