"""Taps through Waze's first screens as a guest. Accepts Waze's terms. Fails if they did not show."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

BUTTONS = [
    "Continue as guest", "Get started", "I agree", "I accept.*", "Accept",
    "Skip", "Not now", "No thanks", "Maybe later", "Later", "Next", "Continue", "Got it", "OK", "Done",
]


def adb(*args):
    return subprocess.run(["adb", *args], capture_output=True, text=True, timeout=60).stdout


def screen():
    adb("shell", "rm", "-f", "/sdcard/ui.xml")
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    text = adb("exec-out", "cat", "/sdcard/ui.xml")
    try:
        return [n.attrib for n in ET.fromstring(text).iter("node")]
    except ET.ParseError:
        return []


def find(nodes):
    for button in BUTTONS:
        for node in nodes:
            label = node.get("text") or node.get("content-desc") or ""
            if re.fullmatch(button, label.strip(), re.IGNORECASE):
                return label, [int(v) for v in re.findall(r"\d+", node["bounds"])]
    return None


quiet = 0
guest = False
with open(sys.argv[1], "w") as log:
    for _ in range(15):
        nodes = screen()
        labels = [n.get("text") or n.get("content-desc") for n in nodes]
        log.write(" | ".join(x for x in labels if x) + "\n")
        match = find(nodes)
        if match:
            quiet = 0
            label, (left, top, right, bottom) = match
            guest = guest or label == "Continue as guest"
            log.write(f"  tapped {label}\n")
            adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
        else:
            quiet += 1
            if quiet == 4:
                break
        time.sleep(5)

sys.exit(0 if guest else 1)
