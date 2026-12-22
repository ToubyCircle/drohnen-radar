package de.drohnenradar;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Writer;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Macht aus den Dateien der verschiedenen Anbieter einheitliche Zonen. */
final class ZoneReader {
    static final String BAZL = "BAZL (amtlich)", DOC = "Department of Conservation", AIRPORTS = "OurAirports", OPENAIP = "OpenAIP";

    private ZoneReader() {}

    // --- Schweiz: GeoJSON des BAZL ---

    static List<Zone> swiss(String json) throws JSONException {
        List<Zone> out = new ArrayList<>();
        JSONArray features = new JSONObject(json).getJSONArray("features");
        for (int i = 0; i < features.length(); i++) {
            JSONObject f = features.getJSONObject(i), p = f.getJSONObject("properties");
            List<List<double[]>> areas = areas(f.optJSONObject("geometry"));
            String restriction = p.optString("restriction");
            if (restriction.equals("NO_RESTRICTION")) continue;
            StringBuilder t = new StringBuilder();
            add(t, "", translate(clean(p, "restrictionConditions")));
            add(t, "Höhe: ", limits(p));
            add(t, "Ausnahmen: ", clean(p, "authorityName"));
            add(t, "", clean(p, "siteURL"));
            int kind = restriction.equals("PROHIBITED") ? Zone.VERBOTEN : Zone.GENEHMIGUNG;
            for (List<double[]> rings : areas) {
                Zone z = Zone.area(kind, clean(p, "name"), t.toString().trim(), BAZL, rings);
                if (!"YES".equals(p.optString("permanent"))) {
                    z.from = time(p.optString("startDateTime"), Long.MIN_VALUE);
                    z.until = time(p.optString("endDateTime"), Long.MAX_VALUE);
                }
                out.add(z);
            }
        }
        return out;
    }

    private static String translate(String s) {
        if (s.equals("The operation of unmanned aircraft is prohibited.")) return "Der Betrieb von Drohnen ist verboten.";
        return s.replaceAll("^The operation of unmanned aircraft weighing more than (\\d+ k?g) is prohibited\\.$", "Der Betrieb von Drohnen über $1 ist verboten.");
    }

    private static String limits(JSONObject p) {
        double low = p.optDouble("lowerLimit", 0), high = p.optDouble("upperLimit", 99999);
        String unit = "FT".equals(p.optString("uomDimensions")) ? " ft" : " m";
        if (low <= 0 && high >= 9999) return "";
        return (low <= 0 ? "Boden" : Math.round(low) + unit) + " bis " + (high >= 9999 ? "unbegrenzt" : Math.round(high) + unit + ("AMSL".equals(p.optString("upperVerticalReference")) ? " ü. M." : " über Grund"));
    }

    private static long time(String s, long otherwise) {
        if (s == null || s.length() < 19) return otherwise;
        try { return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(s.replaceAll("\\.\\d+", "")).getTime(); }
        catch (ParseException e) { return otherwise; }
    }

    // --- Neuseeland: Schutzgebiete des Department of Conservation ---

    static List<Zone> conservation(String json) throws JSONException {
        List<Zone> out = new ArrayList<>();
        JSONObject root = new JSONObject(json);
        if (root.has("error")) throw new JSONException(root.get("error").toString());
        JSONArray features = root.getJSONArray("features");
        for (int i = 0; i < features.length(); i++) {
            JSONObject f = features.getJSONObject(i), p = f.getJSONObject("properties");
            String name = clean(p, "Name");
            for (List<double[]> rings : areas(f.optJSONObject("geometry")))
                out.add(Zone.area(Zone.NATUR, name.isEmpty() ? "Schutzgebiet" : name,
                        "Starten, Schweben und Landen nur mit Genehmigung des DOC, unabhängig vom Gewicht.\ndoc.govt.nz → Recreational drone use", DOC, rings));
        }
        return out;
    }

    // --- Weltweit: Flugplaetze ---

    /** Behaelt aus der grossen Liste nur, was gebraucht wird: Art, Land, Breite, Laenge, Name. */
    static int shrinkAirports(BufferedReader in, Writer out) throws IOException {
        String line = in.readLine();
        if (line == null) throw new IOException("leer");
        List<String> head = csv(line);
        int type = head.indexOf("type"), name = head.indexOf("name"), lat = head.indexOf("latitude_deg"), lon = head.indexOf("longitude_deg"), country = head.indexOf("iso_country");
        if (type < 0 || name < 0 || lat < 0 || lon < 0 || country < 0) throw new IOException("unbekannter Aufbau");
        int count = 0;
        while ((line = in.readLine()) != null) {
            List<String> c = csv(line);
            if (c.size() <= country) continue;
            String t = c.get(type), land = c.get(country);
            if (t.equals("closed") || t.equals("balloonport") || Arrays.asList("CH", "LI", "DE").contains(land)) continue; // dort gibt es amtliche Zonen
            if (t.equals("heliport") && !land.equals("NZ")) continue;
            try { Double.parseDouble(c.get(lat)); Double.parseDouble(c.get(lon)); } catch (NumberFormatException e) { continue; }
            out.write(t + '\t' + land + '\t' + c.get(lat) + '\t' + c.get(lon) + '\t' + c.get(name).replace('\t', ' ') + '\n');
            count++;
        }
        return count;
    }

    static List<Zone> airports(BufferedReader in) throws IOException {
        List<Zone> out = new ArrayList<>();
        for (String line; (line = in.readLine()) != null; ) {
            String[] c = line.split("\t", 5);
            if (c.length < 5) continue;
            boolean nz = c[1].equals("NZ");
            // Bekannt ist nur die Platzmitte; der Zuschlag gleicht den Weg bis zur Platzgrenze grob aus
            double extra = c[0].equals("large_airport") ? 2000 : c[0].equals("medium_airport") ? 1000 : c[0].equals("heliport") ? 0 : 500;
            String text = nz ? "Innerhalb von 4 km um die Platzgrenze ist Fliegen nur unter besonderen Bedingungen erlaubt. Der Kreis ist geschätzt."
                    : "Kreis von 5 km als Hinweis, keine amtliche Zone. Prüfe die Regeln des Landes.";
            out.add(Zone.circle(Zone.FLUGPLATZ, c[4], text, AIRPORTS, Double.parseDouble(c[2]), Double.parseDouble(c[3]), nz ? 4000 + extra : 5000));
        }
        return out;
    }

    static List<String> csv(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') { b.append('"'); i++; }
                else quoted = !quoted;
            } else if (c == ',' && !quoted) { out.add(b.toString()); b.setLength(0); }
            else b.append(c);
        }
        out.add(b.toString());
        return out;
    }

    // --- Weltweit mit eigenem Schluessel: Luftraeume von OpenAIP ---

    static List<Zone> openAip(String json) throws JSONException {
        List<Zone> out = new ArrayList<>();
        JSONArray items = new JSONObject(json).getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            JSONObject a = items.getJSONObject(i);
            String type = airspace(a.optInt("type", -1));
            JSONObject low = a.optJSONObject("lowerLimit");
            if (type == null || high(low)) continue;
            int kind = a.optInt("type") == 3 ? Zone.VERBOTEN : Zone.GENEHMIGUNG;
            String text = type + "\nHöhe: " + limit(low) + " bis " + limit(a.optJSONObject("upperLimit")) + (a.optBoolean("byNotam") ? "\nNur zeitweise aktiv (NOTAM)" : "");
            for (List<double[]> rings : areas(a.optJSONObject("geometry"))) out.add(Zone.area(kind, clean(a, "name"), text, OPENAIP, rings));
        }
        return out;
    }

    private static String airspace(int type) {
        switch (type) {
            case 1: return "Beschränkungsgebiet";
            case 2: return "Gefahrengebiet";
            case 3: return "Flugverbotszone";
            case 4: case 36: return "Kontrollzone";
            case 8: case 9: case 31: return "Zeitweise gesperrt";
            case 13: case 14: return "Platzverkehrszone";
            case 17: case 18: return "Warngebiet";
            case 19: case 29: return "Schutzgebiet mit Flugbeschränkung";
            case 20: return "Hubschrauberzone";
            default: return null; // beginnt in der Regel weit ueber Drohnenhoehe oder schraenkt nicht ein
        }
    }

    /** Beginnt der Luftraum sicher oberhalb der ueblichen 120 m? Bei Hoehen ueber Meer zaehlt das Gelaende mit, daher grosszuegig. */
    private static boolean high(JSONObject l) {
        if (l == null) return false;
        double v = l.optDouble("value", 0);
        if (l.optInt("unit") == 6) return v > 100;
        double feet = l.optInt("unit") == 0 ? v * 3.28 : v;
        return feet > (l.optInt("referenceDatum") == 0 ? 500 : 10000);
    }

    private static String limit(JSONObject l) {
        if (l == null) return "unbekannt";
        long v = Math.round(l.optDouble("value", 0));
        if (l.optInt("unit") == 6) return "FL " + v;
        boolean ground = l.optInt("referenceDatum") == 0;
        return ground && v == 0 ? "Boden" : v + (l.optInt("unit") == 0 ? " m" : " ft") + (ground ? " über Grund" : " ü. M.");
    }

    // --- Deutschland: Textantwort der Plattform dipul ---

    /** Je Zone ein Block "Results for FeatureType ..." mit Zeilen "feld = wert", getrennt durch Striche. */
    static String german(String plain) throws IOException {
        if (plain.contains("ServiceException")) throw new IOException(plain.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim());
        Set<String> lines = new LinkedHashSet<>();
        String layer = "", name = "";
        boolean open = false;
        for (String raw : plain.split("\n")) {
            String l = raw.trim();
            if (l.startsWith("Results for FeatureType")) {
                layer = l.replaceAll("^.*[:/]([^:/']+)'?:?$", "$1").replace('_', ' ').replace("ae", "ä").replace("oe", "ö");
                if (!layer.isEmpty()) layer = layer.substring(0, 1).toUpperCase(Locale.GERMAN) + layer.substring(1);
                name = "";
                open = false;
            } else if (l.startsWith("---")) {
                if (open) lines.add(name.isEmpty() ? layer : name + " (" + layer + ")");
                name = "";
                open = false;
            } else if (l.contains(" = ")) {
                open = true;
                String value = l.substring(l.indexOf(" = ") + 3).trim();
                if (l.startsWith("name = ") && !value.equals("null")) name = value;
            }
        }
        return String.join("\n", lines);
    }

    // --- Gemeinsames ---

    /** Alle Flaechen einer GeoJSON-Geometrie, je Flaeche die Ringe. */
    static List<List<double[]>> areas(JSONObject g) throws JSONException {
        List<List<double[]>> out = new ArrayList<>();
        if (g == null) return out;
        String type = g.optString("type");
        if (type.equals("Polygon")) out.add(rings(g.getJSONArray("coordinates")));
        else if (type.equals("MultiPolygon")) {
            JSONArray a = g.getJSONArray("coordinates");
            for (int i = 0; i < a.length(); i++) out.add(rings(a.getJSONArray(i)));
        } else if (type.equals("GeometryCollection")) {
            JSONArray a = g.getJSONArray("geometries");
            for (int i = 0; i < a.length(); i++) out.addAll(areas(a.getJSONObject(i)));
        }
        out.removeIf(List::isEmpty);
        return out;
    }

    private static List<double[]> rings(JSONArray a) throws JSONException {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONArray r = a.getJSONArray(i);
            if (r.length() < 3) continue;
            double[] xy = new double[r.length() * 2];
            for (int k = 0; k < r.length(); k++) {
                xy[2 * k] = Geo.x(r.getJSONArray(k).getDouble(0));
                xy[2 * k + 1] = Geo.y(r.getJSONArray(k).getDouble(1));
            }
            out.add(xy);
        }
        return out;
    }

    private static String clean(JSONObject p, String key) { return p.isNull(key) ? "" : p.optString(key).trim(); }

    private static void add(StringBuilder t, String label, String value) { if (!value.isEmpty()) t.append(label).append(value).append('\n'); }
}
