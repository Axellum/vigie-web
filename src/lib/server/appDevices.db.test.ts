// The bells of the Android app (appDevices.ts) against a real schema: every migration applied to PostgreSQL with
// PostGIS (PGlite, in memory, reached through the PostgreSQL protocol like the site does), then what a device keeps,
// how its places follow the app, what is sent to it, when it is forgotten, and the way back of 009.
import { createHash, generateKeyPairSync } from 'node:crypto';
import { mkdtempSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest';

const env: Record<string, string | undefined> = {};
vi.mock('$app/env/private', () => ({
	get VIGIE_FCM_SERVICE_ACCOUNT() {
		return env.VIGIE_FCM_SERVICE_ACCOUNT;
	},
	get VIGIE_FCM_BASE_URL() {
		return env.VIGIE_FCM_BASE_URL;
	}
}));

const {
	AppDeviceError,
	bearer,
	deviceBySecret,
	listAppPlaces,
	parseAppDevice,
	registerAppDevice,
	removeAppDevice,
	sendToDevice,
	updateAppDevice
} = await import('./appDevices');
const { cleanUp } = await import('./accounts');
const { resetFcm } = await import('./fcm');
const { MAX_ZONES } = await import('../zones');

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const read = (...p: string[]) => readFileSync(join(MIGRATIONS, ...p), 'utf-8');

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

let serial = 0;
/** A registration token as FCM gives them; `mark` lands in it (the fake FCM below reads it). */
const token = (mark = 'ok') => `${mark}${++serial}:APA91b${'x'.repeat(140)}`;
// Lorient and Corte, never a real person's place.
const lorient = { name: 'Lorient', lat: 47.7483, lon: -3.3702 };
const corte = { name: 'Corte', lat: 42.3061, lon: 9.1503, radiusKm: 25, minLevel: 'RED' };
const device = (places: unknown[], extra: Record<string, unknown> = {}) => {
	const parsed = parseAppDevice({ token: token(), places, ...extra });
	if (parsed instanceof AppDeviceError) throw parsed;
	return parsed;
};
const idOf = async (secret: string) => (await deviceBySecret(sql, secret))!.id;
const zonesOf = (id: string) =>
	sql<{ id: string; name: string; baseline_done: boolean; kinds: string[]; has_geom: boolean }[]>`
		select id, name, baseline_done, kinds, geom is not null as has_geom from zones
		where device_id = ${id} order by name`;

beforeAll(async () => {
	pg = await PGlite.create({ extensions: { postgis } });
	const port = await freePort();
	server = new PGLiteSocketServer({ db: pg, port, host: '127.0.0.1', maxConnections: 4 });
	await server.start();
	sql = postgres(`postgres://postgres@127.0.0.1:${port}/postgres`, { max: 1, onnotice: () => {} });
	await sql.unsafe(
		'create table schema_migrations (id text primary key, applied_at timestamptz default now())'
	);
	for (const f of files) {
		await sql.unsafe(read(f));
		await sql.unsafe('insert into schema_migrations (id) values ($1)', [f.replace(/\.sql$/, '')]);
	}
}, 120_000);

afterAll(async () => {
	await sql?.end({ timeout: 2 });
	await server?.stop();
	await pg?.close();
});

describe('what the app sends', () => {
	it('is checked: a token, at most MAX_ZONES places with a name, a point, a known radius and level', () => {
		const ok = { token: token(), places: [lorient] };
		expect(parseAppDevice(ok)).toMatchObject({ lang: 'fr', timeZone: null, quietHours: false });
		const code = (body: unknown) => (parseAppDevice(body) as InstanceType<typeof AppDeviceError>).code;
		expect(code(null)).toBe('body');
		expect(code({ ...ok, token: 'short' })).toBe('token');
		expect(code({ ...ok, places: 'Lorient' })).toBe('places');
		expect(code({ ...ok, places: [{ ...lorient, name: '' }] })).toBe('places');
		expect(code({ ...ok, places: [{ ...lorient, lat: 91 }] })).toBe('places');
		expect(code({ ...ok, places: [{ ...lorient, lat: '47.7' }] })).toBe('places');
		expect(code({ ...ok, places: [{ ...lorient, radiusKm: 7 }] })).toBe('places');
		expect(code({ ...ok, places: [{ ...lorient, minLevel: 'GREEN' }] })).toBe('places');
		const many = Array.from({ length: MAX_ZONES + 1 }, (_, i) => ({ ...lorient, lat: 40 + i }));
		expect(code({ ...ok, places: many })).toBe('places');
	});

	it('keeps a point to about 1 km, and a radius of 10 km and every level by default', () => {
		const parsed = device([lorient], {
			lang: 'en',
			timeZone: 'Europe/Paris',
			quietHours: true
		});
		expect(parsed).toMatchObject({ lang: 'en', timeZone: 'Europe/Paris', quietHours: true });
		expect(parsed.places).toEqual([
			{ name: 'Lorient', lat: 47.75, lon: -3.37, radiusKm: 10, minLevel: 'YELLOW' }
		]);
		expect(device([], { timeZone: 'Mars/Olympus' }).timeZone).toBeNull();
	});

	it('keeps for each of two places at one point its own zone, whatever their order and their bells', async () => {
		const home = { ...lorient, name: 'Maison' };
		const vannes = { name: 'Vannes', lat: 47.66, lon: -2.76 };
		const secret = await registerAppDevice(sql, device([home, vannes]), 100);
		const id = await idOf(secret);
		const ids = async () => Object.fromEntries((await zonesOf(id)).map((z) => [z.name, z.id]));
		await sql`update zones set baseline_done = true where device_id = ${id}`;
		const before = await ids();

		// « Ici » comes to the home, sent before it: it does not take its zone.
		const here = { ...lorient, moved: true };
		await updateAppDevice(sql, secret, device([here, home]));
		const both = await ids();
		expect(both.Maison).toBe(before.Maison);
		expect(both.Lorient).not.toBe(before.Vannes);
		// The same call again, then without the word of the app: the same zones.
		await updateAppDevice(sql, secret, device([here, home]));
		expect(await ids()).toEqual(both);
		await updateAppDevice(sql, secret, device([lorient, home]));
		expect(await ids()).toEqual(both);
		// The bell of the home changes: only its own zone is made again.
		await updateAppDevice(sql, secret, device([lorient, { ...home, minLevel: 'NONE' }]));
		expect((await ids()).Lorient).toBe(both.Lorient);
		expect((await ids()).Maison).not.toBe(both.Maison);
		await removeAppDevice(sql, secret);
	});

	it('takes a place without official warning, for its alerts on criteria: a zone of no kind, matched by nothing', async () => {
		expect(device([{ ...lorient, minLevel: 'NONE' }]).places[0].minLevel).toBe('NONE');
		const secret = await registerAppDevice(sql, device([{ ...lorient, minLevel: 'NONE' }]), 100);
		const id = await idOf(secret);
		const [zone] = await sql<
			{ kinds: string[]; min_level: string }[]
		>`select kinds, min_level from zones where device_id = ${id}`;
		expect(zone.kinds).toEqual([]);
		expect(await listAppPlaces(sql, id)).toEqual([
			{ name: 'Lorient', lat: 47.75, lon: -3.37, radiusKm: 10, minLevel: 'NONE' }
		]);
		// The same place with a bell is another zone, with the kinds of the bells.
		await updateAppDevice(sql, secret, device([lorient]));
		const [belled] = await sql<{ kinds: string[] }[]>`select kinds from zones where device_id = ${id}`;
		expect(belled.kinds.length).toBeGreaterThan(0);
		await removeAppDevice(sql, secret);
	});

	it('names the device by a bearer secret of 43 characters, and nothing else', () => {
		const secret = 'a'.repeat(43);
		expect(bearer(`Bearer ${secret}`)).toBe(secret);
		expect(bearer(secret)).toBeNull();
		expect(bearer(`Bearer ${secret}x`)).toBeNull();
		expect(bearer(null)).toBeNull();
	});
});

describe('a device and its places', () => {
	it('registers with its places as circle zones of the device, its secret kept as a fingerprint only', async () => {
		const secret = await registerAppDevice(sql, device([lorient, corte]), 100);
		expect(secret).toMatch(/^[A-Za-z0-9_-]{43}$/);
		const id = await idOf(secret);
		const [row] = await sql`
			select row_to_json(d)::text as json, encode(secret_hash, 'hex') as hash from app_devices d where id = ${id}`;
		expect(row.hash).toBe(createHash('sha256').update(secret).digest('hex'));
		expect(row.json).not.toContain(secret);
		const zones = await zonesOf(id);
		expect(zones.map((z) => z.name)).toEqual(['Corte', 'Lorient']);
		expect(zones.every((z) => z.has_geom && !z.baseline_done)).toBe(true);
		expect(zones[0].kinds).toContain('VIGILANCE');
		expect(zones[0].kinds).not.toContain('SOLAR_STORM');
		// The surface is where the place is: Corte's covers the town, not Lorient.
		const [inside] = await sql<{ near: boolean; far: boolean }[]>`
			select ST_Covers(geom, ST_SetSRID(ST_MakePoint(9.15, 42.31), 4326)::geography) as near,
				ST_Covers(geom, ST_SetSRID(ST_MakePoint(-3.37, 47.75), 4326)::geography) as far
			from zones where id = ${zones[0].id}`;
		expect(inside).toEqual({ near: true, far: false });
		expect(await listAppPlaces(sql, id)).toEqual([
			{ name: 'Corte', lat: 42.31, lon: 9.15, radiusKm: 25, minLevel: 'RED' },
			{ name: 'Lorient', lat: 47.75, lon: -3.37, radiusKm: 10, minLevel: 'YELLOW' }
		]);
	});

	it('follows the app: a place kept keeps its zone and baseline, a moved one is compared again, a gone one goes', async () => {
		const first = device([lorient, corte]);
		const secret = await registerAppDevice(sql, first, 100);
		const id = await idOf(secret);
		const [corteZone, lorientZone] = await zonesOf(id);
		await sql`update zones set baseline_done = true where device_id = ${id}`;

		// Lorient renamed, Corte gone, a new place; and a new token.
		const next = device([
			{ ...lorient, name: 'Port de Lorient' },
			{ name: 'Bastia', lat: 42.7, lon: 9.45 }
		]);
		expect(await updateAppDevice(sql, secret, next)).toBe(true);
		const zones = await zonesOf(id);
		expect(zones.map((z) => [z.name, z.baseline_done])).toEqual([
			['Bastia', false],
			['Port de Lorient', true]
		]);
		expect(zones[1].id).toBe(lorientZone.id);
		expect(zones.map((z) => z.id)).not.toContain(corteZone.id);
		const [{ fcm_token }] = await sql`select fcm_token from app_devices where id = ${id}`;
		expect(fcm_token).toBe(next.token);

		// A level changed is a new zone: what is in force at the new level is not news.
		await updateAppDevice(sql, secret, device([{ ...lorient, name: 'Port de Lorient', minLevel: 'ORANGE' }]));
		const [orange] = await zonesOf(id);
		expect(orange.id).not.toBe(lorientZone.id);
		expect(orange.baseline_done).toBe(false);

		// No place: no zone, the device stays.
		await updateAppDevice(sql, secret, device([]));
		expect(await zonesOf(id)).toEqual([]);
		expect(await deviceBySecret(sql, secret)).not.toBeNull();
	});

	it('takes the word of the app that the place following the phone moved: its baseline is done, with what is still in force', async () => {
		const here = lorient;
		const vannes = { name: 'Vannes', lat: 47.66, lon: -2.76 };
		// Said of a place with a bell only, and only when it is true.
		expect(device([{ ...here, moved: true }]).places[0].moved).toBe(true);
		expect(device([here, { ...corte, moved: 'yes' }]).places.map((p) => 'moved' in p)).toEqual([
			false,
			false
		]);
		expect('moved' in device([{ ...here, minLevel: 'NONE', moved: true }]).places[0]).toBe(false);

		// A phone the server did not know has moved from nowhere: its places are compared without notifying.
		const secret = await registerAppDevice(sql, device([{ ...here, moved: true }]), 100);
		const id = await idOf(secret);
		expect((await zonesOf(id)).map((z) => z.baseline_done)).toEqual([false]);

		const [{ id: zone }] = await zonesOf(id);
		const run = new Date('2026-12-20T09:27:00Z');
		await sql`update zones set baseline_done = true, checked_at = ${run} where id = ${zone}`;
		const tell = (key: string, seen: string, outcome = 'sent') => sql`
			insert into zone_alerts (device_id, zone_id, alert_key, kind, level, title, url, matched_at, outcome, thread, seen_at)
			values (${id}, ${zone}, ${key}, 'VIGILANCE', 'YELLOW', 'Wind', '/', ${new Date('2026-12-19T08:00:00Z')}, ${outcome},
				${'w:' + key}, ${new Date(seen)})`;
		await tell('in force', '2026-12-20T09:27:00Z');
		await tell('silent at first', '2026-12-20T09:27:00Z', 'baseline');
		await tell('not sent', '2026-12-20T09:27:00Z', 'failed');
		await tell('ended', '2026-12-19T09:00:00Z');

		// It moved, with another place added: this one is new, « Ici » is not.
		await updateAppDevice(sql, secret, device([{ ...vannes, moved: true }, corte]));
		const zones = await sql<{ id: string; name: string; baseline_done: boolean; checked_at: Date | null }[]>`
			select id, name, baseline_done, checked_at from zones where device_id = ${id} order by name`;
		expect(zones.map((z) => [z.name, z.baseline_done, z.checked_at?.toISOString() ?? null])).toEqual([
			['Corte', false, null],
			['Vannes', true, run.toISOString()]
		]);
		const kept = await sql<{ zone_id: string; alert_key: string; outcome: string; seen_at: Date }[]>`
			select zone_id, alert_key, outcome, seen_at from zone_alerts where device_id = ${id} order by alert_key`;
		expect(kept.map((k) => [k.zone_id, k.alert_key, k.outcome])).toEqual([
			[zones[1].id, 'in force', 'sent'],
			[zones[1].id, 'silent at first', 'baseline']
		]);

		// « Ici » was at the point of a place that stays: their zone was one, with what it had in silence.
		await sql`update zone_alerts set outcome = 'baseline' where zone_id = ${zones[1].id}`;
		await updateAppDevice(sql, secret, device([vannes, corte, { ...here, moved: true }]));
		const named = async (name: string) =>
			(
				await sql<{ id: string; baseline_done: boolean }[]>`
					select id, baseline_done from zones where device_id = ${id} and name = ${name}`
			)[0];
		expect((await named('Lorient')).baseline_done).toBe(true);
		expect(await sql`select 1 from zone_alerts where zone_id = ${(await named('Lorient')).id}`).toHaveLength(
			2
		);
		// A bell not compared yet moved from nowhere: the warnings in force are those it has at first.
		await sql`update zones set baseline_done = false where id = ${(await named('Lorient')).id}`;
		const auray = { name: 'Auray', lat: 47.67, lon: -2.98 };
		await updateAppDevice(sql, secret, device([vannes, corte, { ...auray, moved: true }]));
		expect((await named('Auray')).baseline_done).toBe(false);
		await updateAppDevice(sql, secret, device([vannes, corte]));

		// The same call again (its answer was lost): the same zone. Without the word of the app, as any moved place.
		await updateAppDevice(sql, secret, device([{ ...vannes, moved: true }, corte]));
		expect((await zonesOf(id)).map((z) => z.id)).toEqual(zones.map((z) => z.id));
		await updateAppDevice(sql, secret, device([here, corte]));
		expect((await zonesOf(id)).map((z) => [z.name, z.baseline_done])).toEqual([
			['Corte', false],
			['Lorient', false]
		]);
		await removeAppDevice(sql, secret);
	});

	it('refuses an unknown secret, and the same token registered again replaces the device it was', async () => {
		expect(await updateAppDevice(sql, 'b'.repeat(43), device([]))).toBe(false);
		expect(await removeAppDevice(sql, 'b'.repeat(43))).toBe(false);
		const input = device([lorient]);
		const before = await registerAppDevice(sql, input, 100);
		const oldId = await idOf(before);
		const after = await registerAppDevice(sql, input, 100);
		expect(await deviceBySecret(sql, before)).toBeNull();
		expect(await zonesOf(oldId)).toEqual([]);
		expect(await listAppPlaces(sql, await idOf(after))).toHaveLength(1);
		// A token moved to another device by an update leaves the older row too.
		const other = await registerAppDevice(sql, device([]), 100);
		await updateAppDevice(sql, other, { ...device([]), token: input.token });
		expect(await deviceBySecret(sql, after)).toBeNull();
	});

	it('stops at the ceiling of devices without half doing it', async () => {
		const [{ n }] = await sql<{ n: number }[]>`select count(*)::int as n from app_devices`;
		const input = device([lorient]);
		await expect(registerAppDevice(sql, input, n)).rejects.toMatchObject({ code: 'full' });
		const [{ m }] = await sql<{ m: number }[]>`select count(*)::int as m from app_devices`;
		expect(m).toBe(n);
		const [{ z }] = await sql<
			{ z: number }[]
		>`select count(*)::int as z from app_devices where fcm_token = ${input.token}`;
		expect(z).toBe(0);
	});

	it('asks for a new device only whether its address may have one more, and keeps nothing when it may not', async () => {
		const held = async () => (await sql<{ n: number }[]>`select count(*)::int as n from app_devices`)[0].n;
		const before = await held();
		const asked: number[] = [];
		const answer = (yes: boolean) => (n: number) => {
			asked.push(n);
			return yes;
		};
		const input = device([lorient]);
		await expect(registerAppDevice(sql, input, 100, answer(false))).rejects.toMatchObject({
			code: 'address'
		});
		expect(await held()).toBe(before);
		await registerAppDevice(sql, input, 100, answer(true));
		expect(asked).toEqual([before, before]);
		// The same phone registered again takes no place: nothing is asked.
		const again = await registerAppDevice(sql, input, 100, answer(false));
		expect(asked).toHaveLength(2);
		expect(await held()).toBe(before + 1);
		// A full server says that it is full, and nothing is counted for the address.
		await expect(registerAppDevice(sql, device([]), before + 1, answer(true))).rejects.toMatchObject({
			code: 'full'
		});
		expect(asked).toHaveLength(2);
		await removeAppDevice(sql, again);
	});

	it('is forgotten with its places and history when removed, or silent for 60 days', async () => {
		const removed = await registerAppDevice(sql, device([lorient]), 100);
		const removedId = await idOf(removed);
		const [zone] = await zonesOf(removedId);
		await sql`
			insert into zone_alerts (device_id, zone_id, alert_key, kind, level, title, url, outcome)
			values (${removedId}, ${zone.id}, 'w:FR:1', 'VIGILANCE', 'RED', 'Rouge', '/', 'sent')`;
		expect(await removeAppDevice(sql, removed)).toBe(true);
		const [left] = await sql<{ zones: number; alerts: number }[]>`
			select (select count(*) from zones where device_id = ${removedId})::int as zones,
				(select count(*) from zone_alerts where device_id = ${removedId})::int as alerts`;
		expect(left).toEqual({ zones: 0, alerts: 0 });

		const silent = await registerAppDevice(sql, device([lorient]), 100);
		const seen = await registerAppDevice(sql, device([lorient]), 100);
		const silentId = await idOf(silent);
		await sql`update app_devices set seen_at = now() - interval '61 days' where id = ${silentId}`;
		await cleanUp(sql);
		const [{ n }] = await sql<
			{ n: number }[]
		>`select count(*)::int as n from app_devices where id = ${silentId}`;
		expect(n).toBe(0);
		expect(await zonesOf(silentId)).toEqual([]);
		expect(await deviceBySecret(sql, seen)).not.toBeNull();
	});

	it('keeps a zone to one owner, an account or a device, never both or none', async () => {
		const secret = await registerAppDevice(sql, device([]), 100);
		const id = await idOf(secret);
		const [{ uid }] = await sql<{ uid: string }[]>`
			insert into users (id, name) values (gen_random_uuid(), 'owner') returning id as uid`;
		const zone = (user: string | null, dev: string | null) =>
			sql`insert into zones (id, user_id, device_id, name, kind, country, kinds)
				values (gen_random_uuid(), ${user}, ${dev}, 'Z', 'country', 'FR', '{VIGILANCE}')`;
		await expect(zone(uid, id)).rejects.toThrow();
		await expect(zone(null, null)).rejects.toThrow();
		await zone(uid, null);
		await zone(null, id);
	});
});

describe('what is sent to a device', () => {
	const SA_URI = 'https://oauth2.example.org/token';
	const sends: { url: string; body: string }[] = [];

	function useFcm(
		answer: (token: string) => Response,
		tokenAnswer = () => Response.json({ access_token: 'ya29.test', expires_in: 3599 })
	) {
		const dir = mkdtempSync(join(tmpdir(), 'vigie-app-'));
		const path = join(dir, 'sa.json');
		writeFileSync(
			path,
			JSON.stringify({
				type: 'service_account',
				project_id: 'vigie-test',
				client_email: 'push@vigie-test.iam.gserviceaccount.com',
				private_key: generateKeyPairSync('rsa', { modulusLength: 2048 })
					.privateKey.export({ type: 'pkcs8', format: 'pem' })
					.toString(),
				token_uri: SA_URI
			})
		);
		env.VIGIE_FCM_SERVICE_ACCOUNT = path;
		env.VIGIE_FCM_BASE_URL = 'https://fcm.example.org';
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL, init: RequestInit = {}) => {
				if (String(url) === SA_URI) return tokenAnswer();
				const body = String(init.body);
				sends.push({ url: String(url), body });
				return answer(JSON.parse(body).message.token as string);
			})
		);
	}

	afterEach(() => {
		vi.unstubAllGlobals();
		delete env.VIGIE_FCM_SERVICE_ACCOUNT;
		delete env.VIGIE_FCM_BASE_URL;
		resetFcm();
		sends.length = 0;
	});

	const message = {
		title: 'Rouge · Vent violent',
		body: 'Corte',
		url: '/warning/fr/1',
		tag: 'w:FR:1',
		level: 'RED' as const
	};

	it('is nothing when FCM is off', async () => {
		const id = await idOf(await registerAppDevice(sql, device([corte]), 100));
		expect(await sendToDevice(sql, id, message)).toBeNull();
	});

	it('goes to the device’s token on the red channel, and marks it sent', async () => {
		useFcm(() => Response.json({ name: 'projects/vigie-test/messages/1' }));
		const input = device([corte]);
		const id = await idOf(await registerAppDevice(sql, input, 100));
		expect(await sendToDevice(sql, id, message)).toEqual({ sent: 1, failed: 0 });
		expect(sends).toHaveLength(1);
		const sent = JSON.parse(sends[0].body).message;
		expect(sent.token).toBe(input.token);
		expect(sent.android.notification).toEqual({ tag: 'w:FR:1', channel_id: 'vigie-red', color: '#e53935' });
		const [row] = await sql`select last_sent_at, failures from app_devices where id = ${id}`;
		expect(row.last_sent_at).not.toBeNull();
		expect(row.failures).toBe(0);
	});

	it('forgets a token only on permanent token errors and preserves devices across transient or payload errors', async () => {
		vi.spyOn(console, 'error').mockImplementation(() => {});
		useFcm((t) => {
			if (t.startsWith('gone')) {
				return Response.json(
					{ error: { status: 'NOT_FOUND', details: [{ errorCode: 'UNREGISTERED' }] } },
					{ status: 404 }
				);
			}
			if (t.startsWith('badtok')) {
				return Response.json(
					{
						error: {
							status: 'INVALID_ARGUMENT',
							message: 'The registration token is not a valid FCM registration token'
						}
					},
					{ status: 400 }
				);
			}
			if (t.startsWith('payload')) {
				return Response.json(
					{ error: { status: 'INVALID_ARGUMENT', message: 'Invalid TTL' } },
					{ status: 400 }
				);
			}
			if (t.startsWith('rate')) return new Response(null, { status: 429 });
			return new Response(null, { status: 503 });
		});

		const gone = parseAppDevice({ token: token('gone'), places: [corte] });
		if (gone instanceof AppDeviceError) throw gone;
		const goneId = await idOf(await registerAppDevice(sql, gone, 100));
		expect(await sendToDevice(sql, goneId, message)).toEqual({ sent: 0, failed: 1 });
		expect(await zonesOf(goneId)).toEqual([]);

		const badTok = parseAppDevice({ token: token('badtok'), places: [corte] });
		if (badTok instanceof AppDeviceError) throw badTok;
		const badTokSecret = await registerAppDevice(sql, badTok, 100);
		const badTokId = await idOf(badTokSecret);
		expect(await sendToDevice(sql, badTokId, message)).toEqual({ sent: 0, failed: 1 });
		expect(await deviceBySecret(sql, badTokSecret)).toBeNull();

		const flaky = await registerAppDevice(sql, device([corte]), 100);
		const flakyId = await idOf(flaky);
		for (let i = 0; i < 6; i++) {
			expect(await sendToDevice(sql, flakyId, message)).toEqual({ sent: 0, failed: 1 });
		}
		expect(await deviceBySecret(sql, flaky)).not.toBeNull();
		expect(await zonesOf(flakyId)).toHaveLength(1);
		const [flakyRow] = await sql`select failures from app_devices where id = ${flakyId}`;
		expect(flakyRow.failures).toBe(0);

		const rate = parseAppDevice({ token: token('rate'), places: [corte] });
		if (rate instanceof AppDeviceError) throw rate;
		const rateSecret = await registerAppDevice(sql, rate, 100);
		const rateId = await idOf(rateSecret);
		for (let i = 0; i < 6; i++) {
			expect(await sendToDevice(sql, rateId, message)).toEqual({ sent: 0, failed: 1 });
		}
		expect(await deviceBySecret(sql, rateSecret)).not.toBeNull();

		const payloadBad = parseAppDevice({ token: token('payload'), places: [corte] });
		if (payloadBad instanceof AppDeviceError) throw payloadBad;
		const payloadSecret = await registerAppDevice(sql, payloadBad, 100);
		const payloadId = await idOf(payloadSecret);
		for (let i = 0; i < 6; i++) {
			expect(await sendToDevice(sql, payloadId, message)).toEqual({ sent: 0, failed: 1 });
		}
		expect(await deviceBySecret(sql, payloadSecret)).not.toBeNull();
	});

	it('does not blame the device for the server’s own fault (no access token)', async () => {
		useFcm(
			() => Response.json({}),
			() => new Response(null, { status: 500 })
		);
		const secret = await registerAppDevice(sql, device([corte]), 100);
		const id = await idOf(secret);
		for (let i = 0; i < 6; i++) expect(await sendToDevice(sql, id, message)).toEqual({ sent: 0, failed: 1 });
		const [row] = await sql`select failures from app_devices where id = ${id}`;
		expect(row.failures).toBe(0);
	});
});

describe('the way back of 009', () => {
	it('drops the devices and their zones, keeps the zones of the accounts, and the migration applies again', async () => {
		const [{ uid }] = await sql<{ uid: string }[]>`
			insert into users (id, name) values (gen_random_uuid(), 'stays') returning id as uid`;
		await sql`insert into zones (id, user_id, name, kind, country, kinds)
			values (gen_random_uuid(), ${uid}, 'France', 'country', 'FR', '{VIGILANCE}')`;
		await registerAppDevice(sql, device([lorient]), 100);

		// The rules of 011 to 013, outbox of 018, routes of 020 and the rules' outbox of 023 hang on the devices: rolled back
		// first, newest first.
		await sql.unsafe(read('down', '023_rule_alert_outbox.down.sql'));
		await sql.unsafe(read('down', '020_routes.down.sql'));
		await sql.unsafe(read('down', '018_notification_outbox.down.sql'));
		await sql.unsafe(read('down', '013_gust_hail_alerts.down.sql'));
		await sql.unsafe(read('down', '012_spot_alerts.down.sql'));
		await sql.unsafe(read('down', '011_alert_rules.down.sql'));
		await sql.unsafe(read('down', '009_app_devices.down.sql'));
		expect(await sql`select 1 from information_schema.tables where table_name = 'app_devices'`).toHaveLength(
			0
		);
		expect(
			await sql`select 1 from information_schema.columns where table_name in ('zones', 'zone_alerts') and column_name = 'device_id'`
		).toHaveLength(0);
		expect(await sql`select 1 from schema_migrations where id = '009_app_devices'`).toHaveLength(0);
		const [{ n }] = await sql<{ n: number }[]>`select count(*)::int as n from zones where user_id = ${uid}`;
		expect(n).toBe(1);
		await expect(
			sql`insert into zones (id, name, kind, country, kinds) values (gen_random_uuid(), 'Z', 'country', 'FR', '{VIGILANCE}')`
		).rejects.toThrow();

		await sql.unsafe(read('009_app_devices.sql'));
		await sql.unsafe(read('011_alert_rules.sql'));
		await sql.unsafe(read('012_spot_alerts.sql'));
		await sql.unsafe(read('013_gust_hail_alerts.sql'));
		await sql.unsafe(read('018_notification_outbox.sql'));
		await sql.unsafe(read('020_routes.sql'));
		await sql.unsafe(read('023_rule_alert_outbox.sql'));
		expect(await sql`select 1 from information_schema.tables where table_name = 'app_devices'`).toHaveLength(
			1
		);
	});
});
