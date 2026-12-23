"""Writes a one-way motorway route in Dubai, one "lon lat" point per second at 90 km/h."""
import json
import math
import sys
import urllib.parse
import urllib.request

QUERY = ('[out:json][timeout:50];way["highway"="motorway"]["oneway"="yes"]'
         '(25.09,55.15,25.20,55.27);out geom;')
STEP = 25.0


def metres(a, b):
    x = math.radians(b[0] - a[0]) * math.cos(math.radians((a[1] + b[1]) / 2))
    return 6371000 * math.hypot(x, math.radians(b[1] - a[1]))


def chain(ways):
    starts = {}
    for way in ways:
        starts.setdefault(way[0], []).append(way)
    best, longest = [], 0
    for way in ways:
        line, used = list(way), {id(way)}
        while True:
            following = [w for w in starts.get(line[-1], []) if id(w) not in used]
            if not following:
                break
            step = max(following, key=len)
            used.add(id(step))
            line += step[1:]
        length = sum(map(metres, line, line[1:]))
        if length > longest:
            best, longest = line, length
    return best


def resample(line):
    points, left = [line[0]], STEP
    for a, b in zip(line, line[1:]):
        length = metres(a, b)
        done = 0.0
        while length - done >= left:
            done += left
            left = STEP
            points.append((a[0] + (b[0] - a[0]) * done / length, a[1] + (b[1] - a[1]) * done / length))
        left -= length - done
    return points


def main():
    request = urllib.request.Request(
        "https://overpass-api.de/api/interpreter",
        urllib.parse.urlencode({"data": QUERY}).encode(),
        {"User-Agent": "emulator-route-script"})
    with urllib.request.urlopen(request, timeout=60) as reply:
        elements = json.load(reply)["elements"]
    ways = [[(p["lon"], p["lat"]) for p in e["geometry"]] for e in elements]
    with open(sys.argv[1], "w") as out:
        out.writelines(f"{lon:.6f} {lat:.6f}\n" for lon, lat in resample(chain(ways)))


if __name__ == "__main__":
    main()
