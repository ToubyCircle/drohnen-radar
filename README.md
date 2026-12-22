# Drohnen-Radar

Android-App, die Drohnen in der Nähe über ihre offen gesendete Remote ID empfängt und auf einer OpenStreetMap-Karte zeigt: Position, Höhe, Tempo, Flugspur, Kennung und Standort des Piloten (oder den Startpunkt, falls die Drohne nur diesen sendet).

## Bedienung

1. App öffnen, Berechtigungen erlauben (genauer Standort, Geräte in der Nähe, Benachrichtigungen).
2. Bluetooth, WLAN und Standort einschalten. Die Suche startet von selbst und läuft bei ausgeschaltetem Display weiter, bis du sie beendest.
3. Drohne in der Liste oder auf der Karte antippen, um alle Angaben zu sehen.

„Demo starten“ im Menü ⋮ zeigt zwei erfundene Drohnen. Sie laufen durch denselben Decoder wie echte.

Ohne Internet zeigt die Karte die Ausschnitte, die vorher schon angesehen wurden.

## Was empfangen wird

| Funkweg | Voraussetzung am Handy |
|---|---|
| Bluetooth 4 | jedes |
| Bluetooth 5 Long Range | je nach Modell |
| WLAN-Beacon | Android 11 oder neuer |
| WLAN NAN | je nach Modell |

„Diagnose“ im Menü ⋮ zeigt, was das Handy kann und wie viel empfangen wurde.

Android erlaubt die WLAN-Suche nur etwa alle 30 Sekunden. Schneller geht es, wenn in den Entwickleroptionen die Drosselung der WLAN-Suche ausgeschaltet ist.

**Grenzen:** Drohnen ohne Remote ID bleiben unsichtbar, darunter viele unter 250 g und die meisten Eigenbauten. Die Angaben sind nicht fälschungssicher. Verschlüsselte Steuer- und Bildsignale werden nicht gelesen. Die App speichert keine Drohnen dauerhaft: Nach 15 Minuten ohne Empfang werden sie vergessen.

## Aufbau

- `RemoteId.java`: Decoder nach ASTM F3411 / prEN 4709-002
- `Radar.java`, `Drone.java`: Stand aller Drohnen; legt mehrere Funkwege derselben Drohne zusammen
- `ScanService.java`: Suche über Bluetooth, WLAN-Beacon und WLAN NAN, Benachrichtigungen
- `MainActivity.java`, `DroneOverlay.java`: Karte und Liste
- `Demo.java`: erfundene Drohnen

Jeder Push auf `main` baut die APK, testet sie im Emulator und veröffentlicht sie unter Releases.
