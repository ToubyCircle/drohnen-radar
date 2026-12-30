package de.drohnenradar;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Nimmt "Wo jetzt?" und "Gelesen" aus Android Auto entgegen. */
public class NoticeService extends Service {
    static final String ASK = "de.drohnenradar.FRAGEN", READ = "de.drohnenradar.GELESEN";

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String name = intent == null || intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
        if (name != null) {
            Drone found = null;
            if (ASK.equals(intent.getAction())) for (Drone d : Radar.I.drones) if (d.name().equals(name)) { found = d; break; }
            if (found != null) Notices.show(this, found, true); else Notices.cancel(this, name);
        }
        stopSelf(id);
        return START_NOT_STICKY;
    }
}
