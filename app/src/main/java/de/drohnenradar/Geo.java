package de.drohnenradar;

import java.util.Locale;

/** Entfernungen und Richtungen samt Anzeige. */
final class Geo {
    static final double EQUATOR = 2 * Math.PI * 6378137;

    private Geo() {}

    /** Web-Mercator, ganze Welt = 0 bis 1. */
    static double x(double lon) { return (lon + 180) / 360; }
    static double y(double lat) {
        double s = Math.sin(Math.toRadians(Math.max(-85, Math.min(85, lat))));
        return 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI);
    }
    static double lon(double x) { return x * 360 - 180; }
    static double lat(double y) { return Math.toDegrees(2 * Math.atan(Math.exp((0.5 - y) * 2 * Math.PI)) - Math.PI / 2); }

    /** Zoomstufe, bei der die angegebene Strecke auf die Breite passt (Kacheln zu 256 dp). */
    static double zoomFor(double lat, double metres, double widthDp) {
        return Math.log(EQUATOR * Math.cos(Math.toRadians(lat)) * widthDp / 256 / metres) / Math.log(2);
    }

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

    static String direction(double degrees) {
        String[] names = {"Norden", "Nordosten", "Osten", "Südosten", "Süden", "Südwesten", "Westen", "Nordwesten"};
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
