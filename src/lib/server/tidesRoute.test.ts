import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({ VIGIE_API_URL: 'http://vigie-api.test' }));

// The route is real, and so is the reading of the API; the list of the spots, the place and the tide are replaced.
const SPOT = { id: 'spot-a', name: 'A', lat: 48.62, lon: -2.03, facing: 300 };
let tides: string[];

describe('/data/tides.json', () => {
	beforeEach(() => {
		vi.resetModules();
		tides = [];
		vi.doMock('./vigie', async (original) => ({
			...(await original<typeof import('./vigie')>()),
			getSurfSpots: async () => ({ value: { spots: [SPOT] }, stale: false }),
			getSeaPlace: async (id: string) =>
				id === 'bathing-a' ? { value: { place: { id, lat: 48.64, lon: -2.01 } }, stale: false } : null
		}));
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				tides.push(`${url.pathname} ${url.searchParams.get('lat')} ${url.searchParams.get('lon')}`);
				return new Response('{}', { status: 404, headers: { 'content-type': 'application/json' } });
			})
		);
	});
	afterEach(() => {
		vi.doUnmock('./vigie');
		vi.unstubAllGlobals();
	});

	async function get(query: string) {
		const { GET } = await import('../../routes/data/tides.json/+server');
		return GET({ url: new URL(`https://site.test/data/tides.json${query}`) } as Parameters<typeof GET>[0]);
	}

	/** The tides asked but that of Brest, read for the coefficients. */
	const ofPlaces = () => tides.filter((t) => t !== '/v1/tides 48.4 -4.5');

	it('asks for a spot and a place of the catalogue where they are', async () => {
		await get('?spot=spot-a');
		await get('?place=bathing-a');
		expect(ofPlaces()).toEqual(['/v1/tides 48.62 -2.03', '/v1/tides 48.64 -2.01']);
	});

	it('reads the coefficients at Brest from eighteen hours before the hour it is, for the tide that falls', async () => {
		vi.useFakeTimers({ now: Date.UTC(2026, 11, 28, 17, 40) });
		try {
			let asked: URL | null = null;
			vi.stubGlobal(
				'fetch',
				vi.fn(async (input: string | URL) => {
					asked = new URL(String(input));
					return Response.json({
						heights: [
							{ time_utc: 1, height_m: 0 },
							{ time_utc: 2, height_m: 1 }
						],
						coefficients_estimated: [{ brest_high_water_utc: 1798440900, value: 94 }]
					});
				})
			);
			const { GET } = await import('../../routes/data/tide-coefficients.json/+server');
			const answer = await GET({} as Parameters<typeof GET>[0]);
			expect(await answer.json()).toEqual({ coefficients: [{ t: 1798440900, value: 94 }], stale: false });
			expect(Object.fromEntries(asked!.searchParams)).toEqual({
				lat: '48.4',
				lon: '-4.5',
				start: '2026-12-27T23:00:00Z',
				days: '2.75',
				interval_minutes: '60'
			});
		} finally {
			vi.useRealTimers();
		}
	});

	it('gives the tide of a place the coefficients read at Brest from before now, beside its own', async () => {
		const heights = [
			{ time_utc: 1, height_m: 0 },
			{ time_utc: 2, height_m: 1 }
		];
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const ofBrest = new URL(String(input)).searchParams.get('lat') === '48.4';
				return Response.json({
					heights,
					coefficients_estimated: [
						ofBrest
							? { brest_high_water_utc: 1798440900, value: 94 }
							: { brest_high_water_utc: 1798485780, value: 84 }
					]
				});
			})
		);
		const values = async (query: string) =>
			(await (await get(query)).json()).coefficients.map((c: { value: number }) => c.value).sort();
		expect(await values('?spot=spot-a')).toEqual([84, 94]);
		// Nothing read at Brest for a place where the French coefficient means nothing.
		expect(await values('?lat=43.6&lon=7.1')).toEqual([84]);
	});

	it('rounds a position given, whoever gives it', async () => {
		await get('?lat=48.62&lon=-2.03');
		expect(ofPlaces()).toEqual(['/v1/tides 48.6 -2.05']);
	});

	// Every file of the site but its tests, by its path without the dots.
	const sources = Object.entries(
		import.meta.glob(['../../**/*.ts', '../../**/*.svelte', '!../../**/*.test.ts'], {
			query: '?raw',
			import: 'default',
			eager: true
		}) as Record<string, string>
	).map(([file, text]) => ({ file: file.replace(/^(\.{1,2}\/)+/, ''), text }));

	it('is the only one to read the hours of a tide at a rounded position: a page asks for a place it lists where it is', () => {
		const rounded = sources.filter(({ text }) => /\bgetTides\b/.test(text)).map(({ file }) => file);
		expect(rounded.sort()).toEqual([
			'routes/data/tides.json/+server.ts',
			// The shared screen, at the place of a visitor.
			'tvShared.ts',
			// Where it is written.
			'vigie.ts'
		]);
	});

	it('is asked by its name for a spot or a place that is listed, never by its position', () => {
		const given = sources.flatMap(({ file, text }) =>
			[...text.matchAll(/<TideSection\b[^>]*?\bat=\{(.+?)\}\s/g)].map((m) => `${file}: ${m[1]}`)
		);
		expect(given.sort()).toEqual([
			// The two places a visitor chooses: the zone, and the point touched on the map.
			'components/ZoneTide.svelte: point',
			'routes/+page.svelte: { lat: selection.lat, lon: selection.lon }',
			'routes/sea/places/[id]/+page.svelte: { place: place.id }',
			'sea/SpotBubble.svelte: tideAt'
		]);
		const bubble = sources.find(({ file }) => file === 'sea/SpotBubble.svelte');
		expect(bubble?.text).toContain('const tideAt = $derived({ spot: spot.id });');
	});

	it('asks nothing for a spot or a place it does not know, nor without either', async () => {
		await expect(get('?spot=nope')).rejects.toMatchObject({ status: 404 });
		await expect(get('?place=nope')).rejects.toMatchObject({ status: 404 });
		await expect(get('')).rejects.toMatchObject({ status: 400 });
		expect(tides).toEqual([]);
	});
});
