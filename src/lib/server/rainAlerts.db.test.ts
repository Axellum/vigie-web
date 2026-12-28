// The alerts on criteria (rainAlerts.ts) against a real schema: every migration applied to PostgreSQL with PostGIS (PGlite,
// in memory, reached through the PostgreSQL protocol like the site does). The rain is read from a fake of the API's
// `/v1/rain/soon` and FCM is a fake too: a run reads, decides, keeps and sends, once per shower, never on an unknown place.
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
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
import type { RainSoonAnswer, RainSoonPlace } from '../rainSoon';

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

const {
	parseAppDevice,
	registerAppDevice,
	removeAppDevice,
	deviceBySecret,
	updateAppDevice,
	AppDeviceError
} = await import('./appDevices');
const { listDeviceRules, parseRules, rainInterval, RuleError, runRainAlerts, setDeviceRules } =
	await import('./rainAlerts');
const { ALERTS_PER_DAY } = await import('./ruleAlerts');
const { dispatchDeliveries } = await import('./notify');
const { exportUser } = await import('./accounts');
const { resetFcm } = await import('./fcm');

const MIGRATIONS = join(import.meta.dirname, 'migrations');
const files = readdirSync(MIGRATIONS)
	.filter((f) => f.endsWith('.sql'))
	.sort();
const read = (...p: string[]) => readFileSync(join(MIGRATIONS, ...p), 'utf-8');

let pg: PGlite;
let server: PGLiteSocketServer;
let sql: postgres.Sql;
let url: string;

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
	url = `postgres://postgres@127.0.0.1:${port}/postgres`;
	sql = postgres(url, { max: 1, onnotice: () => {} });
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
const cell = (p: { lat: number; lon: number }) =>
	`${Math.round(p.lat * 100) / 100},${Math.round(p.lon * 100) / 100}`;

let serial = 0;
async function device(places: unknown[], extra: Record<string, unknown> = {}) {
	const parsed = parseAppDevice({
		token: `ok${++serial}:APA91b${'x'.repeat(140)}`,
		lang: 'fr',
		timeZone: 'Europe/Paris',
		places,
		...extra
	});
	if (parsed instanceof AppDeviceError) throw parsed;
	const secret = await registerAppDevice(sql, parsed, 100_000);
	return { secret, id: (await deviceBySecret(sql, secret))!.id, input: parsed };
}

function rules(...points: { lat: number; lon: number }[]) {
	const parsed = parseRules({ rules: points.map((p) => ({ kind: 'rain_soon', lat: p.lat, lon: p.lon })) });
	if (parsed instanceof RuleError) throw parsed;
	return parsed;
}

// --- The rain, as the API would answer it: a place per cell, "outside" for a cell not set. ---
const T = 1_796_026_500; // 2026-11-30 08:15 UTC, 09:15 in Paris
const MIN = 60;
const dry: RainSoonPlace = {
	status: 'ok',
	source: 'meteofrance_piaf',
	horizonMinutes: 60,
	wetNow: false,
	rainStartsUtc: null,
	rainEndsUtc: null,
	maxMmH: 0
};
const rainAt = (start: number): RainSoonPlace => ({ ...dry, rainStartsUtc: start, maxMmH: 2.4 });
const unknown: RainSoonPlace = { ...dry, status: 'unknown', source: null, wetNow: null, maxMmH: null };

let weather = new Map<string, RainSoonPlace>();
let asked: string[][] = [];
let clock = T;
let failing: Error | null = null;
let stale = false;
let lagS = 0;
const reader = async (cells: { lat: number; lon: number }[]) => {
	asked.push(cells.map((c) => `${c.lat},${c.lon}`));
	if (failing) throw failing;
	const value: RainSoonAnswer = {
		generatedUtc: clock - lagS,
		places: cells.map(
			(c) =>
				weather.get(`${c.lat},${c.lon}`) ?? {
					...unknown,
					status: 'outside'
				}
		),
		attribution: 'Source: Météo-France'
	};
	return { value, stale, fetchedAt: Date.now() };
};
/** One run at `clock` and what it queued sent, as the site does (hooks.server.ts), then the clock moves 5 minutes. */
async function run() {
	const now = () => new Date(clock * 1000);
	const done = await runRainAlerts(sql, reader, now);
	const sent = await dispatchDeliveries(sql, { now });
	clock += 5 * MIN;
	return { ...done, sent };
}
/** `n` runs with the same weather. */
async function runs(n: number) {
	for (let i = 0; i < n; i++) await run();
}

// --- FCM, faked: what was sent, by token. ---
const SA_URI = 'https://oauth2.example.org/token';
const sends: { token: string; message: Record<string, unknown> }[] = [];
let goneTokens = new Set<string>();

let accountFile: string | null = null;
function useFcm() {
	if (!accountFile) {
		accountFile = join(mkdtempSync(join(tmpdir(), 'vigie-rain-')), 'sa.json');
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
			if (goneTokens.has(message.token))
				return Response.json(
					{ error: { status: 'NOT_FOUND', details: [{ errorCode: 'UNREGISTERED' }] } },
					{ status: 404 }
				);
			sends.push({ token: message.token, message });
			return Response.json({ name: 'projects/vigie-test/messages/1' });
		})
	);
}

beforeEach(async () => {
	await sql`delete from app_devices`;
	await sql`delete from users`;
	weather = new Map();
	asked = [];
	clock = T;
	failing = null;
	stale = false;
	lagS = 0;
	sends.length = 0;
	goneTokens = new Set();
	useFcm();
});

afterEach(() => {
	vi.unstubAllGlobals();
	delete env.VIGIE_FCM_SERVICE_ACCOUNT;
	delete env.VIGIE_FCM_BASE_URL;
	resetFcm();
});

const ruleRow = async (deviceId: string) =>
	(
		await sql<
			{
				id: string;
				zone_id: string;
				lead_minutes: number;
				last_event_utc: Date | null;
				dry_since: Date | null;
			}[]
		>`select id, zone_id, lead_minutes, last_event_utc, dry_since from alert_rules where device_id = ${deviceId}`
	)[0];

describe('a run', () => {
	it('says, and keeps, how strong the radar measures a rain the forecast does not have', async () => {
		const d = await device([lorient]);
		await setDeviceRules(sql, d.id, rules(lorient));
		weather.set(cell(lorient), dry);
		await runs(8);
		weather.set(cell(lorient), {
			...dry,
			wetNow: true,
			rainStartsUtc: clock,
			startUtc: clock,
			intervalMinutes: 5,
			rate5mMmH: Array(12).fill(0),
			radarMmH: 4,
			radarNearMmH: 6
		});
		expect(await run()).toMatchObject({ told: 1, sent: 1 });
		expect(sends[0].message.notification).toEqual({
			title: 'Pluie dès maintenant · Lorient',
			body: 'Modérée, fin non connue.'
		});
		const [kept] = await sql`select max_mm_h from alert_events where device_id = ${d.id}`;
		expect(Number(kept.max_mm_h)).toBe(4);
	});

	it('tells no light rain, and tells the shower that comes behind it', async () => {
		const d = await device([lorient]);
		await setDeviceRules(sql, d.id, rules(lorient));
		/** Read at `clock`: 1 mm/h now, then `next` from the third step on. */
		const steps = (next: number): RainSoonPlace => ({
			...dry,
			wetNow: true,
			rainStartsUtc: clock,
			maxMmH: Math.max(1, next),
			startUtc: clock,
			intervalMinutes: 5,
			rate5mMmH: [1, 1, ...Array(10).fill(next)],
			radarMmH: 0.4,
			radarNearMmH: 0.6
		});
		for (let i = 0; i < 8; i++) {
			weather.set(cell(lorient), steps(1));
			await run();
		}
		expect(sends).toHaveLength(0);
		weather.set(cell(lorient), steps(9));
		expect(await run()).toMatchObject({ told: 1, sent: 1 });
		expect(sends[0].message.notification).toEqual({
			title: 'Pluie dans 10 min · Lorient',
			body: expect.stringMatching(/^Forte, /)
		});
	});

	it('tells a rain in 10 minutes once, after 30 dry minutes, and not the rain in sight when the rule is made', async () => {
		const d = await device([lorient]);
		await setDeviceRules(sql, d.id, rules(lorient));

		// T: the rule is new, the rain in sight is not news.
		weather.set(cell(lorient), rainAt(clock + 10 * MIN));
		await run();
		expect(sends).toHaveLength(0);
		// T + 5 to T + 35: dry. T + 40: a rain at T + 50.
		weather.set(cell(lorient), dry);
		await runs(7);
		weather.set(cell(lorient), rainAt(clock + 10 * MIN));
		expect(await run()).toMatchObject({ rules: 1, cells: 1, requests: 1, unknown: 0, told: 1, sent: 1 });
		expect(sends).toHaveLength(1);
		const { message } = sends[0];
		expect(message.token).toBe(d.input.token);
		// 08:55 UTC is 09:55 in Paris.
		expect(message.notification).toEqual({
			title: 'Pluie dans 10 min · Lorient',
			body: 'Modérée, à partir de 10\u00a0h\u00a005.'
		});
		expect(message.data).toEqual({
			url: '/',
			tag: 'rain-soon',
			place: '47.75,-3.37',
			kind: 'rain_soon',
			at: String(T + 50 * MIN)
		});
		expect((message.android as { notification: unknown }).notification).toEqual({
			tag: 'rain-soon',
			channel_id: 'vigie-alerts'
		});

		// The same shower: its forecast moves, then it rains.
		weather.set(cell(lorient), rainAt(clock + 10 * MIN));
		await run();
		weather.set(cell(lorient), { ...dry, wetNow: true, rainStartsUtc: clock, maxMmH: 3 });
		await runs(3);
		expect(sends).toHaveLength(1);

		const view = await listDeviceRules(sql, d.id, new Date(clock * 1000));
		expect(view.rules).toEqual([
			{
				kind: 'rain_soon',
				place: { name: 'Lorient', lat: 47.75, lon: -3.37 },
				leadMinutes: 15,
				target: null,
				activity: null,
				evening: null,
				morning: null,
				thresholdCm: null,
				thresholdKmh: null,
				auroraLevel: null,
				night: null,
				state: 'on',
				checkedUtc: clock - 5 * MIN,
				readUtc: clock - 5 * MIN,
				lastSentUtc: T + 40 * MIN
			}
		]);
		expect(view.history).toEqual([
			{
				kind: 'rain_soon',
				place: 'Lorient',
				activity: null,
				eventUtc: T + 50 * MIN,
				endUtc: null,
				amount: null,
				toldUtc: T + 40 * MIN,
				outcome: 'sent',
				source: 'meteofrance_piaf',
				readUtc: T + 40 * MIN
			}
		]);
	});

	it('never tells an unknown place, shows it paused, and its dry spell starts again', async () => {
		const d = await device([corte, brest]);
		await setDeviceRules(sql, d.id, rules(corte, brest));
		weather.set(cell(corte), dry);
		weather.set(cell(brest), dry);
		await runs(8);
		const lastGood = clock - 5 * MIN;

		weather.set(cell(corte), unknown);
		weather.set(cell(brest), unknown);
		expect(await run()).toMatchObject({ unknown: 2, told: 0 });
		const paused = (await listDeviceRules(sql, d.id, new Date(clock * 1000))).rules;
		expect(paused.map((r) => [r.place.name, r.state, r.readUtc])).toEqual([
			['Brest', 'paused', lastGood],
			['Corte', 'paused', lastGood]
		]);
		// The rain right after: the 40 dry minutes before the unknown do not count.
		weather.set(cell(corte), rainAt(clock + 10 * MIN));
		await run();
		expect(sends).toHaveLength(0);

		// The API down, an answer served stale by the site's cache, or one read long ago: the same.
		weather.set(cell(brest), dry);
		failing = new Error('Vigie API unreachable');
		expect(await run()).toMatchObject({ requests: 1, unknown: 2, told: 0 });
		failing = null;
		stale = true;
		expect(await run()).toMatchObject({ unknown: 2 });
		stale = false;
		lagS = 11 * MIN;
		expect(await run()).toMatchObject({ unknown: 2 });
		lagS = 0;
		expect((await ruleRow(d.id)).dry_since).toBeNull();
		expect(sends).toHaveLength(0);
	});

	it('keeps the rain in quiet hours, holds it at the ceiling of a day, and names several places in one notification', async () => {
		// 22:15 UTC is 23:15 in Paris. A device of the app has no choice of quiet hours: its rain waits for the morning.
		const quiet = await device([lorient]);
		await setDeviceRules(sql, quiet.id, rules(lorient));
		clock = T + 14 * 3600;
		weather.set(cell(lorient), dry);
		await runs(7);
		weather.set(cell(lorient), rainAt(clock + 10 * MIN));
		await run();
		await run();
		expect(sends).toHaveLength(0);
		const kept = await sql`select outcome from alert_events where device_id = ${quiet.id}`;
		expect(kept.map((e) => e.outcome)).toEqual(['quiet']);
		await removeAppDevice(sql, quiet.secret);

		// The ceiling: ALERTS_PER_DAY notifications in the last 24 hours.
		clock = T;
		const busy = await device([lorient]);
		await setDeviceRules(sql, busy.id, rules(lorient));
		const { id: ruleId } = await ruleRow(busy.id);
		for (let i = 1; i <= ALERTS_PER_DAY; i++) {
			const at = new Date((T - i * 3600) * 1000);
			await sql`
				insert into alert_events (rule_id, device_id, kind, event_utc, told_at, outcome)
				values (${ruleId}, ${busy.id}, 'rain_soon', ${at}, ${at}, 'sent')`;
		}
		weather.set(cell(lorient), dry);
		await runs(7);
		weather.set(cell(lorient), rainAt(clock + 10 * MIN));
		await run();
		expect(sends).toHaveLength(0);
		const outcomes = await sql`
			select outcome from alert_events where device_id = ${busy.id} order by told_at desc`;
		expect(outcomes[0].outcome).toBe('capped');
		await removeAppDevice(sql, busy.secret);

		// Two places told in the same run: one notification, the soonest first.
		clock = T;
		const two = await device([brest, lorient], { lang: 'en' });
		await setDeviceRules(sql, two.id, rules(lorient, brest));
		weather.set(cell(brest), dry);
		weather.set(cell(lorient), dry);
		await runs(7);
		weather.set(cell(brest), rainAt(clock + 10 * MIN));
		weather.set(cell(lorient), rainAt(clock + 5 * MIN));
		expect(await run()).toMatchObject({ told: 2, sent: 1 });
		expect(sends).toHaveLength(1);
		expect(sends[0].message.notification).toEqual({
			title: 'Rain soon · Lorient, Brest',
			body: 'Lorient around 09:55, Brest around 10:00.'
		});
		const told = await sql`select outcome, told_at from alert_events where device_id = ${two.id}`;
		expect(told.map((e) => e.outcome)).toEqual(['sent', 'sent']);
		expect(new Set(told.map((e) => e.told_at.getTime())).size).toBe(1);
	});

	it('reads each cell once, 100 cells a request, whatever the number of rules', async () => {
		// 2,000 devices with a place each, two by two in 1,000 cells of 0.01°.
		await sql`
			with d as (
				insert into app_devices (id, secret_hash, fcm_token)
				select gen_random_uuid(), sha256(convert_to('load' || i, 'UTF8')),
					'load' || i || ':APA91b' || repeat('x', 140)
				from generate_series(1, 2000) i
				returning id, fcm_token
			), n as (
				select id, split_part(substr(fcm_token, 5), ':', 1)::int % 1000 as k from d
			), z as (
				insert into zones (id, device_id, name, kind, min_level, kinds, lat, lon, radius_km, geom)
				select gen_random_uuid(), n.id, 'P' || n.k, 'circle', 'RED', '{VIGILANCE}', round(44 + n.k * 0.01, 2), 2.0,
					10, ST_Buffer(ST_SetSRID(ST_MakePoint(2.0, round(44 + n.k * 0.01, 2)), 4326)::geography,
					10000)::geography(Polygon, 4326)
				from n
				returning id, device_id
			)
			insert into alert_rules (id, device_id, zone_id, kind)
			select gen_random_uuid(), device_id, id, 'rain_soon' from z`;
		const done = await run();
		expect(done).toMatchObject({ rules: 2000, cells: 1000, requests: 10, told: 0, sent: 0 });
		expect(asked.map((a) => a.length)).toEqual(Array(10).fill(100));
		expect(new Set(asked.flat()).size).toBe(1000);
		// The measure of a run (plan of the alerts, § 6), on this database in memory.
		console.log(
			`a run of ${done.rules} rules over ${done.cells} cells: ${done.requests} requests, ${done.ms} ms`
		);
	}, 120_000);

	it('forgets a device FCM no longer knows, and goes on', async () => {
		const gone = await device([lorient]);
		const other = await device([lorient]);
		goneTokens.add(gone.input.token);
		await setDeviceRules(sql, gone.id, rules(lorient));
		await setDeviceRules(sql, other.id, rules(lorient));
		weather.set(cell(lorient), dry);
		await runs(7);
		weather.set(cell(lorient), rainAt(clock + 10 * MIN));
		expect(await run()).toMatchObject({ told: 2, sent: 1 });
		expect(await deviceBySecret(sql, gone.secret)).toBeNull();
		expect(await sql`select 1 from alert_rules where device_id = ${gone.id}`).toHaveLength(0);
		expect(sends.map((s) => s.token)).toEqual([other.input.token]);
	});

	it('sends the rule of an account to its devices, at night when it did not ask for quiet hours, and the account’s export has it', async () => {
		clock = T + 14 * 3600;
		const [{ id: userId }] = await sql<{ id: string }[]>`
			insert into users (id, name, lang) values (gen_random_uuid(), 'rain', 'fr') returning id`;
		const token = `acct:APA91b${'y'.repeat(140)}`;
		await sql`
			insert into push_subscriptions (id, user_id, fcm_token) values (gen_random_uuid(), ${userId}, ${token})`;
		const [{ id: zoneId }] = await sql<{ id: string }[]>`
			insert into zones (id, user_id, name, kind, lat, lon, radius_km, kinds, geom)
			values (gen_random_uuid(), ${userId}, 'Plage', 'circle', 47.75, -3.37, 10, '{VIGILANCE}',
				ST_Buffer(ST_SetSRID(ST_MakePoint(-3.37, 47.75), 4326)::geography, 10000)::geography(Polygon, 4326))
			returning id`;
		await sql`
			insert into alert_rules (id, user_id, zone_id, kind)
			values (gen_random_uuid(), ${userId}, ${zoneId}, 'rain_soon')`;
		weather.set(cell(lorient), dry);
		await runs(7);
		weather.set(cell(lorient), rainAt(clock + 10 * MIN));
		expect(await run()).toMatchObject({ told: 1, sent: 1 });
		expect(sends.map((s) => s.token)).toEqual([token]);
		expect((sends[0].message.notification as { title: string }).title).toBe('Pluie dans 10 min · Plage');
		// No point for the app of an account: it opens its zone itself.
		expect((sends[0].message.data as Record<string, string>).place).toBeUndefined();
		const exported = await exportUser(sql, userId);
		expect(exported.alert_rules).toHaveLength(1);
		expect(exported.alert_events).toMatchObject([{ kind: 'rain_soon', zone: 'Plage', outcome: 'sent' }]);
	});
});

describe('the rules of a device', () => {
	it('are checked: the rain soon, a point, a known lead time, at most one per place', () => {
		const code = (body: unknown) => (parseRules(body) as InstanceType<typeof RuleError>).code;
		expect(code(null)).toBe('body');
		expect(code({ rules: 'rain' })).toBe('body');
		expect(code({ rules: [{ kind: 'snow', lat: 47, lon: -3 }] })).toBe('rules');
		expect(code({ rules: [{ kind: 'rain_soon', lat: '47', lon: -3 }] })).toBe('rules');
		expect(code({ rules: [{ kind: 'rain_soon', lat: 47, lon: -3, leadMinutes: 7 }] })).toBe('rules');
		const many = Array.from({ length: 11 }, (_, i) => ({ kind: 'rain_soon', lat: 40 + i, lon: 0 }));
		expect(code({ rules: many })).toBe('rules');
		expect(
			parseRules({
				rules: [
					{ kind: 'rain_soon', lat: 47.7483, lon: -3.3702 },
					{ kind: 'rain_soon', lat: 47.75, lon: -3.37, leadMinutes: 30 }
				]
			})
		).toEqual([{ kind: 'rain_soon', lat: 47.75, lon: -3.37, leadMinutes: 30 }]);
	});

	it('are on its places only, keep what they were told, follow a place whose bell changed, and go with it', async () => {
		const d = await device([lorient]);
		await expect(setDeviceRules(sql, d.id, rules(brest))).rejects.toMatchObject({ code: 'places' });
		await setDeviceRules(sql, d.id, rules(lorient));
		await sql`update alert_rules set last_event_utc = now(), dry_since = now() where device_id = ${d.id}`;
		const first = await ruleRow(d.id);

		// A new lead time: the same rule.
		const thirty = parseRules({ rules: [{ kind: 'rain_soon', ...lorient, leadMinutes: 30 }] });
		if (thirty instanceof RuleError) throw thirty;
		await setDeviceRules(sql, d.id, thirty);
		expect(await ruleRow(d.id)).toMatchObject({ id: first.id, lead_minutes: 30 });

		// The bell of the place changed (another radius and level): a new zone at the same point, the rule follows it.
		const input = (places: unknown[]) => {
			const parsed = parseAppDevice({ token: d.input.token, timeZone: 'Europe/Paris', places });
			if (parsed instanceof AppDeviceError) throw parsed;
			return parsed;
		};
		await updateAppDevice(sql, d.secret, input([{ ...lorient, radiusKm: 25, minLevel: 'ORANGE' }]));
		const moved = await ruleRow(d.id);
		expect(moved.id).toBe(first.id);
		expect(moved.zone_id).not.toBe(first.zone_id);
		expect(moved.last_event_utc).toEqual(first.last_event_utc);

		// The bell on « jamais », the rain kept: a zone with no kind of official alert, and the rule still follows it.
		await updateAppDevice(sql, d.secret, input([{ ...lorient, minLevel: 'NONE' }]));
		const quiet = await ruleRow(d.id);
		expect(quiet.id).toBe(first.id);
		expect(quiet.zone_id).not.toBe(moved.zone_id);
		const [{ kinds }] = await sql<{ kinds: string[] }[]>`select kinds from zones where id = ${quiet.zone_id}`;
		expect(kinds).toEqual([]);

		// The place moved away: its rule goes. No rule: none. Then the device: everything goes.
		await updateAppDevice(sql, d.secret, input([brest]));
		expect(await ruleRow(d.id)).toBeUndefined();
		await setDeviceRules(sql, d.id, rules(brest));
		await setDeviceRules(sql, d.id, []);
		expect(await ruleRow(d.id)).toBeUndefined();
		await setDeviceRules(sql, d.id, rules(brest));
		await removeAppDevice(sql, d.secret);
		expect(await sql`select 1 from alert_rules`).toHaveLength(0);
	});

	it('stay with the place when « Ici », at the same point with its own bell, goes', async () => {
		const d = await device([lorient]);
		const send = async (places: unknown[]) => {
			const parsed = parseAppDevice({ token: d.input.token, timeZone: 'Europe/Paris', places });
			if (parsed instanceof AppDeviceError) throw parsed;
			await updateAppDevice(sql, d.secret, parsed);
		};
		const home = (minLevel: string) => ({ ...lorient, name: 'Port de Lorient', minLevel });
		const nameOf = async (zone: string) =>
			(await sql<{ name: string }[]>`select name from zones where id = ${zone}`)[0].name;
		// The home saved after « Ici » was there: the rule is on the older of their two zones.
		await send([home('YELLOW'), lorient]);
		await setDeviceRules(sql, d.id, rules(lorient));
		await sql`update alert_rules set last_event_utc = now(), dry_since = now() where device_id = ${d.id}`;
		const first = await ruleRow(d.id);
		expect(await nameOf(first.zone_id)).toBe('Lorient');

		// The bell of the home on « jamais »: the same rule, with what it was told.
		await send([home('NONE'), lorient]);
		await setDeviceRules(sql, d.id, rules(lorient));
		expect(await ruleRow(d.id)).toMatchObject({ id: first.id, last_event_utc: first.last_event_utc });

		// « Ici » goes: the rain of the home is still told, not told again.
		await send([home('NONE'), { ...brest, moved: true }]);
		const left = await ruleRow(d.id);
		expect(left).toMatchObject({ id: first.id, last_event_utc: first.last_event_utc });
		expect(await nameOf(left.zone_id)).toBe('Port de Lorient');

		// « Ici » comes back, then the bell of the home changes: its zone is the newer of the two, and the rule stays on it.
		await send([home('NONE'), { ...lorient, moved: true }]);
		await send([home('RED'), lorient]);
		await setDeviceRules(sql, d.id, rules(lorient));
		const again = await ruleRow(d.id);
		expect(again).toMatchObject({ id: first.id, last_event_utc: first.last_event_utc });
		expect(await nameOf(again.zone_id)).toBe('Port de Lorient');
		// Sent after « Ici » or before, its bell off: the rule still has the name of the home.
		for (const places of [
			[lorient, home('NONE')],
			[home('YELLOW'), lorient]
		]) {
			await send(places);
			await setDeviceRules(sql, d.id, rules(lorient));
			const same = await ruleRow(d.id);
			expect(same.id).toBe(first.id);
			expect(await nameOf(same.zone_id)).toBe('Port de Lorient');
		}
		await removeAppDevice(sql, d.secret);
	});

	it('go to a home without a bell, not to « Ici » which was at its point before', async () => {
		const home = { ...lorient, name: 'Port de Lorient', minLevel: 'NONE' };
		const ruled = async (d: { id: string }) => {
			await setDeviceRules(sql, d.id, rules(lorient));
			return (await listDeviceRules(sql, d.id)).rules.map((r) => r.place.name);
		};
		const d = await device([lorient]);
		const next = parseAppDevice({ token: d.input.token, timeZone: 'Europe/Paris', places: [lorient, home] });
		if (next instanceof AppDeviceError) throw next;
		await updateAppDevice(sql, d.secret, next);
		expect(await ruled(d)).toEqual(['Port de Lorient']);
		await removeAppDevice(sql, d.secret);
		// Both sent at once.
		const both = await device([lorient, home]);
		expect(await ruled(both)).toEqual(['Port de Lorient']);
		await removeAppDevice(sql, both.secret);
	});

	it('run every 5 minutes unless VIGIE_RAIN_INTERVAL_S says otherwise, 0 turning them off', () => {
		expect(rainInterval(undefined)).toBe(300_000);
		expect(rainInterval('')).toBe(300_000);
		expect(rainInterval('60')).toBe(60_000);
		expect(rainInterval('2')).toBe(300_000);
		expect(rainInterval('often')).toBe(300_000);
		expect(rainInterval('0')).toBeNull();
	});
});

describe('the script of the person who runs the site', () => {
	const script = (...args: string[]) =>
		promisify(execFile)(process.execPath, ['scripts/rain-alerts.mjs', ...args], {
			cwd: join(import.meta.dirname, '..', '..', '..'),
			env: { ...process.env, DATABASE_URL: url },
			encoding: 'utf-8'
		}).then((r) => r.stdout);

	it('lists the zones with a point, puts the rain soon on one and takes it off, never printing a position', async () => {
		const d = await device([lorient]);
		const [{ id: zoneId }] = await sql<{ id: string }[]>`select id from zones where device_id = ${d.id}`;
		const before = await script('--list');
		expect(before).toContain(`${zoneId}  app device ${d.id.slice(0, 8)}  Lorient  [-]`);
		expect(before).not.toContain('47.75');
		expect(await script('--add', zoneId, '10')).toContain('10 min ahead');
		expect(await ruleRow(d.id)).toMatchObject({ lead_minutes: 10 });
		expect(await script('--list')).toContain('[rain soon 10 min, not read yet]');
		expect(await script('--remove', zoneId)).toContain('is off');
		expect(await ruleRow(d.id)).toBeUndefined();
		await expect(script('--add', zoneId, '7')).rejects.toThrow();
	}, 60_000);
});

describe('the way back of 011', () => {
	it('drops the rules and what they told, keeps the devices and their zones, and the migration applies again', async () => {
		const d = await device([lorient]);
		await setDeviceRules(sql, d.id, rules(lorient));
		await sql.unsafe(read('down', '013_gust_hail_alerts.down.sql'));
		await sql.unsafe(read('down', '012_spot_alerts.down.sql'));
		await sql.unsafe(read('down', '011_alert_rules.down.sql'));
		expect(
			await sql`select 1 from information_schema.tables where table_name in ('alert_rules', 'alert_events')`
		).toHaveLength(0);
		expect(await sql`select 1 from schema_migrations where id = '011_alert_rules'`).toHaveLength(0);
		expect(await sql`select 1 from zones where device_id = ${d.id}`).toHaveLength(1);
		await sql.unsafe(read('011_alert_rules.sql'));
		await sql.unsafe("insert into schema_migrations (id) values ('011_alert_rules')");
		await sql.unsafe(read('012_spot_alerts.sql'));
		await sql.unsafe("insert into schema_migrations (id) values ('012_spot_alerts')");
		await sql.unsafe(read('013_gust_hail_alerts.sql'));
		await sql.unsafe("insert into schema_migrations (id) values ('013_gust_hail_alerts')");
		expect(await sql`select 1 from alert_rules`).toHaveLength(0);
	});
});
