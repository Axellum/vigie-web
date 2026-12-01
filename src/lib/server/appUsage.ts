// How many phones use the Android app each day, without knowing which. Once a UTC day, the app and its widgets each say
// hello (`/account/app/hello`) with the platform, the app's version and the surface, and the site adds one to that day's
// row (migration 017). No secret, no token and no address is kept; the address only counts the hellos in memory
// (AddressLimits), like the sign-ups, and is forgotten with the hour. The person who runs the site reads the counts with
// scripts/usage.mjs.
import type { Query } from './db';
import { AddressLimits } from './signup';

export const PLATFORMS = ['android'] as const;
export const SURFACES = ['app', 'widget'] as const;
export type Platform = (typeof PLATFORMS)[number];
export type Surface = (typeof SURFACES)[number];

export interface Hello {
	platform: Platform;
	version: string;
	surface: Surface;
}

/** A version as the app gives it: "1.0", "1.2.3-rc.1+4". The same pattern as the table's check. */
const VERSION = /^[0-9A-Za-z][0-9A-Za-z.+-]{0,31}$/;
/** The rows a day holds at most: a script that makes up versions fills a day, not the disk. */
export const MAX_ROWS_A_DAY = 50;

/** The hello the app sends, checked; null when it is not one. */
export function parseHello(body: unknown): Hello | null {
	if (!body || typeof body !== 'object') return null;
	const { platform, version, surface } = body as Record<string, unknown>;
	if (typeof platform !== 'string' || !(PLATFORMS as readonly string[]).includes(platform)) return null;
	if (typeof surface !== 'string' || !(SURFACES as readonly string[]).includes(surface)) return null;
	if (typeof version !== 'string' || !VERSION.test(version)) return null;
	return { platform: platform as Platform, version, surface: surface as Surface };
}

/**
 * Adds one to today's count (UTC) for this platform, version and surface. False when the day already holds
 * MAX_ROWS_A_DAY rows and this one would be new: the hello is then dropped.
 */
export async function countHello(q: Query, hello: Hello): Promise<boolean> {
	const rows = await q`
		with today as (select (now() at time zone 'utc')::date as day)
		insert into app_usage (day, platform, version, surface, hellos)
		select today.day, ${hello.platform}, ${hello.version}, ${hello.surface}, 1 from today
		where (select count(*) from app_usage u where u.day = today.day) < ${MAX_ROWS_A_DAY}
			or exists (
				select 1 from app_usage u
				where u.day = today.day and u.platform = ${hello.platform} and u.version = ${hello.version}
					and u.surface = ${hello.surface}
			)
		on conflict (day, platform, version, surface) do update set hellos = app_usage.hellos + 1
		returning hellos`;
	return rows.length > 0;
}

const HOUR_MS = 3_600_000;
/**
 * Hellos from one address: 120 an hour. A phone says at most two a day (the app, the widgets); the share leaves room for
 * the phones behind one operator's address, and stops a script from making the counts up.
 */
export const hellos = new AddressLimits(120, HOUR_MS);
