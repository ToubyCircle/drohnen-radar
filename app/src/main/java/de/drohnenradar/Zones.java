package de.drohnenradar;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Holt Flugzonen aus dem Internet, bewahrt sie fuer unterwegs auf und findet sie nach Ort. */
final class Zones {
    private static final String TAG = "drohnenradar";
    private static final long HOUR = 3_600_000;
    private static final String SWISS = "https://data.geo.admin.ch/ch.bazl.einschraenkungen-drohnen/einschraenkungen-drohnen/einschraenkungen-drohnen_4326.geojson";
    private static final String AIRPORTS = "https://davidmegginson.github.io/ourairports-data/airports.csv";
    private static final String DOC = "https://services1.arcgis.com/3JjYDyG3oajxU6HO/arcgis/rest/services/DOC_Public_Conservation_Land/FeatureServer/0/query"
            + "?where=1%3D1&outFields=Name&f=geojson&outSR=4326&inSR=4326&geometryType=esriGeometryEnvelope&spatialRel=esriSpatialRelIntersects"
            + "&maxAllowableOffset=0.0002&geometryPrecision=5&orderByFields=OBJECTID&resultRecordCount=1000";

    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Nur im Arbeitsthread: geladene Zonen je Datei. */
    private static final Map<String, List<Zone>> loaded = new HashMap<>();
    /** Fertiger Index nach Gradfeldern; wird im Ganzen ausgetauscht. */
    private static volatile Map<Integer, List<Zone>> index = Collections.emptyMap();
    static volatile String lastError = "";
    static volatile boolean busy;
    private static long lastCheck;
    private static String lastPlace = "";

    private Zones() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("zonen", Context.MODE_PRIVATE); }
    static boolean visible(Context c) { return prefs(c).getBoolean("zeigen", true); }

    static boolean inSwitzerland(double lat, double lon) { return lat > 45.5 && lat < 48.1 && lon > 5.7 && lon < 10.8; }
    static boolean inGermany(double lat, double lon) { return lat > 47.1 && lat < 55.2 && lon > 5.7 && lon < 15.2; }
    static boolean inNewZealand(double lat, double lon) { return lat > -48 && lat < -33.5 && lon > 166 && lon < 179; }

    static boolean online(Context c) {
        ConnectivityManager m = c.getSystemService(ConnectivityManager.class);
        Network n = m.getActiveNetwork();
        NetworkCapabilities k = n == null ? null : m.getNetworkCapabilities(n);
        return k != null && k.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    // --- Laden und Aktualisieren ---

    /**
     * Haelt die Zonen rund um die angegebenen Orte aktuell. Darf oft aufgerufen werden: Ohne Ortswechsel
     * wird nur alle 5 Minuten geprueft, und geladen wird erst, wenn eine Datei veraltet ist.
     */
    static void keepFresh(Context context, List<double[]> places, boolean force, Runnable done) {
        Set<String> keys = new LinkedHashSet<>();
        for (double[] p : places) {
            keys.add("plaetze");
            if (inSwitzerland(p[0], p[1])) keys.add("schweiz");
            if (inNewZealand(p[0], p[1])) keys.add(cell("doc", p, 0.5));
            if (!key(context).isEmpty()) keys.add(cell("aip", p, 2));
        }
        long now = System.currentTimeMillis();
        String place = keys.toString();
        if (!force && place.equals(lastPlace) && now - lastCheck < 5 * 60_000 || keys.isEmpty()) { if (done != null) done.run(); return; }
        lastPlace = place;
        lastCheck = now;
        Context app = context.getApplicationContext();
        busy = true;
        worker.execute(() -> {
            boolean online = online(app), changed = false;
            String error = "";
            for (String k : keys) {
                File f = file(app, k);
                if (!loaded.containsKey(k) && f.exists()) changed |= load(k, f);
                if (changed) publish();
                if (!online || !force && f.exists() && now - prefs(app).getLong(k, 0) < maxAge(k)) continue;
                try {
                    if (fetch(app, k, f) || !loaded.containsKey(k)) changed |= load(k, f);
                    prefs(app).edit().putLong(k, System.currentTimeMillis()).apply();
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "Zonen " + k + ": " + e);
                    error = title(k) + ": " + e.getMessage();
                }
                if (changed) publish();
            }
            lastError = error;
            main.post(() -> { busy = false; if (done != null) done.run(); });
        });
    }

    private static String key(Context c) { return prefs(c).getString("openaip", ""); }

    private static String cell(String kind, double[] p, double size) {
        return kind + "_" + (int) Math.floor(p[0] / size) + "_" + (int) Math.floor(p[1] / size);
    }

    private static long maxAge(String k) { return k.equals("schweiz") ? 6 * HOUR : k.equals("plaetze") ? 7 * 24 * HOUR : k.startsWith("aip") ? 24 * HOUR : 7 * 24 * HOUR; }

    static String title(String k) {
        return k.equals("schweiz") ? "Schweiz (BAZL)" : k.equals("plaetze") ? "Flugplätze weltweit (OurAirports)"
                : k.startsWith("doc") ? "Schutzgebiete Neuseeland (DOC)" : "Lufträume (OpenAIP)";
    }

    private static File file(Context c, String k) { return new File(new File(c.getFilesDir(), "zonen"), k); }

    private static boolean load(String k, File f) {
        try {
            List<Zone> z;
            if (k.equals("plaetze")) try (BufferedReader r = Files.newBufferedReader(f.toPath())) { z = ZoneReader.airports(r); }
            else {
                z = new ArrayList<>();
                for (String page : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n\u0000\n")) z.addAll(parse(k, page));
            }
            loaded.put(k, z);
            Log.i(TAG, "Zonen " + k + ": " + z.size());
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Zonen lesen " + k, e);
            f.delete(); // beschaedigt: beim naechsten Mal neu holen
            return false;
        }
    }

    private static List<Zone> parse(String k, String json) throws IOException {
        try {
            return k.equals("schweiz") ? ZoneReader.swiss(json) : k.startsWith("doc") ? ZoneReader.conservation(json) : ZoneReader.openAip(json);
        } catch (org.json.JSONException e) { throw new IOException("unlesbare Antwort", e); }
    }

    /** Laedt neu und ersetzt die alte Datei erst, wenn die neue lesbar ist. Liefert false, wenn sich nichts geaendert hat. */
    private static boolean fetch(Context c, String k, File f) throws IOException {
        f.getParentFile().mkdirs();
        File fresh = new File(f.getPath() + ".neu");
        if (k.equals("plaetze") || k.equals("schweiz")) {
            HttpURLConnection h = open(k.equals("schweiz") ? SWISS : AIRPORTS);
            String tag = prefs(c).getString(k + ".etag", "");
            if (f.exists() && !tag.isEmpty()) h.setRequestProperty("If-None-Match", tag);
            try {
                if (h.getResponseCode() == 304) return false;
                try (InputStream in = body(h)) {
                    if (k.equals("schweiz")) {
                        String s = text(in);
                        if (parse(k, s).isEmpty()) throw new IOException("keine Zonen enthalten");
                        Files.write(fresh.toPath(), s.getBytes(StandardCharsets.UTF_8));
                    } else try (Writer w = Files.newBufferedWriter(fresh.toPath())) {
                        if (ZoneReader.shrinkAirports(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), w) < 1000) throw new IOException("Liste unvollständig");
                    }
                }
                String newTag = h.getHeaderField("ETag");
                replace(fresh, f);
                prefs(c).edit().putString(k + ".etag", newTag == null ? "" : newTag).apply();
            } finally { h.disconnect(); }
            return true;
        }
        String[] at = k.split("_");
        double size = at[0].equals("doc") ? 0.5 : 2, south = Integer.parseInt(at[1]) * size, west = Integer.parseInt(at[2]) * size;
        String box = String.format(Locale.US, "%.2f,%.2f,%.2f,%.2f", west, south, west + size, south + size);
        StringBuilder all = new StringBuilder();
        for (int page = 0; page < 8; page++) {
            HttpURLConnection h = at[0].equals("doc") ? open(DOC + "&geometry=" + box + "&resultOffset=" + page * 1000)
                    : open("https://api.core.openaip.net/api/airspaces?limit=500&page=" + (page + 1) + "&bbox=" + box);
            if (at[0].equals("aip")) h.setRequestProperty("x-openaip-api-key", key(c));
            String s;
            try (InputStream in = body(h)) { s = text(in); } finally { h.disconnect(); }
            parse(k, s);
            if (page > 0) all.append("\n\u0000\n");
            all.append(s);
            if (!more(s, at[0].equals("doc"), page)) break;
        }
        Files.write(fresh.toPath(), all.toString().getBytes(StandardCharsets.UTF_8));
        replace(fresh, f);
        return true;
    }

    private static boolean more(String s, boolean doc, int page) throws IOException {
        try {
            org.json.JSONObject o = new org.json.JSONObject(s);
            return doc ? o.getJSONArray("features").length() >= 1000 : page + 1 < o.optInt("totalPages", 1);
        } catch (org.json.JSONException e) { throw new IOException(e); }
    }

    private static void replace(File from, File to) throws IOException {
        Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15_000);
        h.setReadTimeout(30_000);
        h.setRequestProperty("User-Agent", "Drohnen-Radar/" + BuildConfig.VERSION_NAME);
        return h;
    }

    private static InputStream body(HttpURLConnection h) throws IOException {
        int code = h.getResponseCode();
        if (code == 401 || code == 403) throw new IOException("Zugriff verweigert, Schlüssel prüfen (" + code + ")");
        if (code != 200) throw new IOException("Server antwortet mit " + code);
        return h.getInputStream();
    }

    private static String text(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] part = new byte[65536];
        for (int n; (n = in.read(part)) > 0; ) {
            b.write(part, 0, n);
            if (b.size() > 40 << 20) throw new IOException("Antwort zu gross");
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    // --- Suchen ---

    private static int slot(int x, int y) { return y * 1000 + x; } // Gradfelder: x 0 bis 359, y 0 bis 359

    private static void publish() {
        Map<Integer, List<Zone>> fresh = new HashMap<>();
        Set<Object> known = new java.util.HashSet<>(); // Nachbarfelder liefern Schutzgebiete doppelt
        for (List<Zone> list : loaded.values()) for (Zone z : list) {
            if (z.kind != Zone.FLUGPLATZ && !known.add(z.name + z.source + z.left + z.top + z.right + z.bottom)) continue;
            for (int x = (int) Math.floor(z.left * 360); x <= (int) Math.floor(z.right * 360); x++)
                for (int y = (int) Math.floor(z.top * 360); y <= (int) Math.floor(z.bottom * 360); y++)
                    fresh.computeIfAbsent(slot((x + 360) % 360, y), i -> new ArrayList<>()).add(z);
        }
        index = fresh;
    }

    /** Jede heute gueltige Zone, die das Rechteck (Mercator) beruehrt, einmal. */
    static void inside(double left, double top, double right, double bottom, Consumer<Zone> each) {
        long now = System.currentTimeMillis();
        Set<Zone> seen = new LinkedHashSet<>();
        for (int x = (int) Math.floor(left * 360); x <= (int) Math.floor(right * 360); x++)
            for (int y = (int) Math.floor(top * 360); y <= (int) Math.floor(bottom * 360); y++)
                for (Zone z : index.getOrDefault(slot(Math.floorMod(x, 360), y), Collections.emptyList())) if (z.active(now)) seen.add(z);
        seen.forEach(each);
    }

    static List<Zone> at(double lat, double lon) {
        List<Zone> out = new ArrayList<>();
        if (Double.isNaN(lat)) return out;
        double x = Geo.x(lon), y = Geo.y(lat);
        inside(x, y, x, y, z -> { if (z.contains(lat, lon)) out.add(z); });
        out.sort((a, b) -> a.kind - b.kind);
        return out;
    }

    // --- Deutschland: Kartenbilder und Abfrage der amtlichen Plattform dipul ---

    static final String GERMAN = "https://uas-betrieb.de/geoservices/dipul/wms?service=WMS&version=1.1.1&srs=EPSG:3857&styles=";
    static final String GERMAN_LAYERS;
    static {
        String[] names = {"naturschutzgebiete", "nationalparks", "ffh-gebiete", "vogelschutzgebiete", "industrieanlagen", "kraftwerke", "umspannwerke",
                "windkraftanlagen", "stromleitungen", "freibaeder", "krankenhaeuser", "justizvollzugsanstalten", "militaerische_anlagen", "labore",
                "behoerden", "diplomatische_vertretungen", "internationale_organisationen", "polizei", "sicherheitsbehoerden", "kontrollzonen",
                "flughaefen", "flugplaetze", "flugbeschraenkungsgebiete", "temporaere_betriebseinschraenkungen"};
        GERMAN_LAYERS = "dipul:" + String.join(",dipul:", names);
    }

    /** Fragt, welche amtlichen Zonen an einem Ort in Deutschland liegen. */
    static void askGermany(double lat, double lon, Consumer<String> answer) {
        worker.execute(() -> {
            String result;
            double x = (Geo.x(lon) - 0.5) * Geo.EQUATOR, y = (0.5 - Geo.y(lat)) * Geo.EQUATOR, d = 50;
            String url = GERMAN + "&request=GetFeatureInfo&feature_count=20&info_format=application/json&width=101&height=101&x=50&y=50&layers=" + GERMAN_LAYERS
                    + "&query_layers=" + GERMAN_LAYERS + String.format(Locale.US, "&bbox=%.2f,%.2f,%.2f,%.2f", x - d, y - d, x + d, y + d);
            try {
                HttpURLConnection h = open(url);
                try (InputStream in = body(h)) { result = german(text(in)); } finally { h.disconnect(); }
            } catch (IOException | org.json.JSONException | RuntimeException e) {
                Log.w(TAG, "dipul: " + e);
                result = null;
            }
            String r = result;
            main.post(() -> answer.accept(r));
        });
    }

    static String german(String json) throws org.json.JSONException {
        org.json.JSONArray f = new org.json.JSONObject(json).getJSONArray("features");
        Set<String> lines = new LinkedHashSet<>();
        for (int i = 0; i < f.length(); i++) {
            org.json.JSONObject o = f.getJSONObject(i), p = o.getJSONObject("properties");
            String id = o.optString("id"), type = p.optString("type_code", id.contains(".") ? id.substring(0, id.indexOf('.')) : id);
            String name = p.isNull("name") ? "" : p.optString("name");
            type = type.replace('_', ' ').toLowerCase(Locale.GERMAN);
            if (!type.isEmpty()) type = type.substring(0, 1).toUpperCase(Locale.GERMAN) + type.substring(1);
            lines.add(name.isEmpty() ? type : name + " (" + type + ")");
        }
        return String.join("\n", lines);
    }
}
