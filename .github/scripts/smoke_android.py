"""Exercise an empty Android emulator without placing calls or entering keys."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.callpilot.phone"


def shell(*args):
    return subprocess.check_output(["adb", "shell", *map(str, args)], timeout=35, text=True).strip()


def start():
    shell("monkey", "-p", PACKAGE, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(3)


def screen():
    xml = subprocess.check_output(
        ["adb", "exec-out", "uiautomator", "dump", "/dev/tty"], timeout=35, text=True
    )
    if "<hierarchy" not in xml:
        return []
    return list(ET.fromstring(xml[xml.index("<hierarchy"):xml.rindex("</hierarchy>")+12]).iter("node"))


def press(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    shell("input", "tap", (x1+x2)//2, (y1+y2)//2)
    time.sleep(0.8)


def expect(label, tap=False, last=False, scroll=None):
    for _ in range(5):
        nodes = screen()
        matches = []
        for node in nodes:
            labels = [node.get("text", ""), node.get("content-desc", "")]
            if node.get("package") != PACKAGE:
                continue
            if label == "Search contacts" and node.get("class") == "android.widget.EditText":
                matches.append(node)
            elif label in labels:
                matches.append(node)
        if matches:
            if tap:
                press(matches[-1 if last else 0])
            print("PASS", label, flush=True)
            return
        dismiss = next((node for node in nodes if node.get("text", "").lower() in
                        {"deny", "don't allow", "don’t allow", "cancel", "not now", "skip", "no thanks"}
                        and node.get("package") != PACKAGE), None)
        if dismiss is not None:
            press(dismiss)
        elif scroll:
            y1, y2 = (1530, 880) if scroll == "down" else (700, 1570)
            shell("input", "swipe", 520, y1, 520, y2, 350)
            time.sleep(0.7)
        else:
            time.sleep(1)
    visible = [e.get("text") or e.get("content-desc") for e in nodes]
    raise AssertionError((label, [s[:64] for s in visible if s][:40]))


start()
expect("Welcome to CallPilot")
expect("Skip setup", tap=True)
expect("Home")
expect("Contacts", tap=True, last=True)
expect("Contacts permission needed")
expect("Search contacts", tap=True)
shell("input", "text", "PilotTest")
expect("PilotTest")
shell("input", "keyevent", "BACK")
time.sleep(0.6)
expect("Keypad", tap=True, last=True)
expect("Speed dial")
expect("Jarvis", tap=True, last=True)
expect("Talk to Jarvis")
expect("Voice", tap=True, scroll="down")
expect("Calm")
expect("Friendly", tap=True)
expect("Friendly", scroll="down")
expect("Open dialer settings", tap=True, scroll="up")
expect("Privacy & blocking")
expect("Appearance")
expect("Advanced", scroll="down")
shell("am", "force-stop", PACKAGE)
start()
expect("Jarvis", tap=True, last=True)
expect("Friendly", scroll="down")
print("PASS saved voice survived restart")
