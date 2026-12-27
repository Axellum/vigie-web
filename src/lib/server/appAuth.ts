// Android app account API helpers: bearer session lookup, account & subscription snapshot, and rate limits.
import { error } from '@sveltejs/kit';
import { asLang, type Lang } from '#lib/i18n.js';
import { appSessionUser, type User } from './accounts';
import { bearer } from './appDevices';
import { accountsEnabled, db, type Sql } from './db';
import { AddressLimits } from './signup';
import { effectivePlacesLimit, listPlaces, type SavedPlace } from './savedPlaces';
import { planLimitsEnforced } from './subscriptionEnv';
import { entitlement, type LimitName } from './subscriptions';
import { listZones } from './zones';

export const APP_NO_STORE = {
	'cache-control': 'private, no-store',
	'x-robots-tag': 'noindex, nofollow'
};

/** Sign-in attempts from the app (Google or passkey): 30 an hour per network address. */
export const appAuthTries = new AddressLimits(30, 3_600_000);
/** Test notifications asked for by an account, from the app or its page: 10 an hour per account. */
export const appTestTries = new AddressLimits(10, 3_600_000);

export function appLang(raw: unknown, fallback: Lang = 'fr'): Lang {
	return asLang(typeof raw === 'string' ? raw : null) ?? fallback;
}

export async function requireAppSession(request: Request): Promise<{ sql: Sql; user: User; token: string }> {
	if (!accountsEnabled()) error(404, 'Accounts are not open on this server');
	const token = bearer(request.headers.get('authorization'));
	if (!token) error(401, 'A session token is expected');
	const sql = await db();
	const user = await appSessionUser(sql, token);
	if (!user) error(401, 'Unknown or expired session');
	return { sql, user, token };
}

export interface AppPlaceItem {
	id: string;
	name: string;
	kind: 'place' | 'home';
	lat: number;
	lon: number;
	radiusKm: number;
	profile: string | null;
}

export function appPlaceOf(p: SavedPlace): AppPlaceItem {
	return {
		id: p.id,
		name: p.name,
		kind: p.kind,
		lat: p.lat,
		lon: p.lon,
		radiusKm: p.radiusKm,
		profile: p.profile
	};
}

export interface AppAccountSnapshot {
	name: string;
	email: string | null;
	quietHours: boolean;
	zones: { name: string; minLevel: string }[];
	places: AppPlaceItem[];
	maxPlaces: number;
	subscription: {
		plan: string;
		enforced: boolean;
		status: string | null;
		source: string | null;
		until: number | null;
		daysLeft: number | null;
		autoRenew: boolean;
		cancelAtPeriodEnd: boolean;
		limits: Partial<Record<LimitName, number>>;
		modules: string[];
	};
	passkeysCount: number;
}

/** Everything the Android app shows for a signed-in account (cached locally for offline display). */
export async function appAccountSnapshot(sql: Sql, userId: string): Promise<AppAccountSnapshot> {
	const [[row], zones, places, ent, [pk]] = await Promise.all([
		sql<{ name: string; email: string | null; quiet_hours: boolean }[]>`
			select name, email, quiet_hours from users where id = ${userId}`,
		listZones(sql, userId),
		listPlaces(sql, userId),
		entitlement(sql, userId, planLimitsEnforced()),
		sql<{ count: string }[]>`select count(*)::text as count from passkeys where user_id = ${userId}`
	]);
	if (!row) error(401, 'Unknown account');
	return {
		name: row.name,
		email: row.email,
		quietHours: row.quiet_hours,
		zones: zones.map((z) => ({ name: z.name, minLevel: z.minLevel })),
		places: places.map(appPlaceOf),
		maxPlaces: effectivePlacesLimit(ent),
		subscription: {
			plan: ent.plan,
			enforced: ent.enforced,
			status: ent.subscription?.status ?? null,
			source: ent.subscription?.source ?? null,
			until: ent.until ? Math.floor(ent.until.getTime() / 1000) : null,
			daysLeft: ent.daysLeft,
			autoRenew: ent.subscription?.autoRenew ?? false,
			cancelAtPeriodEnd: ent.subscription?.cancelAtPeriodEnd ?? false,
			limits: ent.limits,
			modules: ent.modules
		},
		passkeysCount: Number(pk?.count ?? 0)
	};
}
