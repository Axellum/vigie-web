"""Copies the sea map's base maps into the app, so that the map shows at once, and without network, from the first launch.

    python tools/basemap_assets.py [--site https://vigie.auxfilsdesidees.fr]

Writes under `app/src/main/assets/map/`:

- `styles/dark.json`: the site's dark style (`/data/basemap/dark.json`), as the site serves it;
- `styles/plan-ign.json`: the IGN's plan (`SeaMap.PLAN_IGN_STYLE` of the app), as the IGN serves it;
- `files/<host>/<path>`: what those styles ask first, at the address they name it by: their sprites (1x and 2x), the
  TileJSON of a source named by `url`, and the glyphs of their fonts for the ranges of French text (Latin, Latin
  Extended-A, General Punctuation). Other ranges, and the tiles, still come from the network;
- `files.txt`: the list of those files, read by the app (`data/BundledMap.kt`), which answers MapLibre's requests for
  them from the app instead of the network.

The app reads both styles again from the network and keeps the last one on the phone: running this again only freshens
what a new install shows first. Standard library only; it reads the network, the app's tests never do.
"""

from __future__ import annotations

import argparse
import json
import shutil
import sys
import urllib.parse
import urllib.request
from pathlib import Path

PLAN_IGN = "https://data.geopf.fr/annexes/ressources/vectorTiles/styles/PLAN.IGN/standard.json"
# Latin (French letters), Latin Extended-A (œ, Œ), General Punctuation (’, –, …).
RANGES = ("0-255", "256-511", "8192-8447")
AGENT = "vigie-android-assets (+https://github.com/Axellum/vigie-web)"
ROOT = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets" / "map"


def get(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": AGENT, "Accept-Encoding": "identity"})
    with urllib.request.urlopen(request, timeout=60) as answer:
        if answer.status != 200:
            raise RuntimeError(f"{url}: HTTP {answer.status}")
        return answer.read()


def fontstacks(style: dict) -> set[str]:
    """Every font list a symbol layer may ask, as MapLibre names it in a glyph address (the names joined by a comma)."""
    found: set[str] = set()

    def walk(value):
        if isinstance(value, list):
            if value and all(isinstance(v, str) for v in value) and not any(v in ("step", "literal", "zoom", "get") for v in value):
                found.add(",".join(value))
            else:
                for v in value:
                    walk(v)
        elif isinstance(value, dict):
            for v in value.values():
                walk(v)

    for layer in style.get("layers", []):
        font = layer.get("layout", {}).get("text-font")
        if font is not None:
            walk(font)
    return found


def relative(url: str) -> str:
    """`https://host/a%20b/c.pbf` -> `host/a b/c.pbf`, the file's place under `files/` (and the app's key for it)."""
    parts = urllib.parse.urlsplit(url)
    if parts.scheme != "https" or parts.query or parts.fragment:
        raise ValueError(f"not kept in the app: {url}")
    return parts.netloc + urllib.parse.unquote(parts.path)


def addresses(style: dict) -> list[str]:
    urls: list[str] = []
    sprite = style.get("sprite")
    if isinstance(sprite, str):
        for suffix in (".json", ".png", "@2x.json", "@2x.png"):
            urls.append(sprite + suffix)
    glyphs = style.get("glyphs")
    if isinstance(glyphs, str):
        for stack in sorted(fontstacks(style)):
            for r in RANGES:
                urls.append(glyphs.replace("{fontstack}", urllib.parse.quote(stack)).replace("{range}", r))
    for source in style.get("sources", {}).values():
        if isinstance(source.get("url"), str) and source["url"].startswith("https://"):
            urls.append(source["url"])
    return urls


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--site", default="https://vigie.auxfilsdesidees.fr")
    args = parser.parse_args()

    styles = {"dark": args.site.rstrip("/") + "/data/basemap/dark.json", "plan-ign": PLAN_IGN}
    if ROOT.exists():
        shutil.rmtree(ROOT)
    (ROOT / "styles").mkdir(parents=True)
    kept: list[str] = []
    total = 0
    for name, url in styles.items():
        raw = get(url)
        style = json.loads(raw)
        if not isinstance(style.get("layers"), list):
            raise RuntimeError(f"{url} is not a style")
        (ROOT / "styles" / f"{name}.json").write_bytes(raw)
        total += len(raw)
        for address in addresses(style):
            key = relative(address)
            if key in kept:
                continue
            body = get(address)
            target = ROOT / "files" / key
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(body)
            kept.append(key)
            total += len(body)
            print(f"{len(body):>8}  {key}")
    (ROOT / "files.txt").write_text("".join(f"{k}\n" for k in sorted(kept)), encoding="utf-8", newline="\n")
    print(f"{total} bytes in {len(kept) + len(styles)} files under {ROOT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
