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

Zusätzlich erkennt die App WLANs, die nach einer Kameradrohne aussehen, am Namen (etwa `TELLO-…`) oder am Hersteller der Funkadresse. Sie stehen als „Vermutlich Drohne“ in der Liste, ohne Position. Netze namens `Spark-…` zählen nicht am Namen, weil in Neuseeland viele Router so heißen.

„Diagnose“ im Menü ⋮ zeigt, was das Handy kann und wie viel empfangen wurde.

Android erlaubt die WLAN-Suche nur etwa alle 30 Sekunden. Schneller geht es, wenn in den Entwickleroptionen die Drosselung der WLAN-Suche ausgeschaltet ist.

**Grenzen:** Drohnen ohne Remote ID bleiben unsichtbar, darunter viele unter 250 g und die meisten Eigenbauten. Die Angaben sind nicht fälschungssicher. Verschlüsselte Steuer- und Bildsignale werden nicht gelesen. Die App speichert keine Drohnen dauerhaft: Nach 15 Minuten ohne Empfang werden sie vergessen.

Die Karte bleibt auch im Dunkelmodus des Handys hell. „Dunkle Karte“ im Menü ⋮ dunkelt sie ab.

## Android Auto

- **Meldungen** erscheinen auch während der Fahrt und werden vorgelesen. Eine beliebige Antwort liefert Entfernung und Richtung neu.
- **Karte und Liste** gibt es im Stand als „geparkte App“ (ab Android 15). Während der Fahrt lässt Android Auto das bei selbst installierten Apps nicht zu. Damit Android Auto die App überhaupt zeigt, ist sie als Spiel gekennzeichnet.

Einmalig nötig: Android-Auto-Einstellungen am Handy öffnen, zehnmal auf „Version“ tippen, dann unter ⋮ → Entwicklereinstellungen „Unbekannte Quellen“ einschalten. Die Suche muss vor der Fahrt am Handy laufen.

## Flugzonen

| Gebiet | Quelle | Aktualisierung |
|---|---|---|
| Schweiz, Liechtenstein | BAZL, amtliche UAS-Gebiete | alle 6 Stunden |
| Deutschland | dipul (Geodaten: DFS, BKG), nur für nicht kommerzielle Apps | direkt beim Ansehen |
| Neuseeland | Schutzgebiete des Department of Conservation (CC BY 4.0) | wöchentlich |
| weltweit | Flugplätze von OurAirports als Kreis (Neuseeland 4 km ab geschätzter Platzgrenze, sonst 5 km) | wöchentlich |
| weltweit, optional | Lufträume von OpenAIP mit eigenem kostenlosem Schlüssel | täglich |

Geladen wird nur für die Gegend um den eigenen Standort und den Kartenausschnitt, danach auch ohne Internet verfügbar. Die Karte ist unvollständig und ersetzt nicht die amtliche Auskunft vor dem Flug.

## Aufbau

- `RemoteId.java`: Decoder nach ASTM F3411 / prEN 4709-002
- `Radar.java`, `Drone.java`: Stand aller Drohnen; legt mehrere Funkwege derselben Drohne zusammen
- `ScanService.java`: Suche über Bluetooth, WLAN-Beacon und WLAN NAN, Benachrichtigungen
- `MainActivity.java`, `DroneOverlay.java`: Karte und Liste
- `Zones.java`, `ZoneReader.java`, `Zone.java`, `ZoneOverlay.java`, `ZoneJob.java`: Flugzonen laden, lesen und zeichnen
- `Here.java`: eigener Standort
- `Notices.java`, `NoticeService.java`, `CarActivity.java`: Meldungen und Android Auto
- `WifiName.java`: Vermutung anhand des WLANs
- `Demo.java`: erfundene Drohnen

Jeder Push auf `main` baut die APK, testet sie im Emulator und veröffentlicht sie unter Releases. Der Signaturschlüssel liegt nur im GitHub-Secret `SIGNATUR`, nicht im Repo.
