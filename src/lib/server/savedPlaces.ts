// The places an account keeps for "My page", in the database. (src/lib/server/places.ts is the search by name.)
// The home is a place of kind 'home': at most one, stored to about 1 km, and never public.
import { randomUUID } from 'node:crypto';
import { ALERT_DEFAULTS, MAX_PLACES, type PlaceKind, type SavedPlaceInput } from '#lib/myPlaces.js';
import type { Profile } from '#lib/profiles.js';
import type { Query, Sql } from './db';
import type { Entitlement } from './subscriptions';
import { addZone, removeZone } from './zones';

/** Effective places ceiling for an account: respects the plan's limit when `enforced`, capped by `MAX_PLACES`. */
export function effectivePlacesLimit(ent: Entitlement): number {
	if (!ent.enforced || ent.limits.places === undefined) return MAX_PLACES;
	return Math.max(0, Math.min(MAX_PLACES, ent.limits.places));
}

/** Distance tolerance (~500 m) to treat two saved points as the same place when merging app & web lists. */
const SAME_POINT_DEG = 0.005;

function samePoint(a: { lat: number; lon: number }, b: { lat: number; lon: number }): boolean {
	return Math.abs(a.lat - b.lat) <= SAME_POINT_DEG && Math.abs(a.lon - b.lon) <= SAME_POINT_DEG;
}

export interface SavedPlace {
	id: string;
	name: string;
	kind: PlaceKind;
	lat: number;
	lon: number;
	radiusKm: number;
	profile: Profile | null;
	/** Shown on the public page of the account; never true for the home. */
	public: boolean;
	/** The zone that sends this place's alerts, when the person asked for them. */
	zoneId: string | null;
	createdAt: number;
}

export class PlaceError extends Error {
	constructor(public code: 'full' | 'unknown') {
		super(code);
	}
}

type Row = {
	id: string;
	name: string;
	kind: PlaceKind;
	lat: number;
	lon: number;
	radius_km: number;
	profile: Profile | null;
	public: boolean;
	zone_id: string | null;
	created_at: Date;
};

function fromRow(r: Row): SavedPlace {
	return {
		id: r.id,
		name: r.name,
		kind: r.kind,
		lat: r.lat,
		lon: r.lon,
		radiusKm: r.radius_km,
		profile: r.profile,
		public: r.public,
		zoneId: r.zone_id,
		createdAt: Math.floor(r.created_at.getTime() / 1000)
	};
}

const UUID = /^[0-9a-f-]{36}$/;

/** The places of the account in the order the person gave them; the home first. */
export async function listPlaces(sql: Sql, userId: string): Promise<SavedPlace[]> {
	const rows = await sql<Row[]>`
		select id, name, kind, lat, lon, radius_km, profile, public, zone_id, created_at
		from places where user_id = ${userId} order by (kind = 'home') desc, position, created_at`;
	return rows.map(fromRow);
}

/** Adds a place at the end of the list. At most `limit` places (default `MAX_PLACES`) besides the home. */
export async function addPlace(
	sql: Sql,
	userId: string,
	place: SavedPlaceInput,
	limit: number = MAX_PLACES
): Promise<string> {
	const id = randomUUID();
	const cap = Math.max(0, Math.min(MAX_PLACES, limit));
	await sql.begin(async (tx) => {
		// One writer at a time per account, so that two requests cannot both pass the limit.
		await tx.unsafe('select pg_advisory_xact_lock(hashtextextended($1, 6))', [userId]);
		const [{ n, next }] = await tx.unsafe<{ n: number; next: number }[]>(
			`select count(*)::int as n, coalesce(max(position), 0) + 1 as next
			from places where user_id = $1 and kind = 'place'`,
			[userId]
		);
		if (n >= cap) throw new PlaceError('full');
		await tx.unsafe(
			`insert into places (id, user_id, name, kind, lat, lon, radius_km, profile, position)
			values ($1, $2, $3, 'place', round($4::numeric, 2)::float8, round($5::numeric, 2)::float8, $6, $7, $8)`,
			[id, userId, place.name, place.lat, place.lon, place.radiusKm, place.profile, next]
		);
	});
	return id;
}

/**
 * Merges incoming places (e.g. from the Android app on first sign-in) into the account's places without duplicating
 * points already kept (~500 m tolerance), stopping cleanly at `limit`.
 */
export async function mergePlaces(
	sql: Sql,
	userId: string,
	incoming: readonly SavedPlaceInput[],
	limit: number = MAX_PLACES
): Promise<{ added: number; skippedFull: number; places: SavedPlace[] }> {
	const cap = Math.max(0, Math.min(MAX_PLACES, limit));
	let added = 0;
	let skippedFull = 0;
	await sql.begin(async (tx) => {
		await tx.unsafe('select pg_advisory_xact_lock(hashtextextended($1, 6))', [userId]);
		const existing = await tx.unsafe<{ kind: PlaceKind; lat: number; lon: number; position: number }[]>(
			`select kind, lat, lon, position from places where user_id = $1`,
			[userId]
		);
		let placeCount = existing.filter((r) => r.kind === 'place').length;
		let nextPos = existing.reduce((m, r) => Math.max(m, r.position), 0) + 1;
		const points = existing.map((r) => ({ lat: r.lat, lon: r.lon }));

		for (const item of incoming) {
			if (points.some((p) => samePoint(p, item))) continue;
			if (placeCount >= cap) {
				skippedFull++;
				continue;
			}
			await tx.unsafe(
				`insert into places (id, user_id, name, kind, lat, lon, radius_km, profile, position)
				values ($1, $2, $3, 'place', round($4::numeric, 2)::float8, round($5::numeric, 2)::float8, $6, $7, $8)`,
				[randomUUID(), userId, item.name, item.lat, item.lon, item.radiusKm, item.profile, nextPos]
			);
			points.push({ lat: item.lat, lon: item.lon });
			placeCount++;
			nextPos++;
			added++;
		}
	});
	return { added, skippedFull, places: await listPlaces(sql, userId) };
}

/**
 * Removes the place nearest to `lat`/`lon` within ~500 m (when the app deletes a place without its server id). Never
 * the home, and nothing when the home is as near as that place: the point was then most likely the home's, and a
 * point is not enough to remove one.
 */
export async function removePlaceAt(sql: Sql, userId: string, lat: number, lon: number): Promise<boolean> {
	const places = await listPlaces(sql, userId);
	const apart = (p: SavedPlace) => Math.abs(p.lat - lat) + Math.abs(p.lon - lon);
	const [match] = places
		.filter((p) => p.kind === 'place' && samePoint(p, { lat, lon }))
		.sort((a, b) => apart(a) - apart(b));
	if (!match || places.some((p) => p.kind === 'home' && apart(p) <= apart(match))) return false;
	await removePlace(sql, userId, match.id);
	return true;
}

/** Changes what the person typed about a place (its name, point, radius, profile); not its kind. The database
 *  rounds the point to what the kind allows, whatever the caller sent. */
export async function updatePlace(
	sql: Sql,
	userId: string,
	placeId: string,
	place: SavedPlaceInput
): Promise<void> {
	if (!UUID.test(placeId)) throw new PlaceError('unknown');
	await sql.begin(async (tx) => {
		const updated = await tx.unsafe(
			`update places set name = $3, radius_km = $4, profile = $5,
				lat = round($6::numeric, 2)::float8,
				lon = round($7::numeric, 2)::float8
			where id = $1 and user_id = $2 returning id`,
			[placeId, userId, place.name, place.radiusKm, place.profile, place.lat, place.lon]
		);
		if (updated.length === 0) throw new PlaceError('unknown');
		await followPlace(tx, userId, placeId);
	});
}

/**
 * Makes the zone that sends a place's alerts say what the place now says (its name, point, radius, profile), when
 * the place has one and it is a circle: the two are one thing for the person. A zone that moved or changed size is
 * compared again without notifying (`baseline_done`), as a new zone is: what is in force at its new place is not news.
 * No run has compared it there yet (`checked_at`).
 */
async function followPlace(q: Query, userId: string, placeId: string): Promise<void> {
	await q.unsafe(
		`update zones z set name = p.name, lat = p.lat, lon = p.lon, radius_km = p.radius_km, profile = p.profile,
			geom = ST_Buffer(ST_SetSRID(ST_MakePoint(p.lon, p.lat), 4326)::geography, p.radius_km * 1000.0)::geography(Polygon, 4326),
			baseline_done = z.baseline_done and z.lat = p.lat and z.lon = p.lon and z.radius_km = p.radius_km,
			checked_at = case when z.lat = p.lat and z.lon = p.lon and z.radius_km = p.radius_km then z.checked_at end
		from places p
		where p.id = $1 and p.user_id = $2 and z.id = p.zone_id and z.user_id = $2 and z.kind = 'circle'`,
		[placeId, userId]
	);
}

/**
 * Turns the alerts of a place on or off. On: a circle zone of the place's own point and radius is made, with the
 * levels and kinds a new zone starts from, and linked to the place (the person refines them on their account). Off:
 * that zone is removed, and with it what was recorded for it. Already on or off: nothing changes. A zone the
 * account holds besides this one is not touched. At most `MAX_ZONES` zones: a `ZoneError('full')` otherwise.
 */
export async function setAlerts(sql: Sql, userId: string, placeId: string, on: boolean): Promise<void> {
	if (!UUID.test(placeId)) throw new PlaceError('unknown');
	const [place] = await sql<Row[]>`
		select id, name, kind, lat, lon, radius_km, profile, public, zone_id, created_at
		from places where id = ${placeId} and user_id = ${userId}`;
	if (!place) throw new PlaceError('unknown');
	if (!on) {
		if (place.zone_id) await removeZone(sql, userId, place.zone_id);
		return;
	}
	if (place.zone_id) return;
	const zoneId = await addZone(sql, userId, {
		kind: 'circle',
		name: place.name,
		lat: place.lat,
		lon: place.lon,
		radiusKm: place.radius_km,
		profile: place.profile,
		...ALERT_DEFAULTS
	});
	// Two requests that both found no zone: the later one gives its zone back.
	const linked = await sql`
		update places set zone_id = ${zoneId} where id = ${placeId} and user_id = ${userId} and zone_id is null
		returning id`;
	if (linked.length === 0) await removeZone(sql, userId, zoneId).catch(() => {});
}

/** Sets the home: the first time it makes one, then it moves the same one (its blocks stay on the pages). The point
 *  is rounded to about 1 km here, and the database refuses a finer one. */
export async function setHome(sql: Sql, userId: string, place: SavedPlaceInput): Promise<string> {
	const [row] = await sql<{ id: string }[]>`
		insert into places (id, user_id, name, kind, lat, lon, radius_km, profile, public, position)
		values (${randomUUID()}, ${userId}, ${place.name}, 'home', round(${place.lat}::numeric, 2)::float8,
			round(${place.lon}::numeric, 2)::float8, ${place.radiusKm}, ${place.profile}, false, 0)
		on conflict (user_id) where kind = 'home'
		do update set name = excluded.name, lat = excluded.lat, lon = excluded.lon,
			radius_km = excluded.radius_km, profile = excluded.profile
		returning id`;
	await followPlace(sql, userId, row.id);
	return row.id;
}

/** Changes the name of a place (and of the zone that sends its alerts), nothing else. */
export async function renamePlace(sql: Sql, userId: string, placeId: string, name: string): Promise<void> {
	if (!UUID.test(placeId)) throw new PlaceError('unknown');
	await sql.begin(async (tx) => {
		const updated = await tx.unsafe(
			'update places set name = $3 where id = $1 and user_id = $2 returning id',
			[placeId, userId, name]
		);
		if (updated.length === 0) throw new PlaceError('unknown');
		await followPlace(tx, userId, placeId);
	});
}

/**
 * Removes a place, the blocks of the account's pages that showed it, and its alerts: the circle zone linked to it, with what was
 * recorded for that zone. A zone another place is linked to stays, as every zone linked to none, and a zone that is not a circle.
 */
export async function removePlace(sql: Sql, userId: string, placeId: string): Promise<void> {
	if (!UUID.test(placeId)) throw new PlaceError('unknown');
	await sql.begin(async (tx) => {
		const removed = await tx.unsafe<{ zone_id: string | null }[]>(
			'delete from places where id = $1 and user_id = $2 returning zone_id',
			[placeId, userId]
		);
		if (removed.length === 0) throw new PlaceError('unknown');
		if (removed[0].zone_id)
			await tx.unsafe(
				`delete from zones z where z.id = $1 and z.user_id = $2 and z.kind = 'circle'
					and not exists (select 1 from places p where p.zone_id = z.id)`,
				[removed[0].zone_id, userId]
			);
		await stripBlocks(tx, userId);
	});
}

/** Takes out of the pages of the account the blocks whose place no longer exists. */
async function stripBlocks(tx: Query, userId: string): Promise<void> {
	await tx.unsafe(
		`update pages set blocks = coalesce((
				select jsonb_agg(b order by o)
				from jsonb_array_elements(pages.blocks) with ordinality as e(b, o)
				where exists (select 1 from places p where p.user_id = pages.user_id and p.id::text = e.b ->> 'place')
			), '[]'::jsonb), updated_at = now()
		where user_id = $1
			and exists (
				select 1 from jsonb_array_elements(pages.blocks) as e(b)
				where not exists (select 1 from places p where p.user_id = pages.user_id and p.id::text = e.b ->> 'place')
			)`,
		[userId]
	);
}
