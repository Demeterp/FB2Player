"""Non-destructive settings smoke on an existing debug installation (no clear/uninstall).
Run after Android instrumentation: python scripts/check-settings-step6.py [serial].
Requires its existing Audio integration fixture. Restores font, timer and EN choice.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

SERIAL = sys.argv[1] if len(sys.argv) > 1 else "emulator-5554"
ADB = str(Path(os.environ.get("ANDROID_HOME", r"D:\Dev\AndroidSDK")) / "platform-tools" / "adb.exe")
OUT = Path(__file__).resolve().parents[1] / ".setup"

def adb(*args):
    return subprocess.check_output([ADB, "-s", SERIAL, *args]).decode("utf-8", errors="replace")

def prefs(name):
    root = ET.fromstring(adb("shell", "run-as", "org.fb2player.check", "cat", "shared_prefs/" + name + ".xml"))
    return {n.attrib["name"]: n.attrib.get("value", n.text) for n in root}

def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/step6-settings-ui.xml")
    return list(ET.fromstring(adb("shell", "cat", "/sdcard/step6-settings-ui.xml")).iter("node"))

def find(label, contains=False):
    for node in nodes():
        if node.attrib.get("bounds") == "[0,0][0,0]":
            continue
        for key in ("text", "content-desc"):
            value = node.attrib.get(key, "")
            if (label in value if contains else label == value):
                return node
    return None

def swipe(up=True):
    size = adb("shell", "wm", "size")
    width, height = map(int, re.findall(r"(\d+)x(\d+)", size)[-1])
    start, end = (.82, .35) if up else (.35, .82)
    adb("shell", "input", "swipe", str(width//2), str(int(height*start)), str(width//2), str(int(height*end)), "300")
    time.sleep(.2)

def tap(label, contains=False, scroll=False):
    for _ in range(20 if scroll else 1):
        node = find(label, contains)
        if node is not None:
            left, top, right, bottom = map(int, re.findall(r"\d+", node.attrib["bounds"]))
            adb("shell", "input", "tap", str((left+right)//2), str((top+bottom)//2))
            time.sleep(.4)
            return
        if scroll:
            swipe()
    raise AssertionError("Missing UI control: " + label)

def require(label, contains=False):
    assert find(label, contains) is not None, label

def back():
    adb("shell", "input", "keyevent", "4")
    time.sleep(.4)

def menu():
    tap("Меню")
    require("Системное меню")

def restart():
    adb("shell", "am", "force-stop", "org.fb2player.check")
    adb("shell", "am", "start", "-n", "org.fb2player.check/.MainActivity")
    time.sleep(2)

def capture(name):
    result = subprocess.check_output([ADB, "-s", SERIAL, "exec-out", "screencap", "-p"])
    (OUT / ("step6-settings-" + name + ".png")).write_bytes(result)
    (OUT / ("step6-settings-" + name + ".xml")).write_text(adb("shell", "cat", "/sdcard/step6-settings-ui.xml"), encoding="utf-8")

def timer(minutes):
    tap("Сон", contains=True)
    tap(str(minutes) + " мин", scroll=True)
    tap("Готово", scroll=True)
    require("Сон\n" + str(minutes) + ":00")

original_playback = prefs("playback")
original_font = int(prefs("reader").get("fontOffset", "0"))
original_timer = int(original_playback.get("timerMinutes", "15"))
original_voice = original_playback.get("voice.en")
font_delta = -1 if original_font == 19 else 1
restart()
try:
    menu()
    tap("Home")
    tap("Audio integration", scroll=True)
    time.sleep(2)
    require("Resume")
    menu()
    tap("Google TTS: английский", scroll=True)
    require("Google TTS · английский")
    time.sleep(2)
    choices = [n for n in nodes() if " · " in n.attrib.get("text", "") and "en-" in n.attrib.get("text", "")]
    assert choices, "No installed Google EN voice"
    selected_label = choices[0].attrib["text"]
    tap(selected_label)
    time.sleep(2)
    selected_voice = prefs("playback")["voice.en"]
    print("Google EN selected:", selected_voice, flush=True)
    menu()
    tap("Google TTS: немецкий", scroll=True)
    require("Google TTS · немецкий")
    time.sleep(2)
    capture("german")
    back()
    menu()
    tap("Размер текста +1" if font_delta > 0 else "Размер текста −1", scroll=True)
    require("Размер текста: " + str(21 + original_font + font_delta) + " sp", contains=True)
    back()
    timer(90)
    restart()
    require("Resume")
    require("Сон\n90:00")
    assert int(prefs("reader")["fontOffset"]) == original_font + font_delta
    assert prefs("playback")["voice.en"] == selected_voice
    menu()
    tap("Google TTS: английский", scroll=True)
    time.sleep(2)
    tap(selected_voice, contains=True, scroll=True)
    menu()
    capture("persisted")
    back()
    print("PASS: font, selected Google EN voice and 90-minute interval survive force-stop; no autoplay", flush=True)
finally:
    # All restoration goes through the same public UI, without editing data files.
    restart()
    timer(original_timer)
    menu()
    current_font = int(prefs("reader").get("fontOffset", "0"))
    for _ in range(abs(current_font - original_font)):
        tap("Размер текста −1" if current_font > original_font else "Размер текста +1", scroll=True)
    back()
    menu()
    tap("Google TTS: английский", scroll=True)
    time.sleep(2)
    if original_voice:
        tap(original_voice, contains=True, scroll=True)
    else:
        tap("Автоматический выбор EN", contains=True, scroll=True)
    assert int(prefs("reader")["fontOffset"]) == original_font
    assert prefs("playback").get("voice.en") == original_voice
    print("Restored original font, EN choice and timer", flush=True)
