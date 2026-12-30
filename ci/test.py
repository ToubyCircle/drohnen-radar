"""Startet die App im Emulator, laesst die Demo laufen und prueft die Anzeige."""
import html, re, subprocess, sys, time

APP = 'de.drohnenradar'

def adb(*a, timeout=60):
    try: return subprocess.run(['adb', *a], capture_output=True, text=True, errors='replace', timeout=timeout).stdout
    except subprocess.TimeoutExpired: return ''

def shell(*a): return adb('shell', *a)

def screen():
    for _ in range(4):
        if 'dumped' in adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml', timeout=25):
            out = []
            for node in re.findall(r'<node [^>]*>', shell('cat', '/sdcard/ui.xml')):
                texts = [re.search(k + r'="([^"]*)"', node)[1] for k in (' text', 'content-desc')]
                label = html.unescape(' / '.join(t for t in texts if t))
                if label: out.append((label, [int(v) for v in re.findall(r'\d+', re.search(r'bounds="([^"]*)"', node)[1])]))
            wait = [b for t, b in out if t == 'Wait']
            if wait and any("isn't responding" in t and 'Drohnen' not in t for t, _ in out): # fremde App haengt, z. B. der Startbildschirm
                print('  fremdes Fehlerfenster geschlossen:', out[0][0])
                x1, y1, x2, y2 = wait[0]
                shell('input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
                time.sleep(2)
                continue
            return out
        time.sleep(1)
    return []

def text(): return ' | '.join(t.replace('\n', ' ; ') for t, _ in screen())

def photo(name):
    with open(f'bild-{name}.png', 'wb') as f: subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, timeout=60)

def tap(name):
    """Wartet auf genau diese Beschriftung und tippt sie an."""
    for _ in range(6):
        for label, (x1, y1, x2, y2) in screen():
            if name.casefold() in label.casefold().split(' / '):
                shell('input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
                time.sleep(2)
                return
        time.sleep(1)
    print('nicht gefunden:', name, '|', text())

def colours():
    """Zaehlt Bildpunkte: Symbole der Drohnen und Piloten sowie Farbvielfalt der Karte."""
    raw = subprocess.run(['adb', 'exec-out', 'screencap'], capture_output=True, timeout=60).stdout
    w, h = int.from_bytes(raw[:4], 'little'), int.from_bytes(raw[4:8], 'little')
    counts = {}
    for y in range(int(h * .08), int(h * .5), 2):
        row = raw[16 + y * w * 4: 16 + (y + 1) * w * 4]
        for x in range(0, w * 4, 8): counts[row[x:x + 3]] = counts.get(row[x:x + 3], 0) + 1
    top = sorted(counts.items(), key=lambda i: -i[1])[:6]
    result = counts.get(bytes([0x0B, 0x5F, 0xCC]), 0), counts.get(bytes([0xB3, 0x47, 0x00]), 0), len(counts)
    print('  Bild', w, h, 'Drohne/Pilot/Farben', result, [(k.hex(), n) for k, n in top])
    return result

def layout():
    for label, box in screen(): print('  LAGE', box, label[:70].replace('\n', ' ; '))

failed = []
def check(name, ok):
    print('OK    ' if ok else 'FEHLER', name, flush=True)
    if not ok:
        failed.append(name)
        print('  ', text())

def shows(part, seconds=15):
    end = time.time() + seconds
    while time.time() < end:
        if part in text(): return True
        time.sleep(1)
    return False

W = 'https://uas-betrieb.de/geoservices/dipul/wms?service=WMS&version=1.1.1&srs=EPSG:3857&styles='
def ask(url): return subprocess.run(['curl', '-s', '-m', '40', '-w', ' [%{http_code} %{content_type} %{size_download}]', url], capture_output=True).stdout.decode('utf8', 'replace')
caps = ask('https://uas-betrieb.de/geoservices/dipul/wms?service=WMS&version=1.1.1&request=GetCapabilities')
info = caps[caps.find('<GetFeatureInfo>'):caps.find('</GetFeatureInfo>')]
print('DIPUL', len(caps), 'EPSG:3857' in caps, re.findall(r'<Format>([^<]+)', info), re.findall(r'<Name>(?:dipul:)?([^<]+)</Name>', caps))
L = 'dipul:behoerden,dipul:kontrollzonen,dipul:flugbeschraenkungsgebiete,dipul:diplomatische_vertretungen'
for kind in ('text/plain', 'text/html'):
    print('DIPUL-INFO', kind, ask(W + '&request=GetFeatureInfo&feature_count=5&info_format=' + kind + '&width=101&height=101&x=50&y=50&bbox=1489000,6894000,1489100,6894100&layers=' + L + '&query_layers=' + L)[:1500].replace('\n', ' ; ').replace('\r', ''))
m = ask(W + '&request=GetMap&format=image/png&transparent=true&width=256&height=256&bbox=1480000,6884000,1500000,6904000&layers=' + L)
print('DIPUL-KARTE', m[-60:].replace('\n', ' '))
print(adb('install', '-g', 'drohnen-radar.apk', timeout=180))
shell('settings', 'put', 'global', 'hide_error_dialogs', '1')
shell('cmd', 'location', 'set-location-enabled', 'true')
shell('svc', 'bluetooth', 'enable'); shell('svc', 'wifi', 'enable')
adb('emu', 'geo', 'fix', '174.7850', '-37.0080')
adb('logcat', '-c')
shell('am', 'start', '-W', '-n', APP + '/.MainActivity')
for _ in range(5): time.sleep(2); adb('emu', 'geo', 'fix', '174.7850', '-37.0080')
check('Dienst laeuft', 'ScanService' in shell('dumpsys', 'activity', 'services', APP))
check('Hinweis ohne Drohnen', shows('Noch keine Drohne', 60)) # der Emulator ist nach dem Start manchmal langsam
photo('1-leer')
def zone_log(): return [l.split('drohnenradar: ', 1)[-1] for l in adb('logcat', '-d').splitlines() if 'Zonen ' in l or 'dipul' in l]
def zones_loaded(key, seconds=90):
    end = time.time() + seconds
    while time.time() < end:
        found = [l for l in zone_log() if key in l and re.search(r': [1-9]\d*$', l)]
        if found: print('  ', found[-1]); return True
        time.sleep(3)
    print('  ', zone_log()); return False
check('Karte steht am Standort', shows('Flugzonen: OurAirports') or 'geladen' in text())
check('Flugplaetze geladen', zones_loaded('Zonen plaetze'))
check('Schutzgebiete geladen', zones_loaded('Zonen doc'))
check('Eigene Zone am Flughafen Auckland', shows('Du bist in:') and 'Auckland' in text())
print(text())
photo('1-zonen')
size = re.search(r'(\d+)x(\d+)', shell('wm', 'size'))
w, h = int(size[1]), int(size[2])
def tap_map(): shell('input', 'tap', str(w // 2 - 200), str(h * 3 // 10)); time.sleep(4)
tap_map()
check('Zone antippen', shows('Flugzonen an dieser Stelle')); print(text())
tap('Schließen')
def go(lon, lat):
    for _ in range(4): adb('emu', 'geo', 'fix', lon, lat); time.sleep(2)
    tap('Mein Standort'); time.sleep(6)
go('8.5480', '47.4500')
check('Schweiz geladen', zones_loaded('Zonen schweiz'))
check('Zone am Flughafen Zuerich', shows('Nur mit Genehmigung', 30) or 'Flugverbot' in text()); print(text())
photo('1-zuerich')
go('13.4050', '52.5200')
time.sleep(15)
photo('1-berlin'); colours()
tap_map()
check('Deutschland abfragbar', shows('DFS, BKG 2026') and 'Flugzonen an dieser Stelle' in text()); print(text())
if 'Schließen'.casefold() in text().casefold(): tap('Schließen')
tap('Mehr'); tap('Stand der Flugzonen'); print(text()); tap('Schließen')
go('174.7633', '-36.8485')
tap('Mehr'); tap('Diagnose')
print('DIAG', text())
check('Diagnose', shows('WLAN-Beacon') and shows('Karte im Auto ge'))
tap('Schließen')
tap('Mehr'); tap('Demo starten')
time.sleep(12)
check('Demo in der Liste', shows('DEMO A') and shows('DEMO B') and shows('km/h'))
check('Vermutete Drohne in der Liste', shows('TELLO-DEMO') and shows('Vermutlich Drohne') and shows('2 Drohnen in Reichweite, 1 vermutlich'))
tap('TELLO-DEMO')
check('Vermutung erklaert', shows('Vermutetes Modell: Ryze Tello')); layout()
tap('TELLO-DEMO')
check('Meldung', 'Neue Drohne' in shell('dumpsys', 'notification', '--noredact'))
photo('2-demo')
drone, pilot, variety = colours()
check('Drohnen und Piloten auf der Karte', drone > 200 and pilot > 100)
check('Kartenbilder geladen', variety > 60)
layout()
tap('DEMO A')
check('Einzelheiten', shows('Seriennummer: DEMO0000A') and shows('EU-Klasse: C1') and shows('Pilot:'))
time.sleep(5)
photo('3-einzeln')
layout()
shell('settings', 'put', 'system', 'accelerometer_rotation', '0')
shell('settings', 'put', 'system', 'user_rotation', '1')
time.sleep(5)
check('Querformat behaelt Auswahl', shows('Seriennummer'))
photo('4-quer')
layout()
shell('cmd', 'uimode', 'night', 'yes'); time.sleep(5)
photo('5-dunkel')
shell('settings', 'put', 'system', 'user_rotation', '0'); time.sleep(5)
photo('6-dunkel-hoch')
def brightness():
    raw = subprocess.run(['adb', 'exec-out', 'screencap'], capture_output=True, timeout=60).stdout
    w, h = int.from_bytes(raw[:4], 'little'), int.from_bytes(raw[4:8], 'little')
    part = raw[16 + int(h * .15) * w * 4: 16 + int(h * .45) * w * 4]
    mean = [sum(part[k::404]) / len(part[k::404]) for k in range(3)]
    print('  HELL', [round(m) for m in mean]); return sum(mean) / 3, mean[0] - mean[2]
check('Karte bleibt im Dunkelmodus hell', brightness()[0] > 150)
check('Zonen faerben die Karte nicht zu stark', brightness()[1] < 45)
tap('Mehr'); tap('Dunkle Karte'); time.sleep(6)
check('Dunkle Karte', brightness()[0] < 110)
photo('7-dunkle-karte')
tap('Mehr'); tap('Dunkle Karte'); time.sleep(6)
check('Wieder helle Karte', brightness()[0] > 150)
# Android Auto: Meldung als Nachricht, Nachfrage, Ansicht auf einem Autobildschirm
note = shell('dumpsys', 'notification', '--noredact')
check('Meldung als Nachricht', 'MessagingStyle' in note and 'Neue Drohne: DEMO A' in note and ' im ' in note)
adb('root'); time.sleep(4); adb('wait-for-device')
print(shell('am', 'startservice', '-n', APP + '/.NoticeService', '-a', APP + '.FRAGEN', '-d', "'drohne:DEMO A'"))
time.sleep(3)
note = shell('dumpsys', 'notification', '--noredact')
check('Nachfrage liefert aktuellen Stand', 'Drohne: DEMO A' in note and re.search(r'Aktuell \d+ m im ', note))
print('  ', re.findall(r'(?:Aktuell )?[\d,]+ k?m im [^)\n]{0,40}', note)[:4])
check('Autoansicht wird angeboten', 'CarActivity' in shell('cmd', 'package', 'query-activities', '--brief', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.CAR_LAUNCHER'))
shell('wm', 'size', '800x480'); shell('wm', 'density', '160'); time.sleep(3)
shell('am', 'start', '-W', '-n', APP + '/.CarActivity'); time.sleep(8)
check('Autoansicht mit Liste und Karte', shows('DEMO A') and shows('Mein Standort') and 'CarActivity' in shell('dumpsys', 'activity', 'activities'))
layout()
photo('8-auto')
shell('wm', 'size', 'reset'); shell('wm', 'density', 'reset'); time.sleep(3)
shell('am', 'start', '-W', '-n', APP + '/.MainActivity'); time.sleep(5)
tap('Beenden')
check('Suche beendet', shows('Suche ist aus') and 'ScanService' not in shell('dumpsys', 'activity', 'services', APP))
log = adb('logcat', '-d').splitlines()
for l in [l for l in log if re.search(r' [IWE] drohnenradar: | E AndroidRuntime', l)][-60:]: print('LOG', l[:220])
check('Kein Absturz', not any('Process: ' + APP in l for l in log))
sys.exit(1 if failed else 0)
