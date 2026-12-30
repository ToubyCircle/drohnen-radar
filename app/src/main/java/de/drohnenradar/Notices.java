package de.drohnenradar;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationChannelCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationCompat.Action;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;

/** Meldungen ueber Drohnen. Als Nachricht aufgebaut, denn nur solche zeigt Android Auto an und liest sie vor. */
final class Notices {
    private static final String CHANNEL = "neu";

    private Notices() {}

    static void show(Context c, Drone d, boolean update) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManagerCompat m = NotificationManagerCompat.from(c);
        m.createNotificationChannel(new NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH).setName("Neue Drohne").build());
        Person radar = new Person.Builder().setName((d.suspected() ? "Vermutlich Drohne: " : update ? "Drohne: " : "Neue Drohne: ") + d.name()).setKey(d.name()).build();
        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(new Person.Builder().setName("Ich").build())
                .addMessage(text(d, update), System.currentTimeMillis(), radar);

        // Android Auto verlangt beide Knoepfe. Eine Antwort, egal welche, fragt nach dem aktuellen Stand.
        Action ask = new Action.Builder(R.drawable.ic_stat, "Wo jetzt?", service(c, NoticeService.ASK, d, PendingIntent.FLAG_MUTABLE))
                .setSemanticAction(Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false)
                .addRemoteInput(new RemoteInput.Builder("text").setLabel("Beliebige Antwort: aktueller Stand").build()).build();
        Action read = new Action.Builder(R.drawable.ic_stat, "Gelesen", service(c, NoticeService.READ, d, PendingIntent.FLAG_IMMUTABLE))
                .setSemanticAction(Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build();
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat).setStyle(style)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE).setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(ScanService.open(c)).setAutoCancel(true).setTimeoutAfter(10 * 60_000).addInvisibleAction(read);
        if (inCar(c)) b.addAction(ask); else b.addInvisibleAction(ask); // am Handy genuegt Antippen
        m.notify(d.name(), 2, b.build());
    }

    /** Ausgeschrieben, damit es sich vorgelesen gut anhoert. */
    static String text(Drone d, boolean update) {
        if (d.suspected()) return "WLAN erkannt, Signal " + WifiName.strength(d.rssi);
        StringBuilder s = new StringBuilder(update ? "Aktuell " : "");
        if (!d.hasPosition()) return s.append(update ? "ohne Position" : "Noch keine Position").toString();
        if (Radar.I.knowsMe()) s.append(Geo.metres(Geo.distance(Radar.I.myLat, Radar.I.myLon, d.lat, d.lon))).append(" im ")
                .append(Geo.direction(Geo.bearing(Radar.I.myLat, Radar.I.myLon, d.lat, d.lon)));
        else s.append("Position bekannt");
        if (!Double.isNaN(d.height)) s.append(", Höhe ").append(Geo.metres(d.height));
        return s.toString();
    }

    /** Ist das Handy gerade mit Android Auto verbunden? */
    static boolean inCar(Context c) {
        try (Cursor q = c.getContentResolver().query(Uri.parse("content://androidx.car.app.connection"), new String[]{"CarConnectionState"}, null, null, null)) {
            return q != null && q.moveToFirst() && q.getInt(0) != 0;
        } catch (RuntimeException e) {
            return false; // Android Auto ist nicht installiert
        }
    }

    private static PendingIntent service(Context c, String action, Drone d, int mutability) {
        Intent i = new Intent(c, NoticeService.class).setAction(action).setData(Uri.fromParts("drohne", d.name(), null));
        return PendingIntent.getService(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | mutability);
    }

    static void cancel(Context c, String name) { NotificationManagerCompat.from(c).cancel(name, 2); }
}
