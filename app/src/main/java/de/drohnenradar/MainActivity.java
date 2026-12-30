package de.drohnenradar;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.location.LocationManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateUtils;
import android.text.util.Linkify;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.tileprovider.MapTileProviderBasic;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.tileprovider.tilesource.XYTileSource;
import org.osmdroid.tileprovider.util.SimpleInvalidationHandler;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.util.MapTileIndex;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.CopyrightOverlay;
import org.osmdroid.views.overlay.TilesOverlay;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public class MainActivity extends Activity {
    /** Kehrt nur die Helligkeit um und laesst die Farbtoene stehen: Wasser bleibt blau, Wald gruen. */
    private static final float[] DARK_MAP = {
            0.494f, -1.230f, -0.124f, 0, 237,
            -0.366f, -0.370f, -0.124f, 0, 237,
            -0.366f, -1.230f, 0.736f, 0, 237,
            0, 0, 0, 1, 0};

    // Bleiben beim Drehen und Aufklappen erhalten
    private static Drone selected;
    private static GeoPoint centre;
    private static double zoom;
    private static boolean stoppedByUser;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Drone, Row> rows = new HashMap<>();
    private MapView map;
    private DroneOverlay overlay;
    private LinearLayout list;
    private TextView status, empty, toggle;
    private ZoneOverlay zones;
    private TilesOverlay german;
    private MapTileProviderBasic germanTiles;
    private TextView credit, zoneLine;
    private boolean asked, locating;
    /** Karte soll zum eigenen Standort springen, sobald er feststeht. */
    private static boolean jump; // ueberlebt, wenn Android die Ansicht beim Start neu aufbaut
    private static long left = -1;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) asked = state.getBoolean("asked");
        IConfigurationProvider conf = org.osmdroid.config.Configuration.getInstance();
        conf.setUserAgentValue(getPackageName() + "/" + BuildConfig.VERSION_NAME); // verlangt OpenStreetMap
        conf.setOsmdroidBasePath(new File(getFilesDir(), "karte"));
        conf.setOsmdroidTileCache(new File(getFilesDir(), "karte/kacheln"));
        conf.setTileFileSystemCacheMaxBytes(400L << 20);
        conf.setTileFileSystemCacheTrimBytes(300L << 20);

        Configuration c = getResources().getConfiguration();
        boolean side = c.screenWidthDp >= 600 || c.orientation == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(side ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.surface));
        View mapArea = mapArea(), panel = panel();
        if (side) {
            root.addView(panel, new LinearLayout.LayoutParams(dp(Math.min(360, c.screenWidthDp * 2 / 5)), -1));
            root.addView(mapArea, new LinearLayout.LayoutParams(0, -1, 1));
        } else {
            root.addView(mapArea, new LinearLayout.LayoutParams(-1, 0, 58));
            root.addView(panel, new LinearLayout.LayoutParams(-1, 0, 42));
        }
        setContentView(root);
    }

    private View mapArea() {
        map = new MapView(this);
        map.setTileSource(TileSourceFactory.MAPNIK);
        map.setMultiTouchControls(true);
        map.setTilesScaledToDpi(true);
        map.setMinZoomLevel(3.0);
        map.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
        map.setVerticalMapRepetitionEnabled(false);
        map.setScrollableAreaLimitLatitude(MapView.getTileSystem().getMaxLatitude(), MapView.getTileSystem().getMinLatitude(), 0);
        if (darkMap()) map.getOverlayManager().getTilesOverlay().setColorFilter(new ColorMatrixColorFilter(DARK_MAP));
        Context onMap = mapColours();
        overlay = new DroneOverlay(onMap, d -> select(d, false));
        overlay.selected = selected;
        CopyrightOverlay copyright = new CopyrightOverlay(this);
        copyright.setTextColor(onMap.getColor(R.color.muted));
        germanTiles = new MapTileProviderBasic(getApplicationContext(), new XYTileSource("dipul", 8, 18, 256, ".png", new String[]{""}) {
            @Override public String getTileURLString(long tile) {
                double n = 1 << MapTileIndex.getZoom(tile), size = Geo.EQUATOR / n;
                double west = MapTileIndex.getX(tile) * size - Geo.EQUATOR / 2, north = Geo.EQUATOR / 2 - MapTileIndex.getY(tile) * size;
                if (!Zones.inGermany(Geo.lat((MapTileIndex.getY(tile) + 0.5) / n), Geo.lon((MapTileIndex.getX(tile) + 0.5) / n))) return null;
                return Zones.GERMAN + "&request=GetMap&format=image/png&transparent=true&width=512&height=512&layers=" + Zones.GERMAN_LAYERS
                        + String.format(Locale.US, "&bbox=%.2f,%.2f,%.2f,%.2f", west, north - size, west + size, north);
            }
        });
        germanTiles.getTileRequestCompleteHandlers().add(new SimpleInvalidationHandler(map));
        german = new TilesOverlay(germanTiles, this);
        german.setLoadingBackgroundColor(Color.TRANSPARENT);
        german.setLoadingLineColor(Color.TRANSPARENT);
        map.getOverlays().add(german);
        zones = new ZoneOverlay(onMap, this::zonesAt);
        map.getOverlays().add(zones);
        map.getOverlays().add(copyright);
        map.getOverlays().add(overlay);
        if (centre != null) {
            map.getController().setZoom(zoom);
            map.getController().setCenter(centre);
        } else {
            SharedPreferences last = Here.prefs(this); // bis der Standort feststeht, der letzte bekannte
            boolean known = last.contains("lat");
            map.getController().setZoom(known ? nearZoom(last.getFloat("lat", 0)) : 4.0);
            map.getController().setCenter(new GeoPoint(last.getFloat("lat", 47), last.getFloat("lon", 8.5f)));
        }

        map.setOnTouchListener((v, e) -> { // wer die Karte selbst bewegt, wird nicht mehr zurueckgeholt
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) jump = false;
            return false;
        });

        FrameLayout area = new FrameLayout(this);
        area.addView(map, new FrameLayout.LayoutParams(-1, -1));
        credit = text(12, R.color.text);
        credit.setPadding(dp(8), dp(4), dp(8), dp(4));
        credit.setBackgroundColor((getColor(R.color.surface) & 0xFFFFFF) | 0xCC000000);
        area.addView(credit, new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.TOP));
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.VERTICAL);
        buttons.addView(round("◎", "Mein Standort", v -> centreMe(true)));
        buttons.addView(round("⛶", "Alles zeigen", v -> showAll()));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.BOTTOM);
        p.setMargins(0, 0, dp(12), dp(12));
        area.addView(buttons, p);
        return area;
    }

    private View panel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(4), dp(4), dp(4));
        status = text(15, R.color.text);
        status.setOnClickListener(v -> fix());
        status.setMinHeight(dp(48));
        status.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        toggle = button("Starten", v -> toggleSearch());
        bar.addView(toggle);
        TextView more = button("⋮", this::menu);
        more.setTextSize(22);
        more.setContentDescription("Mehr");
        bar.addView(more);
        panel.addView(bar);
        zoneLine = text(15, R.color.zone_air);
        zoneLine.setPadding(dp(16), dp(4), dp(16), dp(12));
        zoneLine.setOnClickListener(v -> zonesAt(new GeoPoint(Radar.I.myLat, Radar.I.myLon)));
        panel.addView(zoneLine);
        panel.addView(divider());

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        empty = text(15, R.color.muted);
        empty.setPadding(dp(16), dp(16), dp(16), dp(16));
        empty.setLineSpacing(0, 1.15f);
        list.addView(empty);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return panel;
    }

    // --- Lebenslauf ---

    @Override protected void onStart() {
        super.onStart();
        // Beim Oeffnen und nach laengerer Pause zum Standort, nicht aber beim Drehen
        if (left < 0 || SystemClock.elapsedRealtime() - left > 30_000) jump = true;
        ZoneJob.schedule(this);
    }

    @Override protected void onStop() {
        left = isChangingConfigurations() ? Long.MAX_VALUE / 2 : SystemClock.elapsedRealtime();
        super.onStop();
    }

    private void locate(boolean on) {
        if (on == locating || on && !has(Manifest.permission.ACCESS_FINE_LOCATION)) return;
        locating = on;
        if (on) Here.start(this); else Here.stop();
    }

    @Override protected void onResume() {
        super.onResume();
        map.onResume();
        locate(true);
        if (!stoppedByUser && !ScanService.running) {
            if (allowed()) ScanService.start(this);
            else if (!asked) ask();
        }
        refresh.run();
    }

    @Override protected void onPause() {
        main.removeCallbacks(refresh);
        locate(false);
        centre = new GeoPoint(map.getMapCenter().getLatitude(), map.getMapCenter().getLongitude());
        zoom = map.getZoomLevelDouble();
        map.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        map.onDetach();
        germanTiles.detach();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("asked", asked);
    }

    private final Runnable refresh = new Runnable() {
        private boolean texts;
        @Override public void run() {
            texts = !texts; // Karte jede Sekunde, Texte ruhiger alle zwei
            if (texts) show(); else map.invalidate();
            main.postDelayed(this, 1000);
        }
    };

    // --- Rechte ---

    private boolean has(String permission) { return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }

    private boolean allowed() {
        return has(Manifest.permission.ACCESS_FINE_LOCATION) && (Build.VERSION.SDK_INT < 31 || has(Manifest.permission.BLUETOOTH_SCAN));
    }

    private void ask() {
        asked = true;
        List<String> want = new ArrayList<>();
        want.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        want.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= 31) want.add(Manifest.permission.BLUETOOTH_SCAN);
        if (Build.VERSION.SDK_INT >= 33) {
            want.add(Manifest.permission.NEARBY_WIFI_DEVICES);
            want.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        requestPermissions(want.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        locate(true);
        if (allowed()) ScanService.start(this);
    }

    private void toggleSearch() {
        if (ScanService.running) {
            stoppedByUser = true;
            Demo.stop();
            ScanService.stop(this);
        } else {
            stoppedByUser = false;
            if (allowed()) ScanService.start(this);
            else if (shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) || !asked) ask();
            else open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
        main.postDelayed(this::show, 300);
    }

    /** Was die Suche gerade behindert, oder null. */
    private String problem() {
        if (!allowed()) return "Berechtigung fehlt: genauer Standort und Geräte in der Nähe";
        LocationManager l = getSystemService(LocationManager.class);
        if (Build.VERSION.SDK_INT >= 28 && !l.isLocationEnabled()) return "Standort ist aus. Zum Einschalten tippen";
        BluetoothAdapter b = ScanService.adapter(this);
        if (b != null && !b.isEnabled()) return "Bluetooth ist aus. Zum Einschalten tippen";
        WifiManager w = getApplicationContext().getSystemService(WifiManager.class);
        if (w != null && !w.isWifiEnabled()) return "WLAN ist aus. Zum Einschalten tippen";
        return null;
    }

    private void fix() {
        String p = problem();
        if (p == null) { diagnosis(); return; }
        if (p.startsWith("Berechtigung")) { stoppedByUser = false; if (!ScanService.running) toggleSearch(); }
        else open(new Intent(p.startsWith("Standort") ? Settings.ACTION_LOCATION_SOURCE_SETTINGS
                : p.startsWith("Bluetooth") ? Settings.ACTION_BLUETOOTH_SETTINGS : Settings.ACTION_WIFI_SETTINGS));
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (RuntimeException e) { Toast.makeText(this, "Keine passende App gefunden", Toast.LENGTH_LONG).show(); }
    }

    // --- Menue ---

    private void menu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, Demo.on ? "Demo beenden" : "Demo starten");
        m.getMenu().add(0, 2, 1, "Neue Drohnen melden").setCheckable(true).setChecked(ScanService.alerts(this));
        m.getMenu().add(0, 5, 2, "Flugzonen zeigen").setCheckable(true).setChecked(Zones.visible(this));
        m.getMenu().add(0, 7, 3, "Dunkle Karte").setCheckable(true).setChecked(darkMap());
        m.getMenu().add(0, 6, 3, "Stand der Flugzonen");
        m.getMenu().add(0, 3, 4, "Liste leeren");
        m.getMenu().add(0, 4, 5, "Diagnose");
        m.setOnMenuItemClickListener(i -> {
            switch (i.getItemId()) {
                case 1: demo(); break;
                case 2: getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("melden", !i.isChecked()).apply(); break;
                case 3: Demo.on = false; Radar.I.clear(false); break;
                case 5: Zones.prefs(this).edit().putBoolean("zeigen", !i.isChecked()).apply(); break;
                case 6: zoneInfo(); break;
                case 7:
                    getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("dunkleKarte", !i.isChecked()).apply();
                    recreate();
                    return true;
                default: diagnosis();
            }
            show();
            return true;
        });
        m.show();
    }

    private void demo() {
        if (Demo.on) { Demo.stop(); return; }
        if (!ScanService.running) toggleSearch(); // der Dienst bewegt die Demo-Drohnen
        double lat = Radar.I.knowsMe() ? Radar.I.myLat : map.getMapCenter().getLatitude();
        double lon = Radar.I.knowsMe() ? Radar.I.myLon : map.getMapCenter().getLongitude();
        Demo.start(lat, lon, SystemClock.elapsedRealtime());
        showAll();
    }

    private String carDiagnosis() {
        String version;
        try { version = getPackageManager().getPackageInfo("com.google.android.projection.gearhead", 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { version = null; }
        long shown = getSharedPreferences("app", MODE_PRIVATE).getLong("imAuto", 0);
        boolean notices = getSystemService(android.app.NotificationManager.class).areNotificationsEnabled() && ScanService.alerts(this);
        return "Android Auto: " + (version == null ? "nicht installiert" : "Version " + version) + ", " + (Notices.inCar(this) ? "gerade verbunden" : "gerade nicht verbunden")
                + "\nAndroid " + Build.VERSION.RELEASE + (Build.VERSION.SDK_INT >= 35 ? ": reicht für die Karte im Stand" : ": zu alt für die Karte, nötig ist 15")
                + "\nMeldungen: " + (notices ? "erlaubt" : "ausgeschaltet")
                + "\nKarte im Auto geöffnet: " + (shown == 0 ? "noch nie" : DateUtils.getRelativeTimeSpanString(shown, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS));
    }

    private void diagnosis() {
        BluetoothAdapter b = ScanService.adapter(this);
        String wifiAge = ScanService.lastWifiResults == 0 ? "noch kein Ergebnis"
                : "letzte Suche " + Geo.ago(SystemClock.elapsedRealtime() - ScanService.lastWifiResults) + ", " + ScanService.wifiNetworks + " Netze";
        String s = "Bluetooth 4: " + (ScanService.bleOn ? "sucht" : "sucht nicht") + (ScanService.bleError.isEmpty() ? "" : " (" + ScanService.bleError + ")")
                + "\nBluetooth 5 Long Range: " + (ScanService.supportsLongRange(b) ? "wird unterstützt" : "kann dieses Handy nicht")
                + "\nEmpfangen: " + ScanService.blePackets
                + "\n\nWLAN-Beacon: " + (Build.VERSION.SDK_INT < 30 ? "erst ab Android 11" : wifiAge)
                + "\nEmpfangen: " + ScanService.wifiPackets
                + "\n\nWLAN NAN: " + (!ScanService.supportsNan(this) ? "kann dieses Handy nicht" : ScanService.nanOn ? "sucht" : "sucht nicht")
                + "\nEmpfangen: " + ScanService.nanPackets
                + (ScanService.throttled ? "\n\nAndroid erlaubt die WLAN-Suche nur etwa alle 30 Sekunden. Schneller geht es, wenn du in den Entwickleroptionen „Drosselung der WLAN-Suche“ ausschaltest." : "");
        s += "\n\n" + carDiagnosis();
        new AlertDialog.Builder(this).setTitle("Diagnose · Version " + BuildConfig.VERSION_NAME).setMessage(s).setPositiveButton("Schließen", null).show();
    }

    // --- Karte ---

    /** Rund 2 km auf der schmaleren Seite: so weit reicht der Empfang, und Strassen bleiben lesbar. */
    private double nearZoom(double lat) {
        Configuration c = getResources().getConfiguration();
        return Geo.zoomFor(lat, 2000, Math.min(c.screenWidthDp, c.screenHeightDp));
    }

    private void centreMe(boolean say) {
        if (Radar.I.knowsMe()) {
            map.getController().animateTo(new GeoPoint(Radar.I.myLat, Radar.I.myLon), nearZoom(Radar.I.myLat), 500L);
        } else if (say) Toast.makeText(this, "Noch kein Standort", Toast.LENGTH_SHORT).show();
    }

    private void showAll() {
        List<GeoPoint> points = new ArrayList<>();
        for (Drone d : Radar.I.drones) {
            if (d.hasPosition()) points.add(new GeoPoint(d.lat, d.lon));
            if (d.hasPilot()) points.add(new GeoPoint(d.pilotLat, d.pilotLon));
        }
        if (points.isEmpty()) { centreMe(true); return; }
        if (Radar.I.knowsMe()) points.add(new GeoPoint(Radar.I.myLat, Radar.I.myLon));
        BoundingBox box = BoundingBox.fromGeoPoints(points);
        if (box.getDiagonalLengthInMeters() < 200) {
            map.getController().setZoom(17.0);
            map.getController().setCenter(box.getCenterWithDateLine());
        } else map.zoomToBoundingBox(box, false, dp(56), 18.0, null);
    }

    private void select(Drone d, boolean move) {
        selected = selected == d && move ? null : d;
        if (selected != null && move && d.hasPosition()) {
            if (map.getZoomLevelDouble() < 14) map.getController().setZoom(16.0);
            map.getController().animateTo(new GeoPoint(d.lat, d.lon));
        }
        show();
        Row row = rows.get(selected);
        if (row != null) row.box.post(() -> row.box.requestRectangleOnScreen(new android.graphics.Rect(0, 0, row.box.getWidth(), row.box.getHeight())));
    }

    // --- Flugzonen ---

    private void showZones() {
        boolean on = Zones.visible(this);
        double lat = map.getMapCenter().getLatitude(), lon = map.getMapCenter().getLongitude();
        boolean near = map.getZoomLevelDouble() >= ZoneOverlay.MIN_ZOOM;
        zones.setEnabled(on);
        german.setEnabled(on && near && Zones.inGermany(lat, lon));
        credit.setVisibility(on ? View.VISIBLE : View.GONE);
        set(credit, !near ? "Für Flugzonen näher heranzoomen" : Zones.busy ? "Flugzonen werden geladen …"
                : "Flugzonen: " + (Zones.inSwitzerland(lat, lon) ? "BAZL" + (Zones.inGermany(lat, lon) ? ", DFS, BKG 2026" : "") : Zones.inGermany(lat, lon) ? "Geodaten DFS, BKG 2026"
                : Zones.inNewZealand(lat, lon) ? "OurAirports, Crown Copyright DOC" : "nur Flugplätze (OurAirports)"));
        List<Zone> here = on ? Zones.at(Radar.I.myLat, Radar.I.myLon) : new ArrayList<>();
        zoneLine.setVisibility(here.isEmpty() ? View.GONE : View.VISIBLE);
        if (!here.isEmpty()) set(zoneLine, "Du bist in: " + here.get(0).name + " (" + here.get(0).kindName() + ")" + (here.size() > 1 ? " und " + (here.size() - 1) + (here.size() == 2 ? " weiteren Zone" : " weiteren Zonen") : ""));
        if (on) Zones.keepFresh(this, places(lat, lon, near), false, null);
    }

    private List<double[]> places(double lat, double lon, boolean near) {
        List<double[]> p = new ArrayList<>();
        if (Radar.I.knowsMe()) p.add(new double[]{Radar.I.myLat, Radar.I.myLon});
        if (near) {
            p.add(new double[]{lat, lon});
            if (map.getZoomLevelDouble() >= 9.5) { // Ecken der Karte, falls sie in ein Nachbarfeld ragen
                BoundingBox b = map.getBoundingBox();
                for (double y : new double[]{b.getLatNorth(), b.getLatSouth()}) for (double x : new double[]{b.getLonWest(), b.getLonEast()}) p.add(new double[]{y, x});
            }
        }
        return p;
    }

    private void zonesAt(GeoPoint p) {
        double lat = p.getLatitude(), lon = p.getLongitude();
        StringBuilder s = new StringBuilder();
        List<Zone> found = Zones.at(lat, lon);
        for (Zone z : found.subList(0, Math.min(10, found.size()))) s.append(z.name).append("\n").append(z.kindName()).append(z.text.isEmpty() ? "" : "\n" + z.text)
                .append("\nQuelle: ").append(z.source).append("\n\n");
        if (Zones.inGermany(lat, lon) && Zones.online(this)) {
            Zones.askGermany(lat, lon, answer -> {
                if (isFinishing() || isDestroyed()) return;
                if (answer == null) s.append("Die amtliche Auskunft für Deutschland ist gerade nicht erreichbar.\n\n");
                else if (!answer.isEmpty()) s.append(answer).append("\nQuelle Geodaten: DFS, BKG 2026\n\n");
                zoneDialog(s);
            });
        } else {
            if (Zones.inGermany(lat, lon) && !Zones.inSwitzerland(lat, lon)) s.append("Ohne Internet gibt es für Deutschland keine Einzelheiten.");
            zoneDialog(s);
        }
    }

    private void zoneDialog(StringBuilder s) {
        if (s.length() == 0) { Toast.makeText(this, "Hier ist keine Zone bekannt. Das ist keine Freigabe.", Toast.LENGTH_LONG).show(); return; }
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Flugzonen an dieser Stelle").setMessage(s.toString().trim()).setPositiveButton("Schließen", null).show();
        TextView message = d.findViewById(android.R.id.message);
        if (message != null) Linkify.addLinks(message, Linkify.WEB_URLS);
    }

    private void zoneInfo() {
        StringBuilder s = new StringBuilder();
        Map<String, Long> times = new TreeMap<>();
        for (Map.Entry<String, ?> e : Zones.prefs(this).getAll().entrySet())
            if (e.getValue() instanceof Long) times.merge(Zones.title(e.getKey()), (Long) e.getValue(), Math::max);
        for (Map.Entry<String, Long> e : times.entrySet())
            s.append(e.getKey()).append(": ").append(DateUtils.getRelativeTimeSpanString(e.getValue(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)).append('\n');
        if (times.isEmpty()) s.append("Noch nichts geladen. Dafür ist einmal Internet nötig.\n");
        if (!Zones.lastError.isEmpty()) s.append("Letzter Fehler: ").append(Zones.lastError).append('\n');
        boolean key = !Zones.prefs(this).getString("openaip", "").isEmpty();
        s.append("Deutschland (dipul): direkt in der Karte\n\nRot: Luftverkehr und Sicherheit. Violett: Schutzgebiete.\n\n"
                + "Die App aktualisiert sich bei Internetzugriff selbst. Die Karte ist unvollständig und ersetzt nicht die amtliche Auskunft vor dem Flug. "
                + "In Deutschland fehlen zum Beispiel Wohngebiete, Bahnlinien und Autobahnen.\n\n"
                + (key ? "OpenAIP ist eingerichtet." : "Kontrollzonen und militärische Gebiete außerhalb der Schweiz und Deutschlands kommen von OpenAIP. Dafür brauchst du einen kostenlosen Schlüssel von openaip.net."));
        new AlertDialog.Builder(this).setTitle("Stand der Flugzonen").setMessage(s).setPositiveButton("Schließen", null)
                .setNeutralButton("OpenAIP-Schlüssel", (d, w) -> askKey())
                .setNegativeButton("Aktualisieren", (d, w) -> refreshZones()).show();
    }

    private void refreshZones() {
        if (!Zones.online(this)) { Toast.makeText(this, "Kein Internet", Toast.LENGTH_SHORT).show(); return; }
        Zones.keepFresh(this, places(map.getMapCenter().getLatitude(), map.getMapCenter().getLongitude(), true), true, () ->
                Toast.makeText(getApplicationContext(), Zones.lastError.isEmpty() ? "Flugzonen sind aktuell" : Zones.lastError, Toast.LENGTH_LONG).show());
    }

    private void askKey() {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint("API-Schlüssel von openaip.net");
        input.setText(Zones.prefs(this).getString("openaip", ""));
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(input);
        new AlertDialog.Builder(this).setTitle("OpenAIP-Schlüssel").setView(box).setNegativeButton("Abbrechen", null)
                .setPositiveButton("Speichern", (d, w) -> {
                    Zones.prefs(this).edit().putString("openaip", input.getText().toString().trim()).apply();
                    refreshZones();
                }).show();
    }

    // --- Anzeige ---

    private void show() {
        long now = SystemClock.elapsedRealtime();
        if (jump && Radar.I.knowsMe() && map.isLayoutOccurred()) {
            map.getController().setZoom(nearZoom(Radar.I.myLat));
            map.getController().setCenter(new GeoPoint(Radar.I.myLat, Radar.I.myLon));
            Log.i("drohnenradar", "Karte zum Standort, Zoom " + Math.round(map.getZoomLevelDouble() * 10) / 10.0);
            jump = now - Radar.I.myTime > 20_000; // war es ein alter Wert, beim frischen noch einmal
        }
        showZones();
        List<Drone> drones = Radar.I.drones;
        if (selected != null && !drones.contains(selected)) selected = null;
        overlay.selected = selected;

        String problem = problem();
        long active = drones.stream().filter(d -> !d.stale(now) && !d.suspected()).count();
        long maybe = drones.stream().filter(d -> !d.stale(now) && d.suspected()).count();
        set(toggle, ScanService.running ? "Beenden" : "Starten");
        status.setTextColor(getColor(problem != null ? R.color.warn : R.color.text));
        set(status, problem != null ? problem : !ScanService.running ? "Suche ist aus"
                : active == 0 ? (maybe == 0 ? "Suche läuft …" : maybe + " vermutlich in Reichweite")
                : (active == 1 ? "1 Drohne in Reichweite" : active + " Drohnen in Reichweite") + (maybe == 0 ? "" : ", " + maybe + " vermutlich"));

        empty.setVisibility(drones.isEmpty() ? View.VISIBLE : View.GONE);
        set(empty, "Noch keine Drohne empfangen.\n\nMit Position zeigt die App nur Drohnen, die Remote ID senden. Manche Kameradrohnen erkennt sie am WLAN, dann ohne Position. Selbst gebaute FPV-Drohnen bleiben meist unsichtbar."
                + "\n\nZum Ausprobieren: ⋮ → Demo starten");
        for (Drone d : new ArrayList<>(rows.keySet())) if (!drones.contains(d)) list.removeView(rows.remove(d).box);
        for (int i = drones.size() - 1; i >= 0; i--) { // neueste zuletzt eingefuegt, also oben
            Drone d = drones.get(i);
            Row row = rows.get(d);
            if (row == null) {
                row = new Row(d);
                rows.put(d, row);
                list.addView(row.box, 0);
            }
            row.update(now);
        }
        map.invalidate();
    }

    /** Zeile in der Liste; angetippt klappt sie alle Angaben auf. */
    private final class Row {
        final Drone d;
        final LinearLayout box = new LinearLayout(MainActivity.this);
        final TextView name = text(17, R.color.text), age = text(14, R.color.muted), line = text(15, R.color.text), more = text(15, R.color.text);
        final LinearLayout actions = new LinearLayout(MainActivity.this);
        final TextView toDrone, toPilot;

        Row(Drone d) {
            this.d = d;
            box.setOrientation(LinearLayout.VERTICAL);
            LinearLayout inner = new LinearLayout(MainActivity.this);
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setPadding(dp(16), dp(12), dp(16), dp(12));
            LinearLayout head = new LinearLayout(MainActivity.this);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            head.addView(age);
            inner.addView(head);
            inner.addView(line);
            more.setLineSpacing(0, 1.2f);
            more.setPadding(0, dp(8), 0, 0);
            inner.addView(more);
            toDrone = button("Drohne in Karten-App", v -> maps(d.lat, d.lon));
            toPilot = button("", v -> maps(d.pilotLat, d.pilotLon));
            actions.setOrientation(LinearLayout.VERTICAL);
            actions.addView(toDrone);
            actions.addView(toPilot);
            for (TextView t : new TextView[]{toDrone, toPilot}) t.setPadding(0, 0, dp(12), 0);
            inner.addView(actions);
            box.addView(inner);
            box.addView(divider());
            box.setOnClickListener(v -> select(d, true));
        }

        void update(long now) {
            boolean open = d == selected, stale = d.stale(now);
            box.setBackgroundColor(getColor(open ? R.color.selected : R.color.surface));
            set(name, d.name());
            name.setTextColor(getColor(d.status == 3 ? R.color.warn : stale ? R.color.muted : R.color.text));
            set(age, Geo.ago(now - d.lastSeen));
            String away = Radar.I.fromMe(d.lat, d.lon);
            line.setTextColor(getColor(stale ? R.color.muted : R.color.text));
            set(line, d.suspected() ? "Vermutlich Drohne · Signal " + WifiName.strength(d.rssi) : !d.hasPosition() ? "Noch keine Position" : (away.isEmpty() ? "" : away + " · ")
                    + "Höhe " + Geo.metres(Double.isNaN(d.height) ? d.bestAltitude() : d.height) + (Double.isNaN(d.height) ? " ü. M." : "") + " · " + Geo.kmh(d.speed));
            more.setVisibility(open ? View.VISIBLE : View.GONE);
            actions.setVisibility(open ? View.VISIBLE : View.GONE);
            if (!open) return;
            toDrone.setVisibility(d.hasPosition() ? View.VISIBLE : View.GONE);
            toPilot.setVisibility(d.hasPilot() ? View.VISIBLE : View.GONE);
            set(toPilot, d.pilotLabel() + " in Karten-App");
            set(more, details());
        }

        private String details() {
            StringBuilder s = new StringBuilder();
            if (d.demo) s.append("Erfundene Drohne zum Ausprobieren\n");
            if (d.suspected()) {
                s.append("Nur am WLAN erkannt. Es kann auch eine Fernsteuerung, eine Kamera oder ein Router mit ähnlichem Namen sein. Position und Pilot sind nicht bekannt.\n");
                add(s, "Vermutetes Modell", d.wifiModel);
                add(s, "Signal", d.rssi + " dBm. Wird es stärker, kommst du näher.");
                return s.toString().trim();
            }
            add(s, "WLAN", d.wifiName);
            add(s, "Status", d.statusName());
            add(s, d.pilotLabel(), !d.hasPilot() ? "nicht gesendet" : pilotWhere());
            add(s, d.heightOverGround ? "Höhe über Grund" : "Höhe über Startpunkt", Double.isNaN(d.height) ? "" : Geo.metres(d.height));
            add(s, "Höhe GPS", Double.isNaN(d.altitude) ? "" : Geo.metres(d.altitude));
            add(s, "Steigt/sinkt", Double.isNaN(d.climb) ? "" : String.format(Locale.GERMAN, "%+.1f m/s", d.climb));
            add(s, "Flugrichtung", Double.isNaN(d.heading) ? "" : Geo.compass(d.heading) + " (" + Math.round(d.heading) + "°)");
            List<Zone> in = Zones.at(d.lat, d.lon);
            if (!in.isEmpty()) add(s, "Fliegt in", in.get(0).name + " (" + in.get(0).kindName() + ")" + (in.size() > 1 ? " und " + (in.size() - 1) + " weiteren Zonen" : ""));
            add(s, "Bauart", d.typeName());
            add(s, "EU-Klasse", d.className());
            add(s, "Seriennummer", d.serial);
            add(s, "Weitere Kennung", d.otherId);
            add(s, "Betreiber-ID", d.operatorId);
            add(s, "Mitteilung", d.text);
            add(s, "Empfang", String.join(", ", d.via) + (d.rssi == 0 ? "" : ", " + d.rssi + " dBm") + ", " + d.packets + " Meldungen");
            return s.toString().trim();
        }

        private String pilotWhere() {
            String away = Radar.I.fromMe(d.pilotLat, d.pilotLon);
            String toDrone = d.hasPosition() ? Geo.metres(Geo.distance(d.lat, d.lon, d.pilotLat, d.pilotLon)) + " von der Drohne" : "";
            return away + (away.isEmpty() || toDrone.isEmpty() ? "" : " von dir, ") + toDrone;
        }

        private void add(StringBuilder s, String key, String value) {
            if (!value.isEmpty()) s.append(key).append(": ").append(value).append('\n');
        }
    }

    private void maps(double lat, double lon) {
        String at = String.format(Locale.US, "%.6f,%.6f", lat, lon);
        open(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + at + "?q=" + at)));
    }

    // --- Bausteine ---

    private boolean darkMap() { return getSharedPreferences("app", MODE_PRIVATE).getBoolean("dunkleKarte", false); }

    /** Symbole und Zonen richten sich nach der Karte, nicht nach dem Dunkelmodus des Handys. */
    private Context mapColours() {
        Configuration c = new Configuration(getResources().getConfiguration());
        c.uiMode = c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK | (darkMap() ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        return createConfigurationContext(c);
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** Schreibt nur bei Aenderung, sonst meldet Android jedes Mal eine neue Ansicht. */
    private static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }

    private TextView text(int size, int colour) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(getColor(colour));
        return t;
    }

    private TextView button(String label, View.OnClickListener onClick) {
        TextView t = text(15, R.color.drone);
        t.setText(label);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(dp(48));
        t.setMinWidth(dp(48));
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33808080), null, new GradientDrawable()));
        t.setOnClickListener(onClick);
        return t;
    }

    private TextView round(String symbol, String description, View.OnClickListener onClick) {
        TextView t = text(24, R.color.text);
        t.setText(symbol);
        t.setContentDescription(description);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(getColor(R.color.surface));
        g.setStroke(dp(1), getColor(R.color.line));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33808080), g, null));
        t.setOnClickListener(onClick);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(52), dp(52));
        p.topMargin = dp(10);
        t.setLayoutParams(p);
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(getColor(R.color.line));
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        return v;
    }
}
