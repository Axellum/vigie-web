"""Builds src/lib/data/visitor-zones.json: the country of each time zone a browser can name, for the first view of the map.

    python scripts/build-visitor-zones.py

From the IANA time zone database (public domain), as the `tzdata` package of Python carries it: `zone.tab` gives the country of
each zone; the old names (`tzdata.zi`, the links) take the country of the zone they point to. The zones $lib/visitorView already
knows (France and its territories) are here too: one list to check. `countries`: each country and its zones, separated by spaces;
`far`: where the town of a zone is (longitude, latitude) when it is outside the box of the main land of its country.
"""
import json
from collections import defaultdict
import re
from importlib.resources import files
from pathlib import Path

# Old names the browsers still give, which the database links to the zone of another country with the same clock.
OLD_NAMES = {
    "America/Coral_Harbour": "CA",
    "Africa/Asmera": "ER",
    "Pacific/Truk": "FM",
    "Pacific/Yap": "FM",
    "Pacific/Ponape": "FM",
    "Africa/Timbuktu": "ML",
    "Atlantic/Jan_Mayen": "SJ",
    "Antarctica/South_Pole": "AQ",
    "America/Virgin": "VI",
}
FAR = """America/Argentina/Ushuaia Australia/Lord_Howe Antarctica/Macquarie Australia/Hobart America/Kralendijk America/Noronha
America/Iqaluit America/Resolute America/Rankin_Inlet America/Cambridge_Bay America/Inuvik America/Whitehorse America/Dawson
Indian/Cocos Pacific/Easter Indian/Christmas Asia/Jayapura Pacific/Tarawa Pacific/Chatham Europe/Kaliningrad Arctic/Longyearbyen
Pacific/Fakaofo Pacific/Funafuti Pacific/Midway Pacific/Wake America/Juneau America/Sitka America/Metlakatla America/Yakutat
America/Nome America/Adak""".split()


def degrees(text: str, digits: int) -> float:
    """« +4852 » (degrees and minutes, with seconds at times) in degrees."""
    value = int(text[1 : 1 + digits]) + int(text[1 + digits : 3 + digits]) / 60
    return round(-value if text[0] == "-" else value, 1)


data = files("tzdata") / "zoneinfo"
country: dict[str, str] = {}
place: dict[str, list[float]] = {}
for line in (data / "zone.tab").read_text(encoding="utf-8").splitlines():
    if line and not line.startswith("#"):
        code, at, zone = line.split("\t")[:3]
        country[zone] = code
        lat, lon = re.match(r"([+-]\d+)([+-]\d+)", at).groups()
        place[zone] = [degrees(lon, 3), degrees(lat, 2)]
links = [line.split()[1:3] for line in (data / "tzdata.zi").read_text(encoding="utf-8").splitlines() if line.startswith("L ")]
for target, name in links:
    if "/" in name and not name.startswith("Etc/") and name not in country and target in country:
        country[name] = country[target]
country.update(OLD_NAMES)
zones: dict[str, list[str]] = defaultdict(list)
for zone, code in sorted(country.items()):
    zones[code].append(zone)
out = Path(__file__).parent.parent / "src/lib/data/visitor-zones.json"
body = {"countries": {c: " ".join(z) for c, z in sorted(zones.items())}, "far": {z: place[z] for z in FAR}}
out.write_text(json.dumps(body, indent="\t") + "\n", encoding="utf-8", newline="\n")
print(len(country), "zones,", len(zones), "countries")
