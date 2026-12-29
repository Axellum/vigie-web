import { readdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { join } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import postgres from 'postgres';
import { afterAll, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const env = vi.hoisted((): Record<string, string | undefined> => ({}));

vi.mock('$app/env/private', () => {
	const keys = [
		'DATABASE_URL',
		'DATABASE_POOL_MAX',
		'ORIGIN',
		'VIGIE_API_URL',
		'VIGIE_POINT_LOOKUPS_PER_DAY',
		'VIGIE_ME_POINT_LOOKUPS_PER_DAY',
		'VIGIE_TOWN_LOOKUPS_PER_DAY',
		'VIGIE_TV_POINT_LOOKUPS_PER_DAY',
		'VIGIE_WARM_LOOKUPS_PER_DAY',
		'VIGIE_AURORA_LOOKUPS_PER_DAY',
		'VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY',
		'VIGIE_ROUTING_LOOKUPS_PER_DAY',
		'VIGIE_RATE_LIMIT_PER_MINUTE',
		'VIGIE_MAILS_PER_DAY',
		'VIGIE_MAIL_FROM',
		'VIGIE_MAIL_OUTBOX',
		'VIGIE_SMTP_URL',
		'VIGIE_GOOGLE_CLIENT_ID',
		'VIGIE_GOOGLE_CLIENT_SECRET',
		'VIGIE_GOOGLE_BASE_URL',
		'VIGIE_BASEMAP',
		'VIGIE_IGN_ROUTING_URL',
		'VIGIE_IGN_ALTI_URL',
		'VIGIE_IGN_GEOCODE_URL',
		'VIGIE_IGN_COMPLETION',
		'VIGIE_BROUTER_URL',
		'VIGIE_VALHALLA_URL',
		'VIGIE_ORS_API_KEY',
		'VIGIE_FCM_SERVICE_ACCOUNT',
		'VIGIE_FCM_BASE_URL',
		'VIGIE_VAPID_PUBLIC_KEY',
		'VIGIE_VAPID_PRIVATE_KEY',
		'VIGIE_VAPID_SUBJECT',
		'VIGIE_PUSH_EXTRA_HOSTS',
		'VIGIE_MATCH_INTERVAL_S',
		'VIGIE_RAIN_INTERVAL_S',
		'VIGIE_SPOT_ALERTS_INTERVAL_S',
		'VIGIE_GUST_ALERTS_INTERVAL_S',
		'VIGIE_AURORA_ALERTS_INTERVAL_S',
		'VIGIE_ROUTE_ALERTS_INTERVAL_S',
		'VIGIE_WARM_PLACES',
		'VIGIE_WARM_MAX_CELLS'
	];
	const out: Record<string, unknown> = {};
	for (const k of keys) {
		Object.defineProperty(out, k, { enumerable: true, get: () => env[k] });
	}
	return out;
});

function metricLines(text: string, prefix: string): string[] {
	return text.split(/\r?\n/).filter((line) => line.startsWith(prefix) && !line.startsWith('#'));
}

function assertZeroPii(text: string): void {
	const dataLines = text.split(/\r?\n/).filter((line) => line.length > 0 && !line.startsWith('#'));
	for (const line of dataLines) {
		// No IPv4 addresses anywhere in metric names, labels, or values.
		expect(line, `IPv4 leak in: ${line}`).not.toMatch(/\b(?:\d{1,3}\.){3}\d{1,3}\b/);
		// No email addresses.
		expect(line, `Email leak in: ${line}`).not.toMatch(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/);
		// No lat/lon query strings or labels.
		expect(line, `Coordinate leak in: ${line}`).not.toMatch(/\b(?:lat|lon|bbox)\s*=/i);
	}
}

describe('Prometheus metrics & /internal/metrics endpoint', () => {
	beforeEach(() => {
		vi.resetModules();
		for (const k of Object.keys(env)) delete env[k];
		env.VIGIE_API_URL = 'http://vigie-api.test';
		env.VIGIE_POINT_LOOKUPS_PER_DAY = '10';
		env.VIGIE_ME_POINT_LOOKUPS_PER_DAY = '20';
		env.VIGIE_TOWN_LOOKUPS_PER_DAY = '40';
		env.VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY = '50';
		env.VIGIE_ROUTING_LOOKUPS_PER_DAY = '25';
		env.VIGIE_WARM_LOOKUPS_PER_DAY = '30';
		env.VIGIE_AURORA_LOOKUPS_PER_DAY = '15';
		env.VIGIE_TV_POINT_LOOKUPS_PER_DAY = '10';
		env.VIGIE_RATE_LIMIT_PER_MINUTE = '2';
		env.VIGIE_MAILS_PER_DAY = '250';
	});

	afterEach(() => {
		vi.unstubAllGlobals();
	});

	it('emits 0 for all 11 budgets immediately at startup via lazy getters and tracks fill percent 0..100', async () => {
		const { GET } = await import('../../routes/internal/metrics/+server');
		const firstRes = await GET({} as Parameters<typeof GET>[0]);
		expect(firstRes.status).toBe(200);
		expect(firstRes.headers.get('content-type')).toContain('text/plain');
		const firstBody = await firstRes.text();

		const expectedBudgets = [
			'point',
			'me_point',
			'town',
			'route_weather',
			'routing',
			'ors',
			'warm',
			'aurora_alert',
			'tv_point',
			'range',
			'scene'
		];
		for (const budget of expectedBudgets) {
			expect(firstBody).toContain(`vigie_web_budget_fill_percent{budget="${budget}"} 0`);
			expect(firstBody).toContain(`vigie_web_budget_used{budget="${budget}"} 0`);
		}

		// Consume 1 point lookup out of 10 -> 10% fill; exhaust remaining 9 and hit refusal.
		vi.stubGlobal(
			'fetch',
			vi.fn(async () =>
				Response.json({
					coordinates: { lat: 48.85, lon: 2.35 },
					utc_offset_s: 3600,
					current: { temp_c: 15 }
				})
			)
		);
		env.VIGIE_POINT_LOOKUPS_PER_DAY = '1';
		vi.resetModules();
		const vigie = await import('./vigie');
		const metricsRoute = await import('../../routes/internal/metrics/+server');

		await vigie.getPoint(48.85, 2.35, false);
		await expect(vigie.getPoint(43.65, -1.45, false)).rejects.toBeInstanceOf(vigie.BudgetError);

		const res = await metricsRoute.GET({} as Parameters<typeof GET>[0]);
		const body = await res.text();
		expect(body).toContain('vigie_web_budget_used{budget="point"} 1');
		expect(body).toContain('vigie_web_budget_limit{budget="point"} 1');
		expect(body).toContain('vigie_web_budget_fill_percent{budget="point"} 100');
		expect(body).toContain('vigie_web_budget_exhausted_total{budget="point"} 1');
		assertZeroPii(body);
	});

	it('tracks TtlCache hit, coalesced_hit, miss, stale, eviction, and entries', async () => {
		const { TtlCache } = await import('./cache');
		const { renderMetrics } = await import('./metrics');
		let now = 1000;
		const cache = new TtlCache(() => now, 5000, 2, 'unit_test_cache');

		let resolvePending!: (v: string) => void;
		const pendingPromise = new Promise<string>((r) => {
			resolvePending = r;
		});
		const p1 = cache.get('a', 1000, () => pendingPromise);
		const p2 = cache.get('a', 1000, () => Promise.resolve('unused'));
		resolvePending('val-a');
		await Promise.all([p1, p2]);

		// Fresh hit
		await cache.get('a', 1000, () => Promise.resolve('unused'));

		// Stale fallback after expiry + load failure
		now += 2000;
		const staleRes = await cache.get('a', 1000, () => Promise.reject(new Error('upstream down')));
		expect(staleRes.stale).toBe(true);

		// Eviction when adding 'b' and 'c' beyond maxEntries=2
		await cache.get('b', 1000, () => Promise.resolve('val-b'));
		await cache.get('c', 1000, () => Promise.resolve('val-c'));

		const text = await renderMetrics();
		expect(text).toContain('vigie_web_cache_requests_total{cache="unit_test_cache",outcome="miss"} 3');
		expect(text).toContain(
			'vigie_web_cache_requests_total{cache="unit_test_cache",outcome="coalesced_hit"} 1'
		);
		expect(text).toContain('vigie_web_cache_requests_total{cache="unit_test_cache",outcome="hit"} 1');
		expect(text).toContain('vigie_web_cache_requests_total{cache="unit_test_cache",outcome="stale"} 1');
		expect(text).toContain('vigie_web_cache_evictions_total{cache="unit_test_cache"} 1');
		expect(text).toContain('vigie_web_cache_entries{cache="unit_test_cache"} 2');
	});

	it('tracks HTTP route normalization, global 429, route 429, and app_hello 429 without double-counting', async () => {
		const { handle } = await import('../../hooks.server');
		const { renderMetrics } = await import('./metrics');
		const { POST: helloPost } = await import('../../routes/account/app/hello/+server');

		const makeEvent = (pathname: string, routeId: string | null, ip: string, method = 'GET') => ({
			url: new URL(`https://vigie.example${pathname}`),
			request: new Request(`https://vigie.example${pathname}`, { method }),
			route: { id: routeId },
			locals: {} as App.Locals,
			cookies: {
				get: () => undefined,
				set: () => {}
			},
			getClientAddress: () => ip
		});

		// Normalized route template + unmatched fallback (no raw path / secret / query in route label)
		await handle({
			event: makeEvent('/near?lat=48.85&lon=2.35', '/near', '198.51.100.1') as never,
			resolve: async () => new Response('ok', { status: 200 })
		});
		await handle({
			event: makeEvent('/missing/user@example.com', null, '198.51.100.2') as never,
			resolve: async () => new Response('not found', { status: 404 })
		});

		// Global rate limit 429 on 3rd request from same IP (limit=2)
		await handle({
			event: makeEvent('/near', '/near', '198.51.100.3') as never,
			resolve: async () => new Response('ok', { status: 200 })
		});
		await handle({
			event: makeEvent('/near', '/near', '198.51.100.3') as never,
			resolve: async () => new Response('ok', { status: 200 })
		});
		const global429 = await handle({
			event: makeEvent('/near', '/near', '198.51.100.3') as never,
			resolve: async () => new Response('ok', { status: 200 })
		});
		expect(global429.status).toBe(429);

		// Downstream route 429 (e.g., /login)
		const route429 = await handle({
			event: makeEvent('/login', '/login', '198.51.100.4', 'POST') as never,
			resolve: async () => new Response('slow down', { status: 429 })
		});
		expect(route429.status).toBe(429);

		// /account/app/hello 429 must increment scope="app_hello" once, NOT scope="route"
		env.DATABASE_URL = 'postgres://user:pass@localhost/db';
		const { hellos } = await import('./appUsage');
		const helloIp = '198.51.100.5';
		for (let i = 0; i < 120; i++) hellos.take(helloIp);
		const helloRes = await handle({
			event: makeEvent('/account/app/hello', '/account/app/hello', helloIp, 'POST') as never,
			resolve: async () => {
				try {
					return await helloPost({
						request: new Request('https://vigie.example/account/app/hello', {
							method: 'POST',
							headers: { 'content-type': 'application/json' },
							body: JSON.stringify({ platform: 'android', version: '1.0', surface: 'app' })
						}),
						getClientAddress: () => helloIp
					} as never);
				} catch (err) {
					const status = (err as { status?: number }).status ?? 500;
					return new Response(null, { status });
				}
			}
		});
		expect(helloRes.status).toBe(429);

		const text = await renderMetrics();
		expect(text).toContain('vigie_web_http_requests_total{method="GET",route="/near",status="200"} 3');
		expect(text).toContain(
			'vigie_web_http_requests_total{method="GET",route="__unmatched__",status="404"} 1'
		);
		expect(text).toContain('vigie_web_rate_limit_429_total{scope="global"} 1');
		expect(text).toContain('vigie_web_rate_limit_429_total{scope="route"} 1');
		expect(text).toContain('vigie_web_rate_limit_429_total{scope="app_hello"} 1');
		expect(text).toContain('vigie_web_rate_limit_active_buckets 5');
		assertZeroPii(text);
	});

	it('omits interval_seconds for disabled alert loops and records upstream/mail/push metrics', async () => {
		const {
			recordAlertLoopRun,
			recordMailSend,
			recordPushDelivery,
			recordUpstreamRequest,
			renderMetrics,
			setAlertLoopInterval
		} = await import('./metrics');
		const { IgnRateLimiter } = await import('./routeRouting');

		// Simulate enabled 'notify' loop only (disabled loops like 'rain' must NOT emit interval=0).
		setAlertLoopInterval('notify', 120);
		recordAlertLoopRun('notify', 'ok', 0.25, { rules: 12, requests: 3 });

		recordUpstreamRequest('ign', 'completion', 'ok', 0.04);
		recordUpstreamRequest('brouter', 'route', 'timeout', 12.0);
		recordMailSend('ok');
		recordMailSend('error');
		recordPushDelivery('fcm', 'sent');
		recordPushDelivery('webpush', 'gone');

		const limiter = new IgnRateLimiter(1);
		await limiter.acquire();
		expect(limiter.queueDepth).toBe(0);

		const text = await renderMetrics();
		expect(text).toContain('vigie_web_alert_loop_interval_seconds{loop="notify"} 120');
		expect(metricLines(text, 'vigie_web_alert_loop_interval_seconds{loop="rain"}')).toHaveLength(0);
		expect(text).toContain('vigie_web_alert_loop_rules{loop="notify"} 12');
		expect(text).toContain('vigie_web_alert_loop_api_requests_total{loop="notify"} 3');
		expect(text).toContain(
			'vigie_web_upstream_requests_total{service="ign",operation="completion",status="ok"} 1'
		);
		expect(text).toContain(
			'vigie_web_upstream_requests_total{service="brouter",operation="route",status="timeout"} 1'
		);
		expect(text).toContain('vigie_web_mail_send_total{status="ok"} 1');
		expect(text).toContain('vigie_web_mail_send_total{status="error"} 1');
		expect(text).toContain('vigie_web_push_deliveries_total{channel="fcm",disposition="sent"} 1');
		expect(text).toContain('vigie_web_push_deliveries_total{channel="webpush",disposition="gone"} 1');
		expect(text).toContain('vigie_web_ign_queue_depth 0');
		assertZeroPii(text);
	});

	it('serves GET /internal/metrics via handle when X-Forwarded-For is absent (direct localhost scrape)', async () => {
		const { handle } = await import('../../hooks.server');
		const { renderMetrics } = await import('./metrics');
		const { GET } = await import('../../routes/internal/metrics/+server');

		const res = await handle({
			event: {
				url: new URL('http://127.0.0.1:3000/internal/metrics'),
				request: new Request('http://127.0.0.1:3000/internal/metrics', { method: 'GET' }),
				route: { id: '/internal/metrics' },
				locals: {} as App.Locals,
				cookies: { get: () => undefined, set: () => {} },
				getClientAddress: () => {
					throw new Error(
						'Address header was specified with ADDRESS_HEADER=x-forwarded-for but is absent from request'
					);
				}
			} as never,
			resolve: async () => await GET({} as Parameters<typeof GET>[0])
		});

		expect(res.status).toBe(200);
		const body = await res.text();
		expect(body).toContain('vigie_web_budget_fill_percent{budget="point"} 0');
		expect(body).toContain('vigie_web_rate_limit_active_buckets 0');
		assertZeroPii(body);

		const after = await renderMetrics();
		expect(after).toContain(
			'vigie_web_http_requests_total{method="GET",route="/internal/metrics",status="200"} 1'
		);
	});
});

describe('PostgreSQL metrics collector (PGlite) with 30s cache and dynamic-label reset()', () => {
	let pg: PGlite;
	let server: PGLiteSocketServer;
	let sql: postgres.Sql;

	const MIGRATIONS = join(import.meta.dirname, 'migrations');
	const migrationFiles = readdirSync(MIGRATIONS)
		.filter((f) => f.endsWith('.sql'))
		.sort();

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

	afterAll(async () => {
		await sql?.end({ timeout: 2 });
		await server?.stop();
		await pg?.close();
	});

	it('populates DB/business stats, caches for 30s, and resets stale dynamic labels', async () => {
		pg = await PGlite.create({ extensions: { postgis } });
		const port = await freePort();
		server = new PGLiteSocketServer({ db: pg, port, host: '127.0.0.1', maxConnections: 4 });
		await server.start();
		sql = postgres(`postgres://postgres@127.0.0.1:${port}/postgres`, { max: 2, onnotice: () => {} });
		await sql.unsafe(
			'create table schema_migrations (id text primary key, applied_at timestamptz default now())'
		);
		for (const f of migrationFiles) {
			await sql.unsafe(readFileSync(join(MIGRATIONS, f), 'utf-8'));
			await sql.unsafe('insert into schema_migrations (id) values ($1)', [f.replace(/\.sql$/, '')]);
		}

		// Seed rows across users, app_devices, routes, alert_rules, email_codes, notification_deliveries, app_usage.
		await sql`
			insert into users (id, name, email, email_verified_at)
			values ('00000000-0000-4000-8000-000000000001', 'Alice', 'a@example.com', now())`;
		await sql`
			insert into app_devices (id, secret_hash, fcm_token)
			values ('00000000-0000-4000-8000-000000000002', decode('00', 'hex'), 'tok-12345678901234567890123456789012')`;
		await sql`
			insert into email_codes (id, email, code_hash, expires_at)
			values ('00000000-0000-4000-8000-000000000003', 'a@example.com', decode('00', 'hex'), now() + interval '10 min')`;
		await sql`
			insert into notification_deliveries (user_id, recipient_key, alert_key, level, title, body, url, tag, status, expires_at)
			values ('00000000-0000-4000-8000-000000000001', 'u:1', 'k1', 'YELLOW', 't', 'b', '/', 'tag', 'pending', now() + interval '1 hour')`;
		await sql`
			insert into app_usage (day, platform, version, surface, hellos)
			values ((now() at time zone 'utc')::date, 'android', '1.2.3', 'app', 7)`;

		vi.resetModules();
		const { renderMetrics, resetDbMetricsCacheForTests } = await import('./metrics');
		resetDbMetricsCacheForTests();

		let dbCalls = 0;
		const dbFn = async () => {
			dbCalls++;
			return sql;
		};

		const t0 = 1_000_000;
		const first = await renderMetrics({
			accountsEnabled: () => true,
			db: dbFn,
			mailsPerDay: () => 250,
			nowMs: t0
		});
		expect(dbCalls).toBe(1);
		expect(first).toContain('vigie_web_db_accounts_total 1');
		expect(first).toContain('vigie_web_db_devices_total 1');
		expect(first).toContain('vigie_web_mail_sent_24h 1');
		expect(first).toContain('vigie_web_mail_daily_limit 250');
		expect(first).toContain('vigie_web_mail_budget_fill_percent 0.4');
		expect(first).toContain('vigie_web_notification_deliveries_queue{status="pending"} 1');
		expect(first).toContain(
			'vigie_web_app_usage_daily_hellos{platform="android",version="1.2.3",surface="app"} 7'
		);
		assertZeroPii(first);

		// Within 30s TTL: DB is NOT queried again.
		await renderMetrics({
			accountsEnabled: () => true,
			db: dbFn,
			mailsPerDay: () => 250,
			nowMs: t0 + 10_000
		});
		expect(dbCalls).toBe(1);

		// Past 30s TTL: DB refreshes automatically.
		await renderMetrics({
			accountsEnabled: () => true,
			db: dbFn,
			mailsPerDay: () => 250,
			nowMs: t0 + 35_000
		});
		expect(dbCalls).toBe(2);

		// Simulate day rollover / status transition: delete old app_usage row and transition delivery to 'sent'.
		await sql`delete from app_usage`;
		await sql`update notification_deliveries set status = 'sent'`;

		const second = await renderMetrics({
			accountsEnabled: () => true,
			db: dbFn,
			mailsPerDay: () => 250,
			forceDbRefresh: true
		});
		expect(dbCalls).toBe(3);
		expect(metricLines(second, 'vigie_web_app_usage_daily_hellos{')).toHaveLength(0);
		expect(metricLines(second, 'vigie_web_notification_deliveries_queue{status="pending"}')).toHaveLength(0);
		expect(second).toContain('vigie_web_notification_deliveries_queue{status="sent"} 1');
		assertZeroPii(second);
	}, 30_000);
});
