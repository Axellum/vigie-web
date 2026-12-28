// First: the dictionaries, before anything that writes a text (src/lib/i18n.ts).
import '#lib/server/dictionaries.js';
import type { Handle, ServerInit } from '@sveltejs/kit/hooks';
import { asLang, dictionaryUrls, langFromHeader, t, type Lang } from '#lib/i18n.js';
import { openExtraLangs } from '#lib/server/extraLangs.js';
import { LANG_COOKIE } from '#lib/langCookieName.js';
import { setLangCookie } from '#lib/server/langCookie.js';
import {
	VIGIE_AURORA_ALERTS_INTERVAL_S,
	VIGIE_GUST_ALERTS_INTERVAL_S,
	VIGIE_MATCH_INTERVAL_S,
	VIGIE_RAIN_INTERVAL_S,
	VIGIE_ROUTE_ALERTS_INTERVAL_S,
	VIGIE_SPOT_ALERTS_INTERVAL_S
} from '$app/env/private';
import { cleanUp } from '#lib/server/accounts.js';
import { accountsEnabled, closeDb, db } from '#lib/server/db.js';
import { createDispatcher, type Dispatcher } from '#lib/server/dispatcher.js';
import { matchAndNotify } from '#lib/server/notify.js';
import { pushEnabled } from '#lib/server/push.js';
import { settleSubscriptions } from '#lib/server/subscriptions.js';
import { auroraAlertsInterval, runAuroraAlerts } from '#lib/server/auroraAlerts.js';
import { gustAlertsInterval, runGustAlerts } from '#lib/server/gustAlerts.js';
import { rainInterval, runRainAlerts } from '#lib/server/rainAlerts.js';
import { routeAlertsInterval, runRouteAlerts } from '#lib/server/routeAlerts.js';
import { runSpotAlerts, spotAlertsInterval } from '#lib/server/spotAlerts.js';
import { startWarming } from '#lib/server/warm.js';
import { allow } from '#lib/server/ratelimit.js';
import {
	recordAlertLoopRun,
	recordHttpRequest,
	recordRateLimit429,
	registerRuntimeDeps,
	setAlertLoopInterval
} from '#lib/server/metrics.js';
import { applySecurityHeaders } from '#lib/server/securityHeaders.js';
import { mailsPerDay } from '#lib/server/signInEnv.js';
import { lowerCasePath } from '#lib/seo.js';

const CLEAN_UP_MS = 6 * 60 * 60 * 1000;

/** How often the zones are compared with the alerts in force (VIGIE_MATCH_INTERVAL_S, 120 s by default). */
function matchInterval(): number {
	const s = Number(VIGIE_MATCH_INTERVAL_S);
	return (Number.isFinite(s) && s >= 5 ? s : 120) * 1000;
}

// With accounts, the database is migrated at start, and every 6 hours what has expired is removed and the subscriptions
// whose due date passed are settled (subscriptions.ts). A database that does not answer does not stop the public site:
// the account pages fail until it answers.
export const init: ServerInit = async () => {
	openExtraLangs();
	registerRuntimeDeps({ accountsEnabled, db, mailsPerDay });

	// When the site is told to stop (SIGTERM, at each restart of its container), adapter-node closes the HTTP server: the
	// requests under way get SHUTDOWN_TIMEOUT seconds, then their connections are cut, and it emits sveltekit:shutdown. It
	// then waits for nothing else to keep the process busy, but a call to the API still waiting (up to 90 s) or an open pool
	// would keep it alive until Podman killed it. So the loops below stop, the notifications that have just left are
	// written as sent (3 s at most, or they would leave again at the next start), the pool's connections close (the queries
	// under way get 5 s) and the site exits: what still waits has nobody left to answer.
	const timers: NodeJS.Timeout[] = [];
	let dispatcher: Dispatcher | null = null;
	const stop = async () => {
		for (const timer of timers) clearTimeout(timer);
		if (!accountsEnabled()) return;
		await dispatcher?.stop(3_000);
		await closeDb(5);
	};
	process.once('sveltekit:shutdown', () => {
		void stop()
			.catch((e) => console.error(`accounts: the database did not close (${(e as Error).message})`))
			.finally(() => process.exit(0));
	});
	if (!accountsEnabled()) return;
	const run = () =>
		db()
			.then(async (sql) => {
				await cleanUp(sql);
				const settled = await settleSubscriptions(sql);
				const changed = settled.expired + settled.overdue + settled.graceOver;
				if (changed) console.log(`subscriptions: ${changed} settled (${JSON.stringify(settled)})`);
			})
			.catch((e) => console.error(`accounts: database not ready (${(e as Error).message})`));
	await run();
	timers.push(setInterval(run, CLEAN_UP_MS).unref());

	// The zones of the accounts against the alerts in force: one run at a time.
	const every = matchInterval();
	setAlertLoopInterval('notify', every / 1000);
	const retryBaseMs = Math.min(30_000, every);
	let matching = false;
	dispatcher = createDispatcher(db, retryBaseMs);
	const { dispatch } = dispatcher;
	const match = async () => {
		if (matching) return;
		matching = true;
		const started = performance.now();
		try {
			// Each pass reads the warnings and the hazards again unless they were read within the last half interval: the
			// site keeps a country's warnings 120 s from the end of their read, so with a 120 s interval the copy of one pass
			// was still kept at the next, and the API was read once every two passes (an alert could wait 4 minutes, not 2).
			const done = await matchAndNotify(await db(), {
				baseDelayMs: retryBaseMs,
				dispatch: false,
				maxAgeMs: every / 2
			});
			const sent = done.matched || pushEnabled() ? await dispatch(false) : 0;
			recordAlertLoopRun('notify', 'ok', (performance.now() - started) / 1000, { rules: done.zones });
			if (done.matched || sent)
				console.log(`notify: ${done.matched} new match(es), ${sent} notification(s) sent`);
		} catch (e) {
			recordAlertLoopRun('notify', 'error', (performance.now() - started) / 1000);
			console.error(`notify: run failed (${(e as Error).message})`);
		} finally {
			matching = false;
		}
	};
	timers.push(setInterval(match, every).unref());
	timers.push(setTimeout(match, 5_000).unref());
	if (pushEnabled()) {
		timers.push(
			setInterval(
				() => {
					void dispatch(true);
				},
				Math.min(15_000, every)
			).unref()
		);
	}

	// The alerts on criteria: the rain soon at the places of the rules (VIGIE_RAIN_INTERVAL_S, 300 s by default, 0 turns them
	// off), only where a notification can be sent. One run at a time; each says what it cost (§ 6 of the plan of the alerts).
	const rainEvery = rainInterval(VIGIE_RAIN_INTERVAL_S);
	if (rainEvery !== null && pushEnabled()) {
		setAlertLoopInterval('rain', rainEvery / 1000);
		let raining = false;
		const rain = async () => {
			if (raining) return;
			raining = true;
			const started = performance.now();
			try {
				const done = await runRainAlerts(await db());
				if (done.queued) void dispatch(false);
				recordAlertLoopRun('rain', 'ok', (performance.now() - started) / 1000, {
					rules: done.rules,
					requests: done.requests
				});
				if (done.rules)
					console.log(
						`rain: ${done.rules} rule(s), ${done.cells} cell(s), ${done.requests} request(s) to the API, ${done.ms} ms; ` +
							`${done.unknown} paused, ${done.told} told, ${done.queued} notification(s) queued`
					);
			} catch (e) {
				recordAlertLoopRun('rain', 'error', (performance.now() - started) / 1000);
				console.error(`rain: run failed (${(e as Error).message})`);
			} finally {
				raining = false;
			}
		};
		timers.push(setInterval(rain, rainEvery).unref());
		timers.push(setTimeout(rain, 7_000).unref());
	}

	// The alerts on spots and ski areas: the good slot of an activity (rounds at 19:00 and 07:00, Paris) and the fresh snow
	// (VIGIE_SPOT_ALERTS_INTERVAL_S, 300 s by default, 0 turns them off), only where a notification can be sent.
	const spotsEvery = spotAlertsInterval(VIGIE_SPOT_ALERTS_INTERVAL_S);
	if (spotsEvery !== null && pushEnabled()) {
		setAlertLoopInterval('spots', spotsEvery / 1000);
		let running = false;
		const spots = async () => {
			if (running) return;
			running = true;
			const started = performance.now();
			try {
				const done = await runSpotAlerts(await db());
				if (done.queued) void dispatch(false);
				recordAlertLoopRun('spots', 'ok', (performance.now() - started) / 1000, {
					rules: done.rules,
					requests: done.requests
				});
				if (done.rules)
					console.log(
						`spots: ${done.rules} rule(s), ${done.requests} request(s) to the API, ${done.ms} ms; ` +
							`${done.unknown} paused, ${done.told} told, ${done.queued} notification(s) queued`
					);
			} catch (e) {
				recordAlertLoopRun('spots', 'error', (performance.now() - started) / 1000);
				console.error(`spots: run failed (${(e as Error).message})`);
			} finally {
				running = false;
			}
		};
		timers.push(setInterval(spots, spotsEvery).unref());
		timers.push(setTimeout(spots, 9_000).unref());
	}

	// The alerts on the gusts and the hail of the next hours at the places of the rules (AROME-PI; VIGIE_GUST_ALERTS_INTERVAL_S,
	// 300 s by default, 0 turns them off), only where a notification can be sent.
	const gustsEvery = gustAlertsInterval(VIGIE_GUST_ALERTS_INTERVAL_S);
	if (gustsEvery !== null && pushEnabled()) {
		setAlertLoopInterval('gusts', gustsEvery / 1000);
		let running = false;
		const gusts = async () => {
			if (running) return;
			running = true;
			const started = performance.now();
			try {
				const done = await runGustAlerts(await db());
				if (done.queued) void dispatch(false);
				recordAlertLoopRun('gusts', 'ok', (performance.now() - started) / 1000, {
					rules: done.rules,
					requests: done.requests
				});
				if (done.rules)
					console.log(
						`gusts: ${done.rules} rule(s), ${done.cells} cell(s), ${done.requests} request(s) to the API, ${done.ms} ms; ` +
							`${done.unknown} paused, ${done.told} told, ${done.queued} notification(s) queued`
					);
			} catch (e) {
				recordAlertLoopRun('gusts', 'error', (performance.now() - started) / 1000);
				console.error(`gusts: run failed (${(e as Error).message})`);
			} finally {
				running = false;
			}
		};
		timers.push(setInterval(gusts, gustsEvery).unref());
		timers.push(setTimeout(gusts, 11_000).unref());
	}

	// The alerts on the aurora visible at the places of the rules (Vigie's estimate of the coming night; VIGIE_AURORA_ALERTS_INTERVAL_S,
	// 900 s by default, 0 turns them off), only where a notification can be sent.
	const auroraEvery = auroraAlertsInterval(VIGIE_AURORA_ALERTS_INTERVAL_S);
	if (auroraEvery !== null && pushEnabled()) {
		setAlertLoopInterval('aurora', auroraEvery / 1000);
		let running = false;
		const aurora = async () => {
			if (running) return;
			running = true;
			const started = performance.now();
			try {
				const done = await runAuroraAlerts(await db());
				if (done.queued) void dispatch(false);
				recordAlertLoopRun('aurora', 'ok', (performance.now() - started) / 1000, {
					rules: done.rules,
					requests: done.requests
				});
				if (done.rules)
					console.log(
						`aurora: ${done.rules} rule(s), ${done.cells} cell(s), ${done.requests} request(s) to the API, ${done.ms} ms; ` +
							`${done.unknown} paused, ${done.told} told, ${done.queued} notification(s) queued`
					);
			} catch (e) {
				recordAlertLoopRun('aurora', 'error', (performance.now() - started) / 1000);
				console.error(`aurora: run failed (${(e as Error).message})`);
			} finally {
				running = false;
			}
		};
		timers.push(setInterval(aurora, auroraEvery).unref());
		timers.push(setTimeout(aurora, 13_000).unref());
	}

	// Pre-departure alerts for saved regular routes (VIGIE_ROUTE_ALERTS_INTERVAL_S, 300 s by default, 0 turns them off).
	const routeEvery = routeAlertsInterval(VIGIE_ROUTE_ALERTS_INTERVAL_S);
	if (routeEvery !== null && pushEnabled()) {
		setAlertLoopInterval('routes', routeEvery / 1000);
		let running = false;
		const routes = async () => {
			if (running) return;
			running = true;
			const started = performance.now();
			try {
				const done = await runRouteAlerts(await db());
				recordAlertLoopRun('routes', 'ok', (performance.now() - started) / 1000, {
					rules: done.schedules,
					requests: done.requests
				});
				if (done.alerted) void dispatch(false);
				if (done.due)
					console.log(
						`routes: ${done.due}/${done.schedules} schedule(s), ${done.requests} request(s), ${done.ms} ms; ` +
							`${done.alerted} queued, ${done.clear} clear, ${done.unknown} unknown, ${done.quiet} quiet`
					);
			} catch (e) {
				recordAlertLoopRun('routes', 'error', (performance.now() - started) / 1000);
				console.error(`routes: run failed (${(e as Error).message})`);
			} finally {
				running = false;
			}
		};
		timers.push(setInterval(routes, routeEvery).unref());
		timers.push(setTimeout(routes, 15_000).unref());
	}

	// The weather of the places the server knows, kept warm (off unless VIGIE_WARM_PLACES=1; one pass at a time).
	timers.push(...startWarming(db));
};

function chooseLang(event: Parameters<Handle>[0]['event']): Lang {
	// ?lang=xx sets the choice (and the cookie); then the cookie; then the browser's languages, French or English only (langFromHeader).
	const fromQuery = asLang(event.url.searchParams.get('lang'));
	if (fromQuery) {
		setLangCookie(event.cookies, fromQuery, event.url.protocol === 'https:');
		return fromQuery;
	}

	return readLang(event);
}

/** The language of the reader as chooseLang finds it, without setting the cookie: for an answer made before the page. */
function readLang(event: Parameters<Handle>[0]['event']): Lang {
	return (
		asLang(event.url.searchParams.get('lang')) ??
		asLang(event.cookies.get(LANG_COOKIE)) ??
		langFromHeader(event.request.headers.get('accept-language'))
	);
}

/**
 * The page's dictionary preloaded with its code (src/lib/i18n.ts): fetched at once with the other modules, ready when the page
 * starts. Only on a page that runs the site's code, which SvelteKit preloads in the same head: not on a television screen,
 * sent without it (src/routes/tv/+layout.server.ts).
 */
function dictionaryPreload(html: string, lang: Lang): string {
	return html.includes('rel="modulepreload"')
		? dictionaryUrls(lang)
				.map((url) => `<link rel="modulepreload" href="${url}" />`)
				.join('')
		: '';
}

export const handle: Handle = async ({ event, resolve }) => {
	const started = performance.now();
	const route = event.route.id ?? '__unmatched__';
	const isInternalMetrics =
		event.url.pathname === '/internal/metrics' || event.url.pathname.startsWith('/internal/metrics/');
	if (!isInternalMetrics && !allow(event.getClientAddress(), event.route.id)) {
		recordRateLimit429('global');
		recordHttpRequest(event.request.method, route, 429, (performance.now() - started) / 1000);
		// In the reader's language, as the error page: a visitor may see it in place of a page.
		const lang = readLang(event);
		return new Response(t(lang, 'error.tooMany'), {
			status: 429,
			headers: { 'retry-after': '60', 'content-type': 'text/plain; charset=utf-8', 'content-language': lang }
		});
	}

	// One address per page: /country/FR is a copy of /country/fr for a search engine.
	const lower = lowerCasePath(event.url.pathname);
	if (lower) {
		recordHttpRequest(event.request.method, route, 301, (performance.now() - started) / 1000);
		return new Response(null, { status: 301, headers: { location: lower + event.url.search } });
	}

	const lang = chooseLang(event);
	event.locals.lang = lang;

	const response = await resolve(event, {
		transformPageChunk: ({ html }) =>
			html.replace('%vigie.lang%', lang).replace('%vigie.dictionary%', () => dictionaryPreload(html, lang))
	});

	if (response.status === 429 && event.route.id !== '/account/app/hello') {
		recordRateLimit429('route');
	}
	recordHttpRequest(event.request.method, route, response.status, (performance.now() - started) / 1000);

	applySecurityHeaders(response.headers, event.url.protocol === 'https:', event.url.pathname);
	// The language the answer was made in: the service worker keeps its copies by it (src/lib/swRoutes.ts), so that a
	// copy in one language never stands in for the other.
	if (!response.headers.has('content-language')) response.headers.set('content-language', lang);
	return response;
};
