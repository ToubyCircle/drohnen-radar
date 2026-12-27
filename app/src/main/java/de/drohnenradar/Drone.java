package de.drohnenradar;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Alles, was ueber eine Drohne bekannt ist. Fehlende Werte sind NaN oder leer. */
final class Drone {
    static final int TRAIL = 1500;
    static final long STALE = 75_000; // WLAN-Suche laeuft gedrosselt nur etwa alle 30 s

    String serial = "", otherId = "", operatorId = "", text = "";
    /** Name des WLANs und vermutetes Modell, wenn die Drohne ihr eigenes Netz aufspannt. */
    String wifiName = "", wifiModel = "";
    boolean remoteId; // hat mindestens eine echte Remote-ID-Meldung gesendet
    int uaType, status, pilotKind, euClass, rssi, packets;
    boolean heightOverGround, demo, announced;
    double lat = Double.NaN, lon = Double.NaN, altitude = Double.NaN, altitudePressure = Double.NaN, height = Double.NaN;
    double heading = Double.NaN, speed = Double.NaN, climb = Double.NaN;
    double pilotLat = Double.NaN, pilotLon = Double.NaN, pilotAltitude = Double.NaN;
    long firstSeen, lastSeen;
    final TreeSet<String> via = new TreeSet<>();
    final List<double[]> trail = new ArrayList<>();

    /** Nur am WLAN erkannt: vermutlich eine Drohne, ohne jede Angabe zum Ort. */
    boolean suspected() { return !remoteId; }
    boolean hasPosition() { return !Double.isNaN(lat); }
    boolean hasPilot() { return !Double.isNaN(pilotLat); }
    boolean stale(long now) { return now - lastSeen > STALE; }

    /** 0 = nur der Startpunkt wird gesendet, sonst der Standort des Piloten. */
    String pilotLabel() { return pilotKind == 0 ? "Startpunkt" : "Pilot"; }

    String name() {
        if (suspected()) return wifiName.isEmpty() ? wifiModel : wifiName;
        if (demo) return "DEMO " + serial.substring(Math.max(0, serial.length() - 1));
        String id = serial.isEmpty() ? otherId : serial;
        if (id.isEmpty()) return "Unbekannte Drohne";
        return id.length() <= 8 ? id : "…" + id.substring(id.length() - 6);
    }

    double bestAltitude() { return Double.isNaN(altitude) ? altitudePressure : altitude; }

    String typeName() {
        String[] names = {"", "Flugzeug", "Multikopter", "Tragschrauber", "VTOL", "Schwingenflügler", "Segler", "Drachen",
                "Freiballon", "Fesselballon", "Luftschiff", "Fallschirm", "Rakete", "Gefesselt", "Bodenhindernis", "Andere"};
        return names[uaType & 15];
    }

    String statusName() {
        switch (status) {
            case 1: return "am Boden";
            case 2: return "in der Luft";
            case 3: return "NOTFALL";
            case 4: return "Störung der Remote ID";
            default: return "";
        }
    }

    /** EU-Klasse aus der System-Meldung: 1 = C0 bis 7 = C6. */
    String className() { return euClass >= 1 && euClass <= 7 ? "C" + (euClass - 1) : ""; }

    void moveTo(double newLat, double newLon, long now) {
        lat = newLat;
        lon = newLon;
        double[] last = trail.isEmpty() ? null : trail.get(trail.size() - 1);
        if (last != null && Geo.distance(last[0], last[1], lat, lon) < 3) return;
        trail.add(new double[]{lat, lon});
        if (trail.size() > TRAIL) trail.remove(0);
    }

    /** Uebernimmt, was eine zweite Funkquelle derselben Drohne schon geliefert hat. */
    void absorb(Drone o) {
        firstSeen = Math.min(firstSeen, o.firstSeen);
        packets += o.packets;
        announced |= o.announced;
        via.addAll(o.via);
        remoteId |= o.remoteId;
        if (wifiName.isEmpty()) wifiName = o.wifiName;
        if (wifiModel.isEmpty()) wifiModel = o.wifiModel;
        if (serial.isEmpty()) serial = o.serial;
        if (otherId.isEmpty()) otherId = o.otherId;
        if (operatorId.isEmpty()) operatorId = o.operatorId;
        if (text.isEmpty()) text = o.text;
        if (euClass == 0) euClass = o.euClass;
        if (!hasPilot()) { pilotLat = o.pilotLat; pilotLon = o.pilotLon; pilotKind = o.pilotKind; pilotAltitude = o.pilotAltitude; }
        if (!hasPosition()) { lat = o.lat; lon = o.lon; trail.addAll(o.trail); }
    }
}
