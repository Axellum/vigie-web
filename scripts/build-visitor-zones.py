"""Builds src/lib/data/visitor-zones.json: the country of each time zone a browser can name, for the first view of the map.

    python scripts/build-visitor-zones.py

From the IANA time zone database (public domain), as the `tzdata` package of Python carries it: `zone.tab` gives the country of
each zone; the old names (`tzdata.zi`, the links) take the country of the zone they point to. The zones $lib/visitorView already
knows (France and its territories) are here too: one list to check. A country is followed by its zones, separated by spaces.
"""
import json
from collections import defaultdict
from importlib.resources import files
from pathlib import Path

data = files("tzdata") / "zoneinfo"
country: dict[str, str] = {}
for line in (data / "zone.tab").read_text(encoding="utf-8").splitlines():
    if line and not line.startswith("#"):
        code, _, zone = line.split("\t")[:3]
        country[zone] = code
links = [line.split()[1:3] for line in (data / "tzdata.zi").read_text(encoding="utf-8").splitlines() if line.startswith("L ")]
for target, name in links:
    if "/" in name and not name.startswith("Etc/") and name not in country and target in country:
        country[name] = country[target]
zones: dict[str, list[str]] = defaultdict(list)
for zone, code in sorted(country.items()):
    zones[code].append(zone)
out = Path(__file__).parent.parent / "src/lib/data/visitor-zones.json"
out.write_text(json.dumps({c: " ".join(z) for c, z in sorted(zones.items())}, indent="\t") + "\n", encoding="utf-8", newline="\n")
print(len(country), "zones,", len(zones), "countries")
