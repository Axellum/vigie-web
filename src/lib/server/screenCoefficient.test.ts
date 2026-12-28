import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BREST, PLACES } from '#lib/tideCoefficients.fixture.js';

vi.mock('$app/env/private', async (original) => ({
	...(await original<object>()),
	VIGIE_API_URL: 'http://vigie-api.test'
}));
vi.mock('$app/env', async (original) => ({ ...(await original<object>()), version: 'test' }));

const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', name), 'utf-8'));

// The screens and the widget are real, and so is the reading of the API: its answers are made here, cut as it cuts them, the
// coefficients of the window asked alone. The spot of the recorded answers is moved to each place.
let answers: { coefficients: boolean };
let asked: string[];

function api(place: (typeof PLACES)[string]) {
	const moved = (name: string) => {
		const body = fixture(name);
		return { ...body, spot: { ...body.spot, lat: place.lat, lon: place.lon } };
	};
	return vi.fn(async (input: string | URL) => {
		const url = new URL(String(input));
		asked.push(url.pathname + url.search);
		if (url.pathname.startsWith('/v1/activities/'))
			return Response.json(moved('tv-activities-hossegor.json'));
		if (url.pathname.startsWith('/v1/surf/spots/')) return Response.json(moved('tv-surf-hossegor.json'));
		if (url.pathname === '/v1/tides') {
			const start = url.searchParams.has('start')
				? Date.parse(url.searchParams.get('start')!) / 1000
				: Math.floor(Date.now() / 3_600_000) * 3600;
			if (url.searchParams.has('start') && !answers.coefficients)
				return new Response('{}', { status: 503, headers: { 'content-type': 'application/json' } });
			const end = start + Number(url.searchParams.get('days')) * 86_400;
			const inside = (t: number) => t >= start && t <= end;
			return Response.json({
				heights: Array.from({ length: 49 }, (_, i) => ({ time_utc: start + i * 3600, height_m: 0 })),
				extremes: place.turns
					.filter((e) => inside(e.t))
					.map((e) => ({ time_utc: e.t, kind: e.kind, height_m: e.h, range_m: e.range })),
				coefficients_estimated: BREST.filter((c) => inside(c.t)).map((c) => ({
					brest_high_water_utc: c.t,
					value: c.value
				}))
			});
		}
		return new Response('{}', { status: 503, headers: { 'content-type': 'application/json' } });
	});
}

/** The coefficient of the three screens at `now`: the television of a spot, its widget, the screen of a shared page. */
async function said(name: string, now: number) {
	vi.resetModules();
	vi.setSystemTime(now * 1000);
	asked = [];
	const place = PLACES[name];
	vi.stubGlobal('fetch', api(place));
	const { load } = await import('../../routes/tv/+page.server');
	const tv = (await load({
		url: new URL('https://site.test/tv?spot=spot-a'),
		locals: { lang: 'fr' },
		setHeaders: () => {}
	} as unknown as Parameters<typeof load>[0])) as { screen: { tide: { coefficient: number | null } } };
	const { widgetSpot } = await import('./widgetSpot');
	const widget = await widgetSpot('spot-a', 'fr');
	const { readBlocks } = await import('./tvShared');
	const { tideView } = await import('../tv/model');
	const at = { name, lat: place.lat, lon: place.lon, radiusKm: 25, profile: null };
	const read = await readBlocks({
		title: 'Page',
		blocks: [{ id: 'aaaa0001', type: 'tide', size: 'm', place: at }],
		units: {},
		lang: 'fr'
	} as unknown as Parameters<typeof readBlocks>[0]);
	const shared = tideView(read.get('aaaa0001')!.tide!.value, now, 'fr', at);
	return [tv.screen.tide.coefficient, widget.screen!.tide!.coefficient, shared!.coefficient];
}

describe('the coefficient of the screens and of the widget', () => {
	beforeEach(() => {
		vi.useFakeTimers({ toFake: ['Date'] });
		answers = { coefficients: true };
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it.each(Object.keys(PLACES))(
		'is that of the water announced at %s, before and after a low water',
		async (name) => {
			const low = PLACES[name].turns.filter((e) => e.kind === 'low').find((e) => e.t > BREST[2].t)!;
			for (const now of [low.t - 60, low.t + 60]) {
				const next = PLACES[name].turns.find((e) => e.t > now)!;
				expect(await said(name, now)).toEqual(Array(3).fill(next.coefficient));
			}
			// One reading of the coefficients for the three.
			expect(asked.filter((a) => a.includes('start='))).toHaveLength(1);
		}
	);

	it('is left out, never that of the next tide, when the coefficients do not come', async () => {
		answers.coefficients = false;
		// Dunkerque on 28 December 2026 at 18:35: the low water of 22:52 is of the tide at 94, the next high water of Brest is at 84.
		expect(await said('Dunkerque', 1798479300)).toEqual([null, null, null]);
	});

	it('is not asked away from the French coasts', async () => {
		PLACES.Gibraltar = { ...PLACES.Hossegor, lat: 36.1, lon: -5.35 };
		try {
			expect(await said('Gibraltar', 1798461000)).toEqual([null, null, null]);
			expect(asked.some((a) => a.includes('start='))).toBe(false);
		} finally {
			delete PLACES.Gibraltar;
		}
	});
});
