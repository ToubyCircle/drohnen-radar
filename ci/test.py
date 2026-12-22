"""Startet die App im Emulator, laesst die Demo laufen und prueft die Anzeige."""
import html, re, subprocess, sys, time

APP = 'de.drohnenradar'

def adb(*a, timeout=60):
    try: return subprocess.run(['adb', *a], capture_output=True, text=True, errors='replace', timeout=timeout).stdout
    except subprocess.TimeoutExpired: return ''

def shell(*a): return adb('shell', *a)

def screen():
    for _ in range(8):
        if 'dumped' in shell('uiautomator', 'dump', '/sdcard/ui.xml'):
            out = []
            for node in re.findall(r'<node [^>]*>', shell('cat', '/sdcard/ui.xml')):
                texts = [re.search(k + r'="([^"]*)"', node)[1] for k in (' text', 'content-desc')]
                label = html.unescape(' / '.join(t for t in texts if t))
                if label: out.append((label, [int(v) for v in re.findall(r'\d+', re.search(r'bounds="([^"]*)"', node)[1])]))
            return out
        time.sleep(1)
    return []

def text(): return ' | '.join(t.replace('\n', ' ; ') for t, _ in screen())

def photo(name):
    with open(f'bild-{name}.png', 'wb') as f: subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, timeout=60)

def tap(part):
    for label, (x1, y1, x2, y2) in screen():
        if part in label:
            shell('input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
            time.sleep(2)
            return
    print('nicht gefunden:', part, '|', text())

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

print(adb('install', '-g', 'drohnen-radar.apk', timeout=180))
shell('settings', 'put', 'global', 'hide_error_dialogs', '1')
shell('cmd', 'location', 'set-location-enabled', 'true')
shell('svc', 'bluetooth', 'enable'); shell('svc', 'wifi', 'enable')
adb('emu', 'geo', 'fix', '174.7633', '-36.8485')
adb('logcat', '-c')
shell('am', 'start', '-W', '-n', APP + '/.MainActivity')
time.sleep(5)
adb('emu', 'geo', 'fix', '174.7633', '-36.8485')
check('Dienst laeuft', 'ScanService' in shell('dumpsys', 'activity', 'services', APP))
check('Hinweis ohne Drohnen', shows('Noch keine Drohne'))
photo('1-leer')
tap('Mehr'); tap('Diagnose')
print('DIAG', text())
check('Diagnose', shows('WLAN-Beacon'))
tap('Schließen')
tap('Mehr'); tap('Demo starten')
time.sleep(12)
check('Demo in der Liste', shows('DEMO A') and shows('DEMO B') and shows('km/h'))
check('Meldung', 'Neue Drohne' in shell('dumpsys', 'notification', '--noredact'))
photo('2-demo')
tap('DEMO A')
check('Einzelheiten', shows('Seriennummer: DEMO0000A') and shows('EU-Klasse: C1') and shows('Pilot:'))
time.sleep(5)
photo('3-einzeln')
shell('settings', 'put', 'system', 'accelerometer_rotation', '0')
shell('settings', 'put', 'system', 'user_rotation', '1')
time.sleep(5)
check('Querformat behaelt Auswahl', shows('Seriennummer'))
photo('4-quer')
shell('cmd', 'uimode', 'night', 'yes'); time.sleep(5)
photo('5-dunkel')
shell('settings', 'put', 'system', 'user_rotation', '0'); time.sleep(5)
photo('6-dunkel-hoch')
tap('Beenden')
check('Suche beendet', shows('Suche ist aus') and 'ScanService' not in shell('dumpsys', 'activity', 'services', APP))
log = adb('logcat', '-d').splitlines()
for l in [l for l in log if ' drohnenradar' in l or ' E AndroidRuntime' in l][-60:]: print('LOG', l[:220])
check('Kein Absturz', not any('Process: ' + APP in l for l in log))
sys.exit(1 if failed else 0)
