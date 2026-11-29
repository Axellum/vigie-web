// Builds data/places.tsv.gz, the places the "near me" page can search by name, from three GeoNames files
// (https://download.geonames.org/export/dump/, CC BY 4.0; alternateNamesV2.txt is in alternateNamesV2.zip):
//   node scripts/build-places.mjs <cities500.txt> <admin1CodesASCII.txt> <alternateNamesV2.txt>
// One line per place: name, other names (|), country, region, latitude, longitude, population, French name (empty when it is
// the name itself), French name of the region (empty when it is the region's name itself).
import { createReadStream, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { createInterface } from 'node:readline';
import { gzipSync } from 'node:zlib';

const [citiesPath, admin1Path, alternatesPath] = process.argv.slice(2);
if (!citiesPath || !admin1Path || !alternatesPath) {
	throw new Error(
		'usage: node scripts/build-places.mjs <cities500.txt> <admin1CodesASCII.txt> <alternateNamesV2.txt>'
	);
}
// Other names (another language's name of a city: Londres, Genève, Köln) only for places this large: they
// are what people search in another language, and they would multiply the size for every village.
const ALT_NAMES_FROM_POPULATION = 100_000;
// A French name only for places this large: GeoNames' French names of smaller places are often another place's (« Goélette »
// for Goleta, « Baie de Hilo » for Hilo), while the large ones are the names French speakers use (Genève, Gand, Le Pirée).
const FRENCH_NAMES_FROM_POPULATION = 50_000;
// The name of a district or a county rather than of the town (« Arrondissement de Hambourg-Nord »).
const ADMINISTRATIVE = /^(arrondissement|borough|comté|canton|district|township|thanh pho)\b/iu;
// A name in the Latin script that starts with a capital: leaves out the airport codes (GVA) and the
// lowercase transliterations.
const LATIN = /^\p{Lu}[\p{Script=Latin}\p{M}\s'’.\-()]+$/u;
const CODE = /^[\p{Lu}\d]+$/u;
const fold = (s) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
const clean = (s) => s.replace(/[\t\n|]/g, ' ').trim();

// The kind of a region before its name, left out of its French name (« Canton de Genève », « Préfecture de Tokyo »).
const REGION_KIND =
	/^(république et canton|préfecture|municipalité|canton|ville-état|communauté|état libre|état|province|région|comté|district|gouvernorat|oblast|département|voïvodie|territoire|wilaya|émirat|kraï|république|land|paroisse) (de la |de l'|de l’|du |des |de |d'|d’)/iu;

const regions = new Map();
// The GeoNames id of each region, to find its French name.
const regionIds = new Map();
for (const line of readFileSync(admin1Path, 'utf-8').split('\n')) {
	const [code, name, , id] = line.split('\t');
	if (code && name) regions.set(code, clean(name));
	if (code && id) regionIds.set(id.trim(), code);
}

const cities = readFileSync(citiesPath, 'utf-8')
	.split('\n')
	.map((line) => line.split('\t'))
	.filter((f) => f.length >= 15);

// The French name of each place (« Genève » for Geneva, « Londres » for London): GeoNames' name in French, the preferred one
// first, then a full one before a short one; never a colloquial or a historic one, nor one used only for a time.
const ids = new Set(cities.map((f) => f[0]));
// The French name of each region too (« Genève », « Bretagne », « Californie »): the short one first (« Genève » rather than
// « Canton de Genève »), then the preferred one, its kind left out.
const french = new Map();
const frenchRegions = new Map();
const lines = createInterface({ input: createReadStream(alternatesPath, 'utf-8'), crlfDelay: Infinity });
for await (const line of lines) {
	const a = line.split('\t');
	if (a[2] !== 'fr') continue;
	const [, id, , altName, preferred, short, colloquial, historic, from, to] = a;
	const city = ids.has(id);
	if (!city && !regionIds.has(id)) continue;
	if (colloquial === '1' || historic === '1' || from || to) continue;
	let n = clean(altName ?? '');
	if (city) {
		if (!LATIN.test(n) || ADMINISTRATIVE.test(n)) continue;
		const rank = (preferred === '1' ? 2 : 0) + (short === '1' ? 0 : 1);
		const kept = french.get(id);
		if (!kept || rank > kept.rank) french.set(id, { name: n, rank });
		continue;
	}
	const kind = REGION_KIND.exec(n);
	if (kind && n.length > kind[0].length) n = n[kind[0].length].toUpperCase() + n.slice(kind[0].length + 1);
	if (!LATIN.test(n)) continue;
	const rank = (short === '1' ? 2 : 0) + (preferred === '1' ? 1 : 0);
	const code = regionIds.get(id);
	const kept = frenchRegions.get(code);
	if (!kept || rank > kept.rank) frenchRegions.set(code, { name: n, rank });
}

const out = [];
let alternates = 0;
let frenchNames = 0;
let frenchRegionPlaces = 0;
for (const f of cities) {
	const [id, name, ascii, altnames, lat, lon, , , cc, , admin1, , , , population] = f;
	const pop = Number(population) || 0;
	const others = new Set();
	const own = new Set([fold(name), fold(ascii)]);
	if (fold(ascii) !== fold(name)) others.add(clean(ascii));
	if (pop >= ALT_NAMES_FROM_POPULATION) {
		for (const alt of altnames.split(',')) {
			const a = clean(alt);
			if (a.length < 3 || a.length > 40 || !LATIN.test(a) || CODE.test(a)) continue;
			const key = fold(a);
			if (own.has(key)) continue;
			own.add(key);
			others.add(a);
		}
	}
	// The French name is searched too (« Malines » for Mechelen).
	const fr = Number(population) >= FRENCH_NAMES_FROM_POPULATION ? french.get(id)?.name : undefined;
	const nameFr = fr && fold(fr) !== fold(name) ? fr : '';
	if (nameFr) {
		frenchNames += 1;
		if (!own.has(fold(nameFr))) {
			own.add(fold(nameFr));
			others.add(nameFr);
		}
	}
	alternates += others.size;
	const region = regions.get(`${cc}.${admin1}`) ?? '';
	const regionFrName = frenchRegions.get(`${cc}.${admin1}`)?.name;
	// « Région Provence-Alpes-Côte d'Azur » is the region's own name.
	const same = (n) => fold(n.replace(/^(région|province|état) /iu, '')) === fold(region);
	const regionFr = region && regionFrName && !same(regionFrName) ? regionFrName : '';
	if (regionFr) frenchRegionPlaces += 1;
	out.push(
		[
			clean(name),
			[...others].join('|'),
			cc,
			region,
			Number(lat).toFixed(4),
			Number(lon).toFixed(4),
			pop,
			nameFr,
			regionFr
		].join('\t')
	);
}
const target = join(import.meta.dirname, '..', 'data', 'places.tsv.gz');
const body = gzipSync(out.join('\n') + '\n', { level: 9 });
writeFileSync(target, body);
console.log(
	`${out.length} places, ${alternates} other names, ${frenchNames} French names, ` +
		`${frenchRegions.size} French names of regions (${frenchRegionPlaces} places), ${body.length} bytes -> ${target}`
);
