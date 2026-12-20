# Vigie's base map

_[Lire cette page en français](basemap.fr.md)_

The site's maps draw OpenFreeMap's styles (Positron for the light theme, Dark for the dark one, repainted in night
blue: see [How the site reads it](#how-the-site-reads-it)). Their tiles come from two places:

- **zooms 0-5 for the whole world, 0-8 for metropolitan France and the overseas departments**: Vigie's own copy, served
  by the site's Caddy as static files (`/data/basemap/<date>/...`);
- **everything else**: OpenFreeMap, as before.

The copy holds OpenFreeMap's own tiles (OpenMapTiles schema), reduced to what the two styles draw at each zoom. The map
looks the same; the tiles are much lighter, because OpenFreeMap's low-zoom tiles carry the names of places in about 80
languages and features these styles never draw. What a tile keeps is described at the top of
[`scripts/build-basemap.mjs`](../scripts/build-basemap.mjs); the zooms and boxes are in
[`src/lib/basemap-coverage.json`](../src/lib/basemap-coverage.json).

The site reads its copy only when `VIGIE_BASEMAP` names a folder (`docs/configuration.md`); without it, the maps read
OpenFreeMap only, as before.

## What is served

For one planet of OpenFreeMap (a folder named by its date, e.g. `20261122`), at `https://<site>/data/basemap/<date>/`:

| Path                                    | What                                                                                                                                                                                          |
| --------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `<theme>/{z}/{x}/{y}.pbf`               | A tile of `light` or `dark`, one file each, sent gzipped (`Content-Encoding: gzip`). A tile not in the copy answers 404.                                                                      |
| `<theme>.pmtiles`                       | The same tiles in one file (PMTiles v3), read with range requests.                                                                                                                            |
| `sprites/ofm_f384/ofm{,@2x}.{json,png}` | OpenFreeMap's sprites, as they are.                                                                                                                                                           |
| `fonts/<fontstack>/<range>.pbf`         | The glyphs of the fonts the styles use, the ranges a map may ask for (not the CJK and Hangul ones, which MapLibre draws with the device's fonts); a missing one is sent to OpenFreeMap (302). |
| `preview/<theme>-<view>.webp`           | Still pictures of the world and of France, shown while MapLibre's code loads (`src/lib/basemapPreview.ts`).                                                                                   |
| `manifest.json`                         | What was built: the planet, the sizes and the tile counts by zoom.                                                                                                                            |

Every file is `Cache-Control: public, max-age=31536000, immutable` (a folder never changes: a new planet is a new folder)
and `Access-Control-Allow-Origin: *`. The site's service worker keeps them (`LOCAL_BASEMAP` in `src/lib/swRoutes.ts`).

## How the site reads it

The style the site serves (`/data/basemap/<theme>.json`) is OpenFreeMap's, with three changes when `VIGIE_BASEMAP` is set
(`withVigieBase` in `src/lib/server/basemap.ts`):

- `sources.openmaptiles.tiles` becomes one address of the protocol `vigie-base://`, which names the local folder and
  OpenFreeMap's tile address (`src/lib/basemapTiles.ts`). For each tile MapLibre asks for, the site reads its copy when
  the copy holds it (`heldTile`), else, or when the copy answers anything but 200, OpenFreeMap's. One source and one set
  of layers: the map, its labels and the towns read from its `place` layer work as before, at every zoom.
- `sprite` and `glyphs` point at the folder (full addresses: MapLibre wants them).

The dark style is also repainted, whether `VIGIE_BASEMAP` is set or not (`tuneDarkStyle` and its table
`DARK_LAYER_PAINT`, same file): the colours of its layers change, nothing else (same layers, same order, same filters
and widths). No surface is lighter than what keeps the colours drawn over the map (each step of the wind, the red of
warnings) at a contrast of 3 against it, so the built-up areas, the glaciers, the buildings and the airports have the
lightness of the land, and the buildings are told from it by their outline. The light style is served as OpenFreeMap
writes it. Whoever reads `/data/basemap/dark.json` draws the repainted style: the site, the Android app (which also
carries a copy of it, written by `android/tools/basemap_assets.py` and compared with the table by a test) and the Home
Assistant card. The colours of the land and of the water are written again where they are painted before the tiles
come, in `src/app.css` (`--map-land`, `--map-water`) and in the app (`SeaMap.LAND`, `SeaMap.WATER`): change them
together. `src/lib/server/basemapContrast.test.ts` holds the contrasts of the roads, of the names and of the colours
drawn over the map.

Each map page shows the preview picture that holds its first view (`previewFor`), placed and scaled as MapLibre will
draw that view, until MapLibre has drawn.

## Building a planet (once a month)

From a checkout with `npm ci` done, outside any folder whose name starts with a dot:

```
node scripts/build-basemap.mjs --out ../basemap-build --cache ../basemap-cache --mbtiles
node scripts/build-basemap-preview.mjs --dir ../basemap-build/<date>
```

The first downloads the current planet's tiles of the zooms above from OpenFreeMap (about 150 MB, kept in `--cache` for
a second run), reduces them with the styles OpenFreeMap serves that day, and writes `../basemap-build/<date>/` and, with
`--mbtiles`, `../basemap-build/mbtiles/vigie-base-<theme>-<date>.mbtiles`. It refuses a date already built. The second
draws the preview pictures with MapLibre in Chromium (Playwright's), from the built folder only.

Then, on the server (`deploy/vps/README.md`, "Vigie's base map"):

```
deploy/vps/deploy.sh basemap ../basemap-build/<date>
```

The tiles beyond zoom 8 are always OpenFreeMap's current planet (through the style), so the copy and them may come from
planets a few weeks apart; at these zooms the difference is not visible.

## Credits

Data © OpenStreetMap contributors (ODbL), OpenMapTiles schema (CC BY 4.0), Natural Earth (public domain), tiles, sprites
and Noto glyphs (OFL) made by OpenFreeMap. The map shows the style's attribution as before; the sources page says that
the site serves a copy.

## For other clients

The folder is public and read the same way by any client of the site's address. The style rewrite above is the whole
contract; a client that draws OpenFreeMap's styles itself can do the same:

- **Web (the Home Assistant card, MapLibre GL JS)**: either the same protocol as the site (copy `src/lib/basemapTiles.ts`
  and `src/lib/basemap-coverage.json`, `maplibregl.addProtocol('vigie-base', loadTile)`, and the three style changes
  above), or the archive with the `pmtiles` library (`new pmtiles.Protocol()`, a source
  `pmtiles://https://<site>/data/basemap/<date>/<theme>.pmtiles` up to `maxzoom` 8, and OpenFreeMap's source from zoom 9).
  The site's own style already carries the protocol address: a client that registers the protocol can read
  `https://<site>/data/basemap/<theme>.json` as it is.
- **Android (MapLibre Native)**: MapLibre Native asks nothing for a `vigie-base://` address (its log says "Unable to
  parse resourceUrl"), so the app of this repository rewrites the site's style as it reads it
  (`android/.../data/BaseTiles.kt`): the tiles become `https://<site>/data/basemap/<date>/<theme>/{z}/{x}/{y}.pbf?then=<OpenFreeMap>`,
  and an interceptor of MapLibre's HTTP client asks the site for a tile the copy holds and OpenFreeMap otherwise, or when
  the site does not answer 200. The copy's sprites and glyphs are answered from the app's own copy of OpenFreeMap's. The
  zooms and boxes are written again there, and a test compares them with `src/lib/basemap-coverage.json`: change both.
  The `.mbtiles` files that `--mbtiles` writes are another way (a source `mbtiles://<path>` up to zoom 8 next to
  OpenFreeMap's from zoom 9), not used by the app.
- **The date**: the current folder is the one the site's style names (`glyphs` in `/data/basemap/<theme>.json`); a
  client that keeps a date keeps working while the server keeps that folder (the three latest).
