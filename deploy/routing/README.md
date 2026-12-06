# Self-Hosted Routing Engines (BRouter & Valhalla)

Vigie Web routes French car and pedestrian itineraries through IGN Géoplateforme (`data.geopf.fr`) by default. To enable native cycling routes (with elevation-aware `fastbike` / `trekking` profiles) and worldwide car/foot/bike routing outside France, run BRouter and Valhalla locally behind `127.0.0.1` and point `vigie_web` at them.

> **Important**: `vigie_web` NEVER falls back `bike` routes onto IGN `car` (motorways) or `pedestrian` (footpaths). Without BRouter, Valhalla, or an explicit ephemeral `VIGIE_ORS_API_KEY`, cycling routes return `422 bike_routing_unavailable` and invite the user to import a GPX/KML/GeoJSON trace.

## 1. BRouter (Cycling & Mountain Hiking)

1. Copy `brouter.env.example` to `brouter.env` and adjust `JAVA_OPTS` (default `-Xmx2500m`).
2. Download the desired `.rd5` routing tiles (and optional SRTM elevation segments) into the `brouter_segments` volume from `https://brouter.de/brouter/segments4/`.
3. Start BRouter:

```sh
docker compose up -d brouter
```

4. Set in `vigie_web` environment:

```sh
VIGIE_BROUTER_URL=http://127.0.0.1:17777
```

## 2. Valhalla (Car, Bicycle & Pedestrian Europe / World)

1. Place an OSM `.osm.pbf` extract (for example Europe or France from Geofabrik) in a local directory or build `valhalla_tiles.tar` into the `valhalla_tiles` volume using `valhalla_build_tiles -c /custom_files/valhalla.json <extract>.osm.pbf`.
2. Start Valhalla:

```sh
docker compose up -d valhalla
```

3. Set in `vigie_web` environment:

```sh
VIGIE_VALHALLA_URL=http://127.0.0.1:8002
```

## 3. Ephemeral Preview Fallback (Optional)

If you cannot run BRouter or Valhalla yet, setting `VIGIE_ORS_API_KEY` enables ephemeral R1 `bike` previews via openrouteservice (`<= 35 req/min`, `<= 1,800 req/day`). Ephemeral routes are flagged `canSave = false` and cannot be persisted as recurring routes.
