import { json } from '@sveltejs/kit';
import { sessionUser } from '#lib/server/accounts.js';
import { APP_NO_STORE } from '#lib/server/appAuth.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import {
	deleteRoute,
	deleteRouteSchedule,
	effectiveRoutesLimit,
	getRoute,
	listRoutes,
	parseCreateRouteInput,
	parseGeomCoords,
	parseSamplesInput,
	parseScheduleInput,
	parseWaypoints,
	RouteError,
	takeRouteSave,
	updateRoute,
	upsertRouteSchedule,
	createRoute,
	type RouteDirection,
	type UpdateRouteInput
} from '#lib/server/routes.js';
import { planLimitsEnforced } from '#lib/server/subscriptionEnv.js';
import { entitlement } from '#lib/server/subscriptions.js';
import type { RouteProfile } from '#lib/route.js';
import type { RequestHandler } from './$types';

const PROFILES = new Set<RouteProfile>(['car', 'bike', 'foot']);

async function requireWebUser(cookies: Parameters<RequestHandler>[0]['cookies'], url: URL) {
	if (!accountsEnabled()) return null;
	const sql = await db();
	const user = await sessionUser(sql, cookies, url.protocol === 'https:');
	if (!user) return null;
	return { sql, user };
}

export const GET: RequestHandler = async ({ cookies, url }) => {
	if (!accountsEnabled()) {
		return json({ error: 'disabled' }, { status: 404, headers: APP_NO_STORE });
	}
	const auth = await requireWebUser(cookies, url);
	if (!auth) {
		return json({ error: 'unauthorized' }, { status: 401, headers: APP_NO_STORE });
	}
	const { sql, user } = auth;
	const [routes, ent] = await Promise.all([
		listRoutes(sql, { userId: user.id }),
		entitlement(sql, user.id, planLimitsEnforced())
	]);
	return json(
		{
			routes,
			maxRoutes: effectiveRoutesLimit(ent),
			enforced: ent.enforced
		},
		{ headers: APP_NO_STORE }
	);
};

export const POST: RequestHandler = async ({ request, cookies, url, getClientAddress }) => {
	if (!accountsEnabled()) {
		return json({ error: 'disabled' }, { status: 404, headers: APP_NO_STORE });
	}
	const auth = await requireWebUser(cookies, url);
	if (!auth) {
		return json({ error: 'unauthorized' }, { status: 401, headers: APP_NO_STORE });
	}
	const { sql, user } = auth;
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body || typeof body !== 'object') {
		return json({ error: 'bad_request' }, { status: 400, headers: APP_NO_STORE });
	}

	const ent = await entitlement(sql, user.id, planLimitsEnforced());
	const maxRoutes = effectiveRoutesLimit(ent);
	const owner = { userId: user.id };
	const action = body.action;

	try {
		if (action === 'create') {
			takeRouteSave(owner, getClientAddress());
			const input = parseCreateRouteInput(body);
			if (!input) return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
			const route = await createRoute(sql, owner, input, maxRoutes);
			const routes = await listRoutes(sql, owner);
			return json(
				{ route, routes, maxRoutes, enforced: ent.enforced },
				{ status: 201, headers: APP_NO_STORE }
			);
		}

		if (action === 'update') {
			const routeId =
				typeof body.id === 'string' ? body.id : typeof body.routeId === 'string' ? body.routeId : '';
			if (!routeId) return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
			const patch: UpdateRouteInput = {};
			if (typeof body.name === 'string') {
				const trimmed = body.name.trim().slice(0, 60);
				if (!trimmed) return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
				patch.name = trimmed;
			}
			if (body.profile !== undefined) {
				if (!PROFILES.has(body.profile as RouteProfile)) {
					return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
				}
				patch.profile = body.profile as RouteProfile;
			}
			if (body.waypoints !== undefined) {
				const wps = parseWaypoints(body.waypoints);
				if (!wps) return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
				patch.waypoints = wps;
			}
			if (body.geomCoords !== undefined || body.points !== undefined || body.geometry !== undefined) {
				takeRouteSave(owner, getClientAddress());
				const coords = parseGeomCoords(body.geomCoords ?? body.points ?? body.geometry);
				if (!coords) return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
				patch.geomCoords = coords;
			}
			if (body.samples !== undefined) {
				const samples = parseSamplesInput(body.samples);
				if (!samples) return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
				patch.samples = samples;
			}
			if (body.distanceM !== undefined) {
				const d = Math.round(Number(body.distanceM));
				if (!Number.isInteger(d) || d <= 0)
					return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
				patch.distanceM = d;
			}
			if (body.nominalDurationS !== undefined) {
				const dur = Math.round(Number(body.nominalDurationS));
				if (!Number.isInteger(dur) || dur <= 0) {
					return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
				}
				patch.nominalDurationS = dur;
			}
			const route = await updateRoute(sql, owner, routeId, patch);
			const routes = await listRoutes(sql, owner);
			return json({ route, routes, maxRoutes, enforced: ent.enforced }, { headers: APP_NO_STORE });
		}

		if (action === 'delete') {
			const routeId =
				typeof body.id === 'string' ? body.id : typeof body.routeId === 'string' ? body.routeId : '';
			if (!routeId) return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
			await deleteRoute(sql, owner, routeId);
			const routes = await listRoutes(sql, owner);
			return json({ routes, maxRoutes, enforced: ent.enforced }, { headers: APP_NO_STORE });
		}

		if (action === 'upsertSchedule') {
			const routeId =
				typeof body.routeId === 'string' ? body.routeId : typeof body.id === 'string' ? body.id : '';
			const scheduleInput = parseScheduleInput(body.schedule ?? body);
			if (!routeId || !scheduleInput) {
				return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
			}
			const schedule = await upsertRouteSchedule(sql, owner, routeId, scheduleInput);
			const [route, routes] = await Promise.all([getRoute(sql, owner, routeId), listRoutes(sql, owner)]);
			return json({ route, schedule, routes, maxRoutes, enforced: ent.enforced }, { headers: APP_NO_STORE });
		}

		if (action === 'deleteSchedule') {
			const routeId =
				typeof body.routeId === 'string' ? body.routeId : typeof body.id === 'string' ? body.id : '';
			const direction = body.direction as RouteDirection;
			if (!routeId || (direction !== 'outbound' && direction !== 'return')) {
				return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
			}
			await deleteRouteSchedule(sql, owner, routeId, direction);
			const [route, routes] = await Promise.all([getRoute(sql, owner, routeId), listRoutes(sql, owner)]);
			return json({ route, routes, maxRoutes, enforced: ent.enforced }, { headers: APP_NO_STORE });
		}

		return json({ error: 'bad_action' }, { status: 400, headers: APP_NO_STORE });
	} catch (err) {
		if (err instanceof RouteError) {
			return json({ error: err.code }, { status: err.status, headers: APP_NO_STORE });
		}
		throw err;
	}
};
