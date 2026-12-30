// A stand-in for the Vigie API in the end-to-end tests: it replays the answers recorded by
// scripts/record-fixtures.mjs. A country that was not recorded answers 503, like a source that is down.
// `added` in the index lists answers whose features are added to those of a path (the storms and tsunamis,
// which were not active when the rest was recorded). The aurora answers are a forecast for the next hours: they are
// replayed moved by whole days to look recorded today, so the pages that keep only what is current still show them.
import { createServer } from 'node:http';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const dir = join(import.meta.dirname, 'fixtures');
const port = Number(process.env.MOCK_API_PORT || 18181);
const {
	paths: index,
	added = {},
	recorded = {}
} = JSON.parse(readFileSync(join(dir, 'index.json'), 'utf-8'));
const read = (file) => JSON.parse(readFileSync(join(dir, file), 'utf-8'));
/** A recorded avalanche answer with its bulletins in force for 20 hours more, as the API serves them: it leaves out those that are over. */
const bulletinsInForce = (body) => {
	const at = (h) => new Date(Date.now() + h * 3600_000).toISOString();
	for (const answer of [body, ...(body.cell_regions ?? [])])
		for (const b of answer.bulletins ?? []) Object.assign(b, { valid_from: at(-4), valid_until: at(20) });
	return body;
};
// Toulouse, where VigiEau answered for some water types and not for groundwater (drought-toulouse.json).
// Limoges, where VigiEau could not be read at all: the point says so without naming a water type, /v1/drought answers 503.
const nearLimoges = (lat, lon) => Math.abs(lat - 45.83) < 0.1 && Math.abs(lon - 1.26) < 0.1;
const nearToulouse = (lat, lon) => Math.abs(lat - 43.6) < 0.3 && Math.abs(lon - 1.44) < 0.3;
// The nodes of the cells of Briançon (in the Queyras, its node in the Thabor) and of Halluin (its node in Belgium for the borders):
// asked with `cell`, the API answers for the regions of the cell and the French part of it (vigie-api ADR 0092).
const atNode = (lat, lon, nodeLat, nodeLon) =>
	Math.abs(lat - nodeLat) < 0.01 && Math.abs(lon - nodeLon) < 0.01;
const brianconNode = (lat, lon) => atNode(lat, lon, 44.9, 6.65);
const halluinNode = (lat, lon) => atNode(lat, lon, 50.8, 3.1);

// The cells of the weather grid of the towns that the base map names at the views of the tests (fixtures/towns-now-cells.json, the
// first the most important), then the eight around each (a town a node off the recorded one is held too). The snapshot of the
// towns (`/v1/towns/weather`) has a row for each; `/v1/points` gives such a cell the same temperature, rain and wind, so that a
// pill looks the same whichever of the two it is drawn from. The index of a cell in the list decides them: a cell is a little
// warmer or colder than the next, every tenth has rain within 3 hours and the one after a strong wind.
const townsNowCells = (() => {
	const round = (v) => Math.round(v * 1e4) / 1e4;
	const recorded = read('towns-now-cells.json');
	const cells = [...recorded];
	const held = new Set(cells.map(([lat, lon]) => `${lat},${lon}`));
	for (const [lat, lon] of recorded)
		for (const [dLat, dLon] of [-1, 0, 1].flatMap((a) => [-1, 0, 1].map((b) => [a, b]))) {
			const cell = [round(lat + dLat * 0.05), round(lon + dLon * 0.05)];
			if (held.has(cell.join(','))) continue;
			held.add(cell.join(','));
			cells.push(cell);
		}
	return { cells, index: new Map(cells.map(([lat, lon], i) => [`${lat},${lon}`, i])) };
})();
// The beaches and the ski areas of the list of the towns (`kind` and `place_id`, ADR 0095 of vigie-api), after the towns as the API
// puts them: the real ones of three boxes, the Mont-Blanc, Hossegor to Biarritz and Nice (fixtures/town-places.json, index.json says
// when they were read). Their size is that of the recorded catalogue of the ski areas (fixtures/ski-snow-summary.json), which holds
// seven of the valley of Chamonix, Les Grands Montets among them: the others of the box have none, and come after them.
const townPlaceRows = read('town-places.json').places;
const townPlaces = townPlaceRows.map(([lat, lon, kind, placeId]) => [lat, lon, kind, placeId]);
const townPlaceNames = new Map(townPlaceRows.map(([, , , placeId, name]) => [placeId, name]));
/** The node of the weather grid a position is in, as the site finds it (`snapToGrid` of src/lib/near.ts). */
const gridNode = (v) => {
	const x = v / 0.05;
	const floor = Math.floor(x);
	const rest = x - floor;
	const n = rest !== 0.5 ? (rest < 0.5 ? floor : floor + 1) : floor % 2 === 0 ? floor : floor + 1;
	return Math.round(n * 0.05 * 1e4) / 1e4 + 0;
};
// The weather of a place is that of its cell, the same in the snapshot and from `/v1/points`: the index of the cell's reading is
// that of the town's cell when it is one of `townsNowCells`, else that of the first place of the cell, after the towns.
const placeCells = new Map();
for (const [j, [lat, lon]] of townPlaces.entries()) {
	const key = `${gridNode(lat)},${gridNode(lon)}`;
	if (!placeCells.has(key))
		placeCells.set(key, townsNowCells.index.get(key) ?? townsNowCells.cells.length + j);
}
/** The ports of `$lib/tidePorts`, by their longitude: hours from the present hour to the next high water, and the range (m). */
const PORTS_TIDE = {
	'-1.55': [2.6, 3],
	'-1.2': [2.9, 4.2],
	'-2.2': [2.9, 4.1],
	'-4.5': [3, 4.7],
	'-2.05': [5.2, 8],
	'-1.6': [7, 4.1],
	0.1: [9.4, 5.6],
	1.6: [10.3, 6.3],
	2.35: [11.1, 4.5],
	5.35: [4, 0.2]
};
const TIDE_S = 12.42 * 3600;
/** What the API answers of a port's tide: hourly heights, high and low waters, the coefficients at Brest, Saint-Malo's gauge. */
function portTide(params) {
	const hour = Math.floor(Date.now() / 3_600_000) * 3600;
	const start = params.has('start') ? Date.parse(params.get('start')) / 1000 : hour;
	const end = start + Number(params.get('days')) * 86_400;
	const [wait, range] = PORTS_TIDE[params.get('lon')];
	const high = hour + wait * 3600;
	const extremes = [];
	for (let i = Math.ceil((2 * (start - high)) / TIDE_S); high + (i * TIDE_S) / 2 <= end; i++) {
		const kind = i % 2 ? 'low' : 'high';
		const time_utc = Math.round(high + (i * TIDE_S) / 2);
		extremes.push({ time_utc, kind, height_m: (i % 2 ? -range : range) / 2, range_m: range });
	}
	const heights = [];
	for (let t = start; t <= end; t += 3600)
		heights.push({ time_utc: t, height_m: (range / 2) * Math.cos((2 * Math.PI * (t - high)) / TIDE_S) });
	const gauge = params.get('correct') === 'true' && params.get('lon') === '-2.05';
	return {
		model: 'EOT20',
		heights,
		extremes,
		coefficients_estimated: extremes
			.filter((e) => e.kind === 'high')
			.map((e) => ({
				brest_high_water_utc: e.time_utc,
				// Spring and neap tides, over the 14.77 days from one to the next.
				value: Math.round(70 + 30 * Math.cos((2 * Math.PI * (e.time_utc - hour)) / (14.77 * 86_400)))
			})),
		correction: gauge
			? {
					applied: true,
					station: { name: 'Saint-Malo' },
					measured_utc: hour,
					anomaly_m: 0.25,
					attribution: 'Observations of REFMAR, SHOM'
				}
			: { applied: false },
		attribution: 'Tides: EOT20 (DGFI-TUM, CC BY 4.0).'
	};
}
/** The credit of the list of the towns, as the API words it (src/lib/server/apiCredits.json). */
const apiCredits = JSON.parse(
	readFileSync(new URL('../src/lib/server/apiCredits.json', import.meta.url), 'utf-8')
);
const townsListCredit = apiCredits.find((c) => c.key === 'towns_list').text;
const today = new Set([
	'sky-aurora.json',
	'sky-aurora-oval.json',
	// The television screen shows the hour it is looked at: these answers of a spot are moved by whole days too.
	'tv-surf-hossegor.json',
	'tv-activities-hossegor.json',
	'tv-tides-hossegor.json'
]);

// The recorded tide of a position: the one of the window asked for (`start`, `days`) where it was recorded, else the only one. A
// place of a public list is asked at its own position; its tide was recorded at the nearest node of 0.05 degree.
function tideKey(q) {
	const node = (name) => Math.round(Number(q.get(name)) * 20) / 20;
	const at = `?lat=${node('lat')}&lon=${node('lon')}`;
	const from = `${at}&start=${q.get('start')}&days=${q.get('days')}`;
	return index[`/v1/tides${from}`] ? from : at;
}

// Moves every `*_utc` time of an answer by `shift` seconds, the lists of times (`step_end_utc`) too.
function moved(value, shift) {
	if (Array.isArray(value)) return value.map((v) => moved(v, shift));
	if (!value || typeof value !== 'object') return value;
	const time = (v) => typeof v === 'number' || (Array.isArray(v) && v.every((x) => typeof x === 'number'));
	return Object.fromEntries(
		Object.entries(value).map(([k, v]) => [
			k,
			k.endsWith('_utc') && time(v)
				? Array.isArray(v)
					? v.map((x) => x + shift)
					: v + shift
				: moved(v, shift)
		])
	);
}

// The catalogue of the coast is asked in many ways (a kind, words, a position, a page): the mock answers by the kinds, the words and
// whether a position is given, never by the position or the page. `/v1/sea/places?type=dive` for the dive sites, `?near&type=a+b` for
// the places around a position of those kinds, `?` for no filter.
function placesKey(url) {
	const types = url.searchParams.getAll('type').sort().join('+');
	const q = url.searchParams.get('q');
	const parts = [
		types && `type=${types}`,
		url.searchParams.has('near_lat') && 'near',
		q && `q=${q.toLowerCase()}`
	].filter(Boolean);
	// `near` first, as the index spells it.
	parts.sort((a, b) => (a === 'near' ? -1 : b === 'near' ? 1 : 0));
	return `/v1/sea/places?${parts.join('&')}`;
}

// The radar's tiles: one recorded tile for every tile of an image of the list. An image the list does not name is a 404, as the API's.
const radarEpochs = new Set(
	JSON.parse(readFileSync(join(dir, 'radar-france.json'), 'utf-8')).frames.map((f) => String(f.epoch))
);
const nowcastRun = JSON.parse(readFileSync(join(dir, 'radar-france-nowcast.json'), 'utf-8')).run_utc;
const nowcastEpochs = new Set(
	JSON.parse(readFileSync(join(dir, 'radar-france-nowcast.json'), 'utf-8')).frames.map((f) => String(f.epoch))
);
const observedRainMeta = JSON.parse(readFileSync(join(dir, 'rain-observed.json'), 'utf-8'));
const observedRainStamps = new Set(observedRainMeta.frames.map((f) => String(f.stamp)));

// The overseas areas of the radar (the API's ADR 0037) were not recorded (not deployed yet): their list is the France one with the box
// and the tile address of the area, and their tiles are the same recorded tile.
const radarOverseas = {
	antilles: [-66, 10.59, -57, 21],
	reunion: [51, -25.02, 62.02, -16],
	'new-caledonia': [159.7, -27.27, 171.58, -16.2]
};
// The radars of other services (the API's ADR 0068), not recorded either (not deployed yet): the same list, with their source, box,
// step and credit as the API gives them, their credits from its table (Europe's credits Météo-France too since its ADR 0088: the
// mosaic joins both).
const apiCredit = (key) => apiCredits.find((c) => c.key === key).text;
const radarWorld = {
	europe: {
		bounds: [-39.54, 31.74, 57.82, 73.93],
		interval_minutes: 5,
		attribution: `${apiCredit('eumetnet_opera_radar')} | ${apiCredit('meteofrance_radar')}`
	},
	'north-america': {
		bounds: [-170.33, 16.91, -49.99, 67.2],
		interval_minutes: 6,
		attribution: apiCredit('eccc_radar'),
		// The images computed between the measured ones (the API's ADR 0111), not deployed when this was written: here only, so that the
		// other areas stand for an API without them.
		computed: {
			step_seconds: 60,
			max_gap_seconds: 900,
			tile_url_template: '/v1/radar/north-america/computed/{start}/{end}/{epoch}/{z}/{x}/{y}.png',
			note: 'Computed, not measured'
		}
	}
};

const answer = (req, res) => {
	const url = new URL(req.url, 'http://mock');
	// The completion service of the IGN's Géoplateforme, asked by the site's server for the place search: the answers
	// recorded for « Tignes » and « Hossegor », none for any other text.
	if (url.pathname === '/geocodage/completion') {
		const text = (url.searchParams.get('text') ?? '').toLowerCase();
		const body = ['tignes', 'hossegor'].includes(text)
			? read(`ign-completion-${text}.json`)
			: { status: 'OK', results: [] };
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify(body));
		return;
	}
	if (url.pathname === '/ign/itineraire') {
		const parseCoord = (raw) => {
			const [lon, lat] = (raw ?? '').split(',').map(Number);
			return Number.isFinite(lon) && Number.isFinite(lat) ? [lon, lat] : null;
		};
		const start = parseCoord(url.searchParams.get('start'));
		const end = parseCoord(url.searchParams.get('end'));
		const mids = (url.searchParams.get('intermediates') ?? '').split('|').map(parseCoord).filter(Boolean);
		if (!start || !end) {
			res.writeHead(400, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ error: 'bad_coords' }));
			return;
		}
		const pts = [start, ...mids, end];
		const coordinates = [];
		for (let i = 0; i < pts.length - 1; i++) {
			const [x0, y0] = pts[i];
			const [x1, y1] = pts[i + 1];
			if (i === 0) coordinates.push([x0, y0]);
			coordinates.push([(x0 + x1) / 2, (y0 + y1) / 2], [x1, y1]);
		}
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify({
				geometry: { type: 'LineString', coordinates },
				distance: 18500,
				duration: 1200
			})
		);
		return;
	}
	if (url.pathname === '/ign/alti') {
		const chunks = [];
		req.on('data', (c) => chunks.push(c));
		req.on('end', () => {
			let body = {};
			try {
				body = JSON.parse(Buffer.concat(chunks).toString('utf8'));
			} catch {
				body = {};
			}
			const count = String(body.lon ?? '')
				.split('|')
				.filter(Boolean).length;
			res.writeHead(200, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ elevations: Array.from({ length: count }, (_, i) => 120 + i * 25) }));
		});
		return;
	}
	if (url.pathname === '/ign/geocode') {
		const q = (url.searchParams.get('q') ?? '').trim();
		const features = q
			? [
					{
						geometry: { type: 'Point', coordinates: [2.3522, 48.8566] },
						properties: { label: `${q}, Paris`, name: q, type: 'housenumber' }
					}
				]
			: [];
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify({ features }));
		return;
	}
	// The lightning of the last hour (e2e/lightning.spec.ts): three flashes near Vichy, seen by an image 4 minutes old.
	if (url.pathname === '/v1/lightning/recent') {
		const now = Math.floor(Date.now() / 1000);
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify({
				status: 'ok',
				reason: null,
				server_utc: now,
				image_utc: now - 240,
				delay_s: 240,
				window_s: 3600,
				area: { south: 40, west: -8, north: 53, east: 12 },
				shift_km: { south: 8.9, west: 3.1 },
				columns: ['lon', 'lat', 'age_min', 'radius_km'],
				flashes: [
					[3.4, 46.1, 4.2, 6],
					[3.2, 46.15, 16, 7],
					[2.9, 46.1, 45, 6]
				],
				derived: ['status', 'reason', 'delay_s', 'flashes'],
				attribution:
					'Source: Deutscher Wetterdienst (https://www.dwd.de/copyright, CC BY 4.0). Contains modified EUMETSAT Meteosat product 2026 (Lightning Imager, CC BY 4.0). The time and the place of each flash are worked out by Vigie'
			})
		);
		return;
	}
	if (url.pathname === '/v1/radar/france/nowcast') {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(readFileSync(join(dir, 'radar-france-nowcast.json')));
		return;
	}
	const ncTile = /^\/v1\/radar\/france\/nowcast\/tiles\/(\d+)\/(\d+)\/\d+\/\d+\.png$/.exec(url.pathname);
	if (ncTile) {
		const z = Number(ncTile[2]);
		if (!nowcastEpochs.has(ncTile[1]) || z < 3 || z > 10) {
			res.writeHead(404, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'unknown nowcast tile' }));
			return;
		}
		// As the API: immutable only when asked with the run that drew the tile (the fixture's run).
		const ofTheRun = url.searchParams.get('run') === String(nowcastRun);
		res.writeHead(200, {
			'content-type': 'image/png',
			'cache-control': ofTheRun ? 'public, max-age=3600, immutable' : 'public, max-age=60'
		});
		res.end(readFileSync(join(dir, 'radar-tile.png')));
		return;
	}
	if (url.pathname === '/v1/rain/observed') {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(readFileSync(join(dir, 'rain-observed.json')));
		return;
	}
	const obsTile = /^\/v1\/rain\/observed\/tiles\/(\d{12})\/(\d+)\/(\d+)\/(\d+)\.png$/.exec(url.pathname);
	if (obsTile) {
		const z = Number(obsTile[2]);
		const x = Number(obsTile[3]);
		const y = Number(obsTile[4]);
		const maxCoord = 2 ** z;
		if (
			!observedRainStamps.has(obsTile[1]) ||
			z < observedRainMeta.min_zoom ||
			z > observedRainMeta.max_zoom ||
			x >= maxCoord ||
			y >= maxCoord
		) {
			res.writeHead(404, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'unknown observed rain tile' }));
			return;
		}
		res.writeHead(200, { 'content-type': 'image/png' });
		res.end(readFileSync(join(dir, 'rain-observed-tile.png')));
		return;
	}
	if (url.pathname === '/v1/cloud/field') {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(readFileSync(join(dir, 'cloud-field.json')));
		return;
	}
	if (url.pathname.startsWith('/v1/cloud/field/')) {
		const frame = read('cloud-field.json')
			.levels.flatMap((l) => l.frames)
			.find((f) => f.url === url.pathname);
		if (!frame) {
			res.writeHead(404, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'unknown cloud field image' }));
			return;
		}
		res.writeHead(200, { 'content-type': 'image/png' });
		res.end(readFileSync(join(dir, `cloud-field-${frame.stamp}.png`)));
		return;
	}
	if (url.pathname === '/v1/rain/field') {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(readFileSync(join(dir, 'rain-field.json')));
		return;
	}
	// The ports of the map of the tides, the only ones the site asks by the hour: a tide worked out from the present hour, so that a
	// port is always at the same point of its tide whenever the tests run.
	if (url.pathname === '/v1/tides' && url.searchParams.get('interval_minutes') === '60') {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify(portTide(url.searchParams)));
		return;
	}
	if (url.pathname === '/v1/tides/field') {
		const refUtc = Math.floor(Date.now() / 3_600_000) * 3600;
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify({
				generated_utc: refUtc,
				model: 'EOT20',
				version: 'deadbeef0001',
				format: 'vtid-1',
				grid_url: '/v1/tides/field/grid?v=deadbeef0001',
				native_step_deg: 0.25,
				lat_bounds: [-66, 66],
				constituents: ['m2', 's2', 'n2', 'k2', 'k1', 'o1', 'p1', 'q1'],
				reference_utc: refUtc,
				omega_rad_s: [
					0.0001405189, 0.0001454441, 0.0001378797, 0.0001458423, 0.0000729212, 0.0000675977, 0.0000725229,
					0.0000649585
				],
				phase_rad: [1.8, 2.5, 1.1, 2.1, 0.4, 0.9, 0.2, 1.4],
				factor: [1, 1, 1, 1, 1, 1, 1, 1],
				valid_window_days: 7,
				scale_m: 5,
				limits: 'Mock open-ocean EOT20 grid for end-to-end tests.',
				disclaimer: 'Not for navigation.',
				attribution: 'Tides: EOT20 (DGFI-TUM, CC BY 4.0).'
			})
		);
		return;
	}
	if (url.pathname === '/v1/tides/field/grid') {
		const w = 12;
		const h = 8;
		const c = 8;
		const cells = w * h;
		const pad = cells % 2;
		const constOffset = 32 + cells + pad;
		const buf = Buffer.alloc(constOffset + c * 2 * cells * 2);
		buf.write('VTID', 0, 'ascii');
		buf.writeUInt16LE(1, 4);
		buf.writeUInt16LE(c, 6);
		buf.writeUInt16LE(w, 8);
		buf.writeUInt16LE(h, 10);
		buf.writeFloatLE(-6, 12);
		buf.writeFloatLE(47, 16);
		buf.writeFloatLE(3, 20);
		buf.writeFloatLE(52, 24);
		buf.writeFloatLE(0.005, 28);
		for (let r = 0; r < h; r++) {
			for (let col = 0; col < w; col++) {
				const i = r * w + col;
				buf[32 + i] = r === 0 || r === h - 1 ? 2 : 1;
				// Simple propagating M2 wave west -> east
				const phase = (col / (w - 1)) * 2.2;
				buf.writeInt16LE(Math.round(500 * Math.cos(phase)), constOffset + i * 2);
				buf.writeInt16LE(Math.round(-500 * Math.sin(phase)), constOffset + (cells + i) * 2);
			}
		}
		res.writeHead(200, { 'content-type': 'application/octet-stream' });
		res.end(buf);
		return;
	}
	if (url.pathname.startsWith('/v1/rain/field/')) {
		const field = read('rain-field.json');
		// The quarters of the AROME-PI nowcast (ADR 0062 of the API) are drawn with the recorded image of AROME.
		const nowcast = field.nowcast?.frames.some((f) => f.url === url.pathname) ? { id: 'france' } : null;
		const level = nowcast ?? field.levels.find((l) => l.frames.some((f) => f.url === url.pathname));
		if (!level) {
			res.writeHead(404, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'unknown rain field image' }));
			return;
		}
		res.writeHead(200, { 'content-type': 'image/png' });
		res.end(readFileSync(join(dir, `rain-field-${level.id}.png`)));
		return;
	}
	const world = /^\/v1\/radar\/(europe|north-america)$/.exec(url.pathname)?.[1];
	if (world) {
		const list = read('radar-france.json');
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify({
				...list,
				area: world,
				...radarWorld[world],
				tile_url_template: `/v1/radar/${world}/tiles/{epoch}/{z}/{x}/{y}.png`
			})
		);
		return;
	}
	const area = /^\/v1\/radar\/(antilles|reunion|new-caledonia)$/.exec(url.pathname)?.[1];
	if (area) {
		const list = read('radar-france.json');
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify({
				...list,
				area,
				bounds: radarOverseas[area],
				tile_url_template: `/v1/radar/${area}/tiles/{epoch}/{z}/{x}/{y}.png`
			})
		);
		return;
	}
	const tile =
		/^\/v1\/radar\/(?:france|antilles|reunion|new-caledonia|europe|north-america)\/tiles\/(\d+)\/\d+\/\d+\/\d+\.png$/.exec(
			url.pathname
		);
	if (tile) {
		if (!radarEpochs.has(tile[1])) {
			res.writeHead(404, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'unknown image' }));
			return;
		}
		res.writeHead(200, { 'content-type': 'image/png' });
		res.end(readFileSync(join(dir, 'radar-tile.png')));
		return;
	}
	const computedTile = /^\/v1\/radar\/north-america\/computed\/(\d+)\/\d+\/(\d+)\/\d+\/\d+\/\d+\.png$/.exec(
		url.pathname
	);
	// The third image after each measured one is missing, as when the gateway has just purged one of the two.
	if (computedTile && Number(computedTile[2]) - Number(computedTile[1]) === 180) {
		res.writeHead(404, { 'content-type': 'application/json' });
		res.end(JSON.stringify({ detail: 'no such computed radar tile' }));
		return;
	}
	if (computedTile) {
		res.writeHead(200, { 'content-type': 'image/png', 'x-radar-computed': '1' });
		res.end(readFileSync(join(dir, 'radar-tile.png')));
		return;
	}
	// The forecast wind of the map (the API's ADR 0038): the answer recorded with its three images; an image it does not list is a 404.
	if (url.pathname === '/v1/wind/field') {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(readFileSync(join(dir, 'wind-field.json')));
		return;
	}
	if (url.pathname.startsWith('/v1/wind/field/')) {
		// Each step of a grid (ADR 0062 of the API) is drawn with the recorded image of its grid.
		const listed = read('wind-field.json').levels.find(
			(l) => l.image === url.pathname || (l.frames ?? []).some((f) => f.image === url.pathname)
		);
		if (!listed) {
			res.writeHead(404, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'unknown image' }));
			return;
		}
		res.writeHead(200, { 'content-type': 'image/png' });
		res.end(readFileSync(join(dir, `wind-field-${listed.id}.png`)));
		return;
	}
	// The rain soon of the alerts (`/v1/rain/soon`, ADR 0063 of the API): the answer made by the API's own code, its steps moved to
	// the current 5-minute boundary and read now (so Lorient's rain always starts in 5 to 10 minutes, and reaches 2 mm/h 5 minutes later); a cell it does not hold is
	// `outside`. 1 to 100 places, in the order asked, as the API.
	if (url.pathname === '/v1/rain/soon') {
		const at = url.searchParams.getAll('at').map((v) => v.split(',').map(Number));
		if (!at.length || at.length > 100 || at.some((c) => c.length !== 2 || !c.every(Number.isFinite))) {
			res.writeHead(422, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'bad places' }));
			return;
		}
		const soon = read('rain-soon.json');
		const now = Math.floor(Date.now() / 1000);
		const first = soon.places.find((p) => p.start_utc).start_utc;
		const shifted = moved(soon, Math.floor(now / 300) * 300 - first);
		const key = (lat, lon) => `${Math.round(lat * 100) / 100},${Math.round(lon * 100) / 100}`;
		const held = new Map(shifted.places.map((p) => [key(p.lat, p.lon), p]));
		const places = at.map(([lat, lon]) => {
			const place = { lat: Math.round(lat * 1e4) / 1e4, lon: Math.round(lon * 1e4) / 1e4 };
			const found = held.get(key(lat, lon));
			if (found) return { ...found, ...place };
			return {
				...place,
				status: 'outside',
				source: null,
				start_utc: null,
				interval_minutes: null,
				horizon_minutes: null,
				rate_5m_mm_h: [],
				max_mm_h: null,
				wet_now: null,
				rain_starts_utc: null,
				rain_ends_utc: null
			};
		});
		res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'no-store' });
		res.end(
			JSON.stringify({
				...shifted,
				generated_utc: now,
				count: places.length,
				places,
				attribution: places.some((p) => p.source) ? shifted.attribution : null
			})
		);
		return;
	}
	// The gusts and hail soon of the alerts (`/v1/gusts-hail/soon`, ADR 0075 of the API): the answer made by the API's own code
	// (Lorient: gusts of 86 km/h in about 2 hours and small hail in about 1 hour; Corte: unknown; Brest: calm), its steps moved to
	// the current 15-minute boundary and read now; a cell it does not hold is `outside`. 1 to 100 places, in the order asked.
	if (url.pathname === '/v1/gusts-hail/soon') {
		const at = url.searchParams.getAll('at').map((v) => v.split(',').map(Number));
		if (!at.length || at.length > 100 || at.some((c) => c.length !== 2 || !c.every(Number.isFinite))) {
			res.writeHead(422, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'bad places' }));
			return;
		}
		const soon = read('gusts-hail-soon.json');
		const now = Math.floor(Date.now() / 1000);
		const shifted = moved(soon, Math.floor(now / 900) * 900 - soon.generated_utc);
		const key = (lat, lon) => `${Math.round(lat * 20) / 20},${Math.round(lon * 20) / 20}`;
		const held = new Map(shifted.places.map((p) => [key(p.lat, p.lon), p]));
		const places = at.map(([lat, lon]) => {
			const place = { lat: Math.round(lat * 1e4) / 1e4, lon: Math.round(lon * 1e4) / 1e4 };
			const found = held.get(key(lat, lon));
			if (found) return { ...found, ...place };
			return {
				...place,
				status: 'outside',
				source: null,
				run_utc: null,
				interval_minutes: null,
				horizon_minutes: null,
				step_end_utc: [],
				gust_kmh: [],
				hail_kg_m2: [],
				rain_mm: [],
				gust_max_kmh: null,
				gust_max_at_utc: null,
				hail_level: null,
				hail_max_kg_m2: null,
				hail_first_at_utc: null
			};
		});
		res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'no-store' });
		res.end(
			JSON.stringify({
				...shifted,
				generated_utc: now,
				count: places.length,
				places,
				attribution: places.some((p) => p.source) ? shifted.attribution : null
			})
		);
		return;
	}
	// The fresh snow of the ski areas of the alerts (`/v1/ski/snowfall`, ADR 0074 of the API): the answer made by the API's own
	// code, its times moved to look read now (Cauterets: 22 cm in the next 48 hours; Tignes: unknown).
	if (url.pathname === '/v1/ski/snowfall') {
		const snow = read('ski-snowfall.json');
		const now = Math.floor(Date.now() / 1000);
		const shifted = moved(snow, now - snow.generated_utc);
		res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'public, max-age=300' });
		res.end(
			JSON.stringify({ ...shifted, generated_at: new Date(now * 1000).toISOString().slice(0, 19) + 'Z' })
		);
		return;
	}
	// The beach nearest to a bathing site (`GET /v1/beaches?near_lat&near_lon`): those of Hossegor say whether they face the open sea;
	// anywhere else the answer is that of an API without `exposure`. The naturist beach is made one it does not know, and the API fails
	// at the one of the Rey.
	if (url.pathname === '/v1/beaches') {
		const [lat, lon] = [Number(url.searchParams.get('near_lat')), Number(url.searchParams.get('near_lon'))];
		const site = read('sea-commune-hossegor.json').bathing.find(
			(b) => b.place.lat === lat && b.place.lon === lon
		);
		if (site?.place.id.startsWith('bathing-plage-du-rey')) {
			res.writeHead(503).end();
			return;
		}
		const beach = site
			? {
					...site.beach,
					country: 'FR',
					...(site.place.id.startsWith('bathing-naturistes') ? { exposure: null } : {})
				}
			: { id: 'beach-old', name: 'Plage', lat, lon, water: 'sea', country: 'FR', distance_km: 0 };
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify({ count: 1, returned: 1, beaches: [beach] }));
		return;
	}
	// Compact positional catalog of all beaches for the map (`GET /v1/beaches/map`, vigie-api#263).
	if (url.pathname === '/v1/beaches/map') {
		res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'public, max-age=86400' });
		res.end(readFileSync(join(dir, 'beaches-map.json')));
		return;
	}
	// The high and low waters of the beaches (`GET /v1/beaches/tides`), around the clock of the run: low water two hours ago and high
	// water in four hours and twelve minutes on the ocean; a few centimetres of tide on the Mediterranean.
	if (url.pathname === '/v1/beaches/tides') {
		const now = Math.floor(Date.now() / 1000);
		const curve = (low, high) =>
			Array.from({ length: 11 }, (_, i) => [i * 372 - 120, i % 2, i % 2 ? high : low]);
		const beaches = townPlaces
			.filter(([, , kind]) => kind === 'beach')
			.map(([lat, lon, , placeId]) => [placeId, lat, lon, lon < 0 ? 0 : 1]);
		// A beach of the marine lake of Hossegor: it does not face the open sea, and has no curve.
		beaches.push(['beach-plage-des-chenes-lieges-0000', 43.6648, -1.4313, null]); // vie-privee-ok
		// A beach below the walls of Saint-Malo: its waves are not known, and the tide of the sea comes in.
		beaches.push(['beach-plage-de-bon-secours-0000', 48.6483, -2.0291, null]); // vie-privee-ok
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify({
				status: 'ok',
				tide_without_waves: ['beach-plage-de-bon-secours-0000'],
				start_utc: now,
				end_utc: now + 54 * 3600,
				count: beaches.length,
				curves: [curve(-180, 200), curve(-6, 8)],
				fields: ['place_id', 'lat', 'lon', 'curve'],
				beaches,
				attribution: 'Tide: FES2022b, as recorded for the tests.'
			})
		);
		return;
	}
	// Offline French mountain refuges & shelters catalog (`GET /v1/hiking/shelters/map`, ADR 0110).
	if (url.pathname === '/v1/hiking/shelters/map') {
		res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'public, max-age=86400' });
		res.end(readFileSync(join(dir, 'hiking-shelters-map.json')));
		return;
	}
	// Precomputed snow model summary for ski areas (`GET /v1/ski/snow-summary`, vigie-api#263).
	if (url.pathname === '/v1/ski/snow-summary') {
		res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'public, max-age=900' });
		res.end(readFileSync(join(dir, 'ski-snow-summary.json')));
		return;
	}
	// The levels of the snow model (`GET /v1/snow/depth`), as they were at Chamonix on 2026-12-27; no other place is recorded.
	if (url.pathname === '/v1/snow/depth' && url.searchParams.get('base_m') === '1035') {
		const levels = [
			[2486, 130],
			[2400, 117],
			[2100, 95],
			[1800, 65],
			[1500, 44],
			[1200, 2],
			[1035, 1]
		].map(([elevation_m, depth_cm]) => ({ elevation_m, depth_cm }));
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify({ status: 'available', model_date: '2026-12-16', levels, measures: [] }));
		return;
	}
	// Pilot downhill ski pistes (`GET /v1/ski/pistes` and `/v1/ski/pistes/{id}`, vigie-api#441).
	if (url.pathname === '/v1/ski/pistes') {
		res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'public, max-age=86400' });
		res.end(readFileSync(join(dir, 'ski-pistes-index.json')));
		return;
	}
	const skiPisteArea = /^\/v1\/ski\/pistes\/([a-z0-9-]+)$/.exec(url.pathname);
	if (skiPisteArea) {
		if (skiPisteArea[1] === 'ski-tignes-val-d-isere-7747') {
			res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'public, max-age=86400' });
			res.end(readFileSync(join(dir, 'ski-pistes-tignes.json')));
		} else {
			res.writeHead(404, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'not recorded' }));
		}
		return;
	}
	// Synthesizes extended hourly (+48h..+72h), 3-hour medium-range (+72h..+168h), and 14/15-day daily forecasts
	// in memory from `point.json` without mutating the fixture on disk (preserving `e2e/site.spec.ts` and `e2e/widget.spec.ts`).
	const POINT_HOUR_KEYS = [
		'time_utc',
		'temp_c',
		'precipitation_mm',
		'precipitation_probability_pct',
		'wind_kmh',
		'wind_gust_kmh',
		'wind_deg',
		'cloud_cover_pct',
		'weather_code',
		'is_day'
	];

	function synthesizeHourly(
		shiftedHourly,
		now,
		targetCount,
		{ keys = null, warmer = 0, inFr = false, townIndex = -1 } = {}
	) {
		if (!shiftedHourly.length) return [];
		const spanS = Math.max(3600, shiftedHourly.length * 3600);
		const pool = [...shiftedHourly];
		let cycle = 1;
		while (pool.filter((h) => h.time_utc + 3600 > now).length < targetCount && cycle < 4) {
			const shift = cycle * spanS;
			for (const h of shiftedHourly) pool.push({ ...h, time_utc: h.time_utc + shift });
			cycle++;
		}
		return pool
			.filter((h) => h.time_utc + 3600 > now)
			.slice(0, targetCount)
			.map((h, k) => {
				const out = keys ? Object.fromEntries(keys.map((key) => [key, h[key]])) : { ...h };
				out.temp_c = Math.round((h.temp_c + warmer) * 10) / 10;
				if (inFr) out.precipitation_probability_pct = null;
				// A town's rain of the hour under way and the two after is that of its row of the snapshot (`rain_3h_mm`: 3.6 mm at
				// the second, none at the others), whatever the time of day: the recorded rain of the night (02:00 to 09:00 UTC) gave
				// every pill read in full a drop the snapshot does not have, from midnight to 10:00 UTC only.
				if (townIndex >= 0 && k < 3) out.precipitation_mm = townIndex === 1 ? 1.2 : 0;
				if (townIndex === 2) out.wind_gust_kmh = 58;
				return out;
			});
	}

	function synthesizeMediumHourly(
		shiftedHourly,
		lastHourlyUtc,
		now,
		{ keys = null, warmer = 0, inFr = false, townIndex = -1 } = {}
	) {
		if (!shiftedHourly.length) return [];
		const step = 3 * 3600;
		const firstT = Math.floor(lastHourlyUtc / step) * step + step;
		const endT = now + 168 * 3600;
		const out = [];
		for (let t = firstT, k = 0; t <= endT; t += step, k++) {
			const src = shiftedHourly[(k * 3) % shiftedHourly.length];
			const entry = keys ? Object.fromEntries(keys.map((key) => [key, src[key]])) : { ...src };
			entry.time_utc = t;
			entry.temp_c = Math.round((src.temp_c + warmer + ((k % 3) - 1) * 0.8) * 10) / 10;
			if (inFr) entry.precipitation_probability_pct = null;
			if (townIndex === 1 && k % 4 === 0) entry.precipitation_mm = 1.4;
			if (townIndex === 2 && k % 3 === 0) entry.wind_gust_kmh = 56;
			out.push(entry);
		}
		return out;
	}

	// The temperature of each hour from the hour under way (`temp_hourly`), made up around the recorded hours with a day's swing,
	// known for `knownHours` (the days after keep their low and high: e2e/home-frame.spec.ts), null after, 336 in all.
	function synthesizeTempHourly(shiftedHourly, now, knownHours) {
		const start = Math.floor(now / 3600) * 3600;
		const mean = shiftedHourly.length
			? shiftedHourly.reduce((a, h) => a + h.temp_c, 0) / shiftedHourly.length
			: 12;
		const temp_c = Array.from({ length: 336 }, (_, i) =>
			i < knownHours
				? Math.round(
						(mean + 4 * Math.sin((((start / 3600 + i) % 24) - 9) * (Math.PI / 12)) + ((i / 24) % 3)) * 10
					) / 10
				: null
		);
		return { start_utc: start, interval_minutes: 60, temp_c };
	}

	function extendDailySeries(shiftedDaily, targetDays, now, warmer = 0) {
		if (!shiftedDaily.length) return [];
		const todayMs = Date.parse(`${new Date(now * 1000).toISOString().slice(0, 10)}T00:00:00Z`);
		const out = [];
		for (let k = 0; k < targetDays; k++) {
			const tpl = shiftedDaily[k % shiftedDaily.length];
			const delta = k >= shiftedDaily.length ? ((k % 5) - 2) * 0.7 : 0;
			const wetDay = k >= shiftedDaily.length && k % 4 === 2;
			const windyDay = k >= shiftedDaily.length && k % 5 === 3;
			out.push({
				...tpl,
				date: new Date(todayMs + k * 86_400_000).toISOString().slice(0, 10),
				code: wetDay ? 63 : tpl.code,
				tmin: Math.round((tpl.tmin + warmer + delta) * 10) / 10,
				tmax: Math.round((tpl.tmax + warmer + delta) * 10) / 10,
				rain_mm: wetDay ? 6.4 : tpl.rain_mm,
				wind_max: windyDay ? 38 : tpl.wind_max
			});
		}
		return out;
	}

	// The snapshot of the weather of the towns that the API keeps ready (`GET /v1/towns/weather`, ADR 0052 of vigie-api): one row per
	// cell of `townsNowCells`, the recorded point's conditions as `/v1/points` gives them below. Its fields are those of the API,
	// `rain_3h_mm` at the end. To record the cells of a new view: ask the towns of the view of `/data/towns.json` and keep the `at=`
	// values.
	if (url.pathname === '/v1/towns/weather') {
		const point = read('point.json');
		const now = Math.floor(Date.now() / 1000);
		const { cells } = townsNowCells;
		const fields = [
			'id',
			'name',
			'name_fr',
			'country',
			'lat',
			'lon',
			'population',
			'source',
			'time_utc',
			'temp_c',
			'weather_code',
			'is_day',
			'wind_kmh',
			'wind_dir_deg',
			'gust_kmh',
			'rain_1h_mm',
			'rain_3h_mm',
			'kind',
			'place_id'
		];
		const towns = [...cells.map(([lat, lon]) => [lat, lon, 'town', null]), ...townPlaces].map(
			([lat, lon, kind, placeId], row) => {
				const i = placeId ? placeCells.get(`${gridNode(lat)},${gridNode(lon)}`) : row;
				const strong = i % 10 === 2;
				const rain = i % 10 === 1;
				return [
					placeId ?? `e2e-${i}`,
					townPlaceNames.get(placeId) ?? `Cell ${i}`,
					null,
					'FR',
					lat,
					lon,
					100_000 - i,
					'meteofrance',
					now - 600,
					Math.round((point.current.temp_c + ((i % 5) - 2)) * 10) / 10,
					point.current.weather_code,
					true,
					strong ? 34 : point.current.wind_kmh,
					strong ? 290 : point.current.wind_deg,
					strong ? 58 : point.current.gust_kmh,
					rain ? 0.4 : 0,
					rain ? 3.6 : 0,
					kind,
					placeId
				];
			}
		);
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify({
				status: 'ok',
				generated_utc: now - 300,
				generated_at: new Date((now - 300) * 1000).toISOString().replace(/\.\d{3}Z$/, 'Z'),
				stale: false,
				count: towns.length,
				read_count: towns.length,
				grid_deg: 0.05,
				fields,
				units: {
					temp_c: '°C',
					wind_kmh: 'km/h',
					gust_kmh: 'km/h',
					wind_dir_deg: 'degree',
					rain_1h_mm: 'mm',
					rain_3h_mm: 'mm',
					time_utc: 's'
				},
				sources: { meteofrance: point.weather_attribution },
				towns,
				note: 'The weather of a fixed list of towns, as recorded for the tests.',
				attribution: `${point.weather_attribution} | ${townsListCredit}`
			})
		);
		return;
	}

	// The weather of the towns of the home map: the recorded point for every place, moved by whole days to look read today (its hours
	// from the current one on), a little warmer or colder from a place to the next; the second place gets rain within the hour and
	// the third a strong wind, so that the pills show their drop and their arrow.
	if (url.pathname === '/v1/points') {
		const at = url.searchParams.getAll('at').map((v) => v.split(',').map(Number));
		if (
			!at.length ||
			at.length > 40 ||
			at.some((c) => ![2, 3].includes(c.length) || !c.every(Number.isFinite))
		) {
			res.writeHead(422, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'bad places' }));
			return;
		}
		const point = read('point.json');
		const now = Math.floor(Date.now() / 1000);
		const daysShift = Math.floor((now - point.server_utc) / 86400);
		const shifted = moved(point, daysShift * 86400);
		const day = (iso) =>
			new Date(Date.parse(`${iso}T00:00:00Z`) + daysShift * 86_400_000).toISOString().slice(0, 10);
		const hours = Math.min(72, Math.max(1, Number(url.searchParams.get('hours') || 36)));
		const daysParam = Math.min(14, Math.max(1, Number(url.searchParams.get('days') || 5)));
		const mediumRange = url.searchParams.get('medium_range') === 'true';
		const places = at.map(([lat, lon, elevation], position) => {
			// A cell of the snapshot of the towns is what it is there (see `townsNowCells`); another is by its place in the request.
			const key = `${lat},${lon}`;
			const i = townsNowCells.index.has(key)
				? townsNowCells.index.get(key) % 10
				: placeCells.has(key)
					? placeCells.get(key) % 10
					: position;
			const warmer = (i % 5) - 2;
			const inFr = lat >= 41 && lat <= 51.5 && lon >= -5.5 && lon <= 10;
			const hourly = synthesizeHourly(shifted.hourly, now, hours, {
				keys: POINT_HOUR_KEYS,
				warmer,
				inFr,
				townIndex: i
			});
			const lastHourlyUtc = hourly.at(-1)?.time_utc ?? Math.floor(now / 3600) * 3600;
			const mediumHourly = mediumRange
				? synthesizeMediumHourly(shifted.hourly, lastHourlyUtc, now, {
						keys: POINT_HOUR_KEYS,
						warmer,
						inFr,
						townIndex: i
					})
				: undefined;
			const daily =
				daysParam > 5
					? extendDailySeries(shifted.daily, daysParam, now, warmer)
					: shifted.daily.slice(0, daysParam).map((d) => ({ ...d, date: day(d.date) }));
			const { radar_tile_url_template, radar_timestamp_utc, ...nowcast } = shifted.rain_nowcast;
			if (i === 1) nowcast.mm_per_step = [0, 0.3, 0.6, 0.4];
			return {
				lat,
				lon,
				utc_offset_s: shifted.utc_offset_s,
				weather_provider: shifted.weather_provider,
				fallback_used: false,
				current: {
					...shifted.current,
					temp_c: shifted.current.temp_c + warmer,
					...(i === 2 ? { wind_kmh: 34, gust_kmh: 58, wind_deg: 290 } : {})
				},
				// The altitude asked, as the API reads it: to 50 m.
				...(elevation === undefined ? {} : { elevation_m: Math.round(elevation / 50) * 50 }),
				rain_nowcast: nowcast,
				hourly,
				...(mediumHourly ? { medium_hourly: mediumHourly } : {}),
				daily
			};
		});
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify({
				version: '1.0',
				server_utc: now,
				hours,
				days: daysParam,
				places,
				attribution: point.weather_attribution
			})
		);
		return;
	}
	// Martinique and Guadeloupe: the rain of the next half hour the API gives there (its ADR 0050), Météo-France's radar extended by
	// Vigie, two quarter-hours and six 5-minute rates, nothing beyond 30 minutes; the rest is the recorded point.
	if (
		url.pathname === '/v1/point' &&
		Number(url.searchParams.get('lat')) >= 14.3 &&
		Number(url.searchParams.get('lat')) <= 16.6 &&
		Number(url.searchParams.get('lon')) >= -61.9 &&
		Number(url.searchParams.get('lon')) <= -60.8
	) {
		const point = read('point.json');
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify({
				...point,
				rain_nowcast: {
					interval_minutes: 15,
					horizon_minutes: 30,
					start_utc: point.server_utc - 300,
					mm_per_step: [0, 0],
					rate_5m_mm_h: [0, 0, 0, 0, 0, 0],
					rain_expected_60m: null,
					max_mm_h: 0,
					radar_tile_url_template: null,
					radar_timestamp_utc: null,
					attribution:
						"Source: Météo-France, mosaïque radar lame d'eau; the rain of the next 30 minutes is calculated by Vigie"
				}
			})
		);
		return;
	}
	// The page of a bathing site of Hossegor, from the answer of its commune: the same place, with the dates of the catalogue.
	const site = url.pathname.startsWith('/v1/sea/places/bathing-')
		? read('sea-commune-hossegor.json').bathing.find((b) => url.pathname.endsWith(`/${b.place.id}`))
		: null;
	if (site) {
		const { bathing: _sites, ports: _ports, commune: _commune, ...rest } = read('sea-commune-hossegor.json');
		res.writeHead(200, { 'content-type': 'application/json' });
		// Two sites have an answer of their own, the contrary of that of the beach beside them; the others are those of an older API.
		const own = { 'bathing-parc-lac-marin-6648': 'open', 'bathing-plage-centrale-sud-27f1': null }[
			site.place.id
		];
		res.end(
			JSON.stringify({ ...rest, place: own === undefined ? site.place : { ...site.place, exposure: own } })
		);
		return;
	}
	// A bathing site below the walls of Saint-Malo that the API does not know to face the open sea, and where its tide holds
	// (`tide_without_waves` above names the beach at its point).
	if (url.pathname === '/v1/sea/places/bathing-bon-secours-0000') {
		const answer = read('sea-place-bathing.json');
		const own = { id: 'bathing-bon-secours-0000', lat: 48.6483, lon: -2.0291, exposure: null }; // vie-privee-ok
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify({ ...answer, place: { ...answer.place, ...own } }));
		return;
	}
	// The Grande Plage of Biarritz, which has a drawing: it faces the open sea, and a surf spot is near.
	if (url.pathname === '/v1/sea/places/bathing-grande-plage-nord-palais-cf73') {
		const answer = read('sea-place-bathing.json');
		const own = {
			id: 'bathing-grande-plage-nord-palais-cf73',
			name: 'Grande Plage Nord (Palais)',
			lat: 43.4877, // vie-privee-ok
			lon: -1.558, // vie-privee-ok
			near: 'Biarritz',
			commune: 'Biarritz',
			exposure: 'open'
		};
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify({ ...answer, place: { ...answer.place, ...own } }));
		return;
	}
	const key =
		url.pathname === '/v1/sea/places'
			? placesKey(url)
			: url.pathname +
				(url.searchParams.has('country') ? `?country=${url.searchParams.get('country').toUpperCase()}` : '') +
				(url.searchParams.has('source') ? `?source=${url.searchParams.get('source')}` : '') +
				// The weather of the cell of the television spot, asked with the sea, has an answer of its own (the temperature of the
				// water); every other position, with or without the sea, gets the one of `/v1/point`.
				(url.pathname === '/v1/point' &&
				url.searchParams.get('marine') === 'true' &&
				url.searchParams.get('lat') === '43.65' &&
				url.searchParams.get('lon') === '-1.45'
					? '?lat=43.65&lon=-1.45&marine=true'
					: '') +
				(url.pathname === '/v1/tides' ? tideKey(url.searchParams) : '');
	// The cell beside Hossegor and that of Gourette on 27 December 2026, or their node of a kept place (places no other test asks for): the two days compared, the normals and the days a station
	// measured, as read that day (fixtures/analysis.json, e2e/analysis.spec.ts). Elsewhere, no station has recent days.
	const analysed = Object.values(read('analysis.json')).find(
		({ at }) =>
			Math.abs(Number(url.searchParams.get('lat')) - at.lat) < 0.015 &&
			Math.abs(Number(url.searchParams.get('lon')) - at.lon) < 0.015
	);
	if (url.pathname === '/v1/climate/recent' || (analysed && url.pathname === '/v1/climate/normals')) {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(
			JSON.stringify(
				url.pathname === '/v1/climate/normals'
					? analysed.normals
					: (analysed?.recent ?? { status: 'no_recent_data', station: null, days: [], attribution: '' })
			)
		);
		return;
	}
	// Pollen in Europe, the natural disasters and the climate normals of France and the avalanche bulletin around Davos: one recorded answer each,
	// whatever the position inside; outside, the empty answer the API gives (index.json says where they come from).
	const extra = {
		'/v1/pollens': ['/v1/pollens?europe', (lat, lon) => lat >= 34 && lat <= 72 && lon >= -25 && lon <= 45],
		'/v1/history/catnat': [
			'/v1/history/catnat?fr',
			(lat, lon) => lat >= 41 && lat <= 51.5 && lon >= -5.5 && lon <= 10
		],
		'/v1/climate/normals': [
			'/v1/climate/normals?fr',
			(lat, lon) => lat >= 41 && lat <= 51.5 && lon >= -5.5 && lon <= 10
		],
		'/v1/avalanches': [
			'/v1/avalanches?slf',
			(lat, lon) => lat >= 46.5 && lat <= 47 && lon >= 9.5 && lon <= 10.2
		]
	}[url.pathname];
	if (
		url.pathname === '/v1/avalanches' &&
		brianconNode(Number(url.searchParams.get('lat')), Number(url.searchParams.get('lon')))
	) {
		const body = bulletinsInForce(read(index['/v1/avalanches?briancon-cell']));
		if (!url.searchParams.get('cell')) {
			delete body.cell_regions;
			body.query = { lat: body.query.lat, lon: body.query.lon };
		}
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify(body));
		return;
	}
	// Chamonix, in the Mont-Blanc massif: the Météo-France bulletin (BRA) the API answers there.
	if (
		url.pathname === '/v1/avalanches' &&
		Math.abs(Number(url.searchParams.get('lat')) - 45.92) < 0.3 &&
		Math.abs(Number(url.searchParams.get('lon')) - 6.87) < 0.3
	) {
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify(bulletinsInForce(read(index['/v1/avalanches?bra']))));
		return;
	}
	// Tignes: the same bulletin put on its massif, with the danger that changes at 1,800 m, 250 m over the foot of the area, as the
	// one in force there on 27 December 2026 (its words are those of the Mont-Blanc: only the drawing of the area reads this one).
	if (
		url.pathname === '/v1/avalanches' &&
		Math.abs(Number(url.searchParams.get('lat')) - 45.458) < 0.03 &&
		Math.abs(Number(url.searchParams.get('lon')) - 6.9188) < 0.03
	) {
		const text = JSON.stringify(bulletinsInForce(read(index['/v1/avalanches?bra'])));
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(text.replaceAll('2700', '1800').replaceAll('Mont-Blanc', 'Haute-Tarentaise'));
		return;
	}
	// Cauterets, in the Haute-Bigorre massif: its bulletin of 20 December 2026, whose level rises during the day (2, then 3), as
	// vigie-api gives it since its pull request 380; without `cell_regions` for a query without `cell`, as the API does.
	if (
		url.pathname === '/v1/avalanches' &&
		Math.abs(Number(url.searchParams.get('lat')) - 42.9) < 0.1 &&
		Math.abs(Number(url.searchParams.get('lon')) + 0.15) < 0.1
	) {
		const body = read(index['/v1/avalanches?haute-bigorre-cell']);
		if (!url.searchParams.get('cell')) {
			delete body.cell_regions;
			body.query = { lat: body.query.lat, lon: body.query.lon };
		}
		res.writeHead(200, { 'content-type': 'application/json' });
		res.end(JSON.stringify(body));
		return;
	}
	if (extra) {
		const lat = Number(url.searchParams.get('lat'));
		const lon = Number(url.searchParams.get('lon'));
		res.writeHead(200, { 'content-type': 'application/json' });
		if (extra[1](lat, lon))
			res.end(
				url.pathname === '/v1/avalanches'
					? JSON.stringify(bulletinsInForce(read(index[extra[0]])))
					: readFileSync(join(dir, index[extra[0]]))
			);
		else
			res.end(
				JSON.stringify(
					url.pathname === '/v1/pollens'
						? {
								version: '1.1',
								lat,
								lon,
								coverage: 'outside_europe',
								status: 'outside_coverage',
								pollens: null,
								stale: false,
								attribution: null
							}
						: url.pathname === '/v1/climate/normals'
							? {
									status: 'outside_coverage',
									lat,
									lon,
									month: Number(url.searchParams.get('month')),
									station: null,
									normals: null,
									records: null,
									attribution: null
								}
							: url.pathname === '/v1/avalanches'
								? {
										version: '1.2.0',
										query: { lat, lon },
										status: 'outside_coverage',
										covered_by: null,
										note: 'Outside coverage.',
										region_id: null,
										region_name: null,
										max_danger_level: null,
										max_danger_label: null,
										bulletins: [],
										stale: false,
										attribution: null
									}
								: {
										status: 'outside_coverage',
										lat,
										lon,
										country: null,
										commune: null,
										total_decrees: null,
										by_type: [],
										by_year: [],
										decrees: [],
										attribution: null
									}
				)
			);
		return;
	}
	if (url.pathname === '/v1/drought') {
		const lat = Number(url.searchParams.get('lat'));
		const lon = Number(url.searchParams.get('lon'));
		const inFr = lat >= 41 && lat <= 51.5 && lon >= -5.5 && lon <= 10;
		if (nearLimoges(lat, lon)) {
			res.writeHead(503, { 'content-type': 'application/json' });
			res.end(JSON.stringify({ detail: 'VigiEau unavailable' }));
			return;
		}
		res.writeHead(200, { 'content-type': 'application/json' });
		if (nearToulouse(lat, lon)) {
			res.end(readFileSync(join(dir, index['/v1/drought?toulouse'])));
		} else if (halluinNode(lat, lon) && url.searchParams.get('cell')) {
			res.end(readFileSync(join(dir, index['/v1/drought?halluin-cell'])));
		} else if (inFr && !halluinNode(lat, lon) && index['/v1/drought?fr']) {
			res.end(readFileSync(join(dir, index['/v1/drought?fr'])));
		} else {
			res.end(
				JSON.stringify({
					version: '1.1',
					server_utc: 1794742560,
					query: { lat, lon },
					status: 'outside_coverage',
					note: 'Outside covered FR/DROM zones.',
					ambiguous_water_types: [],
					max_level: null,
					restrictions_in_force: null,
					department: null,
					zones: [],
					availability: {},
					as_of: null,
					stale: false,
					attribution:
						'Source: VigiEau, Ministère de la Transition écologique (https://vigieau.gouv.fr). Licence Ouverte 2.0'
				})
			);
		}
		return;
	}
	const file = index[key];
	if (!file) {
		res.writeHead(url.pathname.startsWith('/v1/vigilances') ? 503 : 404, {
			'content-type': 'application/json'
		});
		res.end(JSON.stringify({ detail: 'not recorded' }));
		return;
	}
	// An official tide prediction (vigie-api ADR 0073) is given only to a request that asks `prediction=official`, as the API
	// does; asked without, the mock has no answer of the model recorded for that position.
	if (
		url.pathname === '/v1/tides' &&
		url.searchParams.get('prediction') !== 'official' &&
		read(file).prediction?.source === 'official'
	) {
		res.writeHead(404, { 'content-type': 'application/json' });
		res.end(JSON.stringify({ detail: 'not recorded' }));
		return;
	}
	// The ensemble probabilities are Météo-France's: the recorded ones are for a point in France, and the API gives none elsewhere.
	if (url.pathname === '/v1/point' && file === 'point.json') {
		const rawEle = url.searchParams.get('elevation');
		let elevation = null;
		if (rawEle !== null) {
			const parsedEle = rawEle.trim() === '' ? NaN : Number(rawEle);
			if (!Number.isFinite(parsedEle) || parsedEle < 0 || parsedEle > 4800) {
				res.writeHead(422, { 'content-type': 'application/json' });
				res.end(JSON.stringify({ detail: 'bad elevation' }));
				return;
			}
			elevation = parsedEle;
		}
		res.writeHead(200, { 'content-type': 'application/json' });
		const lat = Number(url.searchParams.get('lat'));
		const lon = Number(url.searchParams.get('lon'));
		// The cell of Chamonix (without an elevation): the point recorded there, a place in a massif with the storms of the day, the
		// drought restrictions and the rain of the hour in 5-minute steps (fixtures/point-chamonix.json, for the home page); the same
		// answer for the cell of Les Grands Montets, up the valley (the page of a ski area, e2e/mountain.spec.ts), and for the node
		// of the rain grid a kept place asks (`cell` 0.01), read again every 5 minutes.
		const chamonix =
			elevation === null &&
			((Math.abs(lat - 45.9) < 0.01 && Math.abs(lon - 6.85) < 0.01) ||
				(Math.abs(lat - 45.95) < 0.01 && Math.abs(lon - 6.95) < 0.01) ||
				(url.searchParams.get('cell') === '0.01' &&
					Math.abs(lat - 45.92) < 0.005 &&
					Math.abs(lon - 6.87) < 0.005));
		// Dijon and Nancy (places no other test asks for): the point recorded at Chamonix, its rain of the hour changed so that the
		// radar and the steps disagree about now (ADR 0082, 0100 and 0101 of the API; e2e/start-page.spec.ts). At Dijon the steps are
		// dry for 40 minutes and the radar's image of 8 minutes before measured 2 mm/h within 1 km: it rains now. At Nancy the steps
		// say rain now and the radar measured none: the rain is the first step above 0.7 mm/h, in 42 minutes.
		const dijon = Math.abs(lat - 47.3) < 0.01 && Math.abs(lon - 5.05) < 0.01;
		const nancy = Math.abs(lat - 48.7) < 0.01 && Math.abs(lon - 6.2) < 0.01;
		let body = read(chamonix || dijon || nancy ? 'point-chamonix.json' : file);
		if (dijon || nancy) {
			const later = [0, 0, 0, 0, 0, 0, 0, 0, 0.24, 0.84, 0.36, 0.24];
			body.rain_nowcast = {
				...body.rain_nowcast,
				rate_5m_mm_h: dijon ? later : [0.6, ...later.slice(1)],
				mm_per_step: dijon ? [0, 0, 0.09, 0.12] : [0.05, 0, 0.09, 0.12],
				wet_now: dijon,
				wet_now_source: 'radar',
				radar_mm_h: dijon ? 0.5 : 0,
				radar_near_mm_h: dijon ? 2 : 0
			};
		}
		// Reims (a place no other test asks for): the point recorded at Chamonix, with a fog made up for the test, measured 8 km north of it
		// 10 minutes before the answer (vigie-api ADR 0123; e2e/measured-fog.spec.ts). No recorded answer has one.
		if (Math.abs(lat - 49.25) < 0.01 && Math.abs(lon - 4.05) < 0.01)
			body = {
				...read('point-chamonix.json'),
				measured_fog: {
					status: 'fog',
					station_id: '00000000',
					station_name: 'TEST STATION',
					station_alt_m: 95,
					station_lat: 49.322,
					station_lon: 4.05,
					distance_km: 8.0,
					visibility_m: 300,
					measured_utc: read('point-chamonix.json').server_utc - 600,
					stale: false,
					fog_below_m: 1000,
					max_distance_km: 20,
					max_altitude_gap_m: 50,
					max_age_minutes: 30,
					derived: ['status', 'distance_km'],
					attribution: 'Source: Météo-France, observations infrahoraires 6 min (Licence Ouverte 2.0)'
				}
			};
		// Hossegor and Gourette: the point recorded at Chamonix, moved to 27 December 2026, with that day's temperatures there.
		if (analysed) {
			body = moved(read('point-chamonix.json'), 8 * 86400);
			for (const d of body.daily)
				d.date = new Date(Date.parse(`${d.date}T00:00:00Z`) + 8 * 86_400_000).toISOString().slice(0, 10);
			body.daily[0] = { ...body.daily[0], tmax: analysed.tmax, tmin: analysed.tmin };
			body.forecast_elevation_m = analysed.forecast_elevation_m;
			body.compared_with_yesterday = analysed.compared_with_yesterday;
		}
		// Around La Rochelle (a place no other test asks for), the point moved by whole days to look read today, so that the bar of
		// every forecast has hours and days to come (e2e/home-frame.spec.ts). Full web responses also receive 72h hourly, 3h medium
		// range (+72h..+168h), and 14/15-day daily forecasts dynamically without altering `point.json`.
		if (lat >= 46 && lat <= 46.3 && lon >= -1.3 && lon <= -1) {
			const now = Math.floor(Date.now() / 1000);
			const days = Math.floor((now - body.server_utc) / 86400);
			body = moved(body, days * 86400);
			const deviceType = url.searchParams.get('device_type') ?? 'web';
			if (deviceType === 'web' && url.searchParams.get('compact') === 'false') {
				const baseHourly = body.hourly;
				const hourly = synthesizeHourly(baseHourly, now, 72);
				const lastHourlyUtc = hourly.at(-1)?.time_utc ?? Math.floor(now / 3600) * 3600;
				body.hourly = hourly;
				body.medium_hourly = synthesizeMediumHourly(baseHourly, lastHourlyUtc, now);
				body.daily = extendDailySeries(body.daily, 15, now);
				body.temp_hourly = synthesizeTempHourly(baseHourly, now, 10 * 24);
			} else {
				for (const d of body.daily)
					d.date = new Date(Date.parse(`${d.date}T00:00:00Z`) + days * 86_400_000).toISOString().slice(0, 10);
			}
		}
		if (elevation !== null) {
			body.elevation_m = elevation;
			const lapse = elevation * 0.0065;
			if (body.current) {
				body.current = {
					...body.current,
					temp_c: Math.round((body.current.temp_c - lapse) * 10) / 10,
					feels_like_c: Math.round((body.current.feels_like_c - lapse) * 10) / 10
				};
			}
			if (Array.isArray(body.hourly)) {
				body.hourly = body.hourly.map((h) => ({
					...h,
					temp_c: typeof h.temp_c === 'number' ? Math.round((h.temp_c - lapse) * 10) / 10 : h.temp_c,
					feels_like_c:
						typeof h.feels_like_c === 'number'
							? Math.round((h.feels_like_c - lapse) * 10) / 10
							: h.feels_like_c
				}));
			}
		}
		if (!(lat >= 41 && lat <= 51.5 && lon >= -5.5 && lon <= 10)) delete body.probabilities;
		// Inside a massif of the avalanche services (here the two recorded: SLF around Davos, Météo-France at Chamonix) the point
		// carries the compact summary of the bulletin; outside, none, as the API does.
		const bulletin =
			lat >= 46.5 && lat <= 47 && lon >= 9.5 && lon <= 10.2
				? 'avalanches?slf'
				: Math.abs(lat - 45.92) < 0.3 && Math.abs(lon - 6.87) < 0.3
					? 'avalanches?bra'
					: brianconNode(lat, lon)
						? 'avalanches?briancon-cell'
						: null;
		if (bulletin) {
			const b = bulletinsInForce(read(index[`/v1/${bulletin}`]));
			body.avalanche = {
				status: b.status,
				covered_by: b.covered_by,
				region_id: b.region_id,
				region_name: b.region_name,
				max_danger_level: b.max_danger_level,
				max_danger_label: b.max_danger_label,
				problem_types: [],
				valid_from: b.bulletins[0].valid_from,
				valid_until: b.bulletins[0].valid_until,
				unscheduled: false,
				bulletin_url: 'https://example.invalid/bulletin',
				stale: b.stale,
				attribution: b.attribution
			};
		}
		// Around Toulouse the point carries the summary of VigiEau's answer there: no restriction for drinking and surface water,
		// groundwater unknown (drought-toulouse.json); elsewhere none, as in the recorded point.
		if (nearToulouse(lat, lon)) {
			const d = read(index['/v1/drought?toulouse']);
			body.drought = {
				status: d.status,
				max_level: d.max_level,
				restrictions_in_force: d.restrictions_in_force,
				department: d.department,
				zones: [],
				availability: d.availability,
				as_of: d.as_of,
				attribution: d.attribution
			};
		}
		if (nearLimoges(lat, lon)) {
			body.drought = {
				status: 'unavailable',
				max_level: null,
				restrictions_in_force: null,
				department: null,
				zones: [],
				availability: {},
				as_of: null,
				attribution: read(index['/v1/drought?toulouse']).attribution
			};
		}
		// At the node of Halluin's cell, asked with `cell`, the summary of the answer read on the French part of the cell.
		if (halluinNode(lat, lon) && url.searchParams.get('cell')) {
			const d = read(index['/v1/drought?halluin-cell']);
			body.drought = {
				status: d.status,
				max_level: d.max_level,
				restrictions_in_force: d.restrictions_in_force,
				department: d.department,
				zones: [],
				availability: d.availability,
				as_of: d.as_of,
				cell_part: d.cell_part,
				attribution: d.attribution
			};
		}
		// Around Rennes (48.11, -1.68, a place no other test asks for) the point is Météo-France's, so that the medium widget
		// draws the Home Assistant card under the site's service worker, which `page.route` cannot reach
		// (e2e/service-worker.spec.ts; e2e/widget.spec.ts blocks the worker and changes the answer instead).
		if (Math.abs(lat - 48.11) < 0.2 && Math.abs(lon + 1.68) < 0.2)
			body.weather_provider = 'Météo-France (test)';
		// Compact mode (or far-south test coordinates) omits hourly series, mirroring the API's honest null behavior.
		if (url.searchParams.get('compact') !== 'false' || lat < -50) {
			body.hourly = null;
			body.pressure_history = null;
			body.air_hourly = null;
		}
		res.end(JSON.stringify(body));
		return;
	}
	res.writeHead(200, { 'content-type': 'application/json' });
	// The aurora estimate around Abisko (68.35, 18.83, a place no page asks for), for the alerts on the aurora (auroraAlerts.ts):
	// Tromsø's recorded answer moved to begin its night at the current hour and read now, so that its best hour (32 %, possible,
	// clouds known) is three hours ahead.
	if (
		url.pathname === '/v1/sky/aurora' &&
		Math.abs(Number(url.searchParams.get('lat')) - 68.35) < 0.1 &&
		Math.abs(Number(url.searchParams.get('lon')) - 18.83) < 0.1
	) {
		const body = read(file);
		const now = Math.floor(Date.now() / 1000);
		const shifted = moved(body, Math.floor(now / 3600) * 3600 - body.place.estimate.night_start_utc);
		res.end(JSON.stringify({ ...shifted, generated_utc: now }));
		return;
	}
	if (today.has(file)) {
		let days = Math.floor((Date.now() / 1000 - recorded[file]) / 86400);
		const body = read(file);
		// The night of a place is always the coming one, as the API's: past the end of the one recorded, that of the next day.
		const nightEnd = url.searchParams.has('lat') ? body.place?.estimate?.night_end_utc : null;
		if (nightEnd && nightEnd + days * 86400 <= Date.now() / 1000) days += 1;
		res.end(JSON.stringify(moved(body, days * 86400)));
		return;
	}
	if (!added[key]) {
		res.end(readFileSync(join(dir, file)));
		return;
	}
	const body = read(file);
	for (const extra of added[key]) {
		const extraBody = read(extra);
		body.features.push(...extraBody.features);
		if (extraBody.metadata?.disclaimer && body.metadata && !body.metadata.disclaimer) {
			body.metadata.disclaimer = extraBody.metadata.disclaimer;
		}
	}
	res.end(JSON.stringify(body));
};

// An API restarting, for e2e/api-garbled.spec.ts: with MOCK_API_CUT set, every answer in JSON goes out with its status and only the
// first half of its body, as a connection cut in the middle.
const CUT = Boolean(process.env.MOCK_API_CUT);
const cutInTheMiddle = (res) => {
	// The answers set their type with writeHead, which getHeader does not see.
	let type = '';
	const writeHead = res.writeHead.bind(res);
	res.writeHead = (status, ...rest) => {
		const headers = rest.find((h) => h && typeof h === 'object') ?? {};
		for (const [name, value] of Object.entries(headers))
			if (name.toLowerCase() === 'content-type') type = String(value);
		return writeHead(status, ...rest);
	};
	const end = res.end.bind(res);
	res.end = (chunk, ...rest) => {
		const json = `${type} ${res.getHeader('content-type') ?? ''}`.includes('json');
		if (!json || chunk === undefined || typeof chunk === 'function') return end(chunk, ...rest);
		const body = Buffer.from(chunk);
		return end(body.subarray(0, Math.floor(body.length / 2)), ...rest);
	};
};

// A spot whose sources the API has not read for a while: `<id>--slow-<anything>` answers its forecast and its verdicts as `<id>`,
// 2.5 s late, as the public API did on a quiet morning (1 to 9 s). The tag after `--slow-` makes a new spot for the site's cache.
const SLOW = /^\/v1\/(?:surf\/spots|activities)\/([a-z0-9-]+?)--slow-[a-z0-9-]+$/;
// A spot whose sea gives a wind without its gusts, or no wind at all: `<id>--no-gusts` and `<id>--no-wind` answer as `<id>` without.
const LESS_WIND = /^\/v1\/(?:surf\/spots|activities)\/[a-z0-9-]+?--no-(gusts|wind)(?:\/|$)/;
const withLessWind = (res, lost) => {
	const end = res.end.bind(res);
	res.end = (chunk, ...rest) => {
		const body = chunk ? JSON.parse(chunk) : null;
		if (!Array.isArray(body?.hours)) return end(chunk, ...rest);
		for (const h of body.hours)
			h.wind =
				lost === 'gusts'
					? { ...h.wind, gust_kmh: null }
					: { speed_kmh: null, gust_kmh: null, from_deg: null, relative: null };
		return end(JSON.stringify(body), ...rest);
	};
};
createServer((req, res) => {
	if (CUT) cutInTheMiddle(res);
	const less = LESS_WIND.exec(new URL(req.url, 'http://mock').pathname);
	if (less) {
		req.url = req.url.replace(`--no-${less[1]}`, '');
		withLessWind(res, less[1]);
	}
	const slow = SLOW.exec(new URL(req.url, 'http://mock').pathname);
	if (!slow) return answer(req, res);
	req.url = req.url.replace(/\/[a-z0-9-]+--slow-[a-z0-9-]+/, `/${slow[1]}`);
	setTimeout(() => answer(req, res), 2500);
}).listen(port, '127.0.0.1', () => console.log(`mock Vigie API on http://127.0.0.1:${port}`));
