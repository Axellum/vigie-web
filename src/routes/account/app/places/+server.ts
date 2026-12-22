import { json } from '@sveltejs/kit';
import { MAX_PLACES, parseSavedPlace, type SavedPlaceInput } from '#lib/myPlaces.js';
import { cleanName } from '#lib/names.js';
import { APP_NO_STORE, appPlaceOf, requireAppSession } from '#lib/server/appAuth.js';
import {
	addPlace,
	effectivePlacesLimit,
	listPlaces,
	mergePlaces,
	PlaceError,
	removePlace,
	removePlaceAt,
	renamePlace,
	setHome
} from '#lib/server/savedPlaces.js';
import { planLimitsEnforced } from '#lib/server/subscriptionEnv.js';
import { entitlement } from '#lib/server/subscriptions.js';
import type { RequestHandler } from './$types';

// Shared places of a signed-in Android phone (`Authorization: Bearer <session token>`):
// - GET: reads the account's places and the current entitlement limit.
// - POST `{ places: [...] }`: merges local phone places into the account without duplicates (~500 m), stopping at the limit.
// - POST `{ name, lat, lon, radiusKm?, profile?, kind? }`: adds one place (400 `{ error: 'full' }` at the entitlement
//   ceiling) and answers its `id`. `kind: 'home'` makes it the home when the account has none, else a place.
// - POST `{ id, name }`: renames a place.
// - DELETE `{ id }` or `{ lat, lon }`: removes a place from the account.
export const GET: RequestHandler = async ({ request }) => {
	const { sql, user } = await requireAppSession(request);
	const [places, ent] = await Promise.all([
		listPlaces(sql, user.id),
		entitlement(sql, user.id, planLimitsEnforced())
	]);
	return json(
		{
			places: places.map(appPlaceOf),
			maxPlaces: effectivePlacesLimit(ent),
			enforced: ent.enforced
		},
		{ headers: APP_NO_STORE }
	);
};

export const POST: RequestHandler = async ({ request }) => {
	const { sql, user } = await requireAppSession(request);
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body) return json({ error: 'shape' }, { status: 400, headers: APP_NO_STORE });
	const ent = await entitlement(sql, user.id, planLimitsEnforced());
	const limit = effectivePlacesLimit(ent);

	if (Array.isArray(body.places)) {
		const valid: SavedPlaceInput[] = [];
		// Read a few more than the account can hold, so that those left out are counted rather than dropped in silence.
		for (const item of body.places.slice(0, MAX_PLACES * 5)) {
			if (!item || typeof item !== 'object') continue;
			const parsed = parseSavedPlace({ get: (key) => (item as Record<string, unknown>)[key] }, 'place');
			if (parsed.ok) valid.push(parsed.place);
		}
		const merged = await mergePlaces(sql, user.id, valid, limit);
		return json(
			{
				added: merged.added,
				skippedFull: merged.skippedFull,
				places: merged.places.map(appPlaceOf),
				maxPlaces: limit,
				enforced: ent.enforced
			},
			{ headers: APP_NO_STORE }
		);
	}

	if (typeof body.id === 'string') {
		const name = cleanName(body.name);
		if (!name) return json({ error: 'name' }, { status: 400, headers: APP_NO_STORE });
		try {
			await renamePlace(sql, user.id, body.id, name);
		} catch (e) {
			if (e instanceof PlaceError) return json({ error: e.code }, { status: 404, headers: APP_NO_STORE });
			throw e;
		}
		const places = await listPlaces(sql, user.id);
		return json(
			{ places: places.map(appPlaceOf), maxPlaces: limit, enforced: ent.enforced },
			{ headers: APP_NO_STORE }
		);
	}

	const parsed = parseSavedPlace({ get: (key) => body[key] }, 'place');
	if (!parsed.ok) return json({ error: parsed.error }, { status: 400, headers: APP_NO_STORE });
	const home = body.kind === 'home' && !(await listPlaces(sql, user.id)).some((p) => p.kind === 'home');
	try {
		const id = home
			? await setHome(sql, user.id, parsed.place)
			: await addPlace(sql, user.id, parsed.place, limit);
		const places = await listPlaces(sql, user.id);
		return json(
			{ id, places: places.map(appPlaceOf), maxPlaces: limit, enforced: ent.enforced },
			{ status: 201, headers: APP_NO_STORE }
		);
	} catch (e) {
		if (e instanceof PlaceError) {
			return json({ error: e.code }, { status: 400, headers: APP_NO_STORE });
		}
		throw e;
	}
};

export const DELETE: RequestHandler = async ({ request }) => {
	const { sql, user } = await requireAppSession(request);
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	if (!body) return json({ error: 'unknown' }, { status: 400, headers: APP_NO_STORE });
	const ent = await entitlement(sql, user.id, planLimitsEnforced());
	const limit = effectivePlacesLimit(ent);

	if (typeof body.id === 'string') {
		try {
			await removePlace(sql, user.id, body.id);
		} catch (e) {
			if (e instanceof PlaceError) return json({ error: e.code }, { status: 404, headers: APP_NO_STORE });
			throw e;
		}
	} else if (typeof body.lat === 'number' && typeof body.lon === 'number') {
		await removePlaceAt(sql, user.id, body.lat, body.lon);
	} else {
		return json({ error: 'unknown' }, { status: 400, headers: APP_NO_STORE });
	}
	const places = await listPlaces(sql, user.id);
	return json(
		{ places: places.map(appPlaceOf), maxPlaces: limit, enforced: ent.enforced },
		{ headers: APP_NO_STORE }
	);
};
