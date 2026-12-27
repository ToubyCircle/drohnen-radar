package de.drohnenradar;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Liest und schreibt Remote-ID-Meldungen nach ASTM F3411 / ASD-STAN prEN 4709-002.
 * Jede Meldung ist 25 Byte lang; mehrere koennen in einem Paket (Typ 15) stecken.
 */
final class RemoteId {
    static final int SIZE = 25;
    static final int BASIC = 0, LOCATION = 1, SELF = 3, SYSTEM = 4, OPERATOR = 5, PACK = 15;

    private RemoteId() {}

    /** Zerlegt eine Meldung oder ein Paket ab {@code offset} in einzelne Meldungen zu 25 Byte. */
    static List<byte[]> split(byte[] data, int offset) {
        List<byte[]> out = new ArrayList<>();
        if (data == null || offset < 0 || data.length - offset < 3) return out;
        if (type(data[offset]) != PACK) {
            add(out, data, offset);
            return out;
        }
        if ((data[offset + 1] & 0xFF) != SIZE) return out;
        int count = data[offset + 2] & 0xFF;
        for (int i = 0; i < count; i++) add(out, data, offset + 3 + i * SIZE);
        return out;
    }

    private static void add(List<byte[]> out, byte[] data, int from) {
        if (from + SIZE > data.length || type(data[from]) == PACK) return;
        byte[] m = new byte[SIZE];
        System.arraycopy(data, from, m, 0, SIZE);
        out.add(m);
    }

    static int type(byte head) { return (head >> 4) & 0x0F; }

    /** Uebernimmt eine Meldung in die Drohne. Ungueltige Werte bleiben NaN. */
    static void apply(byte[] m, Drone d, long now) {
        ByteBuffer b = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN);
        switch (type(m[0])) {
            case BASIC: {
                d.uaType = m[1] & 0x0F;
                String id = basicId(m);
                int kind = (m[1] >> 4) & 0x0F;
                if (kind == 1) d.serial = id;
                else if (!id.isEmpty()) d.otherId = id;
                break;
            }
            case LOCATION: {
                int flags = m[1] & 0xFF;
                d.status = flags >> 4;
                d.heightOverGround = (flags & 4) != 0;
                double dir = (m[2] & 0xFF) + ((flags & 2) != 0 ? 180 : 0);
                d.heading = dir > 360 ? Double.NaN : dir % 360;
                int s = m[3] & 0xFF;
                double speed = (flags & 1) != 0 ? s * 0.75 + 255 * 0.25 : s * 0.25;
                d.speed = speed >= 255 ? Double.NaN : speed;
                d.climb = m[4] >= 126 ? Double.NaN : m[4] * 0.5;
                d.altitudePressure = altitude(b.getShort(13));
                d.altitude = altitude(b.getShort(15));
                d.height = altitude(b.getShort(17));
                double lat = b.getInt(5) / 1e7, lon = b.getInt(9) / 1e7;
                if (valid(lat, lon)) d.moveTo(lat, lon, now);
                break;
            }
            case SELF:
                d.text = text(m, 2, 23);
                break;
            case SYSTEM: {
                double lat = b.getInt(2) / 1e7, lon = b.getInt(6) / 1e7;
                d.pilotKind = m[1] & 3;
                if (valid(lat, lon)) { d.pilotLat = lat; d.pilotLon = lon; }
                d.pilotAltitude = altitude(b.getShort(18));
                d.euClass = ((m[1] >> 2) & 7) == 1 ? m[17] & 0x0F : 0;
                break;
            }
            case OPERATOR:
                d.operatorId = text(m, 2, 20);
                break;
            default: // Authentifizierung und Unbekanntes: nichts anzuzeigen
        }
    }

    /** Kennung aus einer Basic-ID-Meldung; Sitzungskennungen (keine Texte) als Hex. */
    static String basicId(byte[] m) {
        int kind = (m[1] >> 4) & 0x0F;
        if (kind == 0) return "";
        if (kind == 1 || kind == 2) return text(m, 2, 20);
        StringBuilder hex = new StringBuilder();
        for (int i = 2; i < 22; i++) hex.append(String.format("%02X", m[i]));
        String s = hex.toString().replaceAll("(00)+$", "");
        return s;
    }

    private static String text(byte[] m, int from, int length) {
        int end = from;
        while (end < from + length && m[end] != 0) end++;
        // Funkdaten sind fremde Daten: Steuerzeichen gehoeren nicht in die Anzeige
        return printable(new String(m, from, end - from, StandardCharsets.UTF_8));
    }

    static String printable(String s) { return s.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").trim(); }

    private static double altitude(short raw) {
        int v = raw & 0xFFFF;
        return v == 0 ? Double.NaN : v * 0.5 - 1000;
    }

    static boolean valid(double lat, double lon) {
        return Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && !(lat == 0 && lon == 0);
    }

    // --- Schreiben: nur fuer Demo und Tests ---

    static byte[] basic(String serial, int uaType) {
        byte[] m = head(BASIC);
        m[1] = (byte) (1 << 4 | uaType);
        put(m, 2, 20, serial);
        return m;
    }

    static byte[] location(double lat, double lon, double altitude, double height, double heading, double speed, double climb) {
        byte[] m = head(LOCATION);
        ByteBuffer b = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN);
        int dir = (int) Math.round(heading) % 360;
        boolean fast = speed > 63.75;
        m[1] = (byte) (2 << 4 | 4 | (dir >= 180 ? 2 : 0) | (fast ? 1 : 0));
        m[2] = (byte) (dir % 180);
        m[3] = (byte) Math.round(fast ? (speed - 63.75) / 0.75 : speed / 0.25);
        m[4] = (byte) Math.round(climb / 0.5);
        b.putInt(5, (int) Math.round(lat * 1e7)).putInt(9, (int) Math.round(lon * 1e7));
        b.putShort(15, rawAltitude(altitude)).putShort(17, rawAltitude(height));
        return m;
    }

    static byte[] system(double lat, double lon, double altitude, int pilotKind, int euClass) {
        byte[] m = head(SYSTEM);
        ByteBuffer b = ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN);
        m[1] = (byte) (1 << 2 | pilotKind);
        b.putInt(2, (int) Math.round(lat * 1e7)).putInt(6, (int) Math.round(lon * 1e7));
        m[17] = (byte) (1 << 4 | euClass);
        b.putShort(18, rawAltitude(altitude));
        return m;
    }

    static byte[] operator(String id) {
        byte[] m = head(OPERATOR);
        put(m, 2, 20, id);
        return m;
    }

    static byte[] pack(byte[]... messages) {
        byte[] p = new byte[3 + messages.length * SIZE];
        p[0] = (byte) (PACK << 4 | 2);
        p[1] = SIZE;
        p[2] = (byte) messages.length;
        for (int i = 0; i < messages.length; i++) System.arraycopy(messages[i], 0, p, 3 + i * SIZE, SIZE);
        return p;
    }

    private static byte[] head(int type) {
        byte[] m = new byte[SIZE];
        m[0] = (byte) (type << 4 | 2);
        return m;
    }

    private static void put(byte[] m, int at, int max, String s) {
        byte[] t = s.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(t, 0, m, at, Math.min(max, t.length));
    }

    private static short rawAltitude(double metres) { return (short) Math.round((metres + 1000) * 2); }
}
