// The alerts on the gusts and the hail of the next hours (gustAlerts.ts) against a real schema: every migration applied to
// PostgreSQL with PostGIS (PGlite, in memory, reached through the PostgreSQL protocol like the site does). The gusts and hail are
// read from a fake of the API's `/v1/gusts-hail/soon` and FCM is a fake too: a run reads, decides, keeps and sends, once per
// episode, never on a place the API could not read, and not in the quiet hours.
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
import { gustCell, gustHailFromApi, UNKNOWN_GUST_HAIL, type GustHailPlace } from '../gustHail';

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
const { gustAlertsInterval, runGustAlerts } = await import('./gustAlerts');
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

// --- Places, never a real person's: Lorient, Brest, Corte. ---
const lorient = { name: 'Lorient', lat: 47.7483, lon: -3.3702 };
const brest = { name: 'Brest', lat: 48.3904, lon: -4.4861 };
const corte = { name: 'Corte', lat: 42.3061, lon: 9.1503 };
const cellOf = (p: { lat: number; lon: number }) => {
	const c = gustCell(p.lat, p.lon);
	return `${c.lat},${c.lon}`;
};

let serial = 0;
async function device(places: unknown[], extra: Record<string, unknown> = {}) {
	const parsed = parseAppDevice({
		token: `gust${++serial}:APA91b${'x'.repeat(140)}`,
		lang: 'fr',
		timeZone: 'Europe/Paris',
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
const gusts = (p: { lat: number; lon: number }, thresholdKmh?: number) => ({
	kind: 'gusts_soon',
	lat: p.lat,
	lon: p.lon,
	...(thresholdKmh === undefined ? {} : { thresholdKmh })
});
const hail = (p: { lat: number; lon: number }) => ({ kind: 'hail_soon', lat: p.lat, lon: p.lon });

// --- The gusts and hail, as the API would answer them: the answer its own code made (e2e/fixtures/gusts-hail-soon.json), read
// on 2026-11-30 at 13:00 UTC (14:00 in Paris), the run of 12:00 UTC. Lorient: gusts of 74 to 86 km/h from 15:30 to 16:30
// (Paris), small hail around 15:00; Brest: calm; Corte: unknown. ---
const fixture = JSON.parse(
	readFileSync(
		join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', 'gusts-hail-soon.json'),
		'utf-8'
	)
);
const T = fixture.generated_utc as number;
const MIN = 60;
const recorded = gustHailFromApi(fixture, fixture.count);
const [stormy, , calm] = recorded.places;

let weather = new Map<string, GustHailPlace>();
let asked: string[][] = [];
let clock = T;
let failing: Error | null = null;
let stale = false;
/** Moves every time of the recorded places by `shift` seconds, as if read later from a later run. */
const later = (p: GustHailPlace, shift: number): GustHailPlace =>
	p.status !== 'ok' ? p : { ...p, runUtc: p.runUtc! + shift, stepEndUtc: p.stepEndUtc.map((e) => e + shift) };
const reader = async (cells: { lat: number; lon: number }[]) => {
	asked.push(cells.map((c) => `${c.lat},${c.lon}`));
	if (failing) throw failing;
	return {
		value: {
			generatedUtc: clock,
			hailSmallKgM2: recorded.hailSmallKgM2,
			places: cells.map(
				(c) => weather.get(`${c.lat},${c.lon}`) ?? { ...UNKNOWN_GUST_HAIL, status: 'outside' as const }
			),
			attribution: recorded.attribution
		},
		stale,
		fetchedAt: Date.now()
	};
};
/** One run at `clock`, then the clock moves 5 minutes. */
/** One run of the loop, then what it queued sent, as the site does (hooks.server.ts). */
async function run() {
	const now = () => new Date(clock * 1000);
	const done = await runGustAlerts(sql, reader, now);
	const sent = await dispatchDeliveries(sql, { now });
	clock += 5 * MIN;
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
		accountFile = join(mkdtempSync(join(tmpdir(), 'vigie-gust-')), 'sa.json');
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
	weather = new Map([
		[cellOf(lorient), stormy],
		[cellOf(brest), calm],
		[cellOf(corte), UNKNOWN_GUST_HAIL]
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
	"Calculé par Vigie d'après AROME-PI (Météo-France), prévision de 13\u00a0h lue à 14\u00a0h. Pas une vigilance.";

describe('a run', () => {
	it('tells the gusts and the hail of a place once, in one notification, and keeps them', async () => {
		const d = await device([lorient, brest]);
		await setDeviceRules(sql, d.id, rules(gusts(lorient), hail(lorient), gusts(brest, 60)));

		expect(await run()).toMatchObject({ rules: 3, cells: 2, requests: 1, unknown: 0, told: 2, sent: 1 });
		// One request for the two cells, in no particular order.
		expect(asked.map((cells) => [...cells].sort())).toEqual([[cellOf(lorient), cellOf(brest)].sort()]);
		expect(sends).toHaveLength(1);
		const { message } = sends[0];
		expect(message.token).toBe(d.input.token);
		// The soonest first: the hail around 15:00, then the gusts' peak at 16:00 (Paris).
		expect(message.notification).toEqual({
			title: 'Rafales et grêle · Lorient',
			body: `Lorient\u00a0: grêle possible vers 15\u00a0h et rafales à 86 km/h vers 16\u00a0h. ${CREDIT}`
		});
		expect(message.data).toEqual({
			url: '/',
			tag: 'gust-hail-soon',
			place: '47.75,-3.37',
			kind: 'hail_soon',
			at: String(T + 60 * MIN)
		});
		expect((message.android as { notification: unknown }).notification).toEqual({
			tag: 'gust-hail-soon',
			channel_id: 'vigie-alerts'
		});

		// The same episodes, read again from the next runs: not news.
		weather.set(cellOf(lorient), later(stormy, 15 * MIN));
		await runs(4);
		expect(sends).toHaveLength(1);

		const view = await listDeviceRules(sql, d.id, new Date(clock * 1000));
		expect(view.rules.map((r) => [r.kind, r.place.name, r.thresholdKmh, r.leadMinutes, r.state])).toEqual([
			['gusts_soon', 'Brest', 60, 15, 'on'],
			['gusts_soon', 'Lorient', 70, 15, 'on'],
			['hail_soon', 'Lorient', null, 15, 'on']
		]);
		// One notification: the two rows share their time; by kind here.
		expect([...view.history].sort((a, b) => a.kind.localeCompare(b.kind))).toEqual([
			{
				kind: 'gusts_soon',
				place: 'Lorient',
				activity: null,
				eventUtc: T + 90 * MIN,
				endUtc: T + 150 * MIN,
				amount: 86,
				toldUtc: T,
				outcome: 'sent',
				source: 'meteofrance_shortterm',
				readUtc: T
			},
			{
				kind: 'hail_soon',
				place: 'Lorient',
				activity: null,
				eventUtc: T + 60 * MIN,
				endUtc: T + 75 * MIN,
				amount: 9.5,
				toldUtc: T,
				outcome: 'sent',
				source: 'meteofrance_shortterm',
				readUtc: T
			}
		]);
	});

	it('tells one place alone with its period, and the gusts again after an hour of calm', async () => {
		const d = await device([lorient]);
		await setDeviceRules(sql, d.id, rules(gusts(lorient)));
		await run();
		expect(sends.map((s) => s.message.notification)).toEqual([
			{
				title: 'Rafales à 86 km/h vers 16\u00a0h · Lorient',
				body: `Plus de 70 km/h de 15\u00a0h\u00a030 à 16\u00a0h\u00a030. ${CREDIT}`
			}
		]);

		// Gusts of 61 km/h: under 70, not calm (the return is under 60). Then calm: an hour of it arms the rule again.
		const breezy: GustHailPlace = { ...calm, gustKmh: calm.gustKmh.map(() => 61) };
		weather.set(cellOf(lorient), breezy);
		await runs(3);
		weather.set(cellOf(lorient), calm);
		await runs(12);
		const [{ last_event_utc, calm_since }] = await sql`
			select last_event_utc, calm_since from alert_rules where device_id = ${d.id}`;
		expect(last_event_utc).not.toBeNull();
		expect(calm_since).toEqual(new Date((T + 20 * MIN) * 1000));
		await run();
		expect(
			(await sql`select last_event_utc, calm_since from alert_rules where device_id = ${d.id}`)[0]
		).toEqual({ last_event_utc: null, calm_since: null });
		// The next episode, from a later run.
		const at = clock;
		weather.set(cellOf(lorient), later(stormy, at - T));
		await run();
		expect(sends).toHaveLength(2);
		expect(sends[1].message.data).toMatchObject({ kind: 'gusts_soon', at: String(at + 90 * MIN) });
	});

	it('pauses a place the API could not read, reads a run too old as unknown, and never tells either', async () => {
		const d = await device([corte, lorient]);
		await setDeviceRules(sql, d.id, rules(gusts(corte), gusts(lorient)));
		// The API down.
		failing = new Error('the API is down');
		expect(await run()).toMatchObject({ rules: 2, cells: 2, requests: 1, unknown: 2, told: 0, sent: 0 });
		failing = null;
		// An answer the site's cache served stale.
		stale = true;
		expect(await run()).toMatchObject({ unknown: 2, told: 0 });
		stale = false;
		// A run older than 2 h 30: the episode is not told from it.
		weather.set(cellOf(lorient), { ...stormy, runUtc: clock - 151 * MIN });
		expect(await run()).toMatchObject({ unknown: 2, told: 0 });
		expect(sends).toHaveLength(0);
		const view = await listDeviceRules(sql, d.id, new Date(clock * 1000));
		expect(view.rules.map((r) => `${r.place.name}:${r.state}`)).toEqual(['Corte:paused', 'Lorient:paused']);
		// Read again: Lorient's gusts are told, never Corte's unknown.
		weather.set(cellOf(lorient), stormy);
		clock = T;
		expect(await run()).toMatchObject({ unknown: 1, told: 1, sent: 1 });
		expect((await listDeviceRules(sql, d.id, new Date(T * 1000))).rules.map((r) => r.state)).toEqual([
			'paused',
			'on'
		]);
	});

	it('shows a place outside AROME-PI as outside', async () => {
		const d = await device([lorient]);
		await setDeviceRules(sql, d.id, rules(hail(lorient)));
		weather.delete(cellOf(lorient));
		expect(await run()).toMatchObject({ unknown: 0, told: 0 });
		expect((await listDeviceRules(sql, d.id, new Date(clock * 1000))).rules[0].state).toBe('outside');
	});

	it('tells nothing in the quiet hours, and the first run of the morning tells the episode still ahead', async () => {
		const d = await device([lorient]);
		await setDeviceRules(sql, d.id, rules(gusts(lorient)));
		// 06:50 in Paris: the episode ahead waits.
		clock = Date.UTC(2026, 11, 1, 5, 50) / 1000;
		weather.set(cellOf(lorient), later(stormy, clock - T));
		expect(await run()).toMatchObject({ told: 0, sent: 0 });
		const [{ last_event_utc }] = await sql`select last_event_utc from alert_rules where device_id = ${d.id}`;
		expect(last_event_utc).toBeNull();
		// 06:55, still quiet; 07:00, told.
		weather.set(cellOf(lorient), later(stormy, clock - T));
		await run();
		expect(sends).toHaveLength(0);
		await run();
		expect(sends).toHaveLength(1);
		expect(sends[0].message.notification).toMatchObject({
			title: 'Rafales à 86 km/h vers 8\u00a0h\u00a055 · Lorient'
		});
	});

	it('is held by the alerts a day an owner was already sent, the others included', async () => {
		const d = await device([lorient]);
		await setDeviceRules(sql, d.id, rules(gusts(lorient)));
		const [{ id: rule }] = await sql`select id from alert_rules where device_id = ${d.id}`;
		for (let i = 0; i < ALERTS_PER_DAY; i++)
			await sql`insert into alert_events (rule_id, device_id, kind, event_utc, told_at, outcome)
				values (${rule}, ${d.id}, 'rain_soon', ${new Date((T - 3600 * (i + 1)) * 1000)},
					${new Date((T - 3600 * (i + 1)) * 1000)}, 'sent')`;
		expect(await run()).toMatchObject({ told: 1, sent: 0 });
		expect(sends).toHaveLength(0);
		const [event] = await sql`select outcome from alert_events where kind = 'gusts_soon'`;
		expect(event.outcome).toBe('capped');
	});

	it('takes nothing when no rule asks, and is off at 0', async () => {
		expect(await run()).toMatchObject({ rules: 0, cells: 0, requests: 0 });
		expect(asked).toHaveLength(0);
		expect(gustAlertsInterval(undefined)).toBe(300_000);
		expect(gustAlertsInterval('5')).toBe(5_000);
		expect(gustAlertsInterval('2')).toBe(300_000);
		expect(gustAlertsInterval('0')).toBeNull();
	});
});

describe('the rules', () => {
	it('take the gusts from 60 to 100 km/h, 70 by default, and the hail, on the device’s places only', async () => {
		expect(rules(gusts(lorient))).toEqual([{ kind: 'gusts_soon', lat: 47.75, lon: -3.37, thresholdKmh: 70 }]);
		expect(rules(hail(lorient))).toEqual([{ kind: 'hail_soon', lat: 47.75, lon: -3.37 }]);
		expect(parseRules({ rules: [gusts(lorient, 75)] })).toBeInstanceOf(RuleError);
		expect(parseRules({ rules: [{ ...gusts(lorient), thresholdKmh: '70' }] })).toBeInstanceOf(RuleError);
		expect(parseRules({ rules: [{ kind: 'hail_soon', lat: 'x', lon: 1 }] })).toBeInstanceOf(RuleError);
		// One of each kind per place: the rain, the gusts and the hail of ten places.
		const ten = [...Array(10).keys()].map((i) => ({ lat: 47 + i / 10, lon: -3 }));
		expect(
			parseRules({
				rules: ten.flatMap((p) => [{ kind: 'rain_soon', ...p }, gusts(p), hail(p)])
			})
		).toHaveLength(30);
		expect(parseRules({ rules: [...ten, { lat: 46, lon: -3 }].map((p) => gusts(p)) })).toBeInstanceOf(
			RuleError
		);

		const d = await device([lorient]);
		// The base refuses gusts without a threshold or on a spot.
		await expect(
			sql`insert into alert_rules (id, device_id, zone_id, kind)
				select gen_random_uuid(), ${d.id}, id, 'gusts_soon' from zones where device_id = ${d.id} limit 1`
		).rejects.toThrow();
		await expect(
			sql`insert into alert_rules (id, device_id, kind, target_id, target_name, threshold_kmh)
				values (gen_random_uuid(), ${d.id}, 'gusts_soon', 'x', 'X', 70)`
		).rejects.toThrow();
		await expect(setDeviceRules(sql, d.id, rules(gusts(brest)))).rejects.toThrow('places');
		await setDeviceRules(sql, d.id, rules(gusts(lorient, 90), hail(lorient)));
		await setDeviceRules(sql, d.id, rules(gusts(lorient, 60), hail(lorient)));
		expect(
			await sql`select kind, threshold_kmh from alert_rules where device_id = ${d.id} order by kind`
		).toEqual([
			{ kind: 'gusts_soon', threshold_kmh: 60 },
			{ kind: 'hail_soon', threshold_kmh: null }
		]);
	});
});

describe('the way back of 013', () => {
	it('drops the gusts and the hail with what they told, keeps the other alerts, and the migration applies again', async () => {
		const d = await device([lorient]);
		await setDeviceRules(
			sql,
			d.id,
			rules({ kind: 'rain_soon', lat: lorient.lat, lon: lorient.lon }, gusts(lorient), hail(lorient))
		);
		await run();
		expect(await sql`select 1 from alert_events where device_id = ${d.id}`).toHaveLength(2);
		await sql.unsafe(read('down', '013_gust_hail_alerts.down.sql'));
		expect(await sql`select kind from alert_rules where device_id = ${d.id}`).toEqual([
			{ kind: 'rain_soon' }
		]);
		expect(await sql`select 1 from alert_events where device_id = ${d.id}`).toHaveLength(0);
		expect(
			await sql`select 1 from information_schema.columns where table_name = 'alert_rules' and column_name in ('threshold_kmh', 'calm_since')`
		).toHaveLength(0);
		expect(await sql`select 1 from schema_migrations where id = '013_gust_hail_alerts'`).toHaveLength(0);
		await sql.unsafe(read('013_gust_hail_alerts.sql'));
		await sql.unsafe("insert into schema_migrations (id) values ('013_gust_hail_alerts')");
		await setDeviceRules(sql, d.id, rules(hail(lorient)));
		expect(await sql`select kind from alert_rules where device_id = ${d.id}`).toEqual([
			{ kind: 'hail_soon' }
		]);
	});
});
