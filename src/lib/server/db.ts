// The site's own database, for the accounts. It is optional: without DATABASE_URL the site runs without
// accounts, as before. The migrations run once, at the first use, under a lock (several processes may start).
import postgres from 'postgres';
import { DATABASE_URL, DATABASE_POOL_MAX } from '$app/env/private';
import accounts from './migrations/001_accounts.sql?raw';
import zones from './migrations/002_zones.sql?raw';
import notifications from './migrations/003_notifications.sql?raw';
import nativeDevices from './migrations/004_native_devices.sql?raw';
import zoneProfile from './migrations/005_zone_profile.sql?raw';
import personalPage from './migrations/006_personal_page.sql?raw';
import recoveryCodes from './migrations/007_recovery_codes.sql?raw';
import tvPairing from './migrations/008_tv_pairing.sql?raw';
import appDevices from './migrations/009_app_devices.sql?raw';
import appLinks from './migrations/010_app_links.sql?raw';
import alertRules from './migrations/011_alert_rules.sql?raw';
import spotAlerts from './migrations/012_spot_alerts.sql?raw';
import gustHailAlerts from './migrations/013_gust_hail_alerts.sql?raw';
import auroraAlerts from './migrations/014_aurora_alerts.sql?raw';
import subscriptions from './migrations/015_subscriptions.sql?raw';
import emailSignIn from './migrations/016_email_sign_in.sql?raw';
import appUsage from './migrations/017_app_usage.sql?raw';
import notificationOutbox from './migrations/018_notification_outbox.sql?raw';
import sessionDevices from './migrations/019_session_devices.sql?raw';
import routes from './migrations/020_routes.sql?raw';
import zoneAlertThreads from './migrations/021_zone_alert_threads.sql?raw';
import keptPointsRounded from './migrations/022_kept_points_rounded.sql?raw';
import ruleAlertOutbox from './migrations/023_rule_alert_outbox.sql?raw';
import moreLanguages from './migrations/024_more_languages.sql?raw';
import zoneAlertEnds from './migrations/025_zone_alert_ends.sql?raw';

const MIGRATIONS = [
	{ id: '001_accounts', sql: accounts },
	{ id: '002_zones', sql: zones },
	{ id: '003_notifications', sql: notifications },
	{ id: '004_native_devices', sql: nativeDevices },
	{ id: '005_zone_profile', sql: zoneProfile },
	{ id: '006_personal_page', sql: personalPage },
	{ id: '007_recovery_codes', sql: recoveryCodes },
	{ id: '008_tv_pairing', sql: tvPairing },
	{ id: '009_app_devices', sql: appDevices },
	{ id: '010_app_links', sql: appLinks },
	{ id: '011_alert_rules', sql: alertRules },
	{ id: '012_spot_alerts', sql: spotAlerts },
	{ id: '013_gust_hail_alerts', sql: gustHailAlerts },
	{ id: '014_aurora_alerts', sql: auroraAlerts },
	{ id: '015_subscriptions', sql: subscriptions },
	{ id: '016_email_sign_in', sql: emailSignIn },
	{ id: '017_app_usage', sql: appUsage },
	{ id: '018_notification_outbox', sql: notificationOutbox },
	{ id: '019_session_devices', sql: sessionDevices },
	{ id: '020_routes', sql: routes },
	{ id: '021_zone_alert_threads', sql: zoneAlertThreads },
	{ id: '022_kept_points_rounded', sql: keptPointsRounded },
	{ id: '023_rule_alert_outbox', sql: ruleAlertOutbox },
	{ id: '024_more_languages', sql: moreLanguages },
	{ id: '025_zone_alert_ends', sql: zoneAlertEnds }
];

export type Sql = postgres.Sql;
/** The connection or a transaction: what a query needs. */
export type Query = postgres.Sql | postgres.TransactionSql;

let client: Sql | null = null;
let ready: Promise<void> | null = null;
let closed = false;

/**
 * A migration the database refused (its SQL, or a check of its own, stopped it): it would fail again the same way after the
 * same work, so it is tried once per start of the site. Until the site restarts, every use of the database gets this error at
 * once, and nothing is written: its transaction rolled back.
 */
export class MigrationFailed extends Error {
	constructor(
		readonly migration: string,
		cause: Error
	) {
		super(`accounts are off: migration ${migration} failed when the site started (${cause.message})`, {
			cause
		});
	}
}

/**
 * The classes of SQLSTATE that say the database could not do it now, not that it refuses it: the connection (08), a rollback
 * it chose (40: serialization, deadlock), its resources (53: disk full, out of memory), an operator's stop or cancel (57: its
 * shutdown 57P01, 57014) and a fault of the system (58). A migration stopped by one is tried again at the next use.
 */
const PASSING = new Set(['08', '40', '53', '57', '58']);

/** True when the database refuses what it is asked: asked again, it would refuse again. */
export function refused(e: unknown): e is postgres.PostgresError {
	return e instanceof postgres.PostgresError && !PASSING.has(String(e.code).slice(0, 2));
}

/**
 * True when the database could not be asked, or could not do it now: asked again later, it may. The driver has codes of its
 * own (CONNECTION_CLOSED, CONNECT_TIMEOUT), those of the network begin with E (ECONNREFUSED, also of the one error Node gives
 * for a host with several addresses). False for a pool that closeDb closed, for a fault in the query itself, and for the
 * errors of Node's own code (ERR_...).
 */
export function unreachable(e: unknown): boolean {
	if (e instanceof postgres.PostgresError) return !refused(e);
	const { code } = (e ?? {}) as { code?: unknown };
	return (
		code === 'CONNECTION_CLOSED' || code === 'CONNECT_TIMEOUT' || /^E(?!RR_)[A-Z0-9_]+$/.test(String(code))
	);
}

export function accountsEnabled(): boolean {
	return Boolean(DATABASE_URL);
}

async function migrate(sql: Sql): Promise<void> {
	await sql.begin(async (tx) => {
		await tx.unsafe('select pg_advisory_xact_lock(20261020)');
		await tx.unsafe(
			'create table if not exists schema_migrations (id text primary key, applied_at timestamptz not null default now())'
		);
		const rows = await tx.unsafe<{ id: string }[]>('select id from schema_migrations');
		const done = new Set(rows.map((r) => r.id));
		for (const m of MIGRATIONS) {
			if (done.has(m.id)) continue;
			try {
				await tx.unsafe(m.sql);
			} catch (e) {
				// The database refuses it: kept. Its connection lost, or the database unable to do it now: tried again.
				if (refused(e)) throw new MigrationFailed(m.id, e);
				throw e;
			}
			await tx.unsafe('insert into schema_migrations (id) values ($1)', [m.id]);
		}
	});
}

/** The database, migrated. Throws when accounts are off, when the database cannot be reached, or once it is closed. */
export async function db(): Promise<Sql> {
	if (!DATABASE_URL) throw new Error('accounts are off: DATABASE_URL is not set');
	if (closed) throw new Error('the database is closed: the site is stopping');
	const max = Number(DATABASE_POOL_MAX);
	client ??= postgres(DATABASE_URL, {
		max: Number.isInteger(max) && max > 0 ? max : 5,
		idle_timeout: 60,
		connect_timeout: 10,
		// The wait before a lost connection is opened again, in seconds: the driver's own grows to 20, long after the database is
		// back. A site told to stop has 3 to write what has just left.
		backoff: (tries) => (0.5 + Math.random() / 2) * Math.min(3 ** tries / 100, 1),
		onnotice: () => {}
	});
	ready ??= migrate(client).catch((e) => {
		if (e instanceof MigrationFailed) {
			// Kept: no page, nor the loops of the alerts, plays it again.
			console.error(`${e.message}; not tried again until the site restarts`);
		} else {
			ready = null;
		}
		throw e;
	});
	await ready;
	return client;
}

/**
 * Closes the pool when the site stops (hooks.server.ts): the queries under way get `timeout` seconds to end, then the
 * connections are closed. Its open connections would otherwise keep the process alive after SIGTERM, until Podman kills it.
 */
export async function closeDb(timeout = 5): Promise<void> {
	closed = true;
	const sql = client;
	client = null;
	ready = null;
	await sql?.end({ timeout });
}
