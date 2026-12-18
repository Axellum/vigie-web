"""Write e2e/fixtures/grid-nodes.json: points and the nodes the API's own `snap_to_grid` gives them.

The site works out the node of a point in TypeScript (`snapToGrid` of src/lib/near.ts) and promises the node of the API:
src/lib/grid-nodes.test.ts checks every point of the file against it. The Android app does the same in Kotlin (`gridNode` of
android/.../data/Geo.kt), and its GridNodesTest reads this same file. The nodes come from the API's code itself, never from a
copy: this script reads `app/collectors/grid.py` and the list of towns (`app/data/towns.json.gz`) of a vigie-api checkout
with `git show`, and changes nothing there. Run it again when the API's rounding or its list of towns changes:

    python scripts/grid-nodes.py <path of a vigie-api checkout> [<git ref>, origin/main by default]

The points:
- towns: every town of the API's list, as the list gives it;
- places: places whose two roundings differed (San Sebastian, found by the site's place search);
- halves: the decimals half a step from a node (a multiple of 0.005: half a step of 0.01; every fifth one is half a step of
  0.05 too), from -2 to 2, then those of 0.05 up to 12, then some drawn over the whole globe, each with the two floats
  next to it (`math.nextafter`), since a decimal and its float are not the same number;
- edges: the poles and the antimeridian, a little inside and past them, and zero, negative zero included.
"""

from __future__ import annotations

import gzip
import json
import math
import random
import subprocess
import sys
from decimal import Decimal
from pathlib import Path

# The grids the site works out a node of: the forecast (`VIGIE_GRID_FORECAST_DEG`) and the rain of the next hour
# (`VIGIE_GRID_RAIN_NOWCAST_DEG`).
STEPS = (0.05, 0.01)
OUT = Path(__file__).resolve().parent.parent / "e2e" / "fixtures" / "grid-nodes.json"


def git(repo: str, *args: str) -> bytes:
    return subprocess.run(["git", "-C", repo, *args], capture_output=True, check=True).stdout


def around(v: float) -> list[float]:
    """The float and the two next to it."""
    return [math.nextafter(v, -math.inf), v, math.nextafter(v, math.inf)]


def halves() -> list[float]:
    """Decimals half a step from a node, as the float a page or a list holds them, and their neighbours."""
    out: list[float] = []
    # Half a step of 0.01 from -2 to 2 (every fifth one is half a step of 0.05 too).
    for n in range(-399, 400, 2):
        out += around(float(Decimal(n) / 200))
    # Half a step of 0.05 from 2 to 12 on both sides.
    for n in range(81, 480, 2):
        out += around(float(Decimal(n) / 40))
        out += around(float(Decimal(-n) / 40))
    # Some drawn over the whole globe (the same ones at every run).
    draw = random.Random(20261218)
    for _ in range(200):
        n = draw.randrange(-36000, 36000) * 2 + 1
        out += around(float(Decimal(n) / 200))
    return out


def edges() -> list[tuple[float, float]]:
    out: list[tuple[float, float]] = []
    for lat in (90.0, 89.99, 89.975, 89.97, 90.02, 90.025, 90.04):
        for v in around(lat) + around(-lat):
            out.append((v, 0.0))
    for lon in (180.0, 179.99, 179.975, 179.97, 180.02, 180.025, 180.04):
        for v in around(lon) + around(-lon):
            out.append((0.0, v))
    out += [(90.0, 180.0), (-90.0, -180.0), (90.04, 180.04), (-90.04, -180.04)]
    for v in (0.0, -0.0, 5e-324, -5e-324, 0.005, -0.005, 0.025, -0.025):
        for w in around(v) if v not in (0.0, -0.0) else [v]:
            out.append((w, w))
    out += [(-0.0, 0.0), (0.0, -0.0), (-0.01, -0.02), (-0.004, -0.024)]
    return out


def main() -> None:
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    repo = sys.argv[1]
    ref = sys.argv[2] if len(sys.argv) > 2 else "origin/main"
    sha = git(repo, "rev-parse", "--short", ref).decode().strip()
    api: dict = {}
    exec(compile(git(repo, "show", f"{ref}:app/collectors/grid.py"), "app/collectors/grid.py", "exec"), api)
    snap = api["snap_to_grid"]
    towns = json.loads(gzip.decompress(git(repo, "show", f"{ref}:app/data/towns.json.gz")))
    fields = towns["fields"]
    i_id, i_lat, i_lon = fields.index("id"), fields.index("lat"), fields.index("lon")

    def vector(label: str, lat: float, lon: float) -> list:
        row: list = [label, lat, lon]
        for step in STEPS:
            node = snap(lat, lon, step)
            # The API's own rounding of a node gives the node back: the test asks the same of the site.
            assert snap(*node, step) == node, (lat, lon, step, node)
            row += list(node)
        return row

    values = halves()
    groups = {
        "towns": [vector(t[i_id], float(t[i_lat]), float(t[i_lon])) for t in towns["towns"]],
        "places": [vector("San Sebastian (place search)", 43.3128, -1.975)],
        # A value within the latitudes on both coordinates; one past them on the longitude only.
        "halves": [vector("", v, v) if abs(v) <= 90 else vector("", v / 2, v) for v in values],
        "edges": [vector("", lat, lon) for lat, lon in edges()],
    }
    lines = [
        "{",
        f'"about":{json.dumps(f"Points and the nodes of the grids of {STEPS[0]} and {STEPS[1]} degree the API gives them (snap_to_grid of vigie-api app/collectors/grid.py at {sha}). Written by scripts/grid-nodes.py; a vector is [label, lat, lon, then lat and lon of the node of each grid]. Do not edit by hand.")},',
        f'"api":{json.dumps(sha)},',
        f'"steps":{json.dumps(list(STEPS))},',
        '"groups":{',
    ]
    for g, (name, rows) in enumerate(groups.items()):
        lines.append(f"{json.dumps(name)}:[")
        lines += [json.dumps(r, separators=(",", ":"), ensure_ascii=False) + ("," if i < len(rows) - 1 else "") for i, r in enumerate(rows)]
        lines.append("]" + ("," if g < len(groups) - 1 else ""))
    lines += ["}", "}"]
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(f"{OUT.name}: vigie-api {sha}, " + ", ".join(f"{k} {len(v)}" for k, v in groups.items()))


if __name__ == "__main__":
    main()
