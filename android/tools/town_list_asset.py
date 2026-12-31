#!/usr/bin/env python3
"""Write the towns the app tells a city, a village and the countryside apart with, from the site's list of places.

Source of truth: `data/places.tsv.gz` (GeoNames, CC BY 4.0; see `data/README.md`).
Target: `android/app/src/main/assets/scene/towns.bin`, read by `TownList` in `TownScenes.kt`.

Zipped; one row of three unsigned 16-bit numbers (high byte first) for each place, in columns: every latitude, every longitude, every
population. Latitude: (degrees - 41) * 5000; longitude: (degrees + 6) * 4000; population: hundreds of people, 65535 for a place abroad.
Kept: the places of mainland France and Corsica, and those abroad within 32 km of one of them, which tell the border.

Standard library only; no network calls. Pass `--check` to fail if the asset is out of sync.
"""

from __future__ import annotations

import argparse
import gzip
import math
import struct
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent.parent
SRC = REPO_ROOT / "data" / "places.tsv.gz"
DST = REPO_ROOT / "android" / "app" / "src" / "main" / "assets" / "scene" / "towns.bin"

SOUTH, NORTH, WEST, EAST = 41.0, 51.6, -6.0, 10.2
ABROAD = 65535
# Twice the reach of the app (`TownList.NEAR_KM`): a point that far from a town of France may be nearer to one abroad.
BORDER_KM = 32.0


def km(a: tuple[float, float], b: tuple[float, float]) -> float:
    return 111.2 * math.hypot(a[0] - b[0], (a[1] - b[1]) * math.cos(math.radians(a[0])))


def rows() -> list[tuple[int, int, int]]:
    home: list[tuple[float, float, int]] = []
    abroad: list[tuple[float, float]] = []
    with gzip.open(SRC, "rt", encoding="utf-8") as lines:
        for line in lines:
            f = line.rstrip("\n").split("\t")
            lat, lon = float(f[4]), float(f[5])
            if not (SOUTH <= lat <= NORTH and WEST <= lon <= EAST):
                continue
            if f[2] == "FR":
                home.append((lat, lon, int(f[6])))
            else:
                abroad.append((lat, lon))
    cells: dict[tuple[int, int], list[tuple[float, float]]] = {}
    for lat, lon, _ in home:
        cells.setdefault((int(lat * 5), int(lon * 5)), []).append((lat, lon))

    def near(at: tuple[float, float]) -> bool:
        i, j = int(at[0] * 5), int(at[1] * 5)
        return any(km(at, p) <= BORDER_KM for x in range(i - 2, i + 3) for y in range(j - 3, j + 4) for p in cells.get((x, y), ()))

    kept = [(lat, lon, min(ABROAD - 1, people // 100)) for lat, lon, people in home] + [(*at, ABROAD) for at in abroad if near(at)]
    return sorted((round((lat - 41) * 5000), round((lon + 6) * 4000), people) for lat, lon, people in kept)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="Fail if the asset differs from what the site's list gives.")
    args = parser.parse_args()
    towns = rows()
    raw = b"".join(struct.pack(f">{len(towns)}H", *(t[k] for t in towns)) for k in range(3))
    if args.check:
        if not DST.is_file() or gzip.decompress(DST.read_bytes()) != raw:
            print(f"{DST} is out of sync: run python android/tools/town_list_asset.py", file=sys.stderr)
            return 1
        print(f"{len(towns)} towns, in sync")
        return 0
    DST.write_bytes(gzip.compress(raw, 9, mtime=0))
    print(f"{len(towns)} towns, {DST.stat().st_size} bytes")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
