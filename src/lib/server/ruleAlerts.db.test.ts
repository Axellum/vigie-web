// The alerts Vigie calculates (rainAlerts.ts, gustAlerts.ts, auroraAlerts.ts, spotAlerts.ts) when the database restarts while one
// is told: each leaves once, neither twice nor never. Every migration is applied to PostgreSQL with PostGIS (PGlite, in memory),
// and the line between the site and it is cut (cutLine.ts); FCM and the readings of the API are fakes.
import { generateKeyPairSync } from 'node:crypto';
import { mkdtempSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { auroraFromApi } from '../sky';
import { gustHailFromApi } from '../gustHail';
import { UNKNOWN_PLACE } from '../rainSoon';
import type { SeaOverview } from '../sea/overview';
import { snowAnswerFromApi } from '../spotAlerts';
import { CutLine, type Trap } from './cutLine';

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
const { listDeviceRules, parseRules, RuleError, runRainAlerts, setDeviceRules } =
	await import('./rainAlerts');
const { runGustAlerts } = await import('./gustAlerts');
const { runAuroraAlerts } = await import('./auroraAlerts');
const { runSpotAlerts } = await import('./spotAlerts');
const { dispatchDeliveries, matchAndNotify } = await import('./notify');
const { ALERTS_PER_DAY, triedUntil } = await import('./ruleAlerts');
const { resetFcm } = await import('./fcm');
const { serializeBatches } = (await import(
	pathToFileURL(join(import.meta.dirname, '../../../e2e/pglite-batches.mjs')).href
)) as { serializeBatches: (s: PGLiteSocketServer) => void };

const ROOT = join(import.meta.dirname, '..', '..', '..');
const MIGRATIONS = join(import.meta.dirname, 'migrations');
const recorded = (name: string) =>
	JSON.parse(readFileSync(join(ROOT, 'e2e', 'fixtures', `${name}.json`), 'utf-8'));

let pg: PGlite;
let server: PGLiteSocketServer;
let sql: postgres.Sql;
let port: number;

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
	port = await freePort();
	server = new PGLiteSocketServer({ db: pg, port, host: '127.0.0.1', maxConnections: 8 });
	serializeBatches(server);
	await server.start();
	sql = postgres(`postgres://postgres@127.0.0.1:${port}/postgres`, { max: 1, onnotice: () => {} });
	for (const f of readdirSync(MIGRATIONS).sort())
		if (f.endsWith('.sql')) await sql.unsafe(readFileSync(join(MIGRATIONS, f), 'utf-8'));
}, 120_000);

afterAll(async () => {
	await sql?.end({ timeout: 2 });
	await server?.stop();
	await pg?.close();
});

// --- FCM, faked: the messages that left, and what happens as one leaves. ---
const SA_URI = 'https://oauth2.example.org/token';
interface Sent {
	token: string;
	notification: { title: string; body: string };
	data: Record<string, string>;
	android: { ttl: string; notification: { tag: string; channel_id: string } };
}
const sends: Sent[] = [];
let onPush = () => {};
/** FCM answers that it cannot take a message now. */
let refusing = false;
let account: string;

let line: CutLine;
/** The pool of the site, whose line to the database a test cuts. */
let site: postgres.Sql;

beforeAll(() => {
	account = join(mkdtempSync(join(tmpdir(), 'vigie-rules-')), 'sa.json');
	writeFileSync(
		account,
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
});

beforeEach(async () => {
	await sql`delete from app_devices`;
	await sql`delete from users`;
	sends.length = 0;
	refusing = false;
	onPush = () => {};
	env.VIGIE_FCM_SERVICE_ACCOUNT = account;
	env.VIGIE_FCM_BASE_URL = 'https://fcm.example.org';
	vi.stubGlobal(
		'fetch',
		vi.fn(async (to: string | URL, init: RequestInit = {}) => {
			if (String(to) === SA_URI) return Response.json({ access_token: 'ya29.test', expires_in: 3599 });
			if (refusing) return Response.json({ error: { status: 'UNAVAILABLE' } }, { status: 503 });
			sends.push(JSON.parse(String(init.body)).message);
			onPush();
			return Response.json({ name: 'projects/vigie-test/messages/1' });
		})
	);
	vi.spyOn(console, 'error').mockImplementation(() => {});
	line = new CutLine(port);
	site = postgres(await line.listen(), { max: 2, connect_timeout: 10, onnotice: () => {} });
});

afterEach(async () => {
	await site.end({ timeout: 1 });
	await line.close();
	vi.unstubAllGlobals();
	vi.restoreAllMocks();
	delete env.VIGIE_FCM_SERVICE_ACCOUNT;
	delete env.VIGIE_FCM_BASE_URL;
	resetFcm();
});

// --- One rule of each kind, and a reading that is news for it at `t`. The places are public ones. ---
const MIN = 60;
const H = 3600;
const lorient = { name: 'Lorient', lat: 47.7483, lon: -3.3702 };
const tromso = { name: 'Tromsø', lat: 69.65, lon: 18.96 };
const hossegor = { id: 'hossegor-la-centrale', name: 'Hossegor · La Centrale', lat: 43.6672, lon: -1.4426 };
const read = <T>(value: T) => ({ value, stale: false, fetchedAt: Date.now() });

const RAIN_T = 1_796_026_500; // 2026-11-30, 09:15 in Paris
const ROUND = Date.UTC(2026, 10, 30, 18) / 1000; // 2026-11-30, 19:00 in Paris
const TOMORROW_8 = Date.UTC(2026, 11, 1, 7) / 1000;
const gusts = recorded('gusts-hail-soon');
const storm = gustHailFromApi(gusts, gusts.count);
const night = auroraFromApi(recorded('sky-aurora'));
const snowfall = recorded('ski-snowfall');
const cauterets = snowfall.areas.find((a: { id: string }) => a.id === 'ski-cauterets-e610');
const noSpot = async () => read({ generated: ROUND, spots: [] } as unknown as SeaOverview);

interface Case {
	kind: string;
	/** A time the rule tells its reading, in the evening or the day of the device. */
	t: number;
	timeZone?: string;
	place: { name: string; lat: number; lon: number };
	rule: Record<string, unknown>;
	run: (db: postgres.Sql, at: number) => Promise<unknown>;
	/** What the app reads in the message, and the start of its title. */
	data: Record<string, string>;
	title: string;
}

const CASES: Case[] = [
	{
		kind: 'rain_soon',
		t: RAIN_T,
		place: lorient,
		rule: { kind: 'rain_soon', lat: lorient.lat, lon: lorient.lon },
		run: (db, at) =>
			runRainAlerts(
				db,
				async (cells) =>
					read({
						generatedUtc: at,
						places: cells.map(() => ({
							...UNKNOWN_PLACE,
							status: 'ok' as const,
							source: 'meteofrance_piaf' as const,
							horizonMinutes: 60,
							wetNow: false,
							rainStartsUtc: RAIN_T + 14 * MIN,
							maxMmH: 2.4
						})),
						attribution: 'Source: Météo-France'
					}),
				() => new Date(at * 1000)
			),
		data: {
			url: '/',
			tag: 'rain-soon',
			kind: 'rain_soon',
			place: '47.75,-3.37',
			at: String(RAIN_T + 14 * MIN)
		},
		title: 'Pluie dans '
	},
	{
		kind: 'gusts_soon',
		t: gusts.generated_utc,
		place: lorient,
		rule: { kind: 'gusts_soon', lat: lorient.lat, lon: lorient.lon },
		run: (db, at) =>
			runGustAlerts(
				db,
				async (cells) => read({ ...storm, generatedUtc: at, places: cells.map(() => storm.places[0]) }),
				() => new Date(at * 1000)
			),
		data: { url: '/', tag: 'gust-hail-soon', kind: 'gusts_soon', place: '47.75,-3.37' },
		title: 'Rafales'
	},
	{
		kind: 'aurora_visible',
		t: night.generated,
		timeZone: 'America/New_York',
		place: tromso,
		rule: { kind: 'aurora_visible', lat: tromso.lat, lon: tromso.lon },
		run: (db, at) =>
			runAuroraAlerts(
				db,
				async () => read({ ...night, generated: at }),
				() => new Date(at * 1000)
			),
		data: { url: '/sky', tag: 'aurora-visible', kind: 'aurora_visible', place: '69.65,18.96' },
		title: 'Aurores possibles'
	},
	{
		kind: 'activity_slot',
		t: ROUND + MIN,
		place: lorient,
		rule: { kind: 'activity_slot', target: hossegor, activity: 'surf' },
		run: (db, at) =>
			runSpotAlerts(
				db,
				async () =>
					read({
						generated: at - 5 * MIN,
						windRange: null,
						spots: [
							{
								...hossegor,
								place: null,
								activities: [
									{
										id: 'surf',
										available: true,
										verdict: 'good',
										reason: null,
										slot: { start: TOMORROW_8, end: TOMORROW_8 + 3 * H },
										now: 'poor'
									}
								],
								warnings: 'ok',
								coastalLevel: null
							}
						],
						limits: null,
						disclaimer: null,
						stale: false,
						attribution: 'Weather data by Open-Meteo.com'
					} as SeaOverview),
				async () => read(snowAnswerFromApi(snowfall)!),
				() => new Date(at * 1000)
			),
		data: {
			url: '/surf/hossegor-la-centrale',
			tag: 'activity-slot',
			kind: 'activity_slot',
			target: hossegor.id,
			activity: 'surf',
			at: String(TOMORROW_8)
		},
		title: 'Surf'
	},
	{
		kind: 'fresh_snow',
		t: snowfall.generated_utc,
		place: lorient,
		rule: {
			kind: 'fresh_snow',
			target: { id: cauterets.id, name: cauterets.name, lat: cauterets.lat, lon: cauterets.lon }
		},
		run: (db, at) =>
			runSpotAlerts(
				db,
				noSpot,
				async () => read(snowAnswerFromApi(snowfall)!),
				() => new Date(at * 1000)
			),
		data: { url: '/', tag: 'fresh-snow', kind: 'fresh_snow', target: cauterets.id },
		title: ''
	}
];

let serial = 0;
/** A device of the app with the rule of the case, which has read its place calm before. */
async function device(c: Case): Promise<string> {
	const input = parseAppDevice({
		token: `rule${++serial}:APA91b${'x'.repeat(140)}`,
		lang: 'fr',
		timeZone: c.timeZone ?? 'Europe/Paris',
		places: [c.place]
	});
	if (input instanceof AppDeviceError) throw input;
	const { id } = (await deviceBySecret(sql, await registerAppDevice(sql, input, 100_000)))!;
	const rules = parseRules({ rules: [c.rule] });
	if (rules instanceof RuleError) throw rules;
	await setDeviceRules(sql, id, rules);
	await sql`
		update alert_rules set dry_since = ${new Date((c.t - 40 * MIN) * 1000)}, read_at = ${new Date((c.t - 5 * MIN) * 1000)}
		where kind = 'rain_soon'`;
	return id;
}

/** One turn of the loops of the site at `at`: the run of the alerts, then the sending of what waits. What fails is logged. */
async function turn(c: Case, at: number): Promise<void> {
	await c.run(site, at).catch(() => {});
	await dispatchDeliveries(site, { now: () => new Date(at * 1000), jitter: () => 0 }).catch(() => {});
}
const history = async (id: string, at: number) =>
	(await listDeviceRules(sql, id, new Date(at * 1000))).history.map((e) => e.outcome);

describe.each(CASES)('$kind', (c) => {
	it('leaves once, with what the app reads', async () => {
		const id = await device(c);
		for (const later of [0, 5, 10]) await turn(c, c.t + later * MIN);
		expect(sends).toHaveLength(1);
		const [message] = sends;
		expect(message.data).toMatchObject(c.data);
		expect(Object.keys(message.data).sort()).toEqual([...new Set([...Object.keys(c.data), 'at'])].sort());
		expect(message.notification.title.startsWith(c.title)).toBe(true);
		expect(message.android).toMatchObject({
			ttl: '86400s',
			notification: { tag: c.data.tag, channel_id: 'vigie-alerts' }
		});
		const view = await listDeviceRules(sql, id, new Date((c.t + 10 * MIN) * 1000));
		expect(view.history).toMatchObject([{ kind: c.kind, toldUtc: c.t, outcome: 'sent' }]);
		expect(view.rules).toMatchObject([{ lastSentUtc: c.t }]);
	});

	const before: [string, Trap][] = [
		['as the state of the rule is written', { asked: 'update alert_rules r set checked_at', how: 'closed' }],
		['as its history is written', { asked: 'insert into alert_events', how: 'shut down' }],
		['before the answer to its history', { answered: 'COMMIT\0', how: 'closed' }]
	];
	it.each(before)('cut %s: it leaves once', async (_, trap) => {
		const id = await device(c);
		line.trap = trap;
		await turn(c, c.t);
		expect(line.trap).toBeNull();
		for (const later of [5, 10]) await turn(c, c.t + later * MIN);
		expect(sends).toHaveLength(1);
		expect(await history(id, c.t + 10 * MIN)).toEqual(['sent']);
	});

	const after: [string, Trap][] = [
		['as the phone is noted as reached', { asked: 'last_sent_at', how: 'closed' }],
		['as its outcome is written', { asked: 'alert_events', how: 'reset' }],
		['before the answer to its outcome', { answered: 'COMMIT\0', how: 'closed' }]
	];
	it.each(after)('cut just after the push, %s: it does not leave again', async (_, trap) => {
		const id = await device(c);
		onPush = () => {
			onPush = () => {};
			line.trap = trap;
		};
		for (const later of [0, 5, 10]) await turn(c, c.t + later * MIN);
		expect(line.trap).toBeNull();
		expect(sends).toHaveLength(1);
		expect(await history(id, c.t + 10 * MIN)).toEqual(['sent']);
	});
});

describe('an alert of a rule in the outbox', () => {
	const rain = CASES.find((c) => c.kind === 'rain_soon')!;
	const slot = CASES.find((c) => c.kind === 'activity_slot')!;
	const snow = CASES.find((c) => c.kind === 'fresh_snow')!;
	const at = (c: Case, minutes: number) => new Date((c.t + minutes * MIN) * 1000);
	const queue = () =>
		sql<{ status: string; last_error: string | null }[]>`
			select status, last_error from notification_deliveries order by created_at`;

	it('is tried again while FCM does not take it, and is on its way until then', async () => {
		const id = await device(rain);
		refusing = true;
		await turn(rain, rain.t);
		expect(sends).toHaveLength(0);
		// Not "not sent" on the phone: it is on its way.
		const view = await listDeviceRules(sql, id, at(rain, 1));
		expect(view.history).toEqual([]);
		expect(view.rules).toMatchObject([{ lastSentUtc: null }]);
		refusing = false;
		for (const later of [5, 10]) await turn(rain, rain.t + later * MIN);
		expect(sends).toHaveLength(1);
		expect(await history(id, rain.t + 10 * MIN)).toEqual(['sent']);
		// No more "in 14 min", five minutes later.
		expect(sends[0].notification.title).toBe('Pluie vers 9\u00a0h\u00a029 · Lorient');
		expect(sends[0].notification.body).toMatch(/^Vers 9\u00a0h\u00a029, /);
	});

	it('says the time of the gusts, not "now", when it leaves late', async () => {
		const gust = CASES.find((c) => c.kind === 'gusts_soon')!;
		const peak = gusts.places[0].gust_max_at_utc;
		const during: Case = {
			...gust,
			t: peak - 5 * MIN,
			// The run that says so is an hour old.
			run: (db, at) =>
				runGustAlerts(
					db,
					async (cells) =>
						read({
							...storm,
							generatedUtc: at,
							places: cells.map(() => ({ ...storm.places[0], runUtc: peak - H }))
						}),
					() => new Date(at * 1000)
				)
		};
		await device(during);
		refusing = true;
		await turn(during, during.t);
		const [{ title }] = await sql<{ title: string }[]>`select title from notification_deliveries`;
		expect(title).toContain('en ce moment');
		refusing = false;
		await turn(during, during.t + 4 * MIN);
		expect(sends).toHaveLength(1);
		expect(sends[0].notification.title).toMatch(/^Rafales à \d+ km\/h vers /);
	});

	it('is not sent when its rule is removed while the others of its batch leave', async () => {
		for (let i = 0; i < 7; i++) await device(snow);
		await snow.run(site, snow.t);
		// Five leave at a time: as the first is on its way, the rules of all but these go.
		let removed: Promise<unknown> | null = null;
		const answer = vi.mocked(fetch).getMockImplementation()!;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (to: string | URL, init?: RequestInit) => {
				const taken = await answer(to, init);
				if (String(to) === SA_URI) return taken;
				if (sends.length === 5)
					removed = sql`
						delete from alert_rules
						where device_id not in (select id from app_devices where fcm_token = any(${sends.map((s) => s.token)}))`;
				while (!removed) await new Promise((r) => setTimeout(r, 5));
				await removed;
				return taken;
			})
		);
		await dispatchDeliveries(site, { now: () => at(snow, 0), jitter: () => 0 });
		expect(sends).toHaveLength(5);
		await dispatchDeliveries(site, { now: () => at(snow, 5), jitter: () => 0 });
		expect(sends).toHaveLength(5);
		expect(await queue()).toHaveLength(7);
		expect((await queue()).filter((d) => d.last_error === 'rule removed')).toHaveLength(2);
	});

	it('is not sent any more once the rain is there', async () => {
		const id = await device(rain);
		refusing = true;
		for (const later of [0, 5, 10]) await turn(rain, rain.t + later * MIN);
		refusing = false;
		for (const later of [15, 20]) await turn(rain, rain.t + later * MIN);
		expect(sends).toHaveLength(0);
		expect(await history(id, rain.t + 20 * MIN)).toEqual(['failed']);
		expect(await queue()).toMatchObject([{ status: 'expired' }]);
	});

	it('is not sent once its rule is removed', async () => {
		const id = await device(slot);
		refusing = true;
		await turn(slot, slot.t);
		await setDeviceRules(sql, id, []);
		refusing = false;
		for (const later of [5, 10]) await turn(slot, slot.t + later * MIN);
		expect(sends).toHaveLength(0);
		expect(await queue()).toEqual([{ status: 'cancelled', last_error: 'rule removed' }]);
	});

	it.each([
		['with zones', true],
		['without any zone', false]
	])('is left alone by the matching of the zones, %s', async (_, zones) => {
		const id = await device(snow);
		if (!zones) await sql`delete from zones`;
		refusing = true;
		await turn(snow, snow.t);
		await matchAndNotify(sql, {
			now: () => at(snow, 2),
			dispatch: false,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [], complete: true })
		});
		refusing = false;
		await turn(snow, snow.t + 5 * MIN);
		expect(sends).toHaveLength(1);
		expect(await history(id, snow.t + 10 * MIN)).toEqual(['sent']);

		// What was sent to a phone is forgotten after a day; the history of the rule keeps its line.
		const nextDay = snow.t + 25 * H;
		await matchAndNotify(sql, {
			now: () => new Date(nextDay * 1000),
			dispatch: false,
			readServed: async () => ['FR'],
			readAlerts: async () => ({ alerts: [], complete: true })
		});
		expect(await queue()).toEqual([]);
		expect(await history(id, nextDay)).toEqual(['sent']);
	});

	it('leaves the place to a newer one of its kind, when it could not leave yet', async () => {
		const id = await device(rain);
		refusing = true;
		await turn(rain, rain.t);
		// Told again by its rule, as another shower would be.
		await sql`
			update alert_rules set last_event_utc = null, dry_since = ${at(rain, -40)}, read_at = ${at(rain, -1)}
			where device_id = ${id}`;
		refusing = false;
		await turn(rain, rain.t + 4 * MIN);
		await turn(rain, rain.t + 8 * MIN);
		expect(sends).toHaveLength(1);
		expect(await queue()).toMatchObject([
			{ status: 'cancelled', last_error: 'superseded' },
			{ status: 'sent' }
		]);
		expect(await history(id, rain.t + 10 * MIN)).toEqual(['sent']);
	});

	it('counts in the ceiling of the day while it waits', async () => {
		const id = await device(rain);
		const [{ id: rule }] = await sql<{ id: string }[]>`select id from alert_rules where device_id = ${id}`;
		for (let i = 1; i <= ALERTS_PER_DAY; i++)
			await sql`
				insert into alert_events (rule_id, device_id, kind, event_utc, told_at, outcome)
				values (${rule}, ${id}, 'rain_soon', ${at(rain, -i * 60)}, ${at(rain, -i * 60)}, ${i === 1 ? 'pending' : 'sent'})`;
		await turn(rain, rain.t);
		expect(sends).toHaveLength(0);
		expect((await history(id, rain.t + MIN))[0]).toBe('capped');
	});

	it('says that nobody could get it when no message can leave', async () => {
		const id = await device(rain);
		delete env.VIGIE_FCM_SERVICE_ACCOUNT;
		resetFcm();
		await turn(rain, rain.t);
		expect(await history(id, rain.t + MIN)).toEqual(['none']);
		expect(await queue()).toEqual([]);
	});

	it('leaves once for each phone of an account, the database lost between the two', async () => {
		const [{ id: user }] = await sql<{ id: string }[]>`
			insert into users (id, name, lang) values (gen_random_uuid(), 'deux', 'fr') returning id`;
		const tokens = ['a', 'b'].map((x) => `${x}:APA91b${x.repeat(140)}`);
		for (const token of tokens)
			await sql`insert into push_subscriptions (id, user_id, fcm_token) values (gen_random_uuid(), ${user}, ${token})`;
		await sql`
			insert into alert_rules (id, user_id, kind, target_id, target_name, target_lat, target_lon, threshold_cm)
			values (gen_random_uuid(), ${user}, 'fresh_snow', ${cauterets.id}, ${cauterets.name}, ${cauterets.lat},
				${cauterets.lon}, 10)`;
		onPush = () => {
			onPush = () => {};
			line.cut('shut down');
		};
		for (const later of [0, 5, 10]) await turn(snow, snow.t + later * MIN);
		expect(sends.map((s) => s.token).sort()).toEqual(tokens);
		expect(await sql`select outcome from alert_events where user_id = ${user}`).toEqual([
			{ outcome: 'sent' }
		]);
	});

	it('goes as failed when the migration is rolled back, which can be played again', async () => {
		const id = await device(snow);
		refusing = true;
		await turn(snow, snow.t);
		await sql`create table schema_migrations (id text primary key)`;
		await sql`insert into schema_migrations values ('023_rule_alert_outbox')`;
		await sql.unsafe(readFileSync(join(MIGRATIONS, 'down', '023_rule_alert_outbox.down.sql'), 'utf-8'));
		expect(await sql`select outcome from alert_events where device_id = ${id}`).toEqual([
			{ outcome: 'failed' }
		]);
		expect(await queue()).toEqual([]);
		expect(await sql`select id from schema_migrations`).toEqual([]);
		await sql.unsafe(readFileSync(join(MIGRATIONS, '023_rule_alert_outbox.sql'), 'utf-8'));
	});
});

describe('triedUntil', () => {
	const time = (iso: string) => new Date(iso);
	const s = (iso: string) => time(iso).getTime() / 1000;
	const noon = time('2026-12-01T11:00:00Z');

	it('ends with its news, after two hours at most and five minutes at least', () => {
		expect(triedUntil(noon, s('2026-12-01T11:20:00Z'), false)).toEqual(time('2026-12-01T11:20:00Z'));
		expect(triedUntil(noon, s('2026-12-02T07:00:00Z'), false)).toEqual(time('2026-12-01T13:00:00Z'));
		expect(triedUntil(noon, null, false)).toEqual(time('2026-12-01T13:00:00Z'));
		expect(triedUntil(noon, s('2026-12-01T11:01:00Z'), false)).toEqual(time('2026-12-01T11:05:00Z'));
	});

	it('does not reach into the quiet hours of who has them', () => {
		const evening = time('2026-12-01T20:10:00Z'); // 21:10 in Paris
		const last = triedUntil(evening, null, 'Europe/Paris');
		expect(last.getTime()).toBeLessThan(time('2026-12-01T21:00:00Z').getTime());
		expect(last.getTime()).toBeGreaterThanOrEqual(time('2026-12-01T20:55:00Z').getTime());
		expect(triedUntil(evening, null, false)).toEqual(time('2026-12-01T22:10:00Z'));
	});
});
