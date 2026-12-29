import { Counter, Gauge, Histogram, Registry, collectDefaultMetrics } from 'prom-client';
import type { Sql } from './db';

export type RateLimitScope = 'global' | 'app_hello' | 'route';
export type BudgetName =
	| 'point'
	| 'me_point'
	| 'town'
	| 'route_weather'
	| 'routing'
	| 'ors'
	| 'warm'
	| 'aurora_alert'
	| 'tv_point'
	| 'range'
	| 'scene';
export type CacheOutcome = 'hit' | 'coalesced_hit' | 'miss' | 'stale';
export type UpstreamService = 'vigie_api' | 'ign' | 'brouter' | 'valhalla' | 'ors';
export type UpstreamStatus = 'ok' | 'error' | 'timeout' | 'budget';
export type PushChannel = 'fcm' | 'webpush';
export type PushDisposition = 'sent' | 'transient' | 'gone' | 'permanent';
export type AlertLoopName = 'notify' | 'rain' | 'spots' | 'gusts' | 'aurora' | 'routes';

export interface BudgetSnapshot {
	used: number;
	limit: number;
}

export interface MetricsRuntimeDeps {
	accountsEnabled?: () => boolean;
	db?: () => Promise<Sql>;
	mailsPerDay?: () => number;
}

const DB_CACHE_TTL_MS = 30_000;
const MAIL_LIMIT_DEFAULT = 250;

export const metricsRegistry = new Registry();
collectDefaultMetrics({ register: metricsRegistry });

// --- HTTP & Rate limiting --------------------------------------------------------------------------------------------------

const httpRequestsTotal = new Counter({
	name: 'vigie_web_http_requests_total',
	help: 'Total HTTP requests served by Vigie Web.',
	labelNames: ['method', 'route', 'status'] as const,
	registers: [metricsRegistry]
});

const httpRequestDurationSeconds = new Histogram({
	name: 'vigie_web_http_request_duration_seconds',
	help: 'HTTP request duration in seconds by method and normalized route.',
	labelNames: ['method', 'route'] as const,
	buckets: [0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0],
	registers: [metricsRegistry]
});

const rateLimit429Total = new Counter({
	name: 'vigie_web_rate_limit_429_total',
	help: 'Total HTTP 429 rate-limit rejections by scope.',
	labelNames: ['scope'] as const,
	registers: [metricsRegistry]
});

const rateLimitActiveBuckets = new Gauge({
	name: 'vigie_web_rate_limit_active_buckets',
	help: 'Current number of active per-address rate-limit buckets.',
	registers: [metricsRegistry]
});

// --- Daily sliding budgets -------------------------------------------------------------------------------------------------

const budgetFillPercent = new Gauge({
	name: 'vigie_web_budget_fill_percent',
	help: 'Current fill percentage (0..100) of each sliding lookup budget.',
	labelNames: ['budget'] as const,
	registers: [metricsRegistry]
});

const budgetUsed = new Gauge({
	name: 'vigie_web_budget_used',
	help: 'Current lookup count used in the active sliding window.',
	labelNames: ['budget'] as const,
	registers: [metricsRegistry]
});

const budgetLimit = new Gauge({
	name: 'vigie_web_budget_limit',
	help: 'Configured lookup limit for each sliding budget.',
	labelNames: ['budget'] as const,
	registers: [metricsRegistry]
});

const budgetExhaustedTotal = new Counter({
	name: 'vigie_web_budget_exhausted_total',
	help: 'Total lookup rejections caused by exhausted sliding budgets.',
	labelNames: ['budget'] as const,
	registers: [metricsRegistry]
});

// --- TtlCache metrics ------------------------------------------------------------------------------------------------------

const cacheRequestsTotal = new Counter({
	name: 'vigie_web_cache_requests_total',
	help: 'Total TtlCache get() outcomes by cache name and outcome.',
	labelNames: ['cache', 'outcome'] as const,
	registers: [metricsRegistry]
});

const cacheEvictionsTotal = new Counter({
	name: 'vigie_web_cache_evictions_total',
	help: 'Total LRU evictions in TtlCache instances.',
	labelNames: ['cache'] as const,
	registers: [metricsRegistry]
});

const cacheEntries = new Gauge({
	name: 'vigie_web_cache_entries',
	help: 'Current number of entries in each named TtlCache.',
	labelNames: ['cache'] as const,
	registers: [metricsRegistry]
});

// --- Upstream HTTP calls & IGN queue ---------------------------------------------------------------------------------------

const upstreamRequestsTotal = new Counter({
	name: 'vigie_web_upstream_requests_total',
	help: 'Total upstream HTTP requests by service, operation, and status.',
	labelNames: ['service', 'operation', 'status'] as const,
	registers: [metricsRegistry]
});

const upstreamDurationSeconds = new Histogram({
	name: 'vigie_web_upstream_duration_seconds',
	help: 'Duration of upstream HTTP requests in seconds.',
	labelNames: ['service', 'operation'] as const,
	buckets: [0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0],
	registers: [metricsRegistry]
});

const ignQueueDepth = new Gauge({
	name: 'vigie_web_ign_queue_depth',
	help: 'Current number of requests waiting in IgnRateLimiter.',
	registers: [metricsRegistry]
});

// --- Mail & Push -----------------------------------------------------------------------------------------------------------

const mailSent24h = new Gauge({
	name: 'vigie_web_mail_sent_24h',
	help: 'Number of sign-in email codes created in the last 24 hours.',
	registers: [metricsRegistry]
});

const mailDailyLimit = new Gauge({
	name: 'vigie_web_mail_daily_limit',
	help: 'Configured 24h email sending limit.',
	registers: [metricsRegistry]
});

const mailBudgetFillPercent = new Gauge({
	name: 'vigie_web_mail_budget_fill_percent',
	help: 'Current 24h email budget fill percentage (0..100).',
	registers: [metricsRegistry]
});

const mailSendTotal = new Counter({
	name: 'vigie_web_mail_send_total',
	help: 'Total email code send attempts by status.',
	labelNames: ['status'] as const,
	registers: [metricsRegistry]
});

const pushDeliveriesTotal = new Counter({
	name: 'vigie_web_push_deliveries_total',
	help: 'Total push notification delivery attempts by channel and disposition.',
	labelNames: ['channel', 'disposition'] as const,
	registers: [metricsRegistry]
});

const notificationDeliveriesQueue = new Gauge({
	name: 'vigie_web_notification_deliveries_queue',
	help: 'Current row count in PostgreSQL notification_deliveries by status.',
	labelNames: ['status'] as const,
	registers: [metricsRegistry]
});

// --- Background alert loops ------------------------------------------------------------------------------------------------

const alertLoopDurationSeconds = new Histogram({
	name: 'vigie_web_alert_loop_duration_seconds',
	help: 'Duration of background alert loop runs in seconds.',
	labelNames: ['loop'] as const,
	buckets: [0.01, 0.05, 0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0],
	registers: [metricsRegistry]
});

const alertLoopLastDurationSeconds = new Gauge({
	name: 'vigie_web_alert_loop_last_duration_seconds',
	help: 'Duration in seconds of the most recent run of each alert loop.',
	labelNames: ['loop'] as const,
	registers: [metricsRegistry]
});

const alertLoopIntervalSeconds = new Gauge({
	name: 'vigie_web_alert_loop_interval_seconds',
	help: 'Configured interval in seconds for enabled alert loops.',
	labelNames: ['loop'] as const,
	registers: [metricsRegistry]
});

const alertLoopRunsTotal = new Counter({
	name: 'vigie_web_alert_loop_runs_total',
	help: 'Total executions of background alert loops by status.',
	labelNames: ['loop', 'status'] as const,
	registers: [metricsRegistry]
});

const alertLoopRules = new Gauge({
	name: 'vigie_web_alert_loop_rules',
	help: 'Number of active rules, zones, or schedules processed in the last loop run.',
	labelNames: ['loop'] as const,
	registers: [metricsRegistry]
});

const alertLoopApiRequestsTotal = new Counter({
	name: 'vigie_web_alert_loop_api_requests_total',
	help: 'Total Vigie API requests made by background alert loops.',
	labelNames: ['loop'] as const,
	registers: [metricsRegistry]
});

// --- PostgreSQL & Business Stats -------------------------------------------------------------------------------------------

const dbAccountsTotal = new Gauge({
	name: 'vigie_web_db_accounts_total',
	help: 'Total registered user accounts in PostgreSQL.',
	registers: [metricsRegistry]
});

const dbDevicesTotal = new Gauge({
	name: 'vigie_web_db_devices_total',
	help: 'Total registered mobile app devices in PostgreSQL.',
	registers: [metricsRegistry]
});

const dbAlertRulesTotal = new Gauge({
	name: 'vigie_web_db_alert_rules_total',
	help: 'Current alert rule count by kind.',
	labelNames: ['kind'] as const,
	registers: [metricsRegistry]
});

const dbRoutesTotal = new Gauge({
	name: 'vigie_web_db_routes_total',
	help: 'Current saved route count by profile.',
	labelNames: ['profile'] as const,
	registers: [metricsRegistry]
});

const dbActiveConnections = new Gauge({
	name: 'vigie_web_db_active_connections',
	help: 'Active PostgreSQL connections for the current database.',
	registers: [metricsRegistry]
});

const dbSizeBytes = new Gauge({
	name: 'vigie_web_db_size_bytes',
	help: 'PostgreSQL database size in bytes.',
	registers: [metricsRegistry]
});

const appUsageDailyHellos = new Gauge({
	name: 'vigie_web_app_usage_daily_hellos',
	help: 'Today (UTC) app_usage hello counts by platform, version, and surface.',
	labelNames: ['platform', 'version', 'surface'] as const,
	registers: [metricsRegistry]
});

// --- Provider Registries (avoid circular imports with server modules) ------------------------------------------------------

const budgetProviders = new Map<BudgetName, () => BudgetSnapshot>();
const cacheProviders = new Map<string, () => number>();
let activeBucketsProvider: (() => number) | null = null;
let ignQueueProvider: (() => number) | null = null;
let runtimeDeps: MetricsRuntimeDeps = {};

let lastDbRefreshMs = -Infinity;
let dbRefreshInFlight: Promise<void> | null = null;
let lastMailSent24h = 0;

export function registerBudgetProvider(name: BudgetName, fn: () => BudgetSnapshot): void {
	budgetProviders.set(name, fn);
}

export function registerCacheProvider(name: string, sizeFn: () => number): void {
	cacheProviders.set(name, sizeFn);
}

export function registerActiveBucketsProvider(fn: () => number): void {
	activeBucketsProvider = fn;
}

export function registerIgnQueueProvider(fn: () => number): void {
	ignQueueProvider = fn;
}

export function registerRuntimeDeps(deps: MetricsRuntimeDeps): void {
	runtimeDeps = { ...runtimeDeps, ...deps };
}

// --- Recording Helpers -----------------------------------------------------------------------------------------------------

export function recordHttpRequest(
	method: string,
	route: string,
	status: number,
	durationSeconds: number
): void {
	const m = method.toUpperCase();
	httpRequestsTotal.inc({ method: m, route, status: String(status) });
	httpRequestDurationSeconds.observe({ method: m, route }, Math.max(0, durationSeconds));
}

export function recordRateLimit429(scope: RateLimitScope): void {
	rateLimit429Total.inc({ scope });
}

export function recordBudgetExhausted(budget: BudgetName): void {
	budgetExhaustedTotal.inc({ budget });
}

export function recordCacheRequest(cache: string, outcome: CacheOutcome): void {
	cacheRequestsTotal.inc({ cache, outcome });
}

export function recordCacheEviction(cache: string): void {
	cacheEvictionsTotal.inc({ cache });
}

export function recordUpstreamRequest(
	service: UpstreamService,
	operation: string,
	status: UpstreamStatus,
	durationSeconds?: number
): void {
	upstreamRequestsTotal.inc({ service, operation, status });
	if (durationSeconds !== undefined && Number.isFinite(durationSeconds)) {
		upstreamDurationSeconds.observe({ service, operation }, Math.max(0, durationSeconds));
	}
}

export function recordMailSend(status: 'ok' | 'error'): void {
	mailSendTotal.inc({ status });
}

export function recordPushDelivery(channel: PushChannel, disposition: PushDisposition): void {
	pushDeliveriesTotal.inc({ channel, disposition });
}

export function setAlertLoopInterval(loop: AlertLoopName, intervalSeconds: number): void {
	if (Number.isFinite(intervalSeconds) && intervalSeconds > 0) {
		alertLoopIntervalSeconds.set({ loop }, intervalSeconds);
	}
}

export function recordAlertLoopRun(
	loop: AlertLoopName,
	status: 'ok' | 'error',
	durationSeconds: number,
	details?: { rules?: number; requests?: number }
): void {
	const dur = Math.max(0, durationSeconds);
	alertLoopRunsTotal.inc({ loop, status });
	alertLoopDurationSeconds.observe({ loop }, dur);
	alertLoopLastDurationSeconds.set({ loop }, dur);
	if (details?.rules !== undefined && Number.isFinite(details.rules)) {
		alertLoopRules.set({ loop }, details.rules);
	}
	if (details?.requests !== undefined && details.requests > 0 && Number.isFinite(details.requests)) {
		alertLoopApiRequestsTotal.inc({ loop }, details.requests);
	}
}

// --- Scrape-time Synchronization -------------------------------------------------------------------------------------------

function syncInMemoryMetrics(deps: MetricsRuntimeDeps): void {
	if (activeBucketsProvider) {
		rateLimitActiveBuckets.set(activeBucketsProvider());
	}
	if (ignQueueProvider) {
		ignQueueDepth.set(ignQueueProvider());
	}
	for (const [name, getSnapshot] of budgetProviders) {
		const { used, limit } = getSnapshot();
		const safeLimit = Number.isFinite(limit) && limit > 0 ? limit : 0;
		const safeUsed = Number.isFinite(used) && used >= 0 ? used : 0;
		const fill = safeLimit > 0 ? (safeUsed / safeLimit) * 100 : 0;
		budgetUsed.set({ budget: name }, safeUsed);
		budgetLimit.set({ budget: name }, safeLimit);
		budgetFillPercent.set({ budget: name }, fill);
	}
	for (const [name, getSize] of cacheProviders) {
		cacheEntries.set({ cache: name }, getSize());
	}
	const limit = deps.mailsPerDay ? deps.mailsPerDay() : MAIL_LIMIT_DEFAULT;
	const safeMailLimit = Number.isFinite(limit) && limit > 0 ? limit : 0;
	mailDailyLimit.set(safeMailLimit);
	mailSent24h.set(lastMailSent24h);
	mailBudgetFillPercent.set(safeMailLimit > 0 ? (lastMailSent24h / safeMailLimit) * 100 : 0);
}

async function queryDbStats(sql: Sql, mailLimit: number): Promise<void> {
	const [accountsRow] = await sql<{ n: number }[]>`select count(*)::int as n from users`;
	dbAccountsTotal.set(accountsRow?.n ?? 0);

	const [devicesRow] = await sql<{ n: number }[]>`select count(*)::int as n from app_devices`;
	dbDevicesTotal.set(devicesRow?.n ?? 0);

	const alertRuleRows = await sql<{ kind: string; n: number }[]>`
		select kind, count(*)::int as n from alert_rules group by kind`;
	dbAlertRulesTotal.reset();
	for (const row of alertRuleRows) {
		dbAlertRulesTotal.set({ kind: row.kind }, row.n);
	}

	const routeRows = await sql<{ profile: string; n: number }[]>`
		select profile, count(*)::int as n from routes group by profile`;
	dbRoutesTotal.reset();
	for (const row of routeRows) {
		dbRoutesTotal.set({ profile: row.profile }, row.n);
	}

	const queueRows = await sql<{ status: string; n: number }[]>`
		select status, count(*)::int as n from notification_deliveries group by status`;
	notificationDeliveriesQueue.reset();
	for (const row of queueRows) {
		notificationDeliveriesQueue.set({ status: row.status }, row.n);
	}

	const [mailRow] = await sql<{ n: number }[]>`
		select count(*)::int as n from email_codes where created_at > now() - interval '24 hours'`;
	lastMailSent24h = mailRow?.n ?? 0;
	mailSent24h.set(lastMailSent24h);
	mailBudgetFillPercent.set(mailLimit > 0 ? (lastMailSent24h / mailLimit) * 100 : 0);

	const usageRows = await sql<{ platform: string; version: string; surface: string; n: number }[]>`
		select platform, version, surface, hellos::int as n
		from app_usage
		where day = (now() at time zone 'utc')::date`;
	appUsageDailyHellos.reset();
	for (const row of usageRows) {
		appUsageDailyHellos.set({ platform: row.platform, version: row.version, surface: row.surface }, row.n);
	}

	try {
		const [connRow] = await sql<{ n: number }[]>`
			select count(*)::int as n from pg_stat_activity where datname = current_database()`;
		dbActiveConnections.set(connRow?.n ?? 0);
	} catch {
		// Ignore if restricted environment lacks pg_stat_activity access.
	}

	try {
		const [sizeRow] = await sql<{ n: string | number }[]>`
			select pg_database_size(current_database())::bigint as n`;
		const bytes = Number(sizeRow?.n ?? 0);
		if (Number.isFinite(bytes)) dbSizeBytes.set(bytes);
	} catch {
		// Ignore if pg_database_size is unavailable.
	}
}

async function refreshDbMetrics(deps: MetricsRuntimeDeps, nowMs: number, force: boolean): Promise<void> {
	if (!deps.accountsEnabled?.() || !deps.db) return;
	if (!force && nowMs - lastDbRefreshMs < DB_CACHE_TTL_MS) return;
	if (dbRefreshInFlight) {
		await dbRefreshInFlight;
		return;
	}
	const mailLimit = deps.mailsPerDay ? deps.mailsPerDay() : MAIL_LIMIT_DEFAULT;
	const safeMailLimit = Number.isFinite(mailLimit) && mailLimit > 0 ? mailLimit : 0;
	dbRefreshInFlight = (async () => {
		try {
			const sql = await deps.db!();
			await queryDbStats(sql, safeMailLimit);
			lastDbRefreshMs = nowMs;
		} catch (e) {
			console.error(`metrics: database stats refresh failed (${(e as Error).message})`);
		} finally {
			dbRefreshInFlight = null;
		}
	})();
	await dbRefreshInFlight;
}

/**
 * Updates scrape-time gauges (budgets, caches, rate-limit buckets, IGN queue, and 30s-cached PostgreSQL stats)
 * and renders the Prometheus text exposition.
 */
export async function renderMetrics(
	overrides?: MetricsRuntimeDeps & { forceDbRefresh?: boolean; nowMs?: number }
): Promise<string> {
	const deps: MetricsRuntimeDeps = {
		accountsEnabled: overrides?.accountsEnabled ?? runtimeDeps.accountsEnabled,
		db: overrides?.db ?? runtimeDeps.db,
		mailsPerDay: overrides?.mailsPerDay ?? runtimeDeps.mailsPerDay
	};
	const nowMs = overrides?.nowMs ?? Date.now();
	await refreshDbMetrics(deps, nowMs, overrides?.forceDbRefresh ?? false);
	syncInMemoryMetrics(deps);
	return metricsRegistry.metrics();
}

export function resetDbMetricsCacheForTests(): void {
	lastDbRefreshMs = -Infinity;
	dbRefreshInFlight = null;
	lastMailSent24h = 0;
}
