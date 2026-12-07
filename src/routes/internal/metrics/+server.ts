import { accountsEnabled, db } from '#lib/server/db.js';
import { metricsRegistry, renderMetrics } from '#lib/server/metrics.js';
import { mailsPerDay } from '#lib/server/signInEnv.js';
// Side-effect imports guarantee lazy budgets, caches, rate-limit buckets, and IGN queue providers register before first scrape.
import '#lib/server/basemap.js';
import '#lib/server/ratelimit.js';
import '#lib/server/routeRouting.js';
import '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

export const GET: RequestHandler = async () => {
	const body = await renderMetrics({ accountsEnabled, db, mailsPerDay });
	return new Response(body, {
		status: 200,
		headers: {
			'content-type': metricsRegistry.contentType,
			'cache-control': 'private, no-store',
			'x-robots-tag': 'noindex, nofollow'
		}
	});
};
