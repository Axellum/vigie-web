// Builds src/lib/data/avalanche-regions.json from the outlines the API matches its avalanche bulletins with:
//   node scripts/build-avalanche-regions.mjs ../vigie_api/app/data/meteofrance-bra-massifs.geojson.gz \
//     ../vigie_api/app/data/eaws-euregio-regions.geojson.gz
// The site sends the API the node of the weather grid only; the API answers for every massif (Météo-France BRA) and micro-region
// (Euregio) the cell of the node touches, and the page keeps the one the place is in (ADR 0092 of the API, src/lib/avalancheRegions.ts).
// The page must find the same region as the API would for the place: the outlines are copied as they are, not simplified. Run it
// again when the API changes one of the two files.
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { gunzipSync } from 'node:zlib';

const [braPath, euregioPath] = process.argv.slice(2);
if (!braPath || !euregioPath)
	throw new Error(
		'usage: node scripts/build-avalanche-regions.mjs <bra massifs.geojson.gz> <euregio regions.geojson.gz>'
	);

const read = (path) => JSON.parse(gunzipSync(readFileSync(path)).toString('utf-8'));

/** The area of a ring in square degrees (shoelace), as the API's shapely measures it. */
function ringArea(ring) {
	let sum = 0;
	for (let i = 0, j = ring.length - 1; i < ring.length; j = i++)
		sum += ring[j][0] * ring[i][1] - ring[i][0] * ring[j][1];
	return Math.abs(sum) / 2;
}
const polygonArea = (rings) => ringArea(rings[0]) - rings.slice(1).reduce((s, r) => s + ringArea(r), 0);

function regions(collection, idOf, nameOf) {
	return collection.features.flatMap((f) => {
		const id = idOf(f.properties ?? {});
		const g = f.geometry;
		if (!id || !g) return [];
		const polygons =
			g.type === 'Polygon' ? [g.coordinates] : g.type === 'MultiPolygon' ? g.coordinates : null;
		if (!polygons) throw new Error(`${id}: ${g.type} is not an area`);
		const area = polygons.reduce((s, rings) => s + polygonArea(rings), 0);
		return [{ id, name: nameOf(f.properties ?? {}, id), area: Number(area.toPrecision(9)), polygons }];
	});
}

// The same identifiers and names as the API's answers (`region_id`, `region_name`): `FR-BRA-<code>` and the massif's name for the
// BRA (app/collectors/meteofrance_bra.py), the EAWS identifier and its English name, else its name, for the Euregio
// (app/collectors/avalanches.py).
const bra = regions(
	read(braPath),
	(p) => (Number.isInteger(p.code) ? `FR-BRA-${p.code}` : null),
	(p) => (typeof p.name === 'string' && p.name.trim() ? p.name.trim() : null)
);
const euregio = regions(
	read(euregioPath),
	(p) => (p.id ? String(p.id) : null),
	(p, id) => p.name_en || p.name || id
);

const out = join('src', 'lib', 'data', 'avalanche-regions.json');
writeFileSync(out, JSON.stringify({ euregio, bra }));
console.log(`${out}: ${euregio.length} Euregio micro-regions, ${bra.length} BRA massifs`);
