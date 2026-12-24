// The alerts on spots and ski areas (spotAlerts.ts) against a real schema: every migration applied to PostgreSQL with PostGIS
// (PGlite, in memory, reached through the PostgreSQL protocol like the site does). The verdicts of the spots are made here, the
// snow of the ski areas is e2e/fixtures/ski-snowfall.json (made by the API's own code), and FCM is a fake: a run reads, decides,
// keeps and sends, once per slot or snowfall, never on what could not be read.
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
import type { SeaOverview, SeaSpot } from '../sea/overview';
import type { SnowAnswer } from '../spotAlerts';

const env: Record<string, string | undefined> = {};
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

const { parseAppDevice, registerAppDevice, removeAppDevice, deviceBySecret, AppDeviceError } =
	await import('./appDevices');
const { listDeviceRules, parseRules, RuleError, setDeviceRules, MAX_TARGET_RULES } =
	await import('./rainAlerts');
const { runSpotAlerts, spotAlertsInterval } = await import('./spotAlerts');
const { ALERTS_PER_DAY } = await import('./ruleAlerts');
const { dispatchDeliveries } = await import('./notify');
const { snowAnswerFromApi } = await import('../spotAlerts');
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

// --- Places, never a real person's: a saved place for the rain, two spots and two ski areas of the API. ---
const lorient = { name: 'Lorient', lat: 47.7483, lon: -3.3702 };
const hossegor = { id: 'hossegor-la-centrale', name: 'Hossegor · La Centrale', lat: 43.6672, lon: -1.4426 };
const capbreton = { id: 'capbreton-la-piste', name: 'Capbreton · La Piste', lat: 43.6437, lon: -1.4477 };
const snowFixture = JSON.parse(
	readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', 'ski-snowfall.json'), 'utf-8')
);
const area = (id: string) => {
	const a = snowFixture.areas.find((x: { id: string }) => x.id === id);
	return { id: a.id, name: a.name, lat: a.lat, lon: a.lon };
};
const cauterets = area('ski-cauterets-e610');
const luz = area('ski-luz-ardiden-0b20');
const tignes = area('ski-tignes-val-d-isere-7747');

let serial = 0;
async function device(extra: Record<string, unknown> = {}) {
	const parsed = parseAppDevice({
		token: `spot${++serial}:APA91b${'x'.repeat(140)}`,
		lang: 'fr',
		timeZone: 'Europe/Paris',
		places: [lorient],
		...extra
	});
	if (parsed instanceof AppDeviceError) throw parsed;
	const secret = await registerAppDevice(sql, parsed, 100_000);
	return { secret, id: (await deviceBySecret(sql, secret))!.id, input: parsed };
}

function rules(...items: Record<string, unknown>[]) {
	const parsed = parseRules({ rules: items });
	if (parsed instanceof RuleError) throw parsed;
	return parsed;
}
const slot = (target: typeof hossegor, activity = 'surf', more: Record<string, unknown> = {}) => ({
	kind: 'activity_slot',
	target,
	activity,
	...more
});
const snowRule = (target: typeof cauterets, thresholdCm?: number) => ({
	kind: 'fresh_snow',
	target,
	...(thresholdCm ? { thresholdCm } : {})
});

// --- The clock: Monday 2026-11-30, 19:00 in Paris is 18:00 UTC; Tuesday 07:00 is 06:00 UTC. ---
const H = 3600;
const EVENING = Date.UTC(2026, 10, 30, 18) / 1000;
const MORNING = Date.UTC(2026, 11, 1, 6) / 1000;
const TUESDAY_8 = Date.UTC(2026, 11, 1, 7) / 1000;
let clock = EVENING;

// --- The verdicts of the spots, as the overview gives them: surf good on Tuesday 08:00-11:00 at both. ---
const spotOf = (s: typeof hossegor, start = TUESDAY_8, hours = 3): SeaSpot => ({
	id: s.id,
	name: s.name,
	place: null,
	lat: s.lat,
	lon: s.lon,
	activities: [
		{
			id: 'surf',
			available: true,
			verdict: 'good',
			reason: null,
			slot: { start, end: start + hours * H },
			now: 'poor'
		},
		{
			id: 'boat',
			available: true,
			verdict: 'possible',
			reason: 'wind.strong',
			slot: { start, end: start + 2 * H },
			now: 'possible'
		},
		{ id: 'kite', available: true, verdict: 'poor', reason: 'wind.too_light', slot: null, now: 'poor' },
		{ id: 'shore_fishing', available: false, verdict: null, reason: null, slot: null, now: null }
	],
	warnings: 'ok',
	coastalLevel: null
});
let spots: SeaSpot[] = [];
let overviewStale = false;
let overviewLagS = 0;
let overviewFails = false;
let overviewReads = 0;
const ATTRIBUTION =
	'Weather data by Open-Meteo.com (https://open-meteo.com/) | Generated using E.U. Copernicus Marine Service Information';
const readOverview = async () => {
	overviewReads++;
	if (overviewFails) throw new Error('down');
	const value: SeaOverview = {
		generated: clock - 300 - overviewLagS,
		windRange: null,
		spots,
		limits: null,
		disclaimer: null,
		stale: overviewStale,
		attribution: ATTRIBUTION
	};
	return { value, stale: false, fetchedAt: Date.now() };
};

// --- The snow of the ski areas: the fixture, read 5 minutes ago, its snow moved with the clock. ---
let snowCm: Record<string, number | null> = {};
let snowReads = 0;
const readSnow = async () => {
	snowReads++;
	const base = snowAnswerFromApi(snowFixture)!;
	const shift = clock - 300 - base.generatedUtc!;
	const value: SnowAnswer = {
		...base,
		generatedUtc: clock - 300,
		areas: base.areas.map((a) => ({
			...a,
			readUtc: a.readUtc === null ? null : a.readUtc + shift,
			snowFromUtc: a.snowFromUtc === null ? null : a.snowFromUtc + shift,
			snowUntilUtc: a.snowUntilUtc === null ? null : a.snowUntilUtc + shift,
			snow48Cm: a.id in snowCm ? snowCm[a.id] : a.snow48Cm
		}))
	};
	return { value, stale: false, fetchedAt: Date.now() };
};

/** One run of the loop, then what it queued sent, as the site does (hooks.server.ts). */
async function run(at = clock) {
	clock = at;
	const now = () => new Date(clock * 1000);
	const done = await runSpotAlerts(sql, readOverview, readSnow, now);
	return { ...done, sent: await dispatchDeliveries(sql, { now }) };
}

// --- FCM, faked: what was sent, by token. ---
const SA_URI = 'https://oauth2.example.org/token';
const sends: { token: string; message: Record<string, unknown> }[] = [];
let accountFile: string | null = null;
function useFcm() {
	if (!accountFile) {
		accountFile = join(mkdtempSync(join(tmpdir(), 'vigie-spots-')), 'sa.json');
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
const titles = () => sends.map((s) => (s.message.notification as { title: string }).title);

beforeEach(async () => {
	await sql`delete from app_devices`;
	await sql`delete from users`;
	spots = [spotOf(hossegor), spotOf(capbreton)];
	overviewStale = false;
	overviewLagS = 0;
	overviewFails = false;
	overviewReads = 0;
	snowCm = {};
	snowReads = 0;
	clock = EVENING;
	sends.length = 0;
	useFcm();
});

afterEach(() => {
	vi.unstubAllGlobals();
	delete env.VIGIE_FCM_SERVICE_ACCOUNT;
	delete env.VIGIE_FCM_BASE_URL;
	resetFcm();
});

describe('the slots', () => {
	it('tell a good slot of tomorrow at 19:00, once, with its spot and activity for the app', async () => {
		const d = await device();
		await setDeviceRules(sql, d.id, rules(slot(hossegor)));
		// Before the round: read, nothing told.
		expect(await run(EVENING - 600)).toMatchObject({ rules: 1, requests: 1, unknown: 0, told: 0, sent: 0 });
		expect(snowReads).toBe(0);

		expect(await run(EVENING + 60)).toMatchObject({ told: 1, sent: 1 });
		expect(sends).toHaveLength(1);
		const { message } = sends[0];
		expect(message.token).toBe(d.input.token);
		expect(message.notification).toEqual({
			title: 'Surf\u00a0: bon demain de 8\u00a0h à 11\u00a0h · Hossegor · La Centrale',
			body: 'Un créneau «\u00a0bon\u00a0» de 3 h, de jour. Règle de Vigie, pas un conseil de sécurité\u00a0; prévision lue à 18\u00a0h\u00a056 (Open-Meteo, Copernicus Marine).'
		});
		expect(message.data).toEqual({
			url: '/surf/hossegor-la-centrale',
			tag: 'activity-slot',
			kind: 'activity_slot',
			target: 'hossegor-la-centrale',
			activity: 'surf',
			at: String(TUESDAY_8)
		});

		// The same round again, then the morning with the same slot (moved by an hour): nothing more.
		await run(EVENING + 360);
		spots = [spotOf(hossegor, TUESDAY_8 + H), spotOf(capbreton)];
		await run(MORNING + 60);
		expect(sends).toHaveLength(1);

		const view = await listDeviceRules(sql, d.id, new Date(clock * 1000));
		expect(view.rules).toEqual([
			{
				kind: 'activity_slot',
				place: { name: hossegor.name, lat: hossegor.lat, lon: hossegor.lon },
				leadMinutes: 15,
				target: hossegor.id,
				activity: 'surf',
				evening: true,
				morning: true,
				thresholdCm: null,
				thresholdKmh: null,
				auroraLevel: null,
				night: null,
				state: 'on',
				checkedUtc: MORNING + 60,
				readUtc: MORNING - 240,
				lastSentUtc: EVENING + 60
			}
		]);
		expect(view.history).toEqual([
			{
				kind: 'activity_slot',
				place: hossegor.name,
				activity: 'surf',
				eventUtc: TUESDAY_8,
				endUtc: TUESDAY_8 + 3 * H,
				amount: null,
				toldUtc: EVENING + 60,
				outcome: 'sent',
				source: 'Open-Meteo, Copernicus Marine',
				readUtc: EVENING - 240
			}
		]);
	});

	it('tell the morning only when asked, never a verdict that is not good, and several in one notification', async () => {
		const d = await device();
		await setDeviceRules(
			sql,
			d.id,
			rules(
				slot(hossegor, 'surf', { evening: false }),
				slot(capbreton, 'surf', { evening: false }),
				slot(capbreton, 'boat'),
				slot(capbreton, 'kite')
			)
		);
		await run(EVENING + 60);
		expect(sends).toHaveLength(0);
		// Tuesday's slot at 07:00: the two surf rules in one notification; the boat is only "possible".
		spots = [spotOf(hossegor), spotOf(capbreton, TUESDAY_8 + H)];
		expect(await run(MORNING + 120)).toMatchObject({ told: 2, sent: 1 });
		expect(titles()).toEqual(['Créneaux · Hossegor · La Centrale surf, Capbreton · La Piste surf']);
		expect((sends[0].message.notification as { body: string }).body).toBe(
			"Hossegor · La Centrale\u00a0: surf aujourd'hui de 8\u00a0h à 11\u00a0h\u00a0; Capbreton · La Piste\u00a0: surf aujourd'hui de 9\u00a0h à 12\u00a0h. " +
				'Règle de Vigie, pas un conseil de sécurité\u00a0; prévision lue à 6\u00a0h\u00a057 (Open-Meteo, Copernicus Marine).'
		);
	});

	it('pause on verdicts stale, old, unread or without the coastal warnings, and try the round again for 30 minutes', async () => {
		const d = await device();
		await setDeviceRules(sql, d.id, rules(slot(hossegor)));
		const state = async () => (await listDeviceRules(sql, d.id, new Date(clock * 1000))).rules[0].state;

		overviewStale = true;
		expect(await run(EVENING + 60)).toMatchObject({ unknown: 1, told: 0 });
		expect(await state()).toBe('paused');
		overviewStale = false;
		overviewLagS = 3600;
		await run(EVENING + 360);
		overviewLagS = 0;
		overviewFails = true;
		await run(EVENING + 660);
		overviewFails = false;
		spots = [{ ...spotOf(hossegor), warnings: 'unknown' }];
		await run(EVENING + 960);
		expect(await state()).toBe('paused');
		expect(sends).toHaveLength(0);

		// Read again within the round: told. Past 30 minutes, the round is over.
		spots = [spotOf(hossegor)];
		await run(EVENING + 1260);
		expect(sends).toHaveLength(1);
		const late = await device();
		await setDeviceRules(sql, late.id, rules(slot(hossegor)));
		await run(EVENING + 1860);
		expect(sends).toHaveLength(1);

		// A spot the API no longer gives, or an activity it cannot judge there: outside.
		await setDeviceRules(sql, late.id, rules(slot(capbreton, 'shore_fishing')));
		await run(EVENING + 2160);
		expect((await listDeviceRules(sql, late.id, new Date(clock * 1000))).rules[0].state).toBe('outside');
	});
});

describe('the fresh snow', () => {
	it('is told once per snowfall, with its height and model, never at night, and again after it fell away', async () => {
		// Monday 18:22 in Paris.
		clock = snowFixture.generated_utc + 300;
		const d = await device();
		await setDeviceRules(sql, d.id, rules(snowRule(cauterets), snowRule(luz, 10), snowRule(tignes)));
		expect(await run()).toMatchObject({ rules: 3, requests: 1, unknown: 1, told: 1, sent: 1 });
		expect(overviewReads).toBe(0);
		expect(sends[0].message.notification).toEqual({
			title: "22 cm de neige fraîche d'ici mercredi matin · Cauterets",
			body: "En haut du domaine (2 420 m), dans les 48 h. Calculé par Vigie d'après le modèle de Météo-France (AROME, ARPEGE), lu à 18\u00a0h\u00a022."
		});
		expect(sends[0].message.data).toMatchObject({
			url: '/',
			tag: 'fresh-snow',
			kind: 'fresh_snow',
			target: 'ski-cauterets-e610'
		});
		expect((sends[0].message.data as Record<string, string>).activity).toBeUndefined();

		const states = async () =>
			(await listDeviceRules(sql, d.id, new Date(clock * 1000))).rules.map(
				(r) => `${r.place.name}:${r.state}:${r.thresholdCm}`
			);
		expect(await states()).toEqual([
			'Cauterets:on:15',
			'Luz Ardiden:on:10',
			"Tignes - Val d'Isère:paused:15"
		]);

		// Still 22 cm, then 10 (the same snowfall for 15): nothing more. 5 cm: armed again; 18 cm the next evening: told.
		await run(clock + 1800);
		snowCm = { 'ski-cauterets-e610': 10 };
		await run(clock + 1800);
		expect(sends).toHaveLength(1);
		snowCm = { 'ski-cauterets-e610': 5 };
		await run(clock + 1800);
		// At night it waits: Monday 23:00 in Paris.
		snowCm = { 'ski-cauterets-e610': 18 };
		await run(Date.UTC(2026, 10, 30, 22) / 1000);
		expect(sends).toHaveLength(1);
		// Tuesday 07:05: the morning tells it (its snow, moved with the clock, starts later than the first one).
		await run(MORNING + 300);
		expect(titles()).toEqual([
			"22 cm de neige fraîche d'ici mercredi matin · Cauterets",
			"18 cm de neige fraîche d'ici demain après-midi · Cauterets"
		]);
		expect((await listDeviceRules(sql, d.id, new Date(clock * 1000))).history).toMatchObject([
			{ kind: 'fresh_snow', place: 'Cauterets', amount: 18, outcome: 'sent', source: 'meteofrance' },
			{ kind: 'fresh_snow', place: 'Cauterets', amount: 22, outcome: 'sent', source: 'meteofrance' }
		]);
	});

	it('holds a snowfall at the ceiling of a day, shared with the other alerts', async () => {
		clock = snowFixture.generated_utc + 300;
		const d = await device();
		await setDeviceRules(sql, d.id, rules(snowRule(cauterets)));
		const [rule] = await sql<{ id: string }[]>`select id from alert_rules where device_id = ${d.id}`;
		for (let i = 0; i < ALERTS_PER_DAY; i++)
			await sql`
				insert into alert_events (rule_id, device_id, kind, event_utc, told_at, outcome)
				values (${rule.id}, ${d.id}, 'rain_soon', ${new Date((clock - 7200 - i * 60) * 1000)},
					${new Date((clock - 3600 - i * 60) * 1000)}, 'sent')`;
		expect(await run()).toMatchObject({ told: 1, sent: 0 });
		expect(sends).toHaveLength(0);
		const [last] = (await listDeviceRules(sql, d.id, new Date(clock * 1000))).history;
		expect(last).toMatchObject({ kind: 'fresh_snow', outcome: 'capped' });
	});

	it('sends the rule of an account to its devices, and the account’s export has it', async () => {
		clock = snowFixture.generated_utc + 300;
		const [{ id: userId }] = await sql<{ id: string }[]>`
			insert into users (id, name, lang) values (gen_random_uuid(), 'snow', 'en') returning id`;
		const token = `acct:APA91b${'y'.repeat(140)}`;
		await sql`
			insert into push_subscriptions (id, user_id, fcm_token) values (gen_random_uuid(), ${userId}, ${token})`;
		await sql`
			insert into alert_rules (id, user_id, kind, target_id, target_name, target_lat, target_lon, threshold_cm)
			values (gen_random_uuid(), ${userId}, 'fresh_snow', ${cauterets.id}, ${cauterets.name}, ${cauterets.lat},
				${cauterets.lon}, 20)`;
		expect(await run()).toMatchObject({ told: 1, sent: 1 });
		expect(sends.map((s) => s.token)).toEqual([token]);
		expect(titles()).toEqual(['22 cm of fresh snow by Wednesday morning · Cauterets']);
		// No spot or area for the app of an account: it has no such tab of its own.
		expect((sends[0].message.data as Record<string, string>).target).toBeUndefined();
		const exported = await exportUser(sql, userId);
		expect(exported.alert_rules).toMatchObject([
			{ kind: 'fresh_snow', target_name: 'Cauterets', threshold_cm: 20 }
		]);
		expect(exported.alert_events).toMatchObject([{ kind: 'fresh_snow', zone: 'Cauterets', outcome: 'sent' }]);
	});
});

describe('the rules on spots and areas', () => {
	it('are checked: a spot or an area of the API, a known activity or threshold, a round at least', () => {
		const code = (body: unknown) => (parseRules(body) as InstanceType<typeof RuleError>).code;
		expect(code({ rules: [{ kind: 'activity_slot', target: hossegor, activity: 'ski' }] })).toBe('rules');
		expect(code({ rules: [slot(hossegor, 'surf', { evening: false, morning: false })] })).toBe('rules');
		expect(code({ rules: [slot(hossegor, 'surf', { evening: 'yes' })] })).toBe('rules');
		expect(code({ rules: [slot({ ...hossegor, id: 'Hossegor La Centrale' })] })).toBe('rules');
		expect(code({ rules: [slot({ ...hossegor, name: ' ' })] })).toBe('rules');
		expect(code({ rules: [slot({ ...hossegor, lat: 91 })] })).toBe('rules');
		expect(code({ rules: [snowRule(cauterets, 12)] })).toBe('rules');
		expect(code({ rules: [{ kind: 'fresh_snow', lat: 42.88, lon: -0.16 }] })).toBe('rules');
		const many = Array.from({ length: MAX_TARGET_RULES + 1 }, (_, i) =>
			snowRule({ ...cauterets, id: `ski-area-${i}` })
		);
		expect(code({ rules: many })).toBe('rules');
		// Two rules that are one: the last is kept; the rounds and the threshold have defaults.
		expect(
			parseRules({
				rules: [
					slot(hossegor, 'surf', { morning: false }),
					slot({ ...hossegor, lat: 43.66721234 }),
					snowRule(cauterets)
				]
			})
		).toEqual([
			{
				kind: 'activity_slot',
				target: { ...hossegor, lat: 43.6672 },
				activity: 'surf',
				evening: true,
				morning: true
			},
			{ kind: 'fresh_snow', target: cauterets, thresholdCm: 15 }
		]);
	});

	it('keep what they told when changed, go when left out, and go with the device', async () => {
		const d = await device();
		await setDeviceRules(
			sql,
			d.id,
			rules({ kind: 'rain_soon', lat: lorient.lat, lon: lorient.lon }, slot(hossegor), snowRule(cauterets))
		);
		await sql`update alert_rules set last_event_utc = now() where device_id = ${d.id} and kind <> 'rain_soon'`;
		const before = await sql<{ id: string; kind: string }[]>`
			select id, kind from alert_rules where device_id = ${d.id} order by kind`;
		await setDeviceRules(
			sql,
			d.id,
			rules(
				{ kind: 'rain_soon', lat: lorient.lat, lon: lorient.lon },
				slot(hossegor, 'surf', { evening: false }),
				snowRule(cauterets, 30)
			)
		);
		const after = await sql<
			{
				id: string;
				kind: string;
				evening: boolean | null;
				threshold_cm: number | null;
				last_event_utc: Date | null;
			}[]
		>`select id, kind, evening, threshold_cm, last_event_utc from alert_rules where device_id = ${d.id} order by kind`;
		expect(after.map((r) => r.id)).toEqual(before.map((r) => r.id));
		expect(after.map((r) => [r.kind, r.evening, r.threshold_cm, r.last_event_utc !== null])).toEqual([
			['activity_slot', false, null, true],
			['fresh_snow', null, 30, true],
			['rain_soon', null, null, false]
		]);
		await setDeviceRules(sql, d.id, rules(slot(hossegor, 'boat')));
		expect((await listDeviceRules(sql, d.id)).rules.map((r) => `${r.kind}:${r.activity}`)).toEqual([
			'activity_slot:boat'
		]);
		await removeAppDevice(sql, d.secret);
		expect(await sql`select 1 from alert_rules`).toHaveLength(0);
	});

	it('run every 5 minutes unless VIGIE_SPOT_ALERTS_INTERVAL_S says otherwise, 0 turning them off', () => {
		expect(spotAlertsInterval(undefined)).toBe(300_000);
		expect(spotAlertsInterval('60')).toBe(60_000);
		expect(spotAlertsInterval('2')).toBe(300_000);
		expect(spotAlertsInterval('0')).toBeNull();
	});
});

describe('the way back of 012', () => {
	it('drops the rules on spots and areas with what they told, keeps the rain soon, and the migration applies again', async () => {
		const d = await device();
		await setDeviceRules(
			sql,
			d.id,
			rules({ kind: 'rain_soon', lat: lorient.lat, lon: lorient.lon }, slot(hossegor), snowRule(cauterets))
		);
		// The gusts and the hail of 013 first, newest first.
		await sql.unsafe(read('down', '013_gust_hail_alerts.down.sql'));
		await sql.unsafe(read('down', '012_spot_alerts.down.sql'));
		expect(await sql`select kind from alert_rules where device_id = ${d.id}`).toEqual([
			{ kind: 'rain_soon' }
		]);
		expect(await sql`select 1 from schema_migrations where id = '012_spot_alerts'`).toHaveLength(0);
		await expect(
			sql`insert into alert_rules (id, device_id, kind, target_id) values (gen_random_uuid(), ${d.id}, 'fresh_snow', 'x')`
		).rejects.toThrow();
		await sql.unsafe(read('012_spot_alerts.sql'));
		await sql.unsafe("insert into schema_migrations (id) values ('012_spot_alerts')");
		await sql.unsafe(read('013_gust_hail_alerts.sql'));
		await sql.unsafe("insert into schema_migrations (id) values ('013_gust_hail_alerts')");
		await setDeviceRules(sql, d.id, rules(snowRule(cauterets)));
		expect(await sql`select kind from alert_rules where device_id = ${d.id}`).toEqual([
			{ kind: 'fresh_snow' }
		]);
	});
});
