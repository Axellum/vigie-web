import { error, json } from '@sveltejs/kit';
import { SESSION_COOKIE, sessionUser } from '#lib/server/accounts.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import {
	ApiError,
	BudgetError,
	cacheHeaders,
	FINE_POINT_HEADERS,
	getPoint,
	getPointFine,
	TTL_S
} from '#lib/server/vigie.js';
import type { RequestHandler } from './$types';

/**
 * Weather at a point. The page sends the position already rounded to the weather grid (about 5 km); for a place the visitor
 * keeps (`fine=1`), to the grid of the rain of the hour (about 1 km), kept a shorter time (`getPointFine`). `scene=1`: for the
 * drawing of a beach and the page of a spot whose sea has no wind, whose readings have a share of the day of their own.
 */
export const GET: RequestHandler = async ({ url, cookies, getClientAddress }) => {
	const read = (name: string) => {
		const raw = url.searchParams.get(name);
		return raw === null || raw.trim() === '' ? NaN : Number(raw);
	};
	const lat = read('lat'),
		lon = read('lon');
	if (!(lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180)) error(400, 'lat and lon are required');
	const marine = url.searchParams.get('marine') === '1';
	const fine = url.searchParams.get('fine') === '1';
	const rawEle = url.searchParams.get('elevation');
	let elevation: number | undefined;
	if (rawEle !== null) {
		const parsed = rawEle.trim() === '' ? NaN : Number(rawEle);
		if (!Number.isFinite(parsed) || parsed < 0 || parsed > 4800) {
			error(400, 'elevation must be between 0 and 4800');
		}
		elevation = parsed;
	}
	let accountId: string | undefined;
	if (accountsEnabled() && cookies.get(SESSION_COOKIE)) {
		try {
			const user = await sessionUser(await db(), cookies, url.protocol === 'https:');
			accountId = user?.id;
		} catch {
			// A temporary database failure falls back to the public budget rather than failing weather lookups.
		}
	}
	try {
		if (fine) {
			if (elevation !== undefined) error(400, 'fine and elevation do not go together');
			// `x-vigie-fine: 0`: the kept places' share of the day is used up (or what is left of it is for others), this is the 5 km cell's answer.
			// `x-vigie-fine-forecast: 1`: the API gave the forecast at the node too (`forecast_grid=0.01`), not only its rain.
			const {
				value,
				stale,
				fine: read,
				fineForecast
			} = await getPointFine(lat, lon, marine, accountId, getClientAddress());
			return json(
				{ ...value, stale },
				{
					headers: {
						...FINE_POINT_HEADERS,
						'x-vigie-fine': read ? '1' : '0',
						'x-vigie-fine-forecast': fineForecast ? '1' : '0'
					}
				}
			);
		}
		const { value, stale, refused } = await getPoint(
			lat,
			lon,
			marine,
			accountId,
			elevation,
			getClientAddress(),
			url.searchParams.get('scene') === '1'
		);
		return json({ ...value, stale }, { headers: cacheHeaders(TTL_S.point, stale, refused) });
	} catch (e) {
		if (e instanceof BudgetError) {
			return json(
				{ reason: 'budget' },
				{ status: 503, headers: { 'cache-control': 'no-store', 'retry-after': '3600' } }
			);
		}
		if (e instanceof ApiError) error(502, e.message);
		throw e;
	}
};
