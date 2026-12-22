package de.drohnenradar;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.util.Log;

/** Eigener Standort fuer Karte und Suche. Laeuft, solange mindestens einer ihn braucht. */
@SuppressLint("MissingPermission") // Aufrufer pruefen das Recht
final class Here {
    private static int users;
    private static Location best;
    private static Context app;

    private Here() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("ort", Context.MODE_PRIVATE); }

    static void start(Context c) {
        if (users++ > 0) return;
        app = c.getApplicationContext();
        LocationManager m = app.getSystemService(LocationManager.class);
        for (String p : m.getAllProviders()) {
            if (p.equals(LocationManager.PASSIVE_PROVIDER)) continue;
            try {
                take(m.getLastKnownLocation(p));
                m.requestLocationUpdates(p, 3000, 3, listener, Looper.getMainLooper());
            } catch (RuntimeException e) { Log.w("drohnenradar", "Standort " + p, e); }
        }
    }

    static void stop() {
        if (users == 0 || --users > 0) return;
        app.getSystemService(LocationManager.class).removeUpdates(listener);
    }

    private static final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location l) { take(l); }
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
        @SuppressWarnings("deprecation") // vor Android 10 noch Pflicht
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
    };

    private static void take(Location l) {
        if (l == null) return;
        if (best != null) {
            long newer = l.getElapsedRealtimeNanos() - best.getElapsedRealtimeNanos();
            // Aeltere Werte nie, ungenaue erst, wenn der gute veraltet ist
            if (newer < 0 || l.getAccuracy() > best.getAccuracy() * 2 && newer < 20_000_000_000L) return;
        }
        best = l;
        Radar.I.myLat = l.getLatitude();
        Radar.I.myLon = l.getLongitude();
        Radar.I.myTime = l.getElapsedRealtimeNanos() / 1_000_000;
        prefs(app).edit().putFloat("lat", (float) l.getLatitude()).putFloat("lon", (float) l.getLongitude()).apply();
    }
}
