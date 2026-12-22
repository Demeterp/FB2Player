"""Rooted AVD UI smoke for system RU voice persistence and the renamed installer."""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

serial = sys.argv[1] if len(sys.argv) > 1 else 'emulator-5554'
if not serial.startswith('emulator-'):
    raise SystemExit('Use an existing rooted test emulator, not a user phone.')
adb_path = str(Path(os.environ.get('ANDROID_HOME', r'D:\Dev\AndroidSDK')) / 'platform-tools/adb.exe')
out = Path(__file__).resolve().parents[1] / '.setup'
native = {'kseniya': 'Kseniya', 'eugene': 'Eugene', 'aidar': 'Aidar', 'baya': 'Baya', 'xenia': 'Xenia'}

def adb(*args):
    return subprocess.check_output([adb_path, '-s', serial, *args]).decode('utf-8', errors='replace')

def preference():
    xml = adb('shell', 'su', '0', 'cat', '/data/user/0/org.fb2player.check/shared_prefs/playback.xml')
    return next((n.text for n in ET.fromstring(xml) if n.get('name') == 'voice.ru'), 'kseniya')

def nodes():
    adb('shell', 'uiautomator', 'dump', '/sdcard/system-tts-ui.xml')
    return list(ET.fromstring(adb('shell', 'cat', '/sdcard/system-tts-ui.xml')).iter('node'))

def click(node):
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds', '')))
    adb('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))

def find(predicate):
    for _ in range(12):
        for node in nodes():
            if predicate(node):
                return node
        adb('shell', 'input', 'swipe', '300', '1050', '300', '500', '250')
    raise AssertionError('Expected UI item not found')

def tap(label):
    click(find(lambda n: (n.get('text') or n.get('content-desc')) == label))

def restart():
    adb('shell', 'am', 'force-stop', 'org.fb2player.check')
    adb('shell', 'am', 'start', '-n', 'org.fb2player.check/.MainActivity')
    time.sleep(2)

def menu():
    tap('Меню')

def ru():
    menu()
    tap('Русский голос')

def capture(name):
    (out / (name + '.xml')).write_text(adb('shell', 'cat', '/sdcard/system-tts-ui.xml'), encoding='utf-8')
    (out / (name + '.png')).write_bytes(subprocess.check_output([adb_path, '-s', serial, 'exec-out', 'screencap', '-p']))

original = preference()
if original not in native:
    raise SystemExit('Select a built-in voice before this test; the script restores that choice.')
try:
    restart()
    ru()
    chosen = find(lambda n: ' · ' in n.get('text', '') and 'офлайн' in n.get('text', ''))
    label = chosen.get('text', '').replace('  ✓', '')
    click(chosen)
    time.sleep(1)
    key = preference()
    assert key.startswith('tts|'), 'System voice command was not saved'
    restart()
    assert preference() == key
    ru()
    find(lambda n: n.get('text', '').startswith(label) and '✓' in n.get('text', ''))
    capture('system-tts-selected')
    adb('shell', 'input', 'keyevent', '4')
    time.sleep(1)
    assert not any(n.get('text') == 'Пауза' for n in nodes()), 'Unexpected autoplay'
    print('PASS: system Russian engine+voice selection survives force-stop, no autoplay', flush=True)
    menu()
    tap('Скачать TTS голос')
    time.sleep(2)
    resumed = adb('shell', 'dumpsys', 'activity', 'activities')
    assert 'VoiceDataInstallActivity' in resumed or 'TtsSettings' in resumed, 'TTS installer/settings did not open'
    print('PASS: renamed Download TTS voice action opens the existing installer/settings', flush=True)
finally:
    # The installer belongs to Google/settings, so stopping our app alone does
    # not close its foreground Activity. Leave it before restoring our choice.
    for _ in range(4):
        focus = adb('shell', 'dumpsys', 'window')
        if 'VoiceDataInstallActivity' not in focus and 'TtsSettings' not in focus:
            break
        adb('shell', 'input', 'keyevent', '4')
        time.sleep(1)
    restart()
    ru()
    click(find(lambda n: n.get('text', '').startswith(native[original])))
    time.sleep(1)
    assert preference() == original
    print('Restored original Russian voice: ' + original, flush=True)
