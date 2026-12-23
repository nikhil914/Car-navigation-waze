"""Feeds a route to the emulator's GPS, one point per second for the given time."""
import subprocess
import sys
import time

points = [line.split() for line in open(sys.argv[1])][:int(sys.argv[2])]
SPEED = "25"  # metres per second

began = time.time()
for i, (lon, lat) in enumerate(points):
    subprocess.run(["adb", "emu", "geo", "fix", lon, lat, "5", "10", SPEED], stdout=subprocess.DEVNULL)
    time.sleep(max(0, began + i + 1 - time.time()))
