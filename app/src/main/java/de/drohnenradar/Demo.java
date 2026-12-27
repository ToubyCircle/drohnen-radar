package de.drohnenradar;

/** Zwei erfundene Drohnen und ein erfundenes Drohnen-WLAN, damit sich die App ohne echte Drohne ausprobieren laesst. Laeuft durch den echten Decoder. */
final class Demo {
    static boolean on;
    private static double lat, lon;
    private static long start;

    private Demo() {}

    static void start(double centreLat, double centreLon, long now) {
        lat = centreLat;
        lon = centreLon;
        start = now;
        on = true;
        tick(Radar.I, now);
    }

    static void stop() {
        on = false;
        Radar.I.clear(true);
    }

    static void tick(Radar radar, long now) {
        double t = (now - start) / 1000.0;
        fly(radar, now, "A", t / 25, 180, 260, 45, 1);
        fly(radar, now, "B", -t / 40 + 2, 320, -300, 80, 0);
        Drone d = radar.suspect("demo:wlan", "TELLO-DEMO", WifiName.guess("TELLO-DEMO", null), -68, now);
        if (d != null) d.demo = true;
    }

    private static void fly(Radar radar, long now, String name, double angle, double radius, double east, double height, int pilotKind) {
        double perLon = 111320 * Math.cos(Math.toRadians(lat));
        double pilotLat = lat + 120 / 111320.0, pilotLon = lon + east / perLon;
        double dLat = pilotLat + radius * Math.sin(angle) / 111320, dLon = pilotLon + radius * Math.cos(angle) / perLon;
        double turn = name.equals("A") ? 1 : -1;
        double heading = ((-Math.toDegrees(angle) + (turn > 0 ? 0 : 180)) % 360 + 360) % 360;
        double speed = radius / (turn > 0 ? 25 : 40);
        byte[] data = RemoteId.pack(RemoteId.basic("DEMO0000" + name, 2),
                RemoteId.location(dLat, dLon, height + 30, height, heading, speed, 0.5 * Math.sin(angle)),
                RemoteId.system(pilotLat, pilotLon, 30, pilotKind, 2), RemoteId.operator("DEMO-PILOT-" + name));
        Drone d = radar.receive("demo:" + name, "Demo", -60, data, 0, now);
        if (d != null) d.demo = true;
    }
}
