// The devices of the Android app that follow their own places without an account: the bells of the app. The app
// registers once with its Firebase Cloud Messaging token and gets a secret back, of which the server keeps only the
// SHA-256; every later change (its places, a new token, its language) comes with that secret. Its places are zones of
// the device: circles matched and told like the zones of an account (notify.ts), under the same rules (compared once
// without notifying, told once per level, quiet hours when asked). One difference: the place that follows the phone
// (« Ici »), when the app says it moved (`moved`), is told what is already in force where it now is, less what the
// device was told already; it would otherwise pass in silence, the person having just come there.
//
// What the server keeps is the least that works: the token (to send), each place's name, its point to about 1 km
// (two decimals), its radius and its lowest level, and 30 days of what the places matched. No account, no address.
// A place may also be sent with no official warning (`minLevel: 'NONE'`, a bell on « jamais »): a zone with no kind of
// alert, which matches nothing in notify.ts, kept only for its alerts on criteria (the rain soon, rainAlerts.ts).
// A device the app has not shown for 60 days is forgotten with its places (cleanUp).
import { randomUUID } from 'node:crypto';
import { type Lang, asLang } from '#lib/i18n.js';
import { cleanName } from '#lib/names.js';
import type { Level } from '#lib/types.js';
import { ALERT_KINDS, MAX_ZONES, MIN_LEVELS, roundKeptDeg, ZONE_RADII_KM } from '#lib/zones.js';
import { digest, newSecret } from './accounts';
import type { Query, Sql } from './db';
import { fcmEnabled, isFcmToken, sendFcmDetailed, type DeliveryResult } from './fcm';
import { NetworkCounts } from './networkCounts';
import type { PushMessage } from './push';
import { AddressLimits } from './signup';

/** The devices the server holds at most, unless VIGIE_MAX_APP_DEVICES says otherwise. */
export const DEFAULT_MAX_APP_DEVICES = 5000;
/** The radius of a place when the app gives none: the place and its surroundings. */
export const DEFAULT_RADIUS_KM = 10;
/** The kinds of alert a place follows: those of a new zone of an account (savedPlaces.ts), without the solar
 *  storms, which are seen from a whole half of the Earth. */
export const PLACE_KINDS = ALERT_KINDS.filter((k) => k !== 'SOLAR_STORM');

const HOUR_MS = 3_600_000;
/** New devices: 30 an hour for an address (a family or a mobile network shares one). */
export const registrations = new AddressLimits(30, HOUR_MS);

/** New devices in 24 hours for a network address, and once half the places of the server are taken. */
export const NEW_DEVICES_PER_DAY = 60;
export const NEW_DEVICES_PER_DAY_HALF_FULL = 20;

/** The new devices of the last 24 hours of each network address (`NetworkCounts`), in memory only. */
export class NewDeviceShare {
	private readonly networks: NetworkCounts;

	constructor(now: () => number = Date.now) {
		this.networks = new NetworkCounts(24 * HOUR_MS, now);
	}

	/** Counts one new device of `address` on a server that holds `held` of its `max`; false: its share is used up. */
	take(address: string, held: number, max: number): boolean {
		const part = held >= max / 2 ? NEW_DEVICES_PER_DAY_HALF_FULL : NEW_DEVICES_PER_DAY;
		if (!this.networks.under(address, part)) return false;
		this.networks.take(address);
		return true;
	}

	/** Gives one back to `address`: the device was not kept, or it has just been removed, which frees a place. */
	undo(address: string): void {
		this.networks.undo(address);
	}
}
export const newDevices = new NewDeviceShare();
/** Test notifications: 10 an hour for a device. */
export const tests = new AddressLimits(10, HOUR_MS);

export class AppDeviceError extends Error {
	constructor(public code: 'body' | 'token' | 'places' | 'full' | 'address') {
		super(code);
	}
}

/** A place as the app sends it, checked. `NONE`: no official warning, only its alerts on criteria. */
export interface AppPlace {
	name: string;
	lat: number;
	lon: number;
	radiusKm: number;
	minLevel: Level | 'NONE';
	/** The place follows the phone and went to another point since the server last took it. */
	moved?: true;
}

/** What the app sends when it registers or changes something. */
export interface AppDeviceInput {
	token: string;
	lang: Lang;
	timeZone: string | null;
	quietHours: boolean;
	places: AppPlace[];
}

const round2 = (v: number) => Math.round(v * 100) / 100 + 0;

function coordinate(value: unknown, limit: number): number | null {
	return typeof value === 'number' && Number.isFinite(value) && Math.abs(value) <= limit
		? round2(value)
		: null;
}

export function validTimeZone(zone: unknown): zone is string {
	if (typeof zone !== 'string' || zone.length === 0 || zone.length > 64) return false;
	try {
		new Intl.DateTimeFormat('en', { timeZone: zone });
		return true;
	} catch {
		return false;
	}
}

function parsePlace(value: unknown): AppPlace | null {
	const o = value && typeof value === 'object' ? (value as Record<string, unknown>) : null;
	if (!o) return null;
	const name = cleanName(o.name);
	const lat = coordinate(o.lat, 85);
	const lon = coordinate(o.lon, 180);
	const radiusKm = o.radiusKm === undefined ? DEFAULT_RADIUS_KM : o.radiusKm;
	const minLevel = o.minLevel === undefined ? 'YELLOW' : o.minLevel;
	if (!name || lat == null || lon == null) return null;
	if (typeof radiusKm !== 'number' || !ZONE_RADII_KM.includes(radiusKm)) return null;
	if (typeof minLevel !== 'string' || !(minLevel === 'NONE' || (MIN_LEVELS as string[]).includes(minLevel)))
		return null;
	const place: AppPlace = { name, lat, lon, radiusKm, minLevel: minLevel as Level | 'NONE' };
	if (o.moved === true && minLevel !== 'NONE') place.moved = true;
	return place;
}

/** The app's JSON, checked: the first problem otherwise. Two places at the same point stay two: « Ici » at a home keeps its
 *  own bell, and what it was told goes with it when it leaves. */
export function parseAppDevice(body: unknown): AppDeviceInput | AppDeviceError {
	const o = body && typeof body === 'object' ? (body as Record<string, unknown>) : null;
	if (!o) return new AppDeviceError('body');
	if (!isFcmToken(o.token)) return new AppDeviceError('token');
	const list = o.places ?? [];
	if (!Array.isArray(list) || list.length > MAX_ZONES) return new AppDeviceError('places');
	const places: AppPlace[] = [];
	for (const item of list) {
		const place = parsePlace(item);
		if (!place) return new AppDeviceError('places');
		places.push(place);
	}
	return {
		token: o.token,
		lang: asLang(typeof o.lang === 'string' ? o.lang : null) ?? 'fr',
		timeZone: validTimeZone(o.timeZone) ? o.timeZone : null,
		quietHours: o.quietHours === true,
		places
	};
}

/** The secret of an `Authorization: Bearer …` header, or null. */
export function bearer(header: string | null): string | null {
	const m = /^Bearer ([A-Za-z0-9_-]{43})$/.exec(header ?? '');
	return m ? m[1] : null;
}

/** The device of a secret, marked as seen; null when the server does not know it (the app registers again). */
export async function deviceBySecret(sql: Query, secret: string): Promise<{ id: string; lang: Lang } | null> {
	const [row] = await sql<{ id: string; lang: Lang }[]>`
		update app_devices set seen_at = now() where secret_hash = ${digest(secret)} returning id, lang`;
	return row ?? null;
}

/** The level a zone of a device keeps, and its kinds: none for a place without official warning. */
const levelOf = (p: AppPlace): Level => (p.minLevel === 'NONE' ? 'YELLOW' : p.minLevel);
const kindsOf = (p: AppPlace): string[] => (p.minLevel === 'NONE' ? [] : PLACE_KINDS);

/**
 * What is still in force of what a device's zones were told goes to its new zone `zoneId`, with the run that saw it last:
 * the same warning at the next point (often the same département) is not told again. What has ended stays behind, and
 * goes with its zone; so does what the zones `silent` only had in silence when their bell was set: the phone was never
 * told it.
 */
async function carryHistory(tx: Query, deviceId: string, zoneId: string, silent: string[]): Promise<void> {
	await tx`
		insert into zone_alerts (
			user_id, device_id, zone_id, alert_key, kind, level, title, url, matched_at, outcome, thread, seen_at,
			ends_at
		)
		select distinct on (a.alert_key, a.level)
			null::uuid, a.device_id, ${zoneId}::uuid, a.alert_key, a.kind, a.level, a.title, a.url, a.matched_at, a.outcome,
			a.thread, a.seen_at, a.ends_at
		from zone_alerts a join zones z on z.id = a.zone_id
		where a.device_id = ${deviceId} and a.zone_id <> ${zoneId} and a.outcome <> 'failed'
			and (z.checked_at is null or a.seen_at >= z.checked_at)
			and not (a.outcome = 'baseline' and a.zone_id = any(${silent}::uuid[]))
		order by a.alert_key, a.level, a.seen_at desc nulls last, a.id`;
	await tx`
		update zones set checked_at = (
			select max(o.checked_at) from zones o
			where o.device_id = ${deviceId} and o.id <> ${zoneId} and o.id <> all(${silent}::uuid[])
		) where id = ${zoneId}`;
}

/** Makes the device's zones be its places: a place kept as it was keeps its zone (its baseline and history),
 *  one that moved, changed radius or level is a new zone (compared again without notifying), one that went goes.
 *  The place that follows the phone, moved, is a new zone too, but with its baseline done and what the device was told
 *  (carryHistory): what is in force at its new point is told once. Not when no place with a bell was compared yet (a
 *  phone registered again, a bell set just now): it moved from nowhere the server knows. */
async function syncPlaces(tx: Query, deviceId: string, sent: AppPlace[]): Promise<void> {
	// Kept to about 1 km, as the zones of an account (roundKeptDeg): the same place sent again is the same zone.
	const places = sent.map((p) => ({ ...p, lat: roundKeptDeg(p.lat), lon: roundKeptDeg(p.lon) }));
	// A run of the matcher (notify.ts) that is telling the device something ends first: carryHistory reads what it told.
	await tx`select 1 from app_devices where id = ${deviceId} for update`;
	const zones = await tx<
		{
			id: string;
			name: string;
			lat: number;
			lon: number;
			radius_km: number;
			min_level: Level;
			kinds: string[];
			baseline_done: boolean;
		}[]
	>`
		select id, name, lat, lon, radius_km, min_level, kinds, baseline_done from zones
		where device_id = ${deviceId} order by created_at, id`;
	const same = (z: (typeof zones)[number], p: AppPlace) =>
		z.lat === p.lat &&
		z.lon === p.lon &&
		z.radius_km === p.radiusKm &&
		z.min_level === levelOf(p) &&
		(z.kinds.length === 0) === (p.minLevel === 'NONE');
	// Each place finds its own zone. Of two at one point, the place that stayed goes before the one that has just come, and
	// a zone goes to its name first.
	const own = new Map<AppPlace, (typeof zones)[number]>();
	const staying: (typeof zones)[number][] = [];
	const claim = (p: AppPlace, named: boolean) => {
		const zone = zones.find((z) => !staying.includes(z) && same(z, p) && (!named || z.name === p.name));
		if (own.has(p) || !zone) return;
		own.set(p, zone);
		staying.push(zone);
	};
	for (const moved of [false, true])
		for (const named of [true, false])
			for (const p of places) if ((p.moved === true) === moved) claim(p, named);
	const bells = zones.filter((z) => z.kinds.length > 0);
	const left = bells.filter((z) => !staying.includes(z));
	// The place that moved is one of those that left; none did when it shared the zone of another place at its point (a
	// phone whose zones date from when two places at one point were one), with what it had in silence.
	const follows = (left.length ? left : bells).some((z) => z.baseline_done);
	const now: { id: string; name: string; lat: number; lon: number }[] = [];
	for (const p of places) {
		const zone = own.get(p);
		if (zone) {
			now.push({ ...zone, name: p.name });
			await tx`update zones set name = ${p.name} where id = ${zone.id}`;
			continue;
		}
		// The zones of one call keep the order of its places (`clock_timestamp`, not the one time of the transaction).
		const id = randomUUID();
		now.push({ id, name: p.name, lat: p.lat, lon: p.lon });
		await tx.unsafe(
			`insert into zones (id, device_id, name, kind, min_level, kinds, lat, lon, radius_km, baseline_done, created_at, geom)
			values ($1, $2, $3, 'circle', $4, $5, $6::float8, $7::float8, $8::int, $9, clock_timestamp(),
				ST_Buffer(ST_SetSRID(ST_MakePoint($7::float8, $6::float8), 4326)::geography, $8::int * 1000.0)::geography(Polygon, 4326))`,
			[id, deviceId, p.name, levelOf(p), kindsOf(p), p.lat, p.lon, p.radiusKm, follows && p.moved === true]
		);
		if (follows && p.moved) await carryHistory(tx, deviceId, id, left.length ? staying.map((z) => z.id) : []);
	}
	const gone = zones.filter((z) => !staying.includes(z));
	// A place whose bell changed (its radius or level) is a new zone at the same point: its alerts on criteria (rainAlerts.ts),
	// which watch the point, follow it with what they were told. So do those on the zone of « Ici » at the point of a place
	// that stays.
	for (const z of gone) {
		const there = now.filter((m) => m.lat === z.lat && m.lon === z.lon);
		const next = there.find((m) => m.name === z.name) ?? there[0];
		if (next)
			await tx`
				update alert_rules r set zone_id = ${next.id} where r.zone_id = ${z.id}
				and not exists (select 1 from alert_rules o where o.zone_id = ${next.id} and o.kind = r.kind)`;
	}
	if (gone.length) await tx`delete from zones where id in ${tx(gone.map((z) => z.id))}`;
}

/**
 * A new device and its places; its secret, shown once. The same token registered again (the app lost its secret)
 * replaces the device it was. Throws AppDeviceError('full') when the server holds `max` devices already, and
 * AppDeviceError('address') when `admit`, asked for a device that replaces none with those held, says no.
 */
export async function registerAppDevice(
	sql: Sql,
	input: AppDeviceInput,
	max: number,
	admit: (held: number) => boolean = () => true
): Promise<string> {
	const secret = newSecret();
	await sql.begin(async (tx) => {
		await tx.unsafe('select pg_advisory_xact_lock(20261123)');
		const replaced = await tx`delete from app_devices where fcm_token = ${input.token} returning id`;
		const [{ n }] = await tx<{ n: number }[]>`select count(*)::int as n from app_devices`;
		if (n >= max) throw new AppDeviceError('full');
		if (!replaced.length && !admit(n)) throw new AppDeviceError('address');
		const id = randomUUID();
		await tx`
			insert into app_devices (id, secret_hash, fcm_token, lang, time_zone, quiet_hours)
			values (${id}, ${digest(secret)}, ${input.token}, ${input.lang}, ${input.timeZone}, ${input.quietHours})`;
		await syncPlaces(tx, id, input.places);
	});
	return secret;
}

/** Changes a device: its token, settings and places. False when the secret is unknown. */
export async function updateAppDevice(sql: Sql, secret: string, input: AppDeviceInput): Promise<boolean> {
	return sql.begin(async (tx) => {
		const device = await deviceBySecret(tx, secret);
		if (!device) return false;
		// A token the app no longer has may sit on another row (an older registration): the latest wins.
		await tx`delete from app_devices where fcm_token = ${input.token} and id <> ${device.id}`;
		await tx`
			update app_devices set fcm_token = ${input.token}, lang = ${input.lang}, time_zone = ${input.timeZone},
				quiet_hours = ${input.quietHours}
			where id = ${device.id}`;
		await syncPlaces(tx, device.id, input.places);
		return true;
	});
}

/** Forgets a device, its places and what they were told. False when the secret is unknown. */
export async function removeAppDevice(sql: Sql, secret: string): Promise<boolean> {
	const removed = await sql`delete from app_devices where secret_hash = ${digest(secret)} returning id`;
	return removed.length > 0;
}

/** The device's places as the server keeps them, for the app to check and for the tests. */
export async function listAppPlaces(sql: Query, deviceId: string): Promise<AppPlace[]> {
	const rows = await sql<
		{ name: string; lat: number; lon: number; radius_km: number; min_level: Level; kinds: string[] }[]
	>`select name, lat, lon, radius_km, min_level, kinds from zones where device_id = ${deviceId} order by name`;
	return rows.map((r) => ({
		name: r.name,
		lat: r.lat,
		lon: r.lon,
		radiusKm: r.radius_km,
		minLevel: r.kinds.length ? r.min_level : 'NONE'
	}));
}

/**
 * Delivers one notification to an app device outside any PostgreSQL transaction.
 * Only permanent token errors (`disposition === 'gone'`) remove the device; transient and payload errors keep it.
 */
export async function deliverToAppDevice(
	sql: Sql,
	deviceId: string,
	message: PushMessage
): Promise<DeliveryResult | null> {
	if (!fcmEnabled()) return null;
	const [row] = await sql<{ fcm_token: string }[]>`select fcm_token from app_devices where id = ${deviceId}`;
	if (!row) return null;
	const result = await sendFcmDetailed(row.fcm_token, message);
	if (result.disposition === 'sent') {
		// The push has left: a database lost now does not hide it from the caller, which would send it again.
		await sql`update app_devices set last_sent_at = now(), failures = 0 where id = ${deviceId}`.catch(
			(e: Error) => console.error(`push: a device of the app was reached, not noted (${e.message})`)
		);
	} else if (result.disposition === 'gone') {
		await sql`delete from app_devices where id = ${deviceId}`;
		console.error(`push: a device of the app was removed (${result.status})`);
	} else {
		console.error(`push: a device of the app failed (${result.status})`);
	}
	return result;
}

/**
 * One notification to a device; null when FCM is off. A token FCM no longer knows is forgotten with its
 * places; transient errors (429, 5xx, timeouts, server auth) and payload errors never blame or delete it.
 */
export async function sendToDevice(
	sql: Query,
	deviceId: string,
	message: PushMessage
): Promise<{ sent: number; failed: number } | null> {
	if (!fcmEnabled()) return null;
	const [row] = await sql<{ fcm_token: string }[]>`select fcm_token from app_devices where id = ${deviceId}`;
	if (!row) return { sent: 0, failed: 0 };
	const result = await sendFcmDetailed(row.fcm_token, message);
	if (result.disposition === 'sent') {
		await sql`update app_devices set last_sent_at = now(), failures = 0 where id = ${deviceId}`;
		return { sent: 1, failed: 0 };
	}
	if (result.disposition === 'gone') await sql`delete from app_devices where id = ${deviceId}`;
	console.error(`push: a device of the app failed (${result.status})`);
	return { sent: 0, failed: 1 };
}
