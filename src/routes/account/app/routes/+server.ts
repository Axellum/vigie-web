import { json } from '@sveltejs/kit';
import type { RouteProfile } from '#lib/route.js';
import { appSessionUser } from '#lib/server/accounts.js';
import { APP_NO_STORE } from '#lib/server/appAuth.js';
import { bearer, deviceBySecret } from '#lib/server/appDevices.js';
import { accountsEnabled, db, type Sql } from '#lib/server/db.js';
import {
	anonymousDeviceRoutesLimit,
	createRoute,
	deleteRoute,
	deleteRouteSchedule,
	effectiveRoutesLimit,
	getRoute,
	listRoutes,
	mergeDeviceRoutes,
	parseCreateRouteInput,
	parseGeomCoords,
	parseSamplesInput,
	parseScheduleInput,
	parseWaypoints,
	RouteError,
	takeRouteSave,
	updateRoute,
	upsertRouteSchedule,
	type RouteDirection,
	type RouteOwner,
	type SavedRouteDto,
	type UpdateRouteInput
} from '#lib/server/routes.js';
import { planLimitsEnforced } from '#lib/server/subscriptionEnv.js';
import { entitlement } from '#lib/server/subscriptions.js';
import type { RequestHandler } from './$types';

const PROFILES = new Set<RouteProfile>(['car', 'bike', 'foot']);

interface AppRouteAuth {
	sql: Sql;
	owner: RouteOwner;
	userId: string | null;
	deviceId: string | null;
	maxRoutes: number;
	enforced: boolean;
}

/** Exposes `geomCoords` (contract) and `geometry` (Android `RouteRepository` alias) together. */
function serializeAppRoute(r: SavedRouteDto) {
	return { ...r, geometry: r.geomCoords };
}

async function resolveAuth(request: Request): Promise<AppRouteAuth | Response> {
	if (!accountsEnabled()) {
		return json({ error: 'disabled' }, { status: 404, headers: APP_NO_STORE });
	}
	const token = bearer(request.headers.get('authorization'));
	if (!token) {
		return json({ error: 'unauthorized' }, { status: 401, headers: APP_NO_STORE });
	}
	const sql = await db();
	const user = await appSessionUser(sql, token);
	if (user) {
		const ent = await entitlement(sql, user.id, planLimitsEnforced());
		return {
			sql,
			owner: { userId: user.id },
			userId: user.id,
			deviceId: null,
			maxRoutes: effectiveRoutesLimit(ent),
			enforced: ent.enforced
		};
	}
	const device = await deviceBySecret(sql, token);
	if (device) {
		return {
			sql,
			owner: { deviceId: device.id },
			userId: null,
			deviceId: device.id,
			maxRoutes: anonymousDeviceRoutesLimit(),
			enforced: planLimitsEnforced()
		};
	}
	return json({ error: 'unauthorized' }, { status: 401, headers: APP_NO_STORE });
}

function routePatchFromBody(
	body: Record<string, unknown>,
	owner: RouteOwner,
	address: string
): UpdateRouteInput | null {
	const patch: UpdateRouteInput = {};
	if (typeof body.name === 'string') {
		const trimmed = body.name.trim().slice(0, 60);
		if (!trimmed) return null;
		patch.name = trimmed;
	}
	if (body.profile !== undefined) {
		if (!PROFILES.has(body.profile as RouteProfile)) return null;
		patch.profile = body.profile as RouteProfile;
	}
	if (body.waypoints !== undefined) {
		const wps = parseWaypoints(body.waypoints);
		if (!wps) return null;
		patch.waypoints = wps;
	}
	if (body.geomCoords !== undefined || body.points !== undefined || body.geometry !== undefined) {
		takeRouteSave(owner, address);
		const coords = parseGeomCoords(body.geomCoords ?? body.points ?? body.geometry);
		if (!coords) return null;
		patch.geomCoords = coords;
	}
	if (body.samples !== undefined) {
		const samples = parseSamplesInput(body.samples);
		if (!samples) return null;
		patch.samples = samples;
	}
	if (body.distanceM !== undefined) {
		const d = Math.round(Number(body.distanceM));
		if (!Number.isInteger(d) || d <= 0) return null;
		patch.distanceM = d;
	}
	if (body.nominalDurationS !== undefined) {
		const dur = Math.round(Number(body.nominalDurationS));
		if (!Number.isInteger(dur) || dur <= 0) return null;
		patch.nominalDurationS = dur;
	}
	return patch;
}

export const GET: RequestHandler = async ({ request }) => {
	const auth = await resolveAuth(request);
	if (auth instanceof Response) return auth;
	const routes = await listRoutes(auth.sql, auth.owner);
	return json(
		{
			routes: routes.map(serializeAppRoute),
			maxRoutes: auth.maxRoutes,
			enforced: auth.enforced
		},
		{ headers: APP_NO_STORE }
	);
};

export const POST: RequestHandler = async ({ request, getClientAddress }) => {
	const auth = await resolveAuth(request);
	if (auth instanceof Response) return auth;

	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body || typeof body !== 'object') {
		return json({ error: 'bad_request' }, { status: 400, headers: APP_NO_STORE });
	}

	try {
		if (typeof body.mergeDeviceSecret === 'string') {
			if (!auth.userId) {
				return json({ error: 'unauthorized' }, { status: 401, headers: APP_NO_STORE });
			}
			const device = await deviceBySecret(auth.sql, body.mergeDeviceSecret);
			if (!device) {
				const routes = await listRoutes(auth.sql, auth.owner);
				return json(
					{
						added: 0,
						skippedDuplicate: 0,
						skippedFull: 0,
						routes: routes.map(serializeAppRoute),
						maxRoutes: auth.maxRoutes,
						enforced: auth.enforced
					},
					{ headers: APP_NO_STORE }
				);
			}
			const merged = await mergeDeviceRoutes(auth.sql, device.id, auth.userId, auth.maxRoutes);
			return json(
				{
					added: merged.added,
					skippedDuplicate: merged.skippedDuplicate,
					skippedFull: merged.skippedFull,
					routes: merged.routes.map(serializeAppRoute),
					maxRoutes: auth.maxRoutes,
					enforced: auth.enforced
				},
				{ headers: APP_NO_STORE }
			);
		}

		if (body.action === 'upsertSchedule') {
			const routeId =
				typeof body.routeId === 'string' ? body.routeId : typeof body.id === 'string' ? body.id : '';
			const scheduleInput = parseScheduleInput(body.schedule ?? body);
			if (!routeId || !scheduleInput) {
				return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
			}
			const schedule = await upsertRouteSchedule(auth.sql, auth.owner, routeId, scheduleInput);
			const [route, routes] = await Promise.all([
				getRoute(auth.sql, auth.owner, routeId),
				listRoutes(auth.sql, auth.owner)
			]);
			return json(
				{
					route: route ? serializeAppRoute(route) : null,
					schedule,
					routes: routes.map(serializeAppRoute),
					maxRoutes: auth.maxRoutes,
					enforced: auth.enforced
				},
				{ headers: APP_NO_STORE }
			);
		}

		takeRouteSave(auth.owner, getClientAddress());
		const input = parseCreateRouteInput(body);
		if (!input) {
			return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
		}
		const route = await createRoute(auth.sql, auth.owner, input, auth.maxRoutes);
		const routes = await listRoutes(auth.sql, auth.owner);
		return json(
			{
				route: serializeAppRoute(route),
				routes: routes.map(serializeAppRoute),
				maxRoutes: auth.maxRoutes,
				enforced: auth.enforced
			},
			{ status: 201, headers: APP_NO_STORE }
		);
	} catch (err) {
		if (err instanceof RouteError) {
			return json({ error: err.code }, { status: err.status, headers: APP_NO_STORE });
		}
		throw err;
	}
};

export const PUT: RequestHandler = async ({ request, getClientAddress }) => {
	const auth = await resolveAuth(request);
	if (auth instanceof Response) return auth;

	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body || typeof body !== 'object') {
		return json({ error: 'bad_request' }, { status: 400, headers: APP_NO_STORE });
	}
	const routeId =
		typeof body.routeId === 'string' ? body.routeId : typeof body.id === 'string' ? body.id : '';
	if (!routeId) {
		return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
	}

	try {
		if (body.schedule !== undefined || body.action === 'upsertSchedule') {
			const scheduleInput = parseScheduleInput(body.schedule ?? body);
			if (!scheduleInput) {
				return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
			}
			const schedule = await upsertRouteSchedule(auth.sql, auth.owner, routeId, scheduleInput);
			const [route, routes] = await Promise.all([
				getRoute(auth.sql, auth.owner, routeId),
				listRoutes(auth.sql, auth.owner)
			]);
			return json(
				{
					route: route ? serializeAppRoute(route) : null,
					schedule,
					routes: routes.map(serializeAppRoute),
					maxRoutes: auth.maxRoutes,
					enforced: auth.enforced
				},
				{ headers: APP_NO_STORE }
			);
		}

		const patch = routePatchFromBody(body, auth.owner, getClientAddress());
		if (!patch) {
			return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
		}
		const route = await updateRoute(auth.sql, auth.owner, routeId, patch);
		const routes = await listRoutes(auth.sql, auth.owner);
		return json(
			{
				route: serializeAppRoute(route),
				routes: routes.map(serializeAppRoute),
				maxRoutes: auth.maxRoutes,
				enforced: auth.enforced
			},
			{ headers: APP_NO_STORE }
		);
	} catch (err) {
		if (err instanceof RouteError) {
			return json({ error: err.code }, { status: err.status, headers: APP_NO_STORE });
		}
		throw err;
	}
};

export const DELETE: RequestHandler = async ({ request }) => {
	const auth = await resolveAuth(request);
	if (auth instanceof Response) return auth;

	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body || typeof body !== 'object') {
		return json({ error: 'bad_request' }, { status: 400, headers: APP_NO_STORE });
	}
	const routeId =
		typeof body.id === 'string' ? body.id : typeof body.routeId === 'string' ? body.routeId : '';
	if (!routeId) {
		return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
	}

	try {
		if (body.direction !== undefined) {
			const direction = body.direction as RouteDirection;
			if (direction !== 'outbound' && direction !== 'return') {
				return json({ error: 'invalid' }, { status: 400, headers: APP_NO_STORE });
			}
			await deleteRouteSchedule(auth.sql, auth.owner, routeId, direction);
			const [route, routes] = await Promise.all([
				getRoute(auth.sql, auth.owner, routeId),
				listRoutes(auth.sql, auth.owner)
			]);
			return json(
				{
					route: route ? serializeAppRoute(route) : null,
					routes: routes.map(serializeAppRoute),
					maxRoutes: auth.maxRoutes,
					enforced: auth.enforced
				},
				{ headers: APP_NO_STORE }
			);
		}

		await deleteRoute(auth.sql, auth.owner, routeId);
		const routes = await listRoutes(auth.sql, auth.owner);
		return json(
			{
				routes: routes.map(serializeAppRoute),
				maxRoutes: auth.maxRoutes,
				enforced: auth.enforced
			},
			{ headers: APP_NO_STORE }
		);
	} catch (err) {
		if (err instanceof RouteError) {
			return json({ error: err.code }, { status: err.status, headers: APP_NO_STORE });
		}
		throw err;
	}
};
