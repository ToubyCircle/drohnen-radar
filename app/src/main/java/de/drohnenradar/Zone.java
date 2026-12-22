package de.drohnenradar;

import java.util.List;

/** Ein Gebiet mit Einschraenkungen. Koordinaten liegen als Mercator-Werte von 0 bis 1 vor, damit das Zeichnen schnell geht. */
final class Zone {
    static final int VERBOTEN = 0, GENEHMIGUNG = 1, FLUGPLATZ = 2, NATUR = 3;

    final int kind;
    final String name, text, source;
    /** Je Ring abwechselnd x und y; leer bei einem Kreis. */
    final double[][] rings;
    final double x, y, radius; // Kreis: Mitte und Halbmesser in Metern
    double left = 9, top = 9, right = -9, bottom = -9;
    long from = Long.MIN_VALUE, until = Long.MAX_VALUE; // Gueltigkeit in Millisekunden

    private Zone(int kind, String name, String text, String source, double[][] rings, double x, double y, double radius) {
        this.kind = kind;
        this.name = name;
        this.text = text;
        this.source = source;
        this.rings = rings;
        this.x = x;
        this.y = y;
        this.radius = radius;
    }

    static Zone area(int kind, String name, String text, String source, List<double[]> rings) {
        Zone z = new Zone(kind, name, text, source, rings.toArray(new double[0][]), 0, 0, 0);
        for (double[] r : z.rings) for (int i = 0; i < r.length; i += 2) {
            z.left = Math.min(z.left, r[i]);
            z.right = Math.max(z.right, r[i]);
            z.top = Math.min(z.top, r[i + 1]);
            z.bottom = Math.max(z.bottom, r[i + 1]);
        }
        return z;
    }

    static Zone circle(int kind, String name, String text, String source, double lat, double lon, double radius) {
        Zone z = new Zone(kind, name, text, source, new double[0][], Geo.x(lon), Geo.y(lat), radius);
        double r = z.radiusUnits();
        z.left = z.x - r;
        z.right = z.x + r;
        z.top = z.y - r;
        z.bottom = z.y + r;
        return z;
    }

    /** Halbmesser in Mercator-Einheiten auf der Breite des Kreises. */
    double radiusUnits() { return radius / (Geo.EQUATOR * Math.cos(Math.toRadians(Geo.lat(y)))); }

    boolean active(long time) { return from <= time && time < until; }

    boolean contains(double lat, double lon) {
        double px = Geo.x(lon), py = Geo.y(lat);
        if (rings.length == 0) return Geo.distance(lat, lon, Geo.lat(y), Geo.lon(x)) <= radius;
        if (px < left || px > right || py < top || py > bottom) return false;
        boolean in = false; // gerade/ungerade ueber alle Ringe, damit Loecher frei bleiben
        for (double[] r : rings) {
            for (int i = 0, j = r.length - 2; i < r.length; j = i, i += 2) {
                if (r[i + 1] > py != r[j + 1] > py && px < (r[j] - r[i]) * (py - r[i + 1]) / (r[j + 1] - r[i + 1]) + r[i]) in = !in;
            }
        }
        return in;
    }

    String kindName() {
        switch (kind) {
            case VERBOTEN: return "Flugverbot";
            case GENEHMIGUNG: return "Nur mit Genehmigung";
            case FLUGPLATZ: return "Nähe Flugplatz";
            default: return "Schutzgebiet";
        }
    }
}
