import { error, json } from '@sveltejs/kit';
import { BOXES } from '#lib/geo.js';
import { ApiError, cacheHeaders, getWarnings, servedCodes, TTL_S } from '#lib/server/vigie.js';
import type { WarningsData } from '#lib/types.js';
import type { RequestHandler } from './$types';

/** One country's warnings as the page reads them, and whether the site served them from an old copy. */
type Country = WarningsData & { stale: boolean };
type Read = { cc: string; value: Country | null; failed: boolean };

/** What a browser or a proxy may keep an answer in which a country could not be read, or was served from an old copy. */
const SHORT_CACHE = 'public, max-age=5, s-maxage=5';

/**
 * The warnings of several countries at once (`cc=AD,BE,CH`, or `cc` repeated): what `/data/warnings/<cc>.json` gives for
 * each, in one answer, for the map that reads every country in view. The codes are checked, sorted and read once each; the
 * page sends them sorted (`warningsUrl`), so that the same countries are one address for the service worker and the proxy. A country is read as on
 * its own page: one the upstream cannot give is named in `failed` and is `null`, and the others are given all the same; one
 * with no source is `null` and not in `failed`. An answer with a country missing or served from an old copy is kept a few
 * seconds only.
 */
export const GET: RequestHandler = async ({ url }) => {
	const asked = url.searchParams
		.getAll('cc')
		.flatMap((value) => value.split(','))
		.map((code) => code.trim().toUpperCase());
	if (asked.length === 0 || asked.some((code) => !/^[A-Z]{2}$/.test(code)))
		error(400, 'cc=AD,BE (two letters each)');
	// No more than the countries the API serves: the page asks for fewer, and never twice for one.
	const served = await servedCodes();
	const ceiling = served.length || Object.keys(BOXES).length;
	if (asked.length > ceiling) error(400, `at most ${ceiling} countries`);
	const codes = [...new Set(asked)].sort();

	const read = await Promise.all(
		codes.map(
			async (
				cc
			): Promise<{ cc: string; value: (WarningsData & { stale: boolean }) | null; failed: boolean }> => {
				try {
					const result = await getWarnings(cc);
					return { cc, value: result ? { ...result.value.data, stale: result.stale } : null, failed: false };
				} catch (e) {
					if (e instanceof ApiError) return { cc, value: null, failed: true };
					throw e;
				}
			}
		)
	);

	const countries: Record<string, Country | null> = {};
	for (const { cc, value } of read) countries[cc] = value;
	const failed = read.filter((r) => r.failed).map((r) => r.cc);
	const whole = failed.length === 0 && !read.some((r) => r.value?.stale);
	return json(
		{ countries, failed },
		{ headers: whole ? cacheHeaders(TTL_S.warnings) : { 'cache-control': SHORT_CACHE } }
	);
};
