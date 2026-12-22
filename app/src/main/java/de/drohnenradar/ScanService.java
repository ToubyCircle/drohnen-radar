package de.drohnenradar;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.net.wifi.aware.AttachCallback;
import android.net.wifi.aware.DiscoverySessionCallback;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.aware.SubscribeConfig;
import android.net.wifi.aware.WifiAwareManager;
import android.net.wifi.aware.WifiAwareSession;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.Log;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Sucht auf allen Funkwegen, die das Handy kann, auch bei ausgeschaltetem Display. */
@SuppressLint("MissingPermission") // MainActivity startet den Dienst erst mit allen noetigen Rechten
public class ScanService extends Service {
    private static final String TAG = "drohnenradar";
    static final String STOP = "de.drohnenradar.STOP";
    private static final ParcelUuid ODID = ParcelUuid.fromString("0000fffa-0000-1000-8000-00805f9b34fb");
    private static final byte APP_CODE = 0x0D;
    private static final long BLE_RESTART = 25 * 60_000; // nach 30 min drosselt Android eine Dauersuche

    /** Zustand fuer Anzeige und Diagnose. */
    static boolean running, bleOn, nanOn, throttled;
    static String bleError = "";
    static int blePackets, wifiPackets, nanPackets, wifiNetworks;
    static long lastWifiResults;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Long> seenWifi = new HashMap<>();
    private BluetoothAdapter bluetooth;
    private BluetoothLeScanner scanner;
    private WifiManager wifi;
    private WifiAwareManager aware;
    private WifiAwareSession awareSession;
    private LocationManager location;
    private boolean attaching, listening;
    private long bleStarted, bleTried, wifiTried, nanTried;
    private Location best;

    static void start(Context c) { c.startForegroundService(new Intent(c, ScanService.class)); }
    static void stop(Context c) { c.stopService(new Intent(c, ScanService.class)); }

    static boolean supportsNan(Context c) { return c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE); }

    static BluetoothAdapter adapter(Context c) {
        BluetoothManager m = c.getSystemService(BluetoothManager.class);
        return m == null ? null : m.getAdapter();
    }

    static boolean supportsLongRange(BluetoothAdapter a) {
        return a != null && a.isEnabled() && a.isLeCodedPhySupported() && a.isLeExtendedAdvertisingSupported();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            Notification n = ongoing(this);
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(1, n);
        } catch (RuntimeException e) { // z. B. Recht inzwischen entzogen
            Log.w(TAG, "Dienst", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) begin();
        return START_NOT_STICKY;
    }

    private void begin() {
        running = true;
        bluetooth = adapter(this);
        wifi = getApplicationContext().getSystemService(WifiManager.class);
        if (supportsNan(this)) aware = getSystemService(WifiAwareManager.class);
        location = getSystemService(LocationManager.class);
        IntentFilter f = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(wifiReceiver, f, RECEIVER_EXPORTED);
        else registerReceiver(wifiReceiver, f);
        listening = true;
        for (String p : location.getAllProviders()) {
            if (p.equals(LocationManager.PASSIVE_PROVIDER)) continue;
            try {
                located(location.getLastKnownLocation(p));
                location.requestLocationUpdates(p, 3000, 3, locationListener, Looper.getMainLooper());
            } catch (RuntimeException e) { Log.w(TAG, "Standort " + p, e); }
        }
        tick.run();
    }

    @Override public void onDestroy() {
        running = false;
        main.removeCallbacksAndMessages(null);
        stopBle();
        if (awareSession != null) awareSession.close();
        awareSession = null;
        nanOn = false;
        if (listening) {
            unregisterReceiver(wifiReceiver);
            location.removeUpdates(locationListener);
        }
        super.onDestroy();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = SystemClock.elapsedRealtime();
            ble(now);
            wifi(now);
            nan(now);
            if (Demo.on) Demo.tick(Radar.I, now);
            for (Drone d : Radar.I.tick(now)) alert(d);
            main.postDelayed(this, 1000);
        }
    };

    // --- Bluetooth 4 und 5 (Long Range) ---

    private void ble(long now) {
        if (bluetooth == null) return;
        if (!bluetooth.isEnabled()) { bleOn = false; scanner = null; return; }
        if (bleOn && now - bleStarted > BLE_RESTART) stopBle();
        if (bleOn || now - bleTried < 10_000 && bleTried != 0) return;
        bleTried = now;
        scanner = bluetooth.getBluetoothLeScanner();
        if (scanner == null) return;
        ScanSettings.Builder s = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY);
        if (supportsLongRange(bluetooth)) s.setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED);
        ScanFilter only = new ScanFilter.Builder().setServiceData(ODID, new byte[]{APP_CODE}).build();
        try {
            scanner.startScan(Collections.singletonList(only), s.build(), bleCallback);
            bleOn = true;
            bleStarted = now;
            bleError = "";
        } catch (RuntimeException e) {
            bleError = String.valueOf(e.getMessage());
            Log.w(TAG, "Bluetooth", e);
        }
    }

    private void stopBle() {
        if (bleOn && scanner != null) try { scanner.stopScan(bleCallback); } catch (RuntimeException e) { Log.w(TAG, "Bluetooth", e); }
        bleOn = false;
    }

    private final ScanCallback bleCallback = new ScanCallback() {
        @Override public void onScanResult(int type, android.bluetooth.le.ScanResult r) {
            ScanRecord record = r.getScanRecord();
            byte[] data = record == null ? null : record.getServiceData(ODID);
            if (data == null || data.length < 2 || data[0] != APP_CODE) return;
            String via = r.isLegacy() ? "Bluetooth 4" : "Bluetooth 5";
            // Byte 0 = Kennzahl, 1 = Zaehler, danach die Meldung
            if (Radar.I.receive("bt:" + r.getDevice().getAddress(), via, r.getRssi(), data, 2, SystemClock.elapsedRealtime()) != null) blePackets++;
        }

        @Override public void onScanFailed(int error) {
            if (error == SCAN_FAILED_ALREADY_STARTED) return;
            bleOn = false;
            bleError = "Fehler " + error;
            Log.w(TAG, "Bluetooth-Suche: " + error);
        }
    };

    // --- WLAN Beacon ---

    private void wifi(long now) {
        if (wifi == null) return;
        // Android erlaubt nur 4 Suchen in 2 Minuten, ausser die Drosselung ist in den Entwickleroptionen aus.
        throttled = Build.VERSION.SDK_INT < 30 || wifi.isScanThrottleEnabled();
        if (wifiTried != 0 && now - wifiTried < (throttled ? 31_000 : 4_000)) return;
        wifiTried = now;
        startWifiScan();
    }

    @SuppressWarnings("deprecation") // einziger Weg, eine Suche anzustossen
    private void startWifiScan() {
        try { wifi.startScan(); } catch (RuntimeException e) { Log.w(TAG, "WLAN", e); }
    }

    private final BroadcastReceiver wifiReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            List<ScanResult> results;
            try { results = wifi.getScanResults(); } catch (RuntimeException e) { return; }
            lastWifiResults = SystemClock.elapsedRealtime();
            wifiNetworks = results.size();
            if (Build.VERSION.SDK_INT < 30) return; // Beacon-Inhalte gibt es erst ab Android 11
            if (seenWifi.size() > 2000) seenWifi.clear();
            for (ScanResult r : results) {
                Long before = seenWifi.put(r.BSSID, r.timestamp);
                if (before != null && before == r.timestamp) continue; // altes Ergebnis aus dem Zwischenspeicher
                for (ScanResult.InformationElement e : r.getInformationElements()) if (e.getId() == 221) beacon(r, e.getBytes());
            }
        }
    };

    private void beacon(ScanResult r, ByteBuffer element) {
        byte[] b = new byte[element.remaining()];
        element.get(b);
        // OUI FA-0B-BC, Typ 0D, Zaehler, danach das Paket
        if (b.length < 5 + RemoteId.SIZE || (b[0] & 0xFF) != 0xFA || b[1] != 0x0B || (b[2] & 0xFF) != 0xBC || b[3] != APP_CODE) return;
        long seen = Math.min(r.timestamp / 1000, SystemClock.elapsedRealtime());
        if (Radar.I.receive("wifi:" + r.BSSID, "WLAN", r.level, b, 5, seen) != null) wifiPackets++;
    }

    // --- WLAN NAN (Wi-Fi Aware) ---

    private void nan(long now) {
        if (aware == null) return;
        if (!aware.isAvailable()) { nanOn = false; awareSession = null; return; }
        if (nanOn || attaching || nanTried != 0 && now - nanTried < 15_000) return;
        nanTried = now;
        attaching = true;
        try {
            aware.attach(new AttachCallback() {
                @Override public void onAttached(WifiAwareSession session) {
                    attaching = false;
                    if (!running) { session.close(); return; }
                    awareSession = session;
                    session.subscribe(new SubscribeConfig.Builder().setServiceName("org.opendroneid.remoteid").build(), nanCallback, main);
                }
                @Override public void onAttachFailed() { attaching = false; }
            }, main);
        } catch (RuntimeException e) {
            attaching = false;
            Log.w(TAG, "NAN", e);
        }
    }

    private final DiscoverySessionCallback nanCallback = new DiscoverySessionCallback() {
        @Override public void onSubscribeStarted(android.net.wifi.aware.SubscribeDiscoverySession session) { nanOn = true; }
        @Override public void onSessionConfigFailed() { closeNan(); }
        @Override public void onSessionTerminated() { closeNan(); }
        @Override public void onServiceDiscovered(PeerHandle peer, byte[] info, List<byte[]> filter) {
            // Byte 0 = Zaehler, danach das Paket
            if (Radar.I.receive("nan:" + peer.hashCode(), "WLAN NAN", 0, info, 1, SystemClock.elapsedRealtime()) != null) nanPackets++;
        }
    };

    private void closeNan() {
        nanOn = false;
        if (awareSession != null) awareSession.close();
        awareSession = null;
    }

    // --- Eigener Standort ---

    private final LocationListener locationListener = new LocationListener() {
        @Override public void onLocationChanged(Location l) { located(l); }
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
        @SuppressWarnings("deprecation") // vor Android 10 noch Pflicht
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
    };

    private void located(Location l) {
        if (l == null) return;
        // Ungenaue Werte verdraengen gute erst, wenn diese veraltet sind
        if (best != null && l.getAccuracy() > best.getAccuracy() * 2
                && l.getElapsedRealtimeNanos() - best.getElapsedRealtimeNanos() < 20_000_000_000L) return;
        best = l;
        Radar.I.myLat = l.getLatitude();
        Radar.I.myLon = l.getLongitude();
    }

    // --- Meldungen ---

    private static PendingIntent open(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private static Notification ongoing(Context c) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel("suche", "Suche läuft", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(c, 1, new Intent(c, ScanService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, "suche").setSmallIcon(R.drawable.ic_stat).setContentTitle("Suche nach Drohnen läuft")
                .setContentIntent(open(c)).setOngoing(true).addAction(new Notification.Action.Builder(null, "Beenden", stop).build()).build();
    }

    static boolean alerts(Context c) { return c.getSharedPreferences("app", MODE_PRIVATE).getBoolean("melden", true); }

    private void alert(Drone d) {
        if (!alerts(this)) return;
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager m = getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel("neu", "Neue Drohne", NotificationManager.IMPORTANCE_HIGH));
        String where = Radar.I.fromMe(d.lat, d.lon);
        String text = (where.isEmpty() ? "" : where + " von dir") + (Double.isNaN(d.height) ? "" : (where.isEmpty() ? "" : " · ") + "Höhe " + Geo.metres(d.height));
        m.notify(d.name(), 2, new Notification.Builder(this, "neu").setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Neue Drohne: " + d.name()).setContentText(text.isEmpty() ? "Noch keine Position" : text)
                .setContentIntent(open(this)).setAutoCancel(true).setTimeoutAfter(10 * 60_000).build());
    }
}
