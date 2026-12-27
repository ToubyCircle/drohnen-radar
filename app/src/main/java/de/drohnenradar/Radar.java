package de.drohnenradar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Gemeinsamer Stand aller empfangenen Drohnen. Nur aus dem Hauptthread benutzen. */
final class Radar {
    static final Radar I = new Radar();
    static final long FORGET = 15 * 60_000;
    static final int MAX = 200; // gefaelschte Kennungen sollen den Speicher nicht fuellen

    final List<Drone> drones = new ArrayList<>(); // neueste zuerst
    private final Map<String, Drone> sources = new HashMap<>();
    double myLat = Double.NaN, myLon = Double.NaN;
    long myTime; // wann der eigene Standort gemessen wurde

    /**
     * @param source Absender im jeweiligen Funkweg, z. B. "bt:" + MAC
     * @param offset Beginn der Meldung oder des Pakets in data
     * @return die Drohne oder null, wenn nichts Lesbares enthalten war
     */
    Drone receive(String source, String via, int rssi, byte[] data, int offset, long now) {
        List<byte[]> messages = RemoteId.split(data, offset);
        if (messages.isEmpty()) return null;
        Drone d = find(source, now);
        if (d == null) return null;
        d.remoteId = true;
        for (byte[] m : messages) {
            if (RemoteId.type(m[0]) == RemoteId.BASIC) d = identify(d, RemoteId.basicId(m));
            RemoteId.apply(m, d, now);
        }
        return heard(d, via, rssi, now);
    }

    /** Ein WLAN, das nach einer Drohne aussieht. Dieselbe source wie bei Remote ID im Beacon, damit beides zusammenfindet. */
    Drone suspect(String source, String ssid, String model, int rssi, long now) {
        Drone d = find(source, now);
        if (d == null) return null;
        d.wifiName = RemoteId.printable(ssid == null ? "" : ssid);
        d.wifiModel = model;
        return heard(d, "WLAN", rssi, now);
    }

    private Drone find(String source, long now) {
        Drone d = sources.get(source);
        if (d != null || drones.size() >= MAX) return d;
        d = new Drone();
        d.firstSeen = now;
        sources.put(source, d);
        drones.add(0, d);
        return d;
    }

    private static Drone heard(Drone d, String via, int rssi, long now) {
        d.packets++;
        d.lastSeen = now;
        d.rssi = rssi;
        d.via.add(via);
        return d;
    }

    /** Dieselbe Drohne sendet oft ueber Bluetooth und WLAN zugleich: anhand der Kennung zusammenlegen. */
    private Drone identify(Drone d, String id) {
        if (id.isEmpty()) return d;
        for (Drone other : drones) {
            if (other == d || !(id.equals(other.serial) || id.equals(other.otherId))) continue;
            other.absorb(d);
            for (Map.Entry<String, Drone> e : sources.entrySet()) if (e.getValue() == d) e.setValue(other);
            drones.remove(d);
            return other;
        }
        return d;
    }

    /** Vergisst alte Drohnen und nennt neue, die noch gemeldet werden sollen. */
    List<Drone> tick(long now) {
        List<Drone> fresh = new ArrayList<>();
        for (Iterator<Drone> it = drones.iterator(); it.hasNext(); ) {
            Drone d = it.next();
            if (now - d.lastSeen > FORGET) {
                it.remove();
                sources.values().removeIf(x -> x == d);
            } else if (!d.announced && (d.hasPosition() || now - d.firstSeen > 6000)) {
                d.announced = true;
                fresh.add(d);
            }
        }
        return fresh;
    }

    void clear(boolean demoOnly) {
        drones.removeIf(d -> !demoOnly || d.demo);
        sources.values().removeIf(d -> !drones.contains(d));
    }

    boolean knowsMe() { return !Double.isNaN(myLat); }

    /** z. B. "340 m NO" oder leer. */
    String fromMe(double lat, double lon) {
        if (!knowsMe() || Double.isNaN(lat)) return "";
        return Geo.metres(Geo.distance(myLat, myLon, lat, lon)) + " " + Geo.compass(Geo.bearing(myLat, myLon, lat, lon));
    }
}
