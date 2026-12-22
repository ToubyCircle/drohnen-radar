package de.drohnenradar;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

public class ZoneTest {
    @Test public void mercatorAndZoom() {
        assertEquals(-36.85, Geo.lat(Geo.y(-36.85)), 1e-9);
        assertEquals(174.76, Geo.lon(Geo.x(174.76)), 1e-9);
        double z = Geo.zoomFor(-36.85, 2000, 411);
        assertTrue("Zoom " + z, z > 14 && z < 15.5);
    }

    @Test public void circle() {
        Zone z = Zone.circle(Zone.FLUGPLATZ, "A", "", "", -36.85, 174.76, 4000);
        assertTrue(z.contains(-36.85, 174.80));  // 3,6 km
        assertFalse(z.contains(-36.85, 174.81)); // 4,4 km
        assertEquals(4000, Geo.distance(-36.85, 174.76, -36.85, Geo.lon(z.right)), 15);
    }

    @Test public void swissWithHoleAndTime() throws Exception {
        String json = "{'features':[{'geometry':{'type':'Polygon','coordinates':[[[8,47],[9,47],[9,48],[8,48],[8,47]],[[8.4,47.4],[8.6,47.4],[8.6,47.6],[8.4,47.6],[8.4,47.4]]]},"
                + "'properties':{'name':'Test','restriction':'REQ_AUTHORISATION','restrictionConditions':'The operation of unmanned aircraft weighing more than 250 g is prohibited.','permanent':'NO',"
                + "'startDateTime':'2026-11-01T00:00:00.000+01:00','endDateTime':'2027-04-01T00:00:00.000+02:00','lowerLimit':0,'upperLimit':300,'uomDimensions':'M','upperVerticalReference':'AGL','siteURL':null}}]}";
        Zone z = ZoneReader.swiss(json.replace('\'', '"')).get(0);
        assertTrue(z.contains(47.2, 8.2));
        assertFalse(z.contains(47.5, 8.5));
        assertFalse(z.contains(46.9, 8.2));
        assertTrue(z.text, z.text.contains("Drohnen über 250 g ist verboten") && z.text.contains("Boden bis 300 m über Grund"));
        assertTrue(z.active(1798000000000L));  // Dezember 2026
        assertFalse(z.active(1790000000000L)); // September 2026
        assertFalse(z.active(1810000000000L)); // Mai 2027
    }

    @Test public void airports() throws Exception {
        String csv = "\"id\",\"ident\",\"type\",\"name\",\"latitude_deg\",\"longitude_deg\",\"elevation_ft\",\"continent\",\"iso_country\"\n"
                + "1,\"NZAA\",\"large_airport\",\"Auckland, \"\"Int\"\"\",-37.01,174.79,23,\"OC\",\"NZ\"\n"
                + "2,\"LSZH\",\"large_airport\",\"Zürich\",47.45,8.56,1,\"EU\",\"CH\"\n3,\"X\",\"closed\",\"Zu\",1,1,1,\"OC\",\"NZ\"\n4,\"H\",\"heliport\",\"Spital\",-37.2,174.8,1,\"OC\",\"NZ\"\n";
        StringWriter w = new StringWriter();
        assertEquals(2, ZoneReader.shrinkAirports(new BufferedReader(new StringReader(csv)), w));
        List<Zone> z = ZoneReader.airports(new BufferedReader(new StringReader(w.toString())));
        assertEquals("Auckland, \"Int\"", z.get(0).name);
        assertEquals(6000, z.get(0).radius, 0);
        assertEquals(4000, z.get(1).radius, 0);
    }

    @Test public void openAip() throws Exception {
        String g = "'geometry':{'type':'Polygon','coordinates':[[[174,-37],[175,-37],[175,-36],[174,-37]]]}";
        String json = "{'items':[{'name':'NZR1','type':1,'lowerLimit':{'value':0,'unit':1,'referenceDatum':0},'upperLimit':{'value':3000,'unit':1,'referenceDatum':1}," + g + "},"
                + "{'name':'TMA','type':7," + g + "},{'name':'Hoch','type':2,'lowerLimit':{'value':195,'unit':6,'referenceDatum':2}," + g + "}]}";
        List<Zone> z = ZoneReader.openAip(json.replace('\'', '"'));
        assertEquals(1, z.size());
        assertEquals("Beschränkungsgebiet\nHöhe: Boden bis 3000 ft ü. M.", z.get(0).text);
    }

    @Test public void germanAnswer() throws Exception {
        String line = "--------------------------------------------\n";
        String s = "Results for FeatureType 'https://dipul.de:kontrollzonen':\n" + line + "name = Berlin\ntype_code = KONTROLLZONE\n" + line
                + "Results for FeatureType 'https://dipul.de:behoerden':\n" + line + "name = null\n" + line + "name = Rathaus\n" + line;
        assertEquals("Berlin (Kontrollzonen)\nBehörden\nRathaus (Behörden)", ZoneReader.german(s));
        assertEquals("", ZoneReader.german("no features were found\n"));
    }
}
