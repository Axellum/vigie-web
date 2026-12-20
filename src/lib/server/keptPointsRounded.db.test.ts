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
import { keptBox, polygonWkt, roundKeptDeg } from '#lib/zones.js';
import { listAppPlaces, registerAppDevice, updateAppDevice } from './appDevices';
import { matchZones, type Alert, type ZoneRow } from './notify';
import { addPlace, mergePlaces, setHome, updatePlace } from './savedPlaces';
import { addZone } from './zones';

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
// Drawn zones: a box over Chamonix whose low corners lie more than half a hundredth above the grid (moved out, not to the
// nearest), a triangle west of Brest (negative longitudes), a triangle inside one cell of 0.01°, and a thin band that the grid
// flattens to a line.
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
				ST_GeogFromText('POLYGON((6.86 45.91, 6.92 45.91, 6.92 45.95, 6.86 45.95, 6.86 45.91))'))`,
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
			polygonWkt(CROSSED)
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
	for (const f of files.filter((f) => f !== `${KEPT}.sql`)) {
		await sql.unsafe(read(f));
		await sql.unsafe('insert into schema_migrations (id) values ($1)', [f.replace(/\.sql$/, '')]);
	}
	before = await rowsOfBefore();
	snapBefore = await snapshot();
	await sql.unsafe(read(`${KEPT}.sql`));
	await sql.unsafe('insert into schema_migrations (id) values ($1)', [KEPT]);
}, 120_000);

afterAll(async () => {
	await sql?.end({ timeout: 2 });
	await server?.stop();
	await pg?.close();
});

describe('migration 022', () => {
	it('is the last migration', () => {
		expect(files.at(-1)).toBe(`${KEPT}.sql`);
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
			Dessinée: false,
			'Fine bande': false,
			Ouest: false,
			Repliée: false,
			'Saint-Pierre': false,
			'Toute petite': false,
			'Un kilomètre': false
		});
	});

	it('moves the corners of a drawn zone out to the grid, and a shape it would flatten is the box of 0.01° around it', async () => {
		const after = new Map((await snapshot()).map((r) => [r.name, r.geom]));
		expect(after.get('Dessinée')).toBe('POLYGON((6.86 45.91,6.92 45.91,6.92 45.95,6.86 45.95,6.86 45.91))');
		expect(after.get('Toute petite')).toBe('POLYGON((6.86 45.91,6.87 45.91,6.87 45.92,6.86 45.91))');
		expect(after.get('Fine bande')).toBe('POLYGON((6.86 45.91,6.86 45.92,6.87 45.92,6.87 45.91,6.86 45.91))');
		expect(after.get('Ouest')).toBe('POLYGON((-4.5 48.38,-4.46 48.38,-4.46 48.41,-4.5 48.38))');
		expect(after.get('Repliée')).toBe('POLYGON((6.86 45.91,6.86 45.99,6.96 45.99,6.96 45.91,6.86 45.91))');
		expect(after.get('Dessin rond')).toBe(
			'POLYGON((6.86 45.91,6.92 45.91,6.92 45.95,6.86 45.95,6.86 45.91))'
		);
		// Each still covers what was drawn.
		for (const name of ['Dessinée', 'Ouest', 'Repliée', 'Toute petite', 'Fine bande']) {
			const old = snapBefore.find((r) => r.name === name)!.geom!;
			const [{ covers }] = await sql<{ covers: boolean }[]>`
				select ST_Covers(geom::geometry, ST_GeomFromText(${old}, 4326)) as covers from zones where name = ${name}`;
			expect(covers, name).toBe(true);
		}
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

	it('the box of a drawn zone floors and ceils as SQL does, on and off the grid, negatives included', async () => {
		const values: number[] = [];
		for (let k = -18000; k <= 18000; k += 7)
			values.push(k / 100, k / 100 + 0.0037, k / 100 - 0.0061, k / 100 + 1e-12);
		const [row] = await sql<{ lo: number[]; hi: number[] }[]>`
			select array_agg((floor(v::numeric * 100) / 100)::float8 order by i) as lo,
				array_agg((ceil(v::numeric * 100) / 100)::float8 order by i) as hi
			from unnest(${values}::float8[]) with ordinality as t(v, i)`;
		const differ = values.filter((v, i) => {
			const [[lo], , [hi]] = keptBox([[v, v]]);
			return lo !== row.lo[i] || hi !== row.hi[i];
		});
		expect(differ).toEqual([]);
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
		expect(byName.has('Papillon')).toBe(false);
		expect(byName.get('Dessin')?.geom).toBe(
			'POLYGON((6.86 45.91,6.92 45.91,6.92 45.95,6.86 45.95,6.86 45.91))'
		);
		// What is stored is what the check wants, to the last bit (ST_SnapToGrid).
		const [{ n }] = await sql<{ n: number }[]>`
			select count(*)::int as n from zones where user_id = ${owner} and kind = 'polygon'
				and ST_OrderingEquals(geom::geometry, ST_SnapToGrid(geom::geometry, 0, 0, 0.01, 0.01))`;
		expect(n).toBe(5);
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
