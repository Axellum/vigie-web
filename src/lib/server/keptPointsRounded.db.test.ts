// The places and the zones are kept to 0.01° (about 1 km), never the person's own position (Axel's decision of 2026-12-20):
// migration 022 rounds the rows written before, once or twice without harm, and loses no place, zone nor name; every write
// rounds; the database refuses a finer point; a zone moved by the rounding still catches an alert at the point it had.
import { readdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { borderDeg, MAX_BORDER_DEG, polygonWkt, roundKeptDeg } from '#lib/zones.js';
import { listAppPlaces, registerAppDevice, updateAppDevice } from './appDevices';
import { matchZones, type Alert, type ZoneRow } from './notify';
import { addPlace, mergePlaces, setHome, updatePlace } from './savedPlaces';
import { exportUser } from './accounts';
import { addZone, getZone, listZones, MAX_KEPT_CORNERS, type Zone } from './zones';

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const KEPT = '022_kept_points_rounded';
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const read = (f: string) => readFileSync(join(MIGRATIONS, f), 'utf-8');

let pg: PGlite;
let server: PGLiteSocketServer;
let sql: postgres.Sql;

async function freePort(): Promise<number> {
	return new Promise((resolve, reject) => {
		const probe = createServer();
		probe.once('error', reject);
		probe.listen(0, '127.0.0.1', () => {
			const { port } = probe.address() as { port: number };
			probe.close(() => resolve(port));
		});
	});
}

async function user(name: string): Promise<string> {
	const [row] = await sql<{ id: string }[]>`
		insert into users (id, name) values (gen_random_uuid(), ${name}) returning id`;
	return row.id;
}

// Public places: the centre of Chamonix, a street of Lyon, Saint-Pierre of Martinique, a point on the equator at the worst
// corner of its cell (0.0049° from the node on both axes, the farthest a centre moves).
const CHAMONIX = { lat: 45.92431, lon: 6.86942 };
const LYON = { lat: 45.75779, lon: 4.83203 };
const SAINT_PIERRE = { lat: 14.74356, lon: -61.17589 };
const EQUATOR = { lat: 0.0049, lon: 10.0049 };
// Drawn zones: a box over Chamonix whose low corners lie more than half a hundredth above the grid, a triangle west of Brest
// (negative longitudes), a triangle inside one cell of 0.01°, a thin band, and three concave shapes (an L, a thin band across the
// cells, a U), which a zone kept by its corners alone would cut.
const DRAWN: [number, number][] = [
	[6.8662, 45.9171],
	[6.9133, 45.9171],
	[6.9133, 45.9488],
	[6.8662, 45.9488]
];
// Valid as drawn; moved to the grid, its low corner in the middle falls under the bottom edge and the shape crosses itself.
const CROSSED: [number, number][] = [
	[6.861, 45.911],
	[6.9541, 45.9205],
	[6.9541, 45.9831],
	[6.905, 45.917]
];
const WEST: [number, number][] = [
	[-4.4931, 48.3842],
	[-4.4612, 48.3842],
	[-4.4612, 48.4071]
];
const SMALL: [number, number][] = [
	[6.8612, 45.9101],
	[6.8641, 45.9101],
	[6.8641, 45.9122]
];
const SLIVER: [number, number][] = [
	[6.861, 45.911],
	[6.869, 45.919],
	[6.868, 45.919],
	[6.861, 45.912]
];
const L_SHAPE: [number, number][] = [
	[6.8605, 45.9105],
	[6.9395, 45.9105],
	[6.9395, 45.9295],
	[6.8805, 45.9295],
	[6.8805, 45.9895],
	[6.8605, 45.9895]
];
const DIAGONAL: [number, number][] = [
	[6.8613, 45.9112],
	[6.9587, 45.9893],
	[6.9561, 45.9902],
	[6.8601, 45.9131]
];
const U_SHAPE: [number, number][] = [
	[6.8605, 45.9105],
	[6.9395, 45.9105],
	[6.9395, 45.9895],
	[6.9205, 45.9895],
	[6.9205, 45.9305],
	[6.8795, 45.9305],
	[6.8795, 45.9895],
	[6.8605, 45.9895]
];
// A corner one bit under a line of the grid (45.95): times 100 it is 4595 in floating point, the row under the line is still
// its own (its cells are looked at one more all round).
const BIT_UNDER: [number, number][] = [
	[6.865, 45.949999999999996],
	[6.869, 45.958],
	[6.862, 45.958]
];
// The same one bit left of a line of the grid (6.90): the column on its left is still its own.
const BIT_LEFT: [number, number][] = [
	[6.8999999999999995, 45.925],
	[6.908, 45.921],
	[6.908, 45.929]
];
// The same one bit right of a line (6.89) and one bit above one (45.98): times 100 they are 689 and 4598, the cell beyond the
// line is still theirs.
const BIT_RIGHT: [number, number][] = [
	[6.885, 45.935],
	[6.890000000000001, 45.937],
	[6.885, 45.939]
];
const BIT_ABOVE: [number, number][] = [
	[6.905, 45.975],
	[6.909, 45.975],
	[6.907, 45.980000000000004]
];
// A C whose opening is narrower than a cell: the cells inside it hold none of it, and stay out of the kept zone, as a hole.
const C_SHAPE: [number, number][] = [
	[6.8605, 45.9105],
	[6.9395, 45.9105],
	[6.9395, 45.9895],
	[6.9005, 45.9895],
	[6.9005, 45.9695],
	[6.9195, 45.9695],
	[6.9195, 45.9305],
	[6.8805, 45.9305],
	[6.8805, 45.9695],
	[6.8995, 45.9695],
	[6.8995, 45.9895],
	[6.8605, 45.9895]
];
// A side on a line of the grid (45.91), its corners in the middle of two cells: the kept side runs from corner to corner of
// the cells, through no corner of the drawing.
const ON_LINE: [number, number][] = [
	[6.865, 45.91],
	[6.875, 45.91],
	[6.87, 45.915]
];
// A triangle whose first corner lies on a line of the grid (2.20), in the middle of a side of a cell: the ring of what is kept
// started on it, lost it at both ends as off the corners of the cells, and was no longer closed (Fable, 2026-12-21).
const FIRST_ON_LINE: [number, number][] = [
	[2.2, 46.222],
	[2.255, 46.165],
	[2.27, 46.3]
];
// Each drawn zone by its name, as written before 022 (its WKT, to the last bit: ST_AsText writes 15 decimals only).
const DRAWN_SHAPES: Record<string, [number, number][]> = {
	'Au ras': BIT_UNDER,
	'Au ras à gauche': BIT_LEFT,
	'Sur la ligne': ON_LINE,
	'Au ras à droite': BIT_RIGHT,
	'Au ras en haut': BIT_ABOVE,
	'En C': C_SHAPE,
	Dessinée: DRAWN,
	Ouest: WEST,
	Repliée: CROSSED,
	'Toute petite': SMALL,
	'Fine bande': SLIVER,
	'En L': L_SHAPE,
	Diagonale: DIAGONAL,
	'En U': U_SHAPE,
	'Coin sur la ligne': FIRST_ON_LINE
};
const onGrid = (v: number) =>
	Math.round(v * 100) === v * 100 || Math.abs(v * 100 - Math.round(v * 100)) < 1e-9;

/** The rows written before migration 022, as the site and the app wrote them (three decimals, five, a raw point). */
async function rowsOfBefore(): Promise<{ owner: string; device: string }> {
	const owner = await user('Avant');
	await sql`
		insert into places (id, user_id, name, kind, lat, lon, radius_km, position) values
			(gen_random_uuid(), ${owner}, 'Chamonix', 'place', ${CHAMONIX.lat}, ${CHAMONIX.lon}, 10, 1),
			(gen_random_uuid(), ${owner}, 'Lyon', 'place', 45.758, 4.832, 25, 2),
			(gen_random_uuid(), ${owner}, 'Déjà rond', 'place', 45.92, 6.87, 5, 3)`;
	await sql.unsafe(
		`insert into zones (id, user_id, name, kind, lat, lon, radius_km, kinds, geom) values
			(gen_random_uuid(), $1, 'Autour de Lyon', 'circle', $2::float8, $3::float8, 5, '{VIGILANCE}',
				ST_Buffer(ST_SetSRID(ST_MakePoint($3::float8, $2::float8), 4326)::geography, 5000.0)::geography(Polygon, 4326)),
			(gen_random_uuid(), $1, 'Un kilomètre', 'circle', $4::float8, $5::float8, 1, '{VIGILANCE}',
				ST_Buffer(ST_SetSRID(ST_MakePoint($5::float8, $4::float8), 4326)::geography, 1000.0)::geography(Polygon, 4326)),
			(gen_random_uuid(), $1, 'Dessinée', 'polygon', null, null, null, '{VIGILANCE}',
				ST_GeogFromText($8)),
			(gen_random_uuid(), $1, 'Ouest', 'polygon', null, null, null, '{VIGILANCE}',
				ST_GeogFromText($9)),
			(gen_random_uuid(), $1, 'Repliée', 'polygon', null, null, null, '{VIGILANCE}',
				ST_GeogFromText($10)),
			(gen_random_uuid(), $1, 'Toute petite', 'polygon', null, null, null, '{VIGILANCE}',
				ST_GeogFromText($6)),
			(gen_random_uuid(), $1, 'Fine bande', 'polygon', null, null, null, '{VIGILANCE}',
				ST_GeogFromText($7)),
			(gen_random_uuid(), $1, 'Déjà ronde', 'circle', 45.92, 6.87, 5, '{VIGILANCE}',
				ST_Buffer(ST_SetSRID(ST_MakePoint(6.87, 45.92), 4326)::geography, 5000.0)::geography(Polygon, 4326)),
			(gen_random_uuid(), $1, 'Dessin rond', 'polygon', null, null, null, '{VIGILANCE}',
				ST_GeogFromText('POLYGON((6.86 45.91, 6.92 45.91, 6.92 45.95, 6.86 45.95, 6.86 45.91))')),
			(gen_random_uuid(), $1, 'En L', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($11)),
			(gen_random_uuid(), $1, 'Diagonale', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($12)),
			(gen_random_uuid(), $1, 'En U', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($13)),
			(gen_random_uuid(), $1, 'Au ras', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($14)),
			(gen_random_uuid(), $1, 'Au ras à gauche', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($15)),
			(gen_random_uuid(), $1, 'Sur la ligne', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($16)),
			(gen_random_uuid(), $1, 'Au ras à droite', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($17)),
			(gen_random_uuid(), $1, 'Au ras en haut', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($18)),
			(gen_random_uuid(), $1, 'En C', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($19)),
			(gen_random_uuid(), $1, 'Coin sur la ligne', 'polygon', null, null, null, '{VIGILANCE}', ST_GeogFromText($20))`,
		[
			owner,
			LYON.lat,
			LYON.lon,
			EQUATOR.lat,
			EQUATOR.lon,
			polygonWkt(SMALL),
			polygonWkt(SLIVER),
			polygonWkt(DRAWN),
			polygonWkt(WEST),
			polygonWkt(CROSSED),
			polygonWkt(L_SHAPE),
			polygonWkt(DIAGONAL),
			polygonWkt(U_SHAPE),
			polygonWkt(BIT_UNDER),
			polygonWkt(BIT_LEFT),
			polygonWkt(ON_LINE),
			polygonWkt(BIT_RIGHT),
			polygonWkt(BIT_ABOVE),
			polygonWkt(C_SHAPE),
			polygonWkt(FIRST_ON_LINE)
		]
	);
	await sql`insert into zones (id, user_id, name, kind, country, kinds) values (gen_random_uuid(), ${owner}, 'France', 'country', 'FR', '{VIGILANCE}')`;
	const [device] = await sql<{ id: string }[]>`
		insert into app_devices (id, secret_hash, fcm_token, lang) values (gen_random_uuid(), decode('0001', 'hex'), 'token-avant', 'fr') returning id`;
	await sql.unsafe(
		`insert into zones (id, device_id, name, kind, lat, lon, radius_km, kinds, geom) values
			(gen_random_uuid(), $1, 'Saint-Pierre', 'circle', $2::float8, $3::float8, 5, '{VIGILANCE}',
				ST_Buffer(ST_SetSRID(ST_MakePoint($3::float8, $2::float8), 4326)::geography, 5000.0)::geography(Polygon, 4326))`,
		[device.id, SAINT_PIERRE.lat, SAINT_PIERRE.lon]
	);
	// Compared already, as the zones of an account are once a first pass has run: migration 022 compares again those it moves.
	await sql`update zones set baseline_done = true where user_id = ${owner} or device_id = ${device.id}`;
	return { owner, device: device.id };
}

type Snapshot = { kind: string; name: string; lat: number | null; lon: number | null; geom: string | null }[];
const snapshot = () =>
	sql<Snapshot>`
		select 'place' as kind, name, lat, lon, null as geom from places
		union all select kind, name, lat, lon, ST_AsText(geom::geometry) from zones
		order by kind, name`;

let before: { owner: string; device: string };
let snapBefore: Snapshot;

beforeAll(async () => {
	pg = await PGlite.create({ extensions: { postgis } });
	const port = await freePort();
	server = new PGLiteSocketServer({ db: pg, port, host: '127.0.0.1', maxConnections: 4 });
	await server.start();
	sql = postgres(`postgres://postgres@127.0.0.1:${port}/postgres`, { max: 1, onnotice: () => {} });
	await sql.unsafe(
		'create table schema_migrations (id text primary key, applied_at timestamptz default now())'
	);
	// In the order of the site: the migrations before 022, the rows of that time, 022, then the migrations after it.
	const play = async (f: string) => {
		await sql.unsafe(read(f));
		await sql.unsafe('insert into schema_migrations (id) values ($1)', [f.replace(/\.sql$/, '')]);
	};
	const at = files.indexOf(`${KEPT}.sql`);
	for (const f of files.slice(0, at)) await play(f);
	before = await rowsOfBefore();
	snapBefore = await snapshot();
	for (const f of files.slice(at)) await play(f);
}, 120_000);

afterAll(async () => {
	await sql?.end({ timeout: 2 });
	await server?.stop();
	await pg?.close();
});

describe('migration 022', () => {
	it('is played in its turn, like every migration', async () => {
		const played = await sql<{ id: string }[]>`select id from schema_migrations order by applied_at, id`;
		expect(played.map((m) => `${m.id}.sql`)).toEqual(files);
	});

	it('rounds the places and the circles written before, and loses no row nor name', async () => {
		const after = await snapshot();
		expect(after.map((r) => [r.kind, r.name])).toEqual(snapBefore.map((r) => [r.kind, r.name]));
		for (const r of after) {
			if (r.lat !== null) expect(onGrid(r.lat), `${r.name} lat ${r.lat}`).toBe(true);
			if (r.lon !== null) expect(onGrid(r.lon), `${r.name} lon ${r.lon}`).toBe(true);
		}
		const byName = new Map(after.map((r) => [r.name, r]));
		expect(byName.get('Chamonix')).toMatchObject({ lat: 45.92, lon: 6.87 });
		expect(byName.get('Lyon')).toMatchObject({ lat: 45.76, lon: 4.83 });
		expect(byName.get('Autour de Lyon')).toMatchObject({ lat: 45.76, lon: 4.83 });
		expect(byName.get('Saint-Pierre')).toMatchObject({ lat: 14.74, lon: -61.18 });
		expect(byName.get('Déjà rond')).toMatchObject({ lat: 45.92, lon: 6.87 });
	});

	it('draws a circle again around its rounded centre, and compares again only the zones whose shape changed', async () => {
		const [z] = await sql<{ centre: string; radius: number }[]>`
			select ST_AsText(ST_Centroid(geom::geometry)) as centre,
				round(ST_Distance(ST_Centroid(geom::geometry)::geography, ST_ExteriorRing(geom::geometry)::geography)) as radius
			from zones where name = 'Autour de Lyon'`;
		const [lon, lat] = z.centre
			.replace(/^POINT\(|\)$/g, '')
			.split(' ')
			.map(Number);
		expect(lat).toBeCloseTo(45.76, 4);
		expect(lon).toBeCloseTo(4.83, 4);
		expect(z.radius).toBeGreaterThan(4900);
		const compared = await sql<{ name: string; baseline_done: boolean }[]>`
			select name, baseline_done from zones
			where (user_id = ${before.owner} or device_id = ${before.device}) and kind <> 'country' order by name`;
		expect(Object.fromEntries(compared.map((r) => [r.name, r.baseline_done]))).toEqual({
			'Autour de Lyon': false,
			'Déjà ronde': true,
			'Dessin rond': true,
			'Au ras': false,
			'Au ras à droite': false,
			'Au ras à gauche': false,
			'Au ras en haut': false,
			'Coin sur la ligne': false,
			Dessinée: false,
			Diagonale: false,
			'En C': false,
			'En L': false,
			'En U': false,
			'Fine bande': false,
			Ouest: false,
			Repliée: false,
			'Saint-Pierre': false,
			'Sur la ligne': false,
			'Toute petite': false,
			'Un kilomètre': false
		});
	});

	it('keeps a drawn zone as the cells of 0.01° whose inside meets the inside of the drawing, no more and no fewer', async () => {
		for (const [name, corners] of Object.entries(DRAWN_SHAPES)) {
			const old = polygonWkt(corners);
			// Every cell of the box of the kept zone, one more all round: in the kept zone exactly when it holds some of the drawing.
			// So the kept zone holds all of the drawing, and none of its cells lies beyond the drawing.
			const [cells] = await sql<{ n: number; wrong: number; lost: number; covers: boolean }[]>`
				with k as (select geom::geometry as g, ST_GeomFromText(${old}, 4326) as d from zones where name = ${name}),
				c as (
					select ST_MakeEnvelope((i::numeric / 100)::float8, (j::numeric / 100)::float8,
						((i + 1)::numeric / 100)::float8, ((j + 1)::numeric / 100)::float8, 4326) as c, g, d
					from k,
						generate_series(floor(ST_XMin(g) * 100)::int - 1, ceil(ST_XMax(g) * 100)::int) i,
						generate_series(floor(ST_YMin(g) * 100)::int - 1, ceil(ST_YMax(g) * 100)::int) j
				)
				select count(*) filter (where ST_Covers(g, c))::int as n,
					count(*) filter (where ST_Covers(g, c) <> ST_Relate(c, d, 'T********'))::int as wrong,
					(select ST_Area(ST_Difference(d, g)) from k) as lost,
					(select ST_Covers(g, d) from k) as covers
				from c`;
			expect(cells.n, name).toBeGreaterThan(0);
			expect(cells.wrong, name).toBe(0);
			expect(cells.lost, name).toBe(0);
			expect(cells.covers, name).toBe(true);
			// One polygon, every side along the grid and 0.01° long at most: read as great circles, they stay on the grid within cm.
			const [shape] = await sql<{ kind: string; valid: boolean; longest: number; slanted: number }[]>`
				select GeometryType(zones.geom::geometry) as kind, ST_IsValid(zones.geom::geometry) as valid,
					max(ST_Length(s.geom)) as longest,
					count(*) filter (where ST_X(ST_StartPoint(s.geom)) <> ST_X(ST_EndPoint(s.geom))
						and ST_Y(ST_StartPoint(s.geom)) <> ST_Y(ST_EndPoint(s.geom)))::int as slanted
				from zones, ST_DumpSegments(zones.geom::geometry) s where name = ${name}
				group by zones.geom`;
			expect(shape, name).toMatchObject({ kind: 'POLYGON', valid: true, slanted: 0 });
			expect(shape.longest, name).toBeLessThanOrEqual(0.01 + 1e-12);
		}
		// The box over Chamonix is the box of the cells it touches; the L keeps its two arms and the U its gap.
		const equals = async (name: string, wkt: string) => {
			const [{ eq }] = await sql<{ eq: boolean }[]>`
				select ST_Equals(geom::geometry, ST_GeomFromText(${wkt}, 4326)) as eq from zones where name = ${name}`;
			return eq;
		};
		expect(
			await equals('Dessinée', 'POLYGON((6.86 45.91,6.92 45.91,6.92 45.95,6.86 45.95,6.86 45.91))')
		).toBe(true);
		expect(
			await equals(
				'En L',
				'POLYGON((6.86 45.91,6.94 45.91,6.94 45.93,6.89 45.93,6.89 45.99,6.86 45.99,6.86 45.91))'
			)
		).toBe(true);
		expect(
			await equals(
				'En U',
				'POLYGON((6.86 45.91,6.94 45.91,6.94 45.99,6.92 45.99,6.92 45.94,6.88 45.94,6.88 45.99,6.86 45.99,6.86 45.91))'
			)
		).toBe(true);
		expect(await equals('Au ras', 'POLYGON((6.86 45.94,6.87 45.94,6.87 45.96,6.86 45.96,6.86 45.94))')).toBe(
			true
		);
		expect(
			await equals('Au ras à gauche', 'POLYGON((6.89 45.92,6.91 45.92,6.91 45.93,6.89 45.93,6.89 45.92))')
		).toBe(true);
		expect(
			await equals('Sur la ligne', 'POLYGON((6.86 45.91,6.88 45.91,6.88 45.92,6.86 45.92,6.86 45.91))')
		).toBe(true);
		expect(
			await equals('Au ras à droite', 'POLYGON((6.88 45.93,6.9 45.93,6.9 45.94,6.88 45.94,6.88 45.93))')
		).toBe(true);
		expect(
			await equals('Au ras en haut', 'POLYGON((6.9 45.97,6.91 45.97,6.91 45.99,6.9 45.99,6.9 45.97))')
		).toBe(true);
		expect(
			await equals(
				'En C',
				'POLYGON((6.86 45.91,6.94 45.91,6.94 45.99,6.86 45.99,6.86 45.91),(6.89 45.94,6.91 45.94,6.91 45.96,6.89 45.96,6.89 45.94))'
			)
		).toBe(true);
		// A zone drawn on the grid already is left as it was drawn.
		expect(new Map((await snapshot()).map((r) => [r.name, r.geom])).get('Dessin rond')).toBe(
			'POLYGON((6.86 45.91,6.92 45.91,6.92 45.95,6.86 45.95,6.86 45.91))'
		);
	});

	it('stops on a drawn zone across the 180th meridian, naming it, and changes nothing', async () => {
		const once = await snapshot();
		let id = '';
		await expect(
			sql.begin(async (tx) => {
				const [z] = await tx<{ id: string }[]>`
					insert into zones (id, user_id, name, kind, kinds, geom) values (gen_random_uuid(), ${before.owner}, 'Fidji',
						'polygon', '{VIGILANCE}', ST_GeogFromText('POLYGON((179.98 -17.8,-179.98 -17.8,-179.98 -17.7,179.98 -17.7,179.98 -17.8))'))
					returning id`;
				id = z.id;
				await tx.unsafe(read(`${KEPT}.sql`));
			})
		).rejects.toThrow(/180th meridian/);
		expect(id).not.toBe('');
		await expect(
			sql.begin(async (tx) => {
				await tx`
					insert into zones (id, user_id, name, kind, kinds, geom) values (${id}, ${before.owner}, 'Fidji', 'polygon',
						'{VIGILANCE}', ST_GeogFromText('POLYGON((179.98 -17.8,-179.98 -17.8,-179.98 -17.7,179.98 -17.7,179.98 -17.8))'))`;
				await tx.unsafe(read(`${KEPT}.sql`));
			})
		).rejects.toThrow(id);
		expect(await snapshot()).toEqual(once);
	});

	it('can run again: nothing changes, and nothing is compared again', async () => {
		await sql`update zones set baseline_done = true where user_id = ${before.owner} or device_id = ${before.device}`;
		const once = await snapshot();
		await sql.unsafe(read(`${KEPT}.sql`));
		expect(await snapshot()).toEqual(once);
		const [{ n }] = await sql<{ n: number }[]>`
			select count(*)::int as n from zones
			where (user_id = ${before.owner} or device_id = ${before.device}) and not baseline_done`;
		expect(n).toBe(0);
	});

	it('then refuses a point or a corner finer than 0.01°, on either axis', async () => {
		const place = (lat: number, lon: number) =>
			sql`insert into places (id, user_id, name, kind, lat, lon, radius_km, position)
				values (gen_random_uuid(), ${before.owner}, 'Fin', 'place', ${lat}, ${lon}, 5, 9)`;
		await expect(place(CHAMONIX.lat, 6.87)).rejects.toThrow(/places_point_1km/);
		await expect(place(45.92, CHAMONIX.lon)).rejects.toThrow(/places_point_1km/);
		await expect(sql`update zones set lat = ${LYON.lat} where name = 'Autour de Lyon'`).rejects.toThrow(
			/zones_point_1km/
		);
		await expect(sql`update zones set lon = ${LYON.lon} where name = 'Autour de Lyon'`).rejects.toThrow(
			/zones_point_1km/
		);
		await expect(
			sql`update zones set geom = ST_GeogFromText(${polygonWkt(SMALL)}) where name = 'Toute petite'`
		).rejects.toThrow(/zones_corners_1km/);
	});

	it('is undone by its down migration, which keeps the rounded rows', async () => {
		const rounded = await snapshot();
		await sql.unsafe(read(join('down', `${KEPT}.down.sql`)));
		const [{ cover }] = await sql<
			{ cover: number }[]
		>`select count(*)::int as cover from pg_proc where proname = 'kept_cover'`;
		expect(cover).toBe(0);
		// Every check is gone: a finer point of a place and of a zone, on either axis, and a finer corner are taken again.
		await expect(
			sql.begin(async (tx) => {
				await tx`insert into places (id, user_id, name, kind, lat, lon, radius_km, position)
					values (gen_random_uuid(), ${before.owner}, 'Fin', 'place', 45.92, ${CHAMONIX.lon}, 5, 9)`;
				await tx`update zones set lat = ${LYON.lat} where name = 'Autour de Lyon'`;
				await tx`update zones set lon = ${LYON.lon} where name = 'Autour de Lyon'`;
				await tx`update zones set geom = ST_GeogFromText(${polygonWkt(SMALL)}) where name = 'Toute petite'`;
				throw new Error('taken, then undone');
			})
		).rejects.toThrow('taken, then undone');
		expect(await snapshot()).toEqual(rounded);
		const [{ n }] = await sql<{ n: number }[]>`
			select count(*)::int as n from schema_migrations where id = ${KEPT}`;
		expect(n).toBe(0);
		await sql.unsafe(read(`${KEPT}.sql`));
		await sql.unsafe('insert into schema_migrations (id) values ($1)', [KEPT]);
	});
});

describe('one rule of rounding, in the database and in the site', () => {
	it('every half of a hundredth of a degree, negatives included, rounds the same in SQL and in roundKeptDeg', async () => {
		// From -180.005 to 180.005, each half (k + 0.5) / 100 as a client writes it, and its float neighbours.
		const halves: number[] = [];
		for (let k = -18001; k <= 18000; k++) {
			const v = Number(((2 * k + 1) / 200).toFixed(3));
			halves.push(v, v + 1e-12, v - 1e-12);
		}
		const [row] = await sql<{ db: number[] }[]>`
			select array_agg(round(v::numeric, 2)::float8 order by i) as db
			from unnest(${halves}::float8[]) with ordinality as t(v, i)`;
		const differ = halves.filter((v, i) => row.db[i] !== roundKeptDeg(v));
		expect(differ).toEqual([]);
		expect(roundKeptDeg(-1.445)).toBe(-1.45);
		expect(roundKeptDeg(43.665)).toBe(43.67);
	});
});

describe('every write keeps a point to 0.01°', () => {
	it('a place added, merged, moved, and the home', async () => {
		const owner = await user('Écrit');
		const id = await addPlace(sql, owner, { name: 'Chamonix', ...CHAMONIX, radiusKm: 10, profile: null });
		await mergePlaces(sql, owner, [{ name: 'Lyon', ...LYON, radiusKm: 10, profile: null }]);
		await setHome(sql, owner, { name: 'Maison', ...SAINT_PIERRE, radiusKm: 5, profile: null });
		let rows = await sql<{ name: string; lat: number; lon: number }[]>`
			select name, lat, lon from places where user_id = ${owner} order by name`;
		expect(rows).toEqual([
			{ name: 'Chamonix', lat: 45.92, lon: 6.87 },
			{ name: 'Lyon', lat: 45.76, lon: 4.83 },
			{ name: 'Maison', lat: 14.74, lon: -61.18 }
		]);
		await updatePlace(sql, owner, id, {
			name: 'Chamonix',
			lat: 45.91567,
			lon: 6.86333,
			radiusKm: 10,
			profile: null
		});
		rows = await sql<{ name: string; lat: number; lon: number }[]>`
			select name, lat, lon from places where id = ${id}`;
		expect(rows).toEqual([{ name: 'Chamonix', lat: 45.92, lon: 6.86 }]);
	});

	it('a circle zone and a drawn zone of an account', async () => {
		const owner = await user('Zones');
		const common = { minLevel: 'YELLOW' as const, kinds: ['VIGILANCE' as const], profile: null };
		await addZone(sql, owner, { ...common, name: 'Cercle', kind: 'circle', ...CHAMONIX, radiusKm: 5 });
		await addZone(sql, owner, {
			...common,
			name: 'Dessin',
			kind: 'polygon',
			corners: DRAWN
		});
		// A shape inside one cell, and one the grid flattens: kept as migration 022 kept those of before, not refused.
		await addZone(sql, owner, { ...common, name: 'Petit dessin', kind: 'polygon', corners: SMALL });
		await addZone(sql, owner, { ...common, name: 'À l’ouest', kind: 'polygon', corners: WEST });
		await addZone(sql, owner, { ...common, name: 'Repli', kind: 'polygon', corners: CROSSED });
		await addZone(sql, owner, { ...common, name: 'L', kind: 'polygon', corners: L_SHAPE });
		await addZone(sql, owner, { ...common, name: 'Diagonale', kind: 'polygon', corners: DIAGONAL });
		await addZone(sql, owner, { ...common, name: 'U', kind: 'polygon', corners: U_SHAPE });
		// Across the 180th meridian, or within 0.01° of it: refused, with its own message (« zones.err.meridian »); one cell
		// further from it, taken.
		for (const corners of [
			[
				[179.98, -17.8],
				[-179.98, -17.8],
				[-179.98, -17.7]
			],
			[
				[179.981, -17.8],
				[179.995, -17.8],
				[179.995, -17.7]
			],
			[
				[-179.995, -17.8],
				[-179.981, -17.8],
				[-179.981, -17.7]
			]
		] as [number, number][][])
			await expect(
				addZone(sql, owner, { ...common, name: 'Fidji', kind: 'polygon', corners })
			).rejects.toMatchObject({ code: 'meridian' });
		await addZone(sql, owner, {
			...common,
			name: 'Près de Fidji',
			kind: 'polygon',
			corners: [
				[179.981, -17.8],
				[179.989, -17.8],
				[179.989, -17.7]
			]
		});
		// A shape that crosses itself as drawn is refused, as before.
		await expect(
			addZone(sql, owner, {
				...common,
				name: 'Papillon',
				kind: 'polygon',
				corners: [
					[6.861, 45.911],
					[6.899, 45.939],
					[6.899, 45.911],
					[6.861, 45.939]
				]
			})
		).rejects.toMatchObject({ code: 'polygon' });
		await addZone(sql, owner, { ...common, name: 'Bande', kind: 'polygon', corners: SLIVER });
		const rows = await sql<{ name: string; lat: number | null; lon: number | null; geom: string }[]>`
			select name, lat, lon, ST_AsText(geom::geometry) as geom from zones where user_id = ${owner} order by name`;
		const byName = new Map(rows.map((r) => [r.name, r]));
		expect(byName.get('Cercle')).toMatchObject({ lat: 45.92, lon: 6.87 });
		const migrated = new Map((await snapshot()).map((r) => [r.name, r.geom]));
		expect(byName.get('Dessin')?.geom).toBe(migrated.get('Dessinée'));
		expect(byName.get('Petit dessin')?.geom).toBe(migrated.get('Toute petite'));
		expect(byName.get('Bande')?.geom).toBe(migrated.get('Fine bande'));
		expect(byName.get('À l’ouest')?.geom).toBe(migrated.get('Ouest'));
		expect(byName.get('Repli')?.geom).toBe(migrated.get('Repliée'));
		expect(byName.get('L')?.geom).toBe(migrated.get('En L'));
		expect(byName.get('Diagonale')?.geom).toBe(migrated.get('Diagonale'));
		expect(byName.get('U')?.geom).toBe(migrated.get('En U'));
		expect(byName.has('Fidji')).toBe(false);
		expect(byName.has('Près de Fidji')).toBe(true);
		expect(byName.has('Papillon')).toBe(false);
		// The list gives a drawn zone's surface: the box 6.86-6.92 × 45.91-45.95 is some 20.6 km²; none for a circle.
		const listed = new Map((await listZones(sql, owner)).map((z) => [z.name, z]));
		expect(listed.get('Dessin')?.km2).toBeGreaterThan(20.3);
		expect(listed.get('Dessin')?.km2).toBeLessThan(20.9);
		expect(listed.get('Cercle')?.km2).toBeNull();
		// The list leaves the corners of a drawn zone out; the map of the zone (getZone) and the export load them.
		expect(listed.get('Dessin')?.corners).toBeNull();
		const dessin = listed.get('Dessin')!;
		const shown = await getZone(sql, owner, dessin.id);
		expect(shown).toMatchObject({ name: 'Dessin', km2: dessin.km2, box: null });
		expect(shown?.corners).toHaveLength(20);
		expect(shown?.corners).toContainEqual([6.86, 45.91]);
		const exported = ((await exportUser(sql, owner)).zones as Zone[]).find((z) => z.id === dessin.id);
		expect(exported?.corners).toEqual(shown?.corners);
		expect(await getZone(sql, await user('Autre'), dessin.id)).toBeNull();
		expect(await getZone(sql, owner, 'not-a-zone')).toBeNull();
		const [{ box }] = await sql<{ box: boolean }[]>`
			select ST_Equals(geom::geometry, ST_MakeEnvelope(6.86, 45.91, 6.92, 45.95, 4326)) as box
			from zones where user_id = ${owner} and name = 'Dessin'`;
		expect(box).toBe(true);
		// What is stored is what the check wants, to the last bit (ST_SnapToGrid).
		const [{ n }] = await sql<{ n: number }[]>`
			select count(*)::int as n from zones where user_id = ${owner} and kind = 'polygon'
				and ST_OrderingEquals(geom::geometry, ST_SnapToGrid(geom::geometry, 0, 0, 0.01, 0.01))`;
		expect(n).toBe(9);
	});

	it('a drawn zone keeps what it matched until now, its sides read as great circles, and is kept as it is once kept', async () => {
		// A box of 1° on the grid at 46°N: its top side, a great circle, bows about 120 m north of 46.00 in its middle, and was
		// matched so; its bottom side bows inside. The kept zone takes the row of cells above the top, and nothing else.
		const box = 'POLYGON((6 45,7 45,7 46,6 46,6 45))';
		const [r] = await sql<
			{ before: boolean; after: boolean; covers: boolean; ymax: number; ymin: number; again: boolean }[]
		>`
			with b as (select ST_GeomFromText(${box}, 4326) as d),
			k as (select d, kept_cover(d) as k from b)
			select ST_Covers(d::geography, ST_Point(6.5, 46.0009, 4326)::geography) as before,
				ST_Covers(k, ST_Point(6.5, 46.0009, 4326)) as after, ST_Covers(k, d) as covers,
				ST_YMax(k) as ymax, ST_YMin(k) as ymin, ST_Equals(kept_cover(k), k) as again
			from k`;
		expect(r).toMatchObject({ before: true, after: true, covers: true, ymax: 46.01, ymin: 45, again: true });
		// A box of 0.2° on the grid: its top side bows by about 5 m, less than the 0.0001° taken off the great circles. It is kept
		// as it was drawn, with no row above.
		const [{ same }] = await sql<{ same: boolean }[]>`
			select ST_Equals(kept_cover(d), d) as same
			from (select ST_GeomFromText('POLYGON((6.8 45.8,7 45.8,7 46,6.8 46,6.8 45.8))', 4326) as d) b`;
		expect(same).toBe(true);
	});

	it('kept_cover keeps a large drawing in seconds, cutting its border in pieces: a little larger, its corners along the grid', async () => {
		// A diamond over Africa, its sides across the grid: about 7 million km², far beyond what the site takes (refused at once:
		// below), and which the migration could meet.
		const diamond: [number, number][] = [
			[20, -17],
			[37, 0],
			[20, 17],
			[3, 0]
		];
		// The same in the north: its sides below bow inside as great circles, so its border keeps them as drawn, long and
		// slanted, and only cutting them in pieces of 0.01° keeps the cells looked at to the border.
		const north: [number, number][] = [
			[20, 13],
			[37, 30],
			[20, 47],
			[3, 30]
		];
		const owner = await user('Grande');
		const common = { minLevel: 'YELLOW' as const, kinds: ['VIGILANCE' as const], profile: null };
		const t0 = Date.now();
		for (const corners of [diamond, north])
			await expect(
				addZone(sql, owner, { ...common, name: 'Grande', kind: 'polygon', corners })
			).rejects.toMatchObject({ code: 'extent' });
		expect(Date.now() - t0).toBeLessThan(2_000);
		const t1 = Date.now();
		const kept = [];
		for (const corners of [diamond, north]) {
			const [k] = await sql<{ drawn: number; kept: number; corners: number }[]>`
				select ST_Area(d::geography) / 1e6 as drawn, ST_Area(k::geography) / 1e6 as kept, ST_NPoints(k) as corners
				from (select d, kept_cover(d) as k from (select ST_GeomFromText(${polygonWkt(corners)}, 4326) as d) s) t`;
			kept.push(k);
		}
		expect(Date.now() - t1).toBeLessThan(60_000);
		expect(kept[0].drawn).toBeGreaterThan(5_000_000);
		expect(kept[0].kept).toBeGreaterThan(kept[0].drawn);
		expect(kept[0].kept / kept[0].drawn).toBeLessThan(1.01);
		expect(kept[0].corners).toBeGreaterThan(1000);
	}, 120_000);

	it('the largest drawing the site takes is kept in seconds; one kept with more corners is refused with its own message', async () => {
		const owner = await user('Bornes');
		const common = { minLevel: 'YELLOW' as const, kinds: ['VIGILANCE' as const], profile: null };
		const box = (x: number, y: number, side: number): [number, number][] => [
			[x, y],
			[x + side, y],
			[x + side, y + side],
			[x, y + side]
		];
		// A box of 9.9° off the grid at 40°N, some 870 000 km²: under 4 000 corners kept, taken (1.6 s on PGlite here).
		const t0 = Date.now();
		await addZone(sql, owner, {
			...common,
			name: 'Grande boîte',
			kind: 'polygon',
			corners: box(0.005, 40.005, 9.9)
		});
		expect(Date.now() - t0).toBeLessThan(10_000);
		const [taken] = await listZones(sql, owner);
		expect(taken.km2).toBeGreaterThan(860_000);
		expect(taken.km2).toBeLessThan(870_000);
		const shown = await getZone(sql, owner, taken.id);
		expect(shown?.corners?.length).toBeLessThanOrEqual(MAX_KEPT_CORNERS);
		expect(shown?.corners?.length).toBeGreaterThan(3_900);
		expect(shown?.box).toBeNull();
		// Under the border allowed, but more than 4 000 corners once kept: a box of 11°, a diamond of 11.2° across.
		const diamond: [number, number][] = [
			[10, 39.4],
			[15.6, 45],
			[10, 50.6],
			[4.4, 45]
		];
		for (const corners of [box(0.005, 40.005, 11), diamond]) {
			expect(borderDeg(corners)).toBeLessThanOrEqual(MAX_BORDER_DEG);
			await expect(
				addZone(sql, owner, { ...common, name: 'Trop de coins', kind: 'polygon', corners })
			).rejects.toMatchObject({ code: 'corners' });
		}
		expect(await listZones(sql, owner)).toHaveLength(1);
	}, 120_000);

	it('a drawing that keeping cannot finish in time, or cannot keep as one piece, is refused as too far, never an error', async () => {
		const owner = await user('Délai');
		const common = { minLevel: 'YELLOW' as const, kinds: ['VIGILANCE' as const], profile: null };
		// PGlite does not stop a statement at statement_timeout (pg_sleep(2) under 300 ms ran 2 s): the errors PostgreSQL gives
		// are played by the transaction, the checks before it run on the database.
		for (const error of [
			{ code: '57014', message: 'canceling statement due to statement timeout' },
			{ code: 'P0001', message: 'kept_cover: MULTIPOLYGON for a drawing of 5 corners' }
		]) {
			const failing = Object.assign((...args: Parameters<typeof sql>) => sql(...args), sql, {
				begin: async () => {
					throw Object.assign(new Error(error.message), error);
				}
			}) as unknown as typeof sql;
			await expect(
				addZone(failing, owner, { ...common, name: 'Lente', kind: 'polygon', corners: DRAWN })
			).rejects.toMatchObject({ code: 'extent' });
		}
		// Any other error stays one.
		const broken = Object.assign((...args: Parameters<typeof sql>) => sql(...args), sql, {
			begin: async () => {
				throw Object.assign(new Error('kept_cover: no valid cover'), { code: 'XX000' });
			}
		}) as unknown as typeof sql;
		await expect(
			addZone(broken, owner, { ...common, name: 'Lente', kind: 'polygon', corners: DRAWN })
		).rejects.toThrow('no valid cover');
		// An exception raised by something else than kept_cover stays an error too.
		const other = Object.assign((...args: Parameters<typeof sql>) => sql(...args), sql, {
			begin: async () => {
				throw Object.assign(new Error('another check stopped it'), { code: 'P0001' });
			}
		}) as unknown as typeof sql;
		await expect(
			addZone(other, owner, { ...common, name: 'Lente', kind: 'polygon', corners: DRAWN })
		).rejects.toThrow('another check stopped it');
		// A circle out of time does no keeping: the server was slow, said as such.
		const slow = Object.assign((...args: Parameters<typeof sql>) => sql(...args), sql, {
			begin: async () => {
				throw Object.assign(new Error('canceling statement due to statement timeout'), { code: '57014' });
			}
		}) as unknown as typeof sql;
		await expect(
			addZone(slow, owner, { ...common, name: 'Lente', kind: 'circle', lat: 45.92, lon: 6.87, radiusKm: 5 })
		).rejects.toMatchObject({ code: 'slow' });
		expect(await listZones(sql, owner)).toEqual([]);
	});

	it('a drawn zone kept before the bound on corners, with more, shows its surface and its box on its page, not its corners', async () => {
		// A staircase of 2 100 steps of 0.01° from (10, 40) to (31, 61), written as migration 022 keeps a zone: 4 203 corners on
		// the grid, more than the site keeps from now on.
		const owner = await user('Ancienne');
		const [{ id, corners }] = await sql<{ id: string; corners: number }[]>`
			with steps as (
				select ST_MakeLine(p order by n) as line from (
					select 0 as n, ST_MakePoint(10, 40) as p
					union all
					select 2 * k + 1, ST_MakePoint(((1000 + k)::numeric / 100)::float8, ((4001 + k)::numeric / 100)::float8)
					from generate_series(0, 2099) k
					union all
					select 2 * k + 2, ST_MakePoint(((1001 + k)::numeric / 100)::float8, ((4001 + k)::numeric / 100)::float8)
					from generate_series(0, 2099) k
					union all
					select 5000, ST_MakePoint(31, 40)
					union all
					select 5001, ST_MakePoint(10, 40)
				) points
			)
			insert into zones (id, user_id, name, kind, kinds, geom)
			select gen_random_uuid(), ${owner}, 'Escalier', 'polygon', '{VIGILANCE}',
				ST_SetSRID(ST_MakePolygon(line), 4326)::geography(Polygon, 4326)
			from steps
			returning id, ST_NPoints(geom::geometry) as corners`;
		expect(corners).toBeGreaterThan(MAX_KEPT_CORNERS);
		const shown = await getZone(sql, owner, id);
		expect(shown).toMatchObject({ name: 'Escalier', kind: 'polygon', corners: null, box: [10, 40, 31, 61] });
		expect(shown?.km2).toBeGreaterThan(1_000_000);
		const [listed] = await listZones(sql, owner);
		expect(listed).toMatchObject({ id, corners: null, km2: shown?.km2 });
		// The export holds everything the account holds.
		const exported = ((await exportUser(sql, owner)).zones as Zone[]).find((z) => z.id === id);
		expect(exported?.corners).toHaveLength(corners - 1);
	});

	it('keeps any shape the site takes, drawn at random: triangles, quadrilaterals and zigzags, corners on the grid lines or not', async () => {
		// A fixed seed (mulberry32): the same 1 200 shapes on every run. A corner is drawn to 0.001°, as the site reads it, and one
		// coordinate in three lies on a line of the grid, as a corner put on a cell's edge: the ring of what is kept may then start
		// on a corner of the drawing that is not one of the grid, which the rebuilt ring drops (Fable's triangle, fixed below).
		let seed = 20261221;
		const random = () => {
			seed = (seed + 0x6d2b79f5) | 0;
			let r = Math.imul(seed ^ (seed >>> 15), 1 | seed);
			r = (r + Math.imul(r ^ (r >>> 7), 61 | r)) ^ r;
			return ((r ^ (r >>> 14)) >>> 0) / 4294967296;
		};
		const coord = (v: number) => (random() < 1 / 3 ? Math.round(v * 100) / 100 : Math.round(v * 1000) / 1000);
		const around = (lon: number, lat: number, size: number): [number, number] => [
			coord(lon + (random() - 0.5) * size),
			coord(lat + (random() - 0.5) * size)
		];
		const shapes: [string, [number, number][]][] = [
			// Its first corner is on a line of the grid: the ring of what is kept started there and was not closed again.
			[
				'Fable',
				[
					[2.2, 46.222],
					[2.255, 46.165],
					[2.27, 46.3]
				]
			],
			// Its side from (41.07, -12.713) to (41.1, -12.704) runs 4.5e-16° above the corner (41.08, -12.71) of a cell, as
			// the numbers are stored: GEOS finds no inside shared with that cell, nor any difference, but ST_Covers sees it.
			[
				'sliver',
				[
					[41.1, -12.704],
					[41.07, -12.713],
					[41.08, -12.736],
					[41.109, -12.71]
				]
			]
		];
		for (let i = 0; i < 1_200; i++) {
			const lon = -170 + random() * 340;
			const lat = -80 + random() * 160;
			// Mostly small, as people draw, some up to 1°.
			const size = random() < 0.95 ? 0.005 + random() * 0.3 : 0.3 + random() * 0.7;
			const kind = i % 3;
			if (kind === 0)
				shapes.push([
					`triangle ${i}`,
					[around(lon, lat, size), around(lon, lat, size), around(lon, lat, size)]
				]);
			else if (kind === 1) {
				// Four corners taken around the centre in turn: a quadrilateral, convex or not, that does not cross itself.
				const turn = random() * Math.PI * 2;
				shapes.push([
					`quadrilatère ${i}`,
					[0, 1, 2, 3].map((k) => {
						const a = turn + (k * Math.PI) / 2 + (random() - 0.5) * 1.2;
						const r = (size / 2) * (0.2 + random() * 0.8);
						return [coord(lon + r * Math.cos(a)), coord(lat + r * Math.sin(a))] as [number, number];
					})
				]);
			} else {
				// A comb: teeth along the bottom of a band.
				const teeth = 2 + Math.floor(random() * 8);
				const w = size;
				const h = size * (0.3 + random() * 0.7);
				const ring: [number, number][] = [];
				for (let k = 0; k <= teeth; k++) {
					ring.push([coord(lon + (w * k) / teeth), coord(lat)]);
					if (k < teeth)
						ring.push([coord(lon + (w * (k + 0.5)) / teeth), coord(lat + h * (0.3 + random() * 0.6))]);
				}
				ring.push([coord(lon + w), coord(lat + h)], [coord(lon), coord(lat + h)]);
				shapes.push([`zigzag ${i}`, ring]);
			}
		}
		let kept = 0;
		let strict = 0;
		const failed: string[] = [];
		for (const [name, corners] of shapes) {
			if (borderDeg(corners) > MAX_BORDER_DEG) continue;
			const wkt = polygonWkt(corners);
			try {
				// Held up to 1e-9° (0.1 mm): a side may pass a corner of a cell by less than the numbers can say (the
				// sliver above); strict counts the shapes ST_Covers holds as they are.
				const [r] = await sql<
					{ valid: boolean; done: boolean; covers: boolean; strict: boolean; one: boolean; grid: boolean }[]
				>`
					with d as (select ST_GeomFromText(${wkt}, 4326) as g),
					k as (select g, case when ST_IsValid(g) then kept_cover(g) end as k from d)
					select ST_IsValid(g) as valid, k is not null as done,
						coalesce(ST_Covers(ST_Buffer(k, 1e-9, 'join=mitre'), g), false) as covers,
						coalesce(ST_Covers(k, g), false) as strict,
						coalesce(GeometryType(k) = 'POLYGON' and ST_IsValid(k), false) as one,
						coalesce(ST_OrderingEquals(k, ST_SnapToGrid(k, 0, 0, 0.01, 0.01)), false) as grid
					from k`;
				if (!r.valid) continue;
				kept++;
				if (r.strict) strict++;
				if (!r.done || !r.covers || !r.one || !r.grid) failed.push(`${name} ${wkt} ${JSON.stringify(r)}`);
			} catch (e) {
				failed.push(`${name} ${wkt} ${(e as Error).message}`);
			}
		}
		expect(failed).toEqual([]);
		expect(kept).toBeGreaterThanOrEqual(1_000);
		expect(kept - strict).toBeLessThanOrEqual(kept / 100);
	}, 300_000);

	it('keeps a drawing at 0.01° from the 180th meridian exactly, on either side, and none nearer', async () => {
		const at = (west: number, east: number): [number, number][] => [
			[west, -17.8],
			[east, -17.8],
			[east, -17.7]
		];
		const kept = async (corners: [number, number][]) => {
			const [{ k }] = await sql<{ k: boolean }[]>`
				select kept_cover(ST_GeomFromText(${polygonWkt(corners)}, 4326)) is not null as k`;
			return k;
		};
		expect(await kept(at(179.98, 179.99))).toBe(true);
		expect(await kept(at(179.98, 179.991))).toBe(false);
		expect(await kept(at(-179.99, -179.98))).toBe(true);
		expect(await kept(at(-179.991, -179.98))).toBe(false);
		// The site, by the same rule.
		const owner = await user('Au ras');
		const common = { minLevel: 'YELLOW' as const, kinds: ['VIGILANCE' as const], profile: null };
		for (const corners of [at(179.98, 179.99), at(-179.99, -179.98)])
			await addZone(sql, owner, { ...common, name: 'Au ras de Fidji', kind: 'polygon', corners });
		for (const corners of [at(179.98, 179.991), at(-179.991, -179.98)])
			await expect(
				addZone(sql, owner, { ...common, name: 'Fidji', kind: 'polygon', corners })
			).rejects.toMatchObject({ code: 'meridian' });
		expect(await listZones(sql, owner)).toHaveLength(2);
	});

	it('a drawing whose border runs too far is refused before any cell is looked at, with its own message', async () => {
		const owner = await user('Trop loin');
		const common = { minLevel: 'YELLOW' as const, kinds: ['VIGILANCE' as const], profile: null };
		const shapes: [number, number][][] = [
			// A band of 180°: kept_cover finds no cover of one piece (its sides join points facing each other across the Earth).
			[
				[-90, 10],
				[90, 10],
				[90, 11],
				[-90, 11]
			],
			// Bands of 179° and of 170° at 84°N, under 5 million km²: kept_cover took more than 75 s on each.
			[
				[-89, 10],
				[90, 10],
				[90, 11],
				[-89, 11]
			],
			[
				[-85, 84],
				[85, 84],
				[85, 84.5],
				[-85, 84.5]
			],
			// A side between two points facing each other.
			[
				[-90, 10],
				[90, -10],
				[90, 10]
			]
		];
		// A band of 20° by 0.1° at 46°N runs 40.2° as drawn, but its long sides read as great circles bow 1° to the north: kept,
		// it would run some 77° across the grid. Refused by the database's count, still before any cell.
		const band: [number, number][] = [
			[0, 46],
			[20, 46],
			[20, 46.1],
			[0, 46.1]
		];
		const t0 = Date.now();
		for (const corners of shapes) {
			expect(borderDeg(corners)).toBeGreaterThan(MAX_BORDER_DEG);
			await expect(
				addZone(sql, owner, { ...common, name: 'Trop loin', kind: 'polygon', corners })
			).rejects.toMatchObject({ code: 'extent' });
		}
		expect(borderDeg(band)).toBeLessThan(MAX_BORDER_DEG);
		await expect(
			addZone(sql, owner, { ...common, name: 'Trop loin', kind: 'polygon', corners: band })
		).rejects.toMatchObject({ code: 'extent' });
		expect(Date.now() - t0).toBeLessThan(2_000);
		expect(await listZones(sql, owner)).toHaveLength(0);
	});

	it('the places of a device, the same zone when the app sends the same place again', async () => {
		const input = {
			token: 'token-' + 'a'.repeat(140),
			lang: 'fr' as const,
			timeZone: null,
			quietHours: false,
			places: [{ name: 'Saint-Pierre', ...SAINT_PIERRE, radiusKm: 5, minLevel: 'YELLOW' as const }]
		};
		const secret = await registerAppDevice(sql, input, 100);
		const [first] = await sql<{ id: string; lat: number; lon: number }[]>`
			select z.id, z.lat, z.lon from zones z join app_devices d on d.id = z.device_id where d.fcm_token = ${input.token}`;
		expect(first).toMatchObject({ lat: 14.74, lon: -61.18 });
		expect(await updateAppDevice(sql, secret, input)).toBe(true);
		const again = await sql<{ id: string }[]>`
			select z.id from zones z join app_devices d on d.id = z.device_id where d.fcm_token = ${input.token}`;
		expect(again.map((z) => z.id)).toEqual([first.id]);
		const [device] = await sql<{ id: string }[]>`select id from app_devices where fcm_token = ${input.token}`;
		expect(await listAppPlaces(sql, device.id)).toMatchObject([{ lat: 14.74, lon: -61.18 }]);
	});

	it('roundKeptDeg puts any value on the grid the database checks', async () => {
		const values = [45.125, -61.175, 0.005, -0.004, 179.995, 44.650000000000006, 6.86942];
		const [row] = await sql<{ ok: boolean[] }[]>`
			select array_agg(v = round(v::numeric, 2)::float8) as ok
			from unnest(${values.map(roundKeptDeg)}::float8[]) as v`;
		expect(row.ok.every(Boolean)).toBe(true);
		expect(Object.is(roundKeptDeg(-0.004), 0)).toBe(true);
	});
});

describe('a zone moved by the rounding', () => {
	it('still catches an alert at the point it had, even of 1 km and at the worst corner of its cell', async () => {
		// A hazard of about 150 m around the point the zone had before the rounding (the equator: the widest cell).
		const d = 0.0013;
		const around = (p: { lat: number; lon: number }) => ({
			type: 'Polygon' as const,
			coordinates: [
				[
					[p.lon - d, p.lat - d],
					[p.lon + d, p.lat - d],
					[p.lon + d, p.lat + d],
					[p.lon - d, p.lat + d],
					[p.lon - d, p.lat - d]
				]
			]
		});
		const zones = await sql<ZoneRow[]>`
			select z.id, z.user_id, z.device_id, z.name, z.kind, z.lat, z.lon, z.country, z.area, z.min_level, z.kinds,
				z.baseline_done, z.radius_km, z.checked_at,
				array[st_xmin(z.geom::geometry), st_ymin(z.geom::geometry), st_xmax(z.geom::geometry), st_ymax(z.geom::geometry)] as box,
				'fr' as lang, false as quiet_hours, null as time_zone
			from zones z where z.name in ('Un kilomètre', 'Autour de Lyon', 'Saint-Pierre')
				and (z.user_id = ${before.owner} or z.device_id = ${before.device})`;
		expect(zones).toHaveLength(3);
		const alertAt = (key: string, p: { lat: number; lon: number }): Alert => ({
			key,
			kind: 'VIGILANCE',
			level: 'ORANGE',
			cc: null,
			areaSlug: null,
			url: '',
			geometry: around(p),
			box: [p.lon - d, p.lat - d, p.lon + d, p.lat + d],
			expiresAt: new Date(Date.now() + 3_600_000),
			title: () => key
		});
		const alerts = [
			alertAt('equateur', EQUATOR),
			alertAt('lyon', LYON),
			alertAt('saint-pierre', SAINT_PIERRE)
		];
		const pairs = await matchZones(sql, zones, alerts);
		const caught = pairs.map(([z, a]) => `${z.name}:${a.key}`).sort();
		expect(caught).toEqual(['Autour de Lyon:lyon', 'Saint-Pierre:saint-pierre', 'Un kilomètre:equateur']);
	});
});
