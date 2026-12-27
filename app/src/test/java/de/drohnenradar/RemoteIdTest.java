package de.drohnenradar;

import static org.junit.Assert.*;

import org.junit.Test;

public class RemoteIdTest {
    private static byte[] hex(String s) {
        s = s.replace(" ", "");
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    /** Von Hand nach der Norm aufgebaut, unabhaengig vom eigenen Encoder. */
    @Test public void readsLocationBytes() {
        // Status 2, Hoehe ueber Grund, Richtung 180+35, 10 m/s, -1 m/s, 47.0 / 8.5, Druck 500 m, GPS 510 m, Hoehe 60 m
        byte[] m = hex("12 26 23 28 FE 80A1031C 40FF1005 B80B CC0B 4808 00 00 0000 00 00");
        Drone d = new Radar().receive("x", "BT", -50, m, 0, 1);
        assertEquals(2, d.status);
        assertTrue(d.heightOverGround);
        assertEquals(215, d.heading, 0);
        assertEquals(10, d.speed, 0);
        assertEquals(-1, d.climb, 0);
        assertEquals(47.0, d.lat, 1e-7);
        assertEquals(8.5, d.lon, 1e-7);
        assertEquals(500, d.altitudePressure, 0);
        assertEquals(510, d.altitude, 0);
        assertEquals(60, d.height, 0);
    }

    @Test public void readsSystemBytes() {
        // Live-Standort des Piloten, EU-Klasse C1 (2), 47.0 / 8.5, 450 m
        byte[] m = hex("42 05 80A1031C 40FF1005 0100 00 0000 0000 12 540B 00000000 00");
        Drone d = new Radar().receive("x", "BT", -50, m, 0, 1);
        assertEquals("Pilot", d.pilotLabel());
        assertEquals(47.0, d.pilotLat, 1e-7);
        assertEquals(8.5, d.pilotLon, 1e-7);
        assertEquals(450, d.pilotAltitude, 0);
        assertEquals("C1", d.className());
    }

    @Test public void invalidValuesStayUnknown() {
        byte[] m = hex("12 23 B5 FF 7E 00000000 00000000 0000 0000 0000 00 00 0000 00 00");
        Drone d = new Radar().receive("x", "BT", -50, m, 0, 1);
        assertFalse(d.hasPosition());
        assertTrue(Double.isNaN(d.heading) && Double.isNaN(d.speed) && Double.isNaN(d.climb));
        assertTrue(Double.isNaN(d.altitude) && Double.isNaN(d.height));
    }

    @Test public void southernHemisphereAndFast() {
        Drone d = new Radar().receive("x", "BT", 0, RemoteId.location(-36.8485, 174.7633, 100, 50, 359, 90, 2), 0, 1);
        assertEquals(-36.8485, d.lat, 1e-6);
        assertEquals(174.7633, d.lon, 1e-6);
        assertEquals(359, d.heading, 0);
        assertEquals(90, d.speed, 0.4);
    }

    @Test public void mergesBluetoothAndWifi() {
        Radar r = new Radar();
        byte[] pos = RemoteId.location(47, 8, 500, 50, 10, 5, 0);
        r.receive("bt:1", "Bluetooth", -50, RemoteId.system(47.001, 8, 450, 1, 1), 0, 1);
        r.receive("wifi:1", "WLAN", -60, RemoteId.pack(RemoteId.basic("ABC123", 2), pos), 0, 2);
        assertEquals(2, r.drones.size());
        r.receive("bt:1", "Bluetooth", -50, RemoteId.basic("ABC123", 2), 0, 3);
        assertEquals(1, r.drones.size());
        Drone d = r.receive("bt:1", "Bluetooth", -50, pos, 0, 4);
        assertSame(r.drones.get(0), d);
        assertEquals("[Bluetooth, WLAN]", d.via.toString());
        assertTrue(d.hasPilot() && d.hasPosition());
        assertEquals("ABC123", d.serial);
    }

    @Test public void survivesGarbage() {
        java.util.Random rnd = new java.util.Random(1);
        Radar r = new Radar();
        for (int i = 0; i < 200_000; i++) {
            byte[] b = new byte[rnd.nextInt(260)];
            rnd.nextBytes(b);
            if (b.length > 2 && i % 2 == 0) { b[0] = (byte) 0xF2; b[1] = 25; }
            Drone d = r.receive("s" + i % 300, "x", 0, b, rnd.nextInt(3), i);
            if (d != null) { d.name(); d.typeName(); d.className(); d.statusName(); }
        }
        assertTrue(r.drones.size() <= Radar.MAX);
        assertTrue(RemoteId.split(null, 0).isEmpty());
    }

    @Test public void announcesOnceAndForgets() {
        Radar r = new Radar();
        r.receive("a", "x", 0, RemoteId.location(47, 8, 1, 1, 1, 1, 0), 0, 1000);
        assertEquals(1, r.tick(1000).size());
        assertEquals(0, r.tick(2000).size());
        r.receive("b", "x", 0, RemoteId.operator("OP"), 0, 3000);
        assertEquals(0, r.tick(4000).size());
        assertEquals(1, r.tick(10000).size());
        r.tick(3000 + Radar.FORGET + 1);
        assertTrue(r.drones.isEmpty());
    }

    @Test public void distances() {
        assertEquals(111195, Geo.distance(0, 0, 1, 0), 10);
        assertEquals(90, Geo.bearing(0, 0, 0, 1), 0.01);
        assertEquals("N", Geo.compass(350));
        assertEquals("NO", Geo.compass(45));
        assertEquals("1,2 km", Geo.metres(1234));
    }

    @Test public void demoLooksRight() {
        Radar.I.clear(false);
        Demo.start(-36.85, 174.76, 0);
        for (long t = 1000; t < 60_000; t += 1000) {
            Drone a = Radar.I.drones.get(2);
            double lat = a.lat, lon = a.lon, heading = a.heading;
            Demo.tick(Radar.I, t);
            double off = Math.abs(Geo.bearing(lat, lon, a.lat, a.lon) - heading);
            assertTrue("Blickrichtung passt nicht: " + off, Math.min(off, 360 - off) < 8);
        }
        assertEquals(3, Radar.I.drones.size());
        Demo.stop();
        assertTrue(Radar.I.drones.isEmpty());
    }

    @Test public void guessesFromWifi() {
        assertEquals("Ryze Tello", WifiName.guess("TELLO-A1B2C3", "aa:bb:cc:dd:ee:ff"));
        assertEquals("Deerc", WifiName.guess("DeercFPV-123456", null));
        assertEquals("DJI-Gerät", WifiName.guess("", "60:60:1F:01:02:03"));
        assertEquals("DJI-Gerät", WifiName.guess("Spark-1a2b3c", "62:60:1f:01:02:03"));
        assertNull("Router von Spark NZ", WifiName.guess("SPARK-ABC123", "10:20:30:40:50:60"));
        assertNull(WifiName.guess("OsmoPocket-1", "60:60:1f:01:02:03"));
        for (String s : new String[]{"FRITZ!Box 7590", "DJ Ingo", "Rukov", "Holiday Park", "", "Drone Cafe"}) assertNull(s, WifiName.guess(s, "10:20:30:40:50:60"));
        assertNull(WifiName.guess(null, "kaputt"));
    }

    @Test public void suspicionBecomesRealWithRemoteId() {
        Radar r = new Radar();
        Drone d = r.suspect("wifi:1", "ANAFI-1", "Parrot Anafi", -70, 1);
        assertTrue(d.suspected());
        assertEquals("ANAFI-1", d.name());
        r.receive("wifi:1", "WLAN", -70, RemoteId.pack(RemoteId.basic("XYZ", 2), RemoteId.location(47, 8, 1, 1, 1, 1, 0)), 0, 2);
        assertEquals(1, r.drones.size());
        assertFalse(d.suspected());
        assertEquals("XYZ", d.name());
        r.suspect("wifi:1", "ANAFI-1", "Parrot Anafi", -70, 3);
        assertFalse(d.suspected());
    }
}
