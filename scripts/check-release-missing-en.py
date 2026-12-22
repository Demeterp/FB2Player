"""AVD-only missing-EN UI regression; disables/restores engines without clearing data."""
import os
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

adb_path = str(Path(os.environ.get('ANDROID_HOME', r'D:\Dev\AndroidSDK')) / 'platform-tools/adb.exe')
serial = sys.argv[1] if len(sys.argv) > 1 else 'emulator-5554'
if not serial.startswith('emulator-'):
    raise SystemExit('This regression is for an existing test emulator only.')
out = Path(__file__).resolve().parents[1] / '.setup'

def adb(*args):
    return subprocess.check_output([adb_path, '-s', serial, *args]).decode('utf-8', errors='replace')

def restart():
    adb('shell', 'am', 'force-stop', 'org.fb2player.check')
    adb('shell', 'am', 'start', '-n', 'org.fb2player.check/.MainActivity')

def snapshot(name):
    adb('shell', 'uiautomator', 'dump', '/sdcard/step7-missing-en.xml')
    xml = adb('shell', 'cat', '/sdcard/step7-missing-en.xml')
    (out / (name + '.xml')).write_text(xml, encoding='utf-8')
    (out / (name + '.png')).write_bytes(subprocess.check_output([adb_path, '-s', serial, 'exec-out', 'screencap', '-p']))
    return list(ET.fromstring(xml).iter('node'))

disabled = set(adb('shell', 'pm', 'list', 'packages', '-d').splitlines())
changed = []
try:
    for package in ('com.google.android.tts', 'ru.kost.ruvoice'):
        if adb('shell', 'pm', 'path', package).strip() and 'package:' + package not in disabled:
            adb('shell', 'pm', 'disable-user', '--user', '0', package)
            changed.append(package)
    restart()
    deadline = time.monotonic() + 40
    while True:
        nodes = snapshot('step7-missing-en')
        if any(n.get('text') == 'Установить EN-голос' for n in nodes):
            break
        if time.monotonic() > deadline:
            raise AssertionError('Expected visible missing English voice installation action')
        time.sleep(1)
    assert not any(n.get('text') == 'Пауза' for n in nodes), 'Unexpected autoplay'
    print('PASS: missing EN shows installation action, no autoplay', flush=True)
finally:
    for package in changed:
        adb('shell', 'pm', 'enable', '--user', '0', package)
    restart()

deadline = time.monotonic() + 40
while True:
    nodes = snapshot('step7-en-recovered')
    if any(n.get('text') == 'Resume' and n.get('enabled') == 'true' for n in nodes) and not any(n.get('text') == 'Установить EN-голос' for n in nodes):
        break
    if time.monotonic() > deadline:
        raise AssertionError('EN did not recover after restoring original engines')
    time.sleep(1)
assert not any(n.get('text') == 'Пауза' for n in nodes), 'Unexpected autoplay after recovery'
print('PASS: engines restored, prepared reader shows Resume without EN error/autoplay', flush=True)
