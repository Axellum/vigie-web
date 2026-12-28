import { json } from '@sveltejs/kit';
import {
	ROUTE_MAX_WAYPOINTS,
	ROUTE_MIN_WAYPOINTS,
	type RoutePace,
	type RouteProfile,
	type RouteWaypoint
} from '#lib/route.js';
import { planRoute, RoutingError } from '#lib/server/routeRouting.js';
import type { RequestHandler } from './$types';

const NO_STORE = { 'cache-control': 'private, no-store', 'x-robots-tag': 'noindex, nofollow' };
const PROFILES = new Set<RouteProfile>(['car', 'bike', 'foot']);
const PACES = new Set<RoutePace>(['slow', 'normal', 'fast']);

function parseWaypoints(raw: unknown): RouteWaypoint[] | null {
	if (!Array.isArray(raw)) return null;
	if (raw.length < ROUTE_MIN_WAYPOINTS || raw.length > ROUTE_MAX_WAYPOINTS) return null;
	const out: RouteWaypoint[] = [];
	for (const item of raw) {
		if (!item || typeof item !== 'object') return null;
		const o = item as Record<string, unknown>;
		const lat = Number(o.lat);
		const lon = Number(o.lon);
		if (!Number.isFinite(lat) || !Number.isFinite(lon) || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
			return null;
		}
		const label = typeof o.label === 'string' && o.label.trim() ? o.label.trim().slice(0, 120) : undefined;
		out.push({ lat, lon, ...(label ? { label } : {}) });
	}
	return out;
}

export const POST: RequestHandler = async ({ request, getClientAddress }) => {
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body || typeof body !== 'object') {
		return json({ error: 'bad_request' }, { status: 400, headers: NO_STORE });
	}
	const waypoints = parseWaypoints(body.waypoints);
	const profile = body.profile as RouteProfile;
	const pace = body.pace === undefined ? 'normal' : (body.pace as RoutePace);
	const ephemeral = body.ephemeral === undefined ? true : Boolean(body.ephemeral);

	if (!waypoints || !PROFILES.has(profile) || !PACES.has(pace)) {
		return json({ error: 'bad_request' }, { status: 400, headers: NO_STORE });
	}

	try {
		const planned = await planRoute(waypoints, profile, { pace, ephemeral, asker: getClientAddress() });
		return json(planned, { headers: NO_STORE });
	} catch (err) {
		if (err instanceof RoutingError) {
			return json({ error: err.code }, { status: err.status, headers: NO_STORE });
		}
		throw err;
	}
};
