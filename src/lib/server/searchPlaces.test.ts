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
		vi.fn(async (url: string | URL) =>
			new URL(url).pathname === '/v1/sea/communes'
				? Response.json({}, { status: 404 })
				: Response.json({ count, places: (pages[asked++] ?? []).map(site) })
		)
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

describe('getSeaCommunes and getSeaCommune', () => {
	const commune = { id: 'a-40304', code: '40304', name: 'A', department: 'D', lat: 43, lon: -1, bathing: 3 };
	const site = { place: { id: 'bathing-a-0001', type: 'bathing', name: 'A', lat: 43, lon: -1 }, beach: null };
	beforeEach(() => vi.resetModules());
	afterEach(() => vi.unstubAllGlobals());
	const answers = (reply: (path: string) => Response) => {
		const asked = vi.fn(async (url: string | URL) => reply(new URL(url).pathname));
		vi.stubGlobal('fetch', asked);
		return asked;
	};

	it('has no commune with an API that does not know them, and is an error when the API is down', async () => {
		answers(() => Response.json({}, { status: 404 }));
		expect((await (await import('./vigie')).getSeaCommunes()).value).toEqual([]);
		vi.resetModules();
		answers(() => Response.json({}, { status: 503 }));
		const { ApiError, getSeaCommunes } = await import('./vigie');
		await expect(getSeaCommunes()).rejects.toBeInstanceOf(ApiError);
	});

	it('gives one entry to every spelling of the address, and no page under three beaches', async () => {
		const asked = answers(() => Response.json({ commune, bathing: [site], ports: [], attribution: 'x' }));
		const { getSeaCommune } = await import('./vigie');
		expect((await getSeaCommune('a-40304'))?.value.commune.id).toBe('a-40304');
		expect((await getSeaCommune('anything-40304'))?.value.commune.id).toBe('a-40304');
		expect(asked).toHaveBeenCalledTimes(1);
		expect(await getSeaCommune('not-a-commune')).toBeNull();
		expect(asked).toHaveBeenCalledTimes(1);
		vi.resetModules();
		answers(() => Response.json({ commune: { ...commune, bathing: 2 }, bathing: [site], ports: [] }));
		expect(await (await import('./vigie')).getSeaCommune('a-40304')).toBeNull();
	});
});

describe('one page per commune when the two lists are not kept as long', () => {
	beforeEach(() => {
		vi.resetModules();
		vi.useFakeTimers({ now: 1_800_000_000_000 });
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it.each([
		['the API comes to know the communes', false],
		['the API goes back to a version that does not know them', true]
	])('follows the communes within their hour: %s', async (_, first) => {
		let knows = first;
		const commune = { id: 'town-40304', code: '40304', name: 'Town', department: 'D', lat: 48, lon: -2 };
		const site = {
			id: 'bathing-a-0001',
			type: 'bathing',
			name: 'A',
			commune: 'Town',
			lat: 48,
			lon: -2,
			ref: '40304/1'
		};
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) =>
				new URL(url).pathname === '/v1/sea/places'
					? Response.json({ count: 1, places: [site] })
					: knows
						? Response.json({ count: 1, communes: [{ ...commune, bathing: 3 }] })
						: Response.json({}, { status: 404 })
			)
		);
		const { getSeaCommunes, getSearchPlaceIds } = await import('./vigie');
		const pages = async () => [
			(await getSeaCommunes()).value.length,
			(await getSearchPlaceIds()).value.length
		];
		expect(await pages()).toEqual(first ? [1, 0] : [0, 1]);
		knows = !first;
		for (const hours of [1.1, 2.5, 5]) {
			vi.setSystemTime(1_800_000_000_000 + hours * 3_600_000);
			// The first reading past the hour is served from the copy, and read again behind it.
			await pages();
			await vi.advanceTimersByTimeAsync(10);
			expect(await pages(), `${hours} h`).toEqual(first ? [0, 1] : [1, 0]);
		}
	});
});
