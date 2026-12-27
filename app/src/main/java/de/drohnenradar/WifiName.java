package de.drohnenradar;

import java.util.Locale;

/** Erkennt Kameradrohnen am Namen ihres WLANs oder an der Herstellerkennung der Funkadresse. Immer nur eine Vermutung. */
final class WifiName {
    /** Anfang des Netznamens in Kleinbuchstaben, dann die Anzeige. "spark-" fehlt mit Absicht: So heissen in Neuseeland Router. */
    private static final String[][] NAMES = {
            {"tello-", "Ryze Tello"}, {"rmtt-", "DJI RoboMaster TT"}, {"mavic", "DJI Mavic"}, {"dji-", "DJI"}, {"dji_", "DJI"}, {"phantom3", "DJI Phantom 3"},
            {"bebop", "Parrot Bebop"}, {"ardrone", "Parrot AR.Drone"}, {"anafi", "Parrot Anafi"},
            {"skydio", "Skydio"}, {"autel-", "Autel"}, {"autel_", "Autel"}, {"yuneec", "Yuneec"}, {"fimi-", "Fimi"}, {"fimi_", "Fimi"},
            {"hubsan", "Hubsan"}, {"deerc", "Deerc"}, {"holystone", "Holy Stone"}, {"holy stone", "Holy Stone"}, {"potensic", "Potensic"},
            {"snaptain", "Snaptain"}, {"ruko-", "Ruko"}, {"ruko_", "Ruko"}, {"udirc", "UDI RC"}, {"visuo", "Visuo"}, {"jjrc", "JJRC"}, {"sjrc", "SJRC"},
            {"wifi_ufo", "Spielzeugdrohne"}, {"wifi-ufo", "Spielzeugdrohne"}, {"wifi ufo", "Spielzeugdrohne"}, {"fpv_wifi", "Spielzeugdrohne"}, {"wifi_fpv", "Spielzeugdrohne"}, {"wifi-fpv", "Spielzeugdrohne"}};
    private static final String[][] MAKERS = {
            {"60:60:1f", "DJI"}, {"34:d2:62", "DJI"}, {"90:03:b7", "Parrot"}, {"a0:14:3d", "Parrot"}, {"90:3a:e6", "Parrot"}};

    private WifiName() {}

    /** Vermutetes Modell oder null. */
    static String guess(String ssid, String address) {
        String s = ssid == null ? "" : ssid.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("osmo")) return null; // Handkamera von DJI
        for (String[] n : NAMES) if (s.startsWith(n[0])) return n[1];
        if (address == null || address.length() != 17) return null;
        String a = address.toLowerCase(Locale.ROOT);
        try { // zweites Bit = selbst vergebene Adresse, sonst gleich: 62:60:1f gehoert auch zu DJI
            a = String.format("%02x", Integer.parseInt(a.substring(0, 2), 16) & 0xFD) + a.substring(2, 8);
        } catch (NumberFormatException e) { return null; }
        for (String[] m : MAKERS) if (a.equals(m[0])) return m[1] + "-Gerät";
        return null;
    }

    static String strength(int dbm) { return dbm > -60 ? "stark" : dbm > -75 ? "mittel" : "schwach"; }
}
