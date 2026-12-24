// The alerts on the aurora visible (auroraAlerts.ts) against a real schema: every migration applied to PostgreSQL with PostGIS
// (PGlite, in memory, reached through the PostgreSQL protocol like the site does). The estimate is read from a fake of the API's
// `/v1/sky/aurora?lat&lon` and FCM is a fake too: a run reads, decides, keeps and sends, once per night, never from an estimate
// that could not be made, and not in the quiet hours.
import { generateKeyPairSync } from 'node:crypto';
import { mkdtempSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { snapToGrid } from '../near';
import { auroraFromApi, type Aurora } from '../sky';

const env: Record<string, string | undefined> = {};
// The settings the modules read, each through a getter: a test turns FCM on or off by `env`.
vi.mock('$app/env/private', () => {
	const out: Record<string, unknown> = {};
	for (const name of [
		'VIGIE_FCM_SERVICE_ACCOUNT',
		'VIGIE_FCM_BASE_URL',
		'VIGIE_VAPID_PUBLIC_KEY',
		'VIGIE_VAPID_PRIVATE_KEY',
		'VIGIE_VAPID_SUBJECT',
		'VIGIE_PUSH_EXTRA_HOSTS',
		'ORIGIN',
		'VIGIE_API_URL',
		'VIGIE_AURORA_LOOKUPS_PER_DAY',
		'VIGIE_POINT_LOOKUPS_PER_DAY',
		'VIGIE_ME_POINT_LOOKUPS_PER_DAY',
		'VIGIE_TV_POINT_LOOKUPS_PER_DAY',
		'VIGIE_TOWN_LOOKUPS_PER_DAY',
		'VIGIE_WARM_LOOKUPS_PER_DAY'
	])
		Object.defineProperty(out, name, { enumerable: true, get: () => env[name] });
	return out;
});

const { parseAppDevice, registerAppDevice, deviceBySecret, AppDeviceError } = await import('./appDevices');
const { listDeviceRules, parseRules, RuleError, setDeviceRules } = await import('./rainAlerts');
const { auroraAlertsInterval, runAuroraAlerts } = await import('./auroraAlerts');
const { ALERTS_PER_DAY } = await import('./ruleAlerts');
const { dispatchDeliveries } = await import('./notify');
const { resetFcm } = await import('./fcm');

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

// --- Places, never a real person's: Tromsø (the answer recorded), Abisko, Kiruna. ---
const tromso = { name: 'Tromsø', lat: 69.65, lon: 18.96 };
const abisko = { name: 'Abisko', lat: 68.35, lon: 18.83 };
const kiruna = { name: 'Kiruna', lat: 67.86, lon: 20.23 };
const cellOf = (p: { lat: number; lon: number }) => {
	const c = snapToGrid(p);
	return `${c.lat},${c.lon}`;
};

let serial = 0;
/** A device of the app; in New York by default, where 21:07 UTC on 28/10/2026 is 17:07, the evening. */
async function device(places: unknown[], extra: Record<string, unknown> = {}) {
	const parsed = parseAppDevice({
		token: `aurora${++serial}:APA91b${'x'.repeat(140)}`,
		lang: 'fr',
		timeZone: 'America/New_York',
		places,
		...extra
	});
	if (parsed instanceof AppDeviceError) throw parsed;
	const secret = await registerAppDevice(sql, parsed, 100_000);
	return { secret, id: (await deviceBySecret(sql, secret))!.id, input: parsed };
}

function rules(...list: unknown[]) {
	const parsed = parseRules({ rules: list });
	if (parsed instanceof RuleError) throw parsed;
	return parsed;
}
const aurora = (p: { lat: number; lon: number }, auroraLevel?: string, night?: unknown) => ({
	kind: 'aurora_visible',
	lat: p.lat,
	lon: p.lon,
	...(auroraLevel === undefined ? {} : { auroraLevel }),
	...(night === undefined ? {} : { night })
});

// --- The estimate, as the API would answer it: the answer its own code made for Tromsø (e2e/fixtures/sky-aurora.json), read on
// 2026-10-28 at 21:07 UTC: the night from 21:00 to 06:00 UTC, its best hour from 00:00 to 01:00 UTC, 32 % (possible), 42 % of
// clouds from Open-Meteo. ---
const recorded = auroraFromApi(
	JSON.parse(
		readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', 'sky-aurora.json'), 'utf-8')
	)
);
const T = recorded.generated;
const MIN = 60;
const H = 3600;
const best = recorded.place!.estimate!.best!;
const nightEnd = recorded.place!.estimate!.nightEnd!;

let sky = new Map<string, Aurora | null>();
let asked: string[] = [];
let clock = T;
let failing: Error | null = null;
let stale = false;
/** The answer of the API for a cell, read now; a cell it does not hold has no estimate (a failure). */
const reader = async (lat: number, lon: number) => {
	asked.push(`${lat},${lon}`);
	if (failing) throw failing;
	const value = sky.get(`${lat},${lon}`);
	if (!value) throw new Error('not recorded');
	return { value: { ...value, generated: clock }, stale, fetchedAt: Date.now() };
};
/** One run at `clock`, then the clock moves 15 minutes. */
/** One run of the loop, then what it queued sent, as the site does (hooks.server.ts). */
async function run() {
	const now = () => new Date(clock * 1000);
	const done = await runAuroraAlerts(sql, reader, now);
	const sent = await dispatchDeliveries(sql, { now });
	clock += 15 * MIN;
	return { ...done, sent };
}
async function runs(n: number) {
	for (let i = 0; i < n; i++) await run();
}

// --- FCM, faked: what was sent, by token. ---
const SA_URI = 'https://oauth2.example.org/token';
const sends: { token: string; message: Record<string, unknown> }[] = [];

let accountFile: string | null = null;
function useFcm() {
	if (!accountFile) {
		accountFile = join(mkdtempSync(join(tmpdir(), 'vigie-aurora-')), 'sa.json');
		writeFileSync(
			accountFile,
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
	}
	env.VIGIE_FCM_SERVICE_ACCOUNT = accountFile;
	env.VIGIE_FCM_BASE_URL = 'https://fcm.example.org';
	vi.stubGlobal(
		'fetch',
		vi.fn(async (to: string | URL, init: RequestInit = {}) => {
			if (String(to) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
			const message = JSON.parse(String(init.body)).message;
			sends.push({ token: message.token, message });
			return Response.json({ name: 'projects/vigie-test/messages/1' });
		})
	);
}

beforeEach(async () => {
	await sql`delete from app_devices`;
	await sql`delete from users`;
	sky = new Map([
		[cellOf(tromso), recorded],
		[cellOf(abisko), recorded]
	]);
	asked = [];
	clock = T;
	failing = null;
	stale = false;
	sends.length = 0;
	useFcm();
});

afterEach(() => {
	vi.unstubAllGlobals();
	delete env.VIGIE_FCM_SERVICE_ACCOUNT;
	delete env.VIGIE_FCM_BASE_URL;
	resetFcm();
});

const CREDIT =
	"Estimation de Vigie d'après le Kp prévu par la NOAA (SWPC) et les nuages d'Open-Meteo, lue à 17\u00a0h\u00a007. " +
	'Pas une prévision officielle.';

describe('a run', () => {
	it('tells a night once through FCM, and keeps it', async () => {
		const d = await device([tromso]);
		await setDeviceRules(sql, d.id, rules(aurora(tromso)));

		expect(await run()).toMatchObject({ rules: 1, cells: 1, requests: 1, unknown: 0, told: 1, sent: 1 });
		expect(asked).toEqual([cellOf(tromso)]);
		expect(sends).toHaveLength(1);
		const { message } = sends[0];
		expect(message.token).toBe(d.input.token);
		expect(message.notification).toEqual({
			title: 'Aurores possibles cette nuit · Tromsø',
			body: `Meilleures heures de 20\u00a0h à 21\u00a0h\u00a0: chance de 32\u00a0%, ciel en partie dégagé. ${CREDIT}`
		});
		expect(message.data).toEqual({
			url: '/sky',
			tag: 'aurora-visible',
			place: '69.65,18.96',
			kind: 'aurora_visible',
			at: String(best.start)
		});
		expect((message.android as { notification: unknown }).notification).toEqual({
			tag: 'aurora-visible',
			channel_id: 'vigie-alerts'
		});

		// The same night, read again: not news.
		await runs(4);
		expect(sends).toHaveLength(1);

		const view = await listDeviceRules(sql, d.id, new Date(clock * 1000));
		expect(
			view.rules.map((r) => [r.kind, r.place.name, r.auroraLevel, r.night, r.thresholdKmh, r.state])
		).toEqual([['aurora_visible', 'Tromsø', 'possible', false, null, 'on']]);
		expect(view.history).toEqual([
			{
				kind: 'aurora_visible',
				place: 'Tromsø',
				activity: null,
				eventUtc: best.start,
				endUtc: best.end,
				amount: 32,
				toldUtc: T,
				outcome: 'sent',
				source: 'noaa_swpc',
				readUtc: T
			}
		]);
		const [{ last_event_utc }] = await sql`select last_event_utc from alert_rules where device_id = ${d.id}`;
		expect(last_event_utc).toEqual(new Date(nightEnd * 1000));
	});

	it('tells the likely only from 50 %, and the next night again', async () => {
		const d = await device([tromso]);
		await setDeviceRules(sql, d.id, rules(aurora(tromso, 'likely')));
		expect(await run()).toMatchObject({ told: 0, sent: 0 });
		// The next evening, a stronger night.
		clock = T + 20 * H;
		const day = 24 * H;
		const e = recorded.place!.estimate!;
		const next: Aurora = {
			...recorded,
			place: {
				...recorded.place!,
				estimate: {
					...e,
					nightStart: e.nightStart! + day,
					nightEnd: e.nightEnd! + day,
					best: { ...best, start: best.start + day, end: best.end + day, chance: 0.61, level: 'likely' },
					hours: e.hours.map((h) => ({ ...h, time: h.time + day }))
				}
			}
		};
		sky.set(cellOf(tromso), next);
		expect(await run()).toMatchObject({ told: 1, sent: 1 });
		expect(sends[0].message.notification).toMatchObject({ title: 'Aurores probables cette nuit · Tromsø' });
	});

	it('names the places of one owner in one notification', async () => {
		const d = await device([tromso, abisko]);
		await setDeviceRules(sql, d.id, rules(aurora(tromso), aurora(abisko)));
		expect(await run()).toMatchObject({ rules: 2, cells: 2, requests: 2, told: 2, sent: 1 });
		expect(sends[0].message.notification).toEqual({
			title: 'Aurores possibles cette nuit · Abisko, Tromsø',
			body: `Abisko\u00a0: de 20\u00a0h à 21\u00a0h, 32\u00a0%\u00a0; Tromsø\u00a0: de 20\u00a0h à 21\u00a0h, 32\u00a0%. ${CREDIT}`
		});
	});

	it('pauses a place whose estimate could not be made, and never tells it', async () => {
		const d = await device([kiruna, tromso]);
		await setDeviceRules(sql, d.id, rules(aurora(kiruna), aurora(tromso)));
		// The API down.
		failing = new Error('the API is down');
		expect(await run()).toMatchObject({ rules: 2, cells: 2, requests: 2, unknown: 2, told: 0, sent: 0 });
		failing = null;
		// An answer the site's cache served stale.
		stale = true;
		expect(await run()).toMatchObject({ unknown: 2, told: 0 });
		stale = false;
		// NOAA's Kp could not be read: no estimate.
		sky.set(cellOf(tromso), { ...recorded, kp: [], place: { ...recorded.place!, estimate: null } });
		expect(await run()).toMatchObject({ unknown: 2, told: 0 });
		expect(sends).toHaveLength(0);
		const view = await listDeviceRules(sql, d.id, new Date(clock * 1000));
		expect(view.rules.map((r) => `${r.place.name}:${r.state}`)).toEqual(['Kiruna:paused', 'Tromsø:paused']);
		// Read again: Tromsø is told, never Kiruna.
		sky.set(cellOf(tromso), recorded);
		clock = T;
		expect(await run()).toMatchObject({ unknown: 1, told: 1, sent: 1 });
		expect((await listDeviceRules(sql, d.id, new Date(T * 1000))).rules.map((r) => r.state)).toEqual([
			'paused',
			'on'
		]);
	});

	it('tells nothing in the quiet hours unless the rule may wake, and the morning finds the night over', async () => {
		// 22:07 in Paris: quiet.
		const d = await device([tromso], { timeZone: 'Europe/Paris' });
		await setDeviceRules(sql, d.id, rules(aurora(tromso)));
		expect(await run()).toMatchObject({ told: 0, sent: 0 });
		const [{ last_event_utc }] = await sql`select last_event_utc from alert_rules where device_id = ${d.id}`;
		expect(last_event_utc).toBeNull();
		// 07:00 in Paris, 06:00 UTC: the best hours are over.
		clock = Date.UTC(2026, 9, 29, 6, 0) / 1000;
		expect(await run()).toMatchObject({ told: 0, sent: 0 });
		expect(sends).toHaveLength(0);

		// « Me réveiller la nuit »: told at 22:07 in Paris, once.
		await setDeviceRules(sql, d.id, rules(aurora(tromso, undefined, true)));
		clock = T;
		expect(await run()).toMatchObject({ told: 1, sent: 1 });
		expect(sends[0].message.notification).toMatchObject({ title: 'Aurores possibles cette nuit · Tromsø' });
		await runs(2);
		expect(sends).toHaveLength(1);
	});

	it('is held by the alerts a day an owner was already sent, the others included', async () => {
		const d = await device([tromso]);
		await setDeviceRules(sql, d.id, rules(aurora(tromso)));
		const [{ id: rule }] = await sql`select id from alert_rules where device_id = ${d.id}`;
		for (let i = 0; i < ALERTS_PER_DAY; i++)
			await sql`insert into alert_events (rule_id, device_id, kind, event_utc, told_at, outcome)
				values (${rule}, ${d.id}, 'rain_soon', ${new Date((T - 3600 * (i + 1)) * 1000)},
					${new Date((T - 3600 * (i + 1)) * 1000)}, 'sent')`;
		expect(await run()).toMatchObject({ told: 1, sent: 0 });
		expect(sends).toHaveLength(0);
		const [event] = await sql`select outcome from alert_events where kind = 'aurora_visible'`;
		expect(event.outcome).toBe('capped');
	});

	it('takes nothing when no rule asks, and is off at 0', async () => {
		expect(await run()).toMatchObject({ rules: 0, cells: 0, requests: 0 });
		expect(asked).toHaveLength(0);
		expect(auroraAlertsInterval(undefined)).toBe(900_000);
		expect(auroraAlertsInterval('5')).toBe(5_000);
		expect(auroraAlertsInterval('2')).toBe(900_000);
		expect(auroraAlertsInterval('0')).toBeNull();
	});
});

describe('the rules', () => {
	it('take the aurora possible or likely, possible by default, on the device’s places only', async () => {
		expect(rules(aurora(tromso))).toEqual([
			{ kind: 'aurora_visible', lat: 69.65, lon: 18.96, auroraLevel: 'possible', night: false }
		]);
		expect(rules(aurora(tromso, 'likely', true))).toMatchObject([{ auroraLevel: 'likely', night: true }]);
		expect(parseRules({ rules: [aurora(tromso, 'unlikely')] })).toBeInstanceOf(RuleError);
		expect(parseRules({ rules: [aurora(tromso, 'possible', 'yes')] })).toBeInstanceOf(RuleError);
		expect(parseRules({ rules: [{ kind: 'aurora_visible', lat: 'x', lon: 1 }] })).toBeInstanceOf(RuleError);
		// One of each kind per place: the rain, the gusts, the hail and the aurora of ten places.
		const ten = [...Array(10).keys()].map((i) => ({ lat: 47 + i / 10, lon: -3 }));
		expect(
			parseRules({
				rules: ten.flatMap((p) => [
					{ kind: 'rain_soon', ...p },
					{ kind: 'gusts_soon', ...p },
					{ kind: 'hail_soon', ...p },
					aurora(p)
				])
			})
		).toHaveLength(40);
		expect(parseRules({ rules: [...ten, { lat: 46, lon: -3 }].map((p) => aurora(p)) })).toBeInstanceOf(
			RuleError
		);

		const d = await device([tromso]);
		// The base refuses the aurora without a level or on a spot.
		await expect(
			sql`insert into alert_rules (id, device_id, zone_id, kind)
				select gen_random_uuid(), ${d.id}, id, 'aurora_visible' from zones where device_id = ${d.id} limit 1`
		).rejects.toThrow();
		await expect(
			sql`insert into alert_rules (id, device_id, kind, target_id, target_name, aurora_level)
				values (gen_random_uuid(), ${d.id}, 'aurora_visible', 'x', 'X', 'possible')`
		).rejects.toThrow();
		await expect(setDeviceRules(sql, d.id, rules(aurora(abisko)))).rejects.toThrow('places');
		await setDeviceRules(sql, d.id, rules(aurora(tromso, 'likely', true)));
		await setDeviceRules(sql, d.id, rules(aurora(tromso)));
		expect(
			await sql`select kind, aurora_level, aurora_night from alert_rules where device_id = ${d.id}`
		).toEqual([{ kind: 'aurora_visible', aurora_level: 'possible', aurora_night: false }]);
	});
});

describe('the way back of 014', () => {
	it('drops the aurora with what it told, keeps the other alerts, and the migration applies again', async () => {
		const d = await device([tromso]);
		await setDeviceRules(
			sql,
			d.id,
			rules({ kind: 'gusts_soon', lat: tromso.lat, lon: tromso.lon }, aurora(tromso))
		);
		await run();
		expect(await sql`select 1 from alert_events where device_id = ${d.id}`).toHaveLength(1);
		await sql.unsafe(read('down', '014_aurora_alerts.down.sql'));
		expect(await sql`select kind from alert_rules where device_id = ${d.id}`).toEqual([
			{ kind: 'gusts_soon' }
		]);
		expect(await sql`select 1 from alert_events where device_id = ${d.id}`).toHaveLength(0);
		expect(
			await sql`select 1 from information_schema.columns where table_name = 'alert_rules' and column_name in ('aurora_level', 'aurora_night')`
		).toHaveLength(0);
		expect(await sql`select 1 from schema_migrations where id = '014_aurora_alerts'`).toHaveLength(0);
		await sql.unsafe(read('014_aurora_alerts.sql'));
		await sql.unsafe("insert into schema_migrations (id) values ('014_aurora_alerts')");
		await setDeviceRules(sql, d.id, rules(aurora(tromso, 'likely')));
		expect(await sql`select kind, aurora_level from alert_rules where device_id = ${d.id}`).toEqual([
			{ kind: 'aurora_visible', aurora_level: 'likely' }
		]);
	});
});
