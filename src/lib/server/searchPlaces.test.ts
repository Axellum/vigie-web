import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: 'http://vigie-api.test',
	VIGIE_PUBLIC_ORIGIN: 'https://site.test'
}));

// The list of the pages offered to search engines is whole or it is an `ApiError`, which the page of a place and the sitemap
// catch: a list cut short, kept for hours, would ask search engines to forget the pages it lacks.
const site = (n: number) => ({
	id: `bathing-${n}-0001`,
	type: 'bathing',
	name: `Beach ${n}`,
	commune: `Town ${n}`,
	lat: 48,
	lon: -2
});

/** The API answers these pages of the catalogue, one after the other, out of `count` sites. */
function catalogue(pages: number[][], count: number) {
	let asked = 0;
	vi.stubGlobal(
		'fetch',
		vi.fn(async () => Response.json({ count, places: (pages[asked++] ?? []).map(site) }))
	);
}

describe('getSearchPlaceIds', () => {
	beforeEach(() => vi.resetModules());
	afterEach(() => vi.unstubAllGlobals());

	it('gives one page per commune from every page of the catalogue', async () => {
		catalogue([[1, 2], [3]], 3);
		const { getSearchPlaceIds } = await import('./vigie');
		expect((await getSearchPlaceIds()).value).toEqual(['bathing-1-0001', 'bathing-2-0001', 'bathing-3-0001']);
	});

	it.each([
		['an empty catalogue', [[]], 0],
		['a catalogue that ends before its count', [[1, 2], []], 3]
	])('is an ApiError for %s', async (_, pages, count) => {
		catalogue(pages, count);
		const { ApiError, getSearchPlaceIds } = await import('./vigie');
		await expect(getSearchPlaceIds()).rejects.toBeInstanceOf(ApiError);
	});
});
