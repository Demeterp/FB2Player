"""UI voice selection/persistence smoke, using an existing installation without clearing data."""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

serial = sys.argv[1] if len(sys.argv) > 1 else 'emulator-5554'
adb_path = str(Path(os.environ.get('ANDROID_HOME', r'D:\Dev\AndroidSDK')) / 'platform-tools/adb.exe')
out = Path(__file__).resolve().parents[1] / '.setup'

def adb(*args):
    return subprocess.check_output([adb_path, '-s', serial, *args]).decode('utf-8', errors='replace')

def nodes():
    adb('shell', 'uiautomator', 'dump', '/sdcard/russian-voices-ui.xml')
    return list(ET.fromstring(adb('shell', 'cat', '/sdcard/russian-voices-ui.xml')).iter('node'))

def tap(label, prefix=False):
    for _ in range(10):
        for node in nodes():
            value = node.get('text') or node.get('content-desc', '')
            if (value.startswith(label) if prefix else value == label):
                x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds', '')))
                adb('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))
                return
        adb('shell', 'input', 'swipe', '300', '1050', '300', '500', '250')
    raise AssertionError('UI item not found: ' + label)

def restart():
    adb('shell', 'am', 'force-stop', 'org.fb2player.check')
    adb('shell', 'am', 'start', '-n', 'org.fb2player.check/.MainActivity')
    time.sleep(2)

def choices():
    tap('Меню')
    tap('Русский голос')
    result = nodes()
    assert any(n.get('text') == 'Русский голос' for n in result)
    assert not any(n.get('text') == 'Пауза' for n in result), 'Unexpected autoplay'
    selected = [voice for voice in ('Kseniya', 'Eugene', 'Aidar', 'Baya', 'Xenia') if any(n.get('text', '').startswith(voice) and '✓' in n.get('text', '') for n in result)]
    assert len(selected) == 1, 'Expected one selected Russian voice'
    return selected[0]

def capture(name):
    (out / (name + '.xml')).write_text(adb('shell', 'cat', '/sdcard/russian-voices-ui.xml'), encoding='utf-8')
    (out / (name + '.png')).write_bytes(subprocess.check_output([adb_path, '-s', serial, 'exec-out', 'screencap', '-p']))

restart()
original = choices()
try:
    for voice in ('Aidar', 'Baya', 'Xenia', 'Eugene', 'Kseniya'):
        tap(voice, prefix=True)
        restart()
        assert choices() == voice, 'Voice did not survive service/process restart: ' + voice
        capture('russian-voices-' + voice.lower())
        print('PASS: ' + voice + ' selection survives force-stop, no autoplay', flush=True)
finally:
    # Always return to a known menu state, then restore the original user choice.
    restart()
    choices()
    tap(original, prefix=True)
    print('Restored original Russian voice: ' + original, flush=True)
