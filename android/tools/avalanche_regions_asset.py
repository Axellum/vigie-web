#!/usr/bin/env python3
"""Copy the site's avalanche region outlines into the Android app assets.

Source of truth: `src/lib/data/avalanche-regions.json` (generated from the API's outlines).
Target: `android/app/src/main/assets/avalanche-regions.json`.

Standard library only; no network calls. Pass `--check` to fail if the asset is out of sync.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent.parent
SRC = REPO_ROOT / "src" / "lib" / "data" / "avalanche-regions.json"
DST = REPO_ROOT / "android" / "app" / "src" / "main" / "assets" / "avalanche-regions.json"


def validate(raw: bytes) -> tuple[int, int]:
    data = json.loads(raw.decode("utf-8"))
    euregio = data.get("euregio")
    bra = data.get("bra")
    if not isinstance(euregio, list) or not isinstance(bra, list) or not euregio or not bra:
        raise ValueError("avalanche-regions.json must contain non-empty 'euregio' and 'bra' lists")
    for group in (euregio, bra):
        for entry in group:
            if not isinstance(entry, dict) or not isinstance(entry.get("id"), str):
                raise ValueError("each region must be an object with a string 'id'")
            if not isinstance(entry.get("area"), (int, float)):
                raise ValueError(f"region {entry.get('id')} is missing numeric 'area'")
            if not isinstance(entry.get("polygons"), list) or not entry["polygons"]:
                raise ValueError(f"region {entry.get('id')} is missing non-empty 'polygons'")
    return len(euregio), len(bra)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="Fail if the Android asset differs from the site file.")
    args = parser.parse_args()

    if not SRC.is_file():
        print(f"missing source file: {SRC}", file=sys.stderr)
        return 1
    raw = SRC.read_bytes()
    euregio_count, bra_count = validate(raw)

    if args.check:
        if not DST.is_file():
            print(f"missing asset: {DST} (run python android/tools/avalanche_regions_asset.py)", file=sys.stderr)
            return 1
        if DST.read_bytes() != raw:
            print(f"asset out of sync: {DST} differs from {SRC}", file=sys.stderr)
            return 1
        print(f"OK: {DST} matches {SRC} ({len(raw)} bytes, {euregio_count} euregio, {bra_count} bra)")
        return 0

    DST.parent.mkdir(parents=True, exist_ok=True)
    DST.write_bytes(raw)
    print(f"WROTE {DST} ({len(raw)} bytes, {euregio_count} euregio, {bra_count} bra)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
