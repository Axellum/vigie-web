import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Box } from './geo';
import {
	filterSkiAreasForMap,
	skiAreaLabel,
	skiMountainIconId,
	skiMountainStep,
	snowDepths
} from './skiAreas';
import { skiSummaryFromApi, snowFillRatio } from './transform';
import type { SkiAreaSummary } from './types';

describe('snowFillRatio', () => {
	it('returns null when inputs are missing or invalid', () => {
		expect(snowFillRatio(null, 1200, 1800)).toBeNull();
		expect(snowFillRatio(2500, null, 1800)).toBeNull();
		expect(snowFillRatio(2500, 1200, null)).toBeNull();
		expect(snowFillRatio(1200, 1200, 1200)).toBeNull();
		expect(snowFillRatio(1000, 1200, 1100)).toBeNull();
	});

	it('returns 0 for bare rock, 1 when snow reaches foot, and >= 0.05..1 in between', () => {
		expect(snowFillRatio(2500, 1500, 2600)).toBe(0);
		expect(snowFillRatio(2500, 1500, 1500)).toBe(1);
		expect(snowFillRatio(2500, 1500, 1200)).toBe(1);
		expect(snowFillRatio(2500, 1500, 2000)).toBe(0.5);
		expect(snowFillRatio(2500, 1500, 2500)).toBe(0.05);
		expect(snowFillRatio(2500, 1500, 2490)).toBe(0.05);
	});
});

describe('skiSummaryFromApi', () => {
	it('parses French, bare-rock, and outside-coverage ski areas without fabricating snow', () => {
		const parsed = skiSummaryFromApi({
			status: 'ok',
			generated_utc: 1796000000,
			generated_at: '2026-12-09T12:00:00Z',
			model_date: '2026-12-09',
			osm_data_utc: '2026-11-28T00:00:00Z',
			ign_read_utc: '2026-11-28T00:00:00Z',
			count: 3,
			areas: [
				{
					id: 'ski-les-3-vallees-1234',
					name: 'Les 3 Vallées',
					lat: 45.39,
					lon: 6.56,
					country: 'FR',
					foot_m: 1300,
					top_m: 3230,
					lifts: 162,
					lift_kinds: { drag: 40, chair: 65, gondola: 45, other: 12 },
					massif_code: 9,
					massif_name: 'Vanoise',
					snow_model_status: 'available',
					foot_depth_cm: 0,
					top_depth_cm: 120,
					snowline_m: 1800,
					snow_fill_ratio: 0.741,
					snowfall_24h_cm: 14.2,
					snowfall_48h_cm: 28.7
				},
				{
					id: 'ski-bare-5678',
					name: 'Station Sèche',
					lat: 44.1,
					lon: 6.9,
					country: 'FR',
					foot_m: 1400,
					top_m: 2000,
					lifts: 8,
					lift_kinds: { drag: 6, chair: 2, gondola: 0, other: 0 },
					massif_code: 21,
					massif_name: 'Mercantour',
					snow_model_status: 'available',
					foot_depth_cm: 0,
					top_depth_cm: 0,
					snowline_m: null,
					snow_fill_ratio: 0,
					snowfall_24h_cm: null,
					snowfall_48h_cm: null
				},
				{
					id: 'ski-zermatt-123456',
					name: 'Zermatt',
					lat: 46.02,
					lon: 7.75,
					country: 'CH',
					foot_m: 1620,
					top_m: 3883,
					lifts: 52,
					lift_kinds: { drag: 15, chair: 20, gondola: 17, other: 0 },
					massif_code: null,
					massif_name: null,
					snow_model_status: 'outside_coverage',
					foot_depth_cm: 99,
					top_depth_cm: 99,
					snowline_m: 1620,
					snow_fill_ratio: 1,
					snowfall_24h_cm: 0,
					snowfall_48h_cm: 6.4
				}
			],
			derived: ['snowline_m', 'snow_fill_ratio'],
			attribution: 'Météo-France | © OpenStreetMap contributors',
			note: 'Massif flat-ground snow model depth, not piste snowpack.'
		});

		expect(parsed.status).toBe('ok');
		expect(parsed.modelDate).toBe('2026-12-09');
		expect(parsed.areas[0]).toMatchObject({
			id: 'ski-les-3-vallees-1234',
			lifts: 162,
			massifCode: 9,
			massifName: 'Vanoise',
			snowModelStatus: 'available',
			snowFillRatio: 0.741,
			snowfall24hCm: 14.2
		});
		expect(parsed.areas[1].snowFillRatio).toBe(0);
		// Outside coverage never retains fabricated snow depths or fill ratios.
		expect(parsed.areas[2]).toMatchObject({
			snowModelStatus: 'outside_coverage',
			footDepthCm: null,
			topDepthCm: null,
			snowlineM: null,
			snowFillRatio: null,
			snowfall48hCm: 6.4
		});
	});
});

describe('skiMountainStep, skiMountainIconId & skiAreaLabel', () => {
	it('quantizes 5% steps cleanly and keeps >= 1 when ratio > 0', () => {
		expect(skiMountainStep({ snowModelStatus: 'outside_coverage', snowFillRatio: 0.8 })).toBeNull();
		expect(skiMountainStep({ snowModelStatus: 'unavailable', snowFillRatio: null })).toBeNull();
		expect(skiMountainStep({ snowModelStatus: 'available', snowFillRatio: 0 })).toBe(0);
		expect(skiMountainStep({ snowModelStatus: 'available', snowFillRatio: 0.01 })).toBe(1);
		expect(skiMountainStep({ snowModelStatus: 'available', snowFillRatio: 0.5 })).toBe(10);
		expect(skiMountainStep({ snowModelStatus: 'available', snowFillRatio: 1 })).toBe(20);

		expect(skiMountainIconId({ snowModelStatus: 'outside_coverage', snowFillRatio: null })).toBe(
			'ski-mtn-unknown'
		);
		expect(skiMountainIconId({ snowModelStatus: 'available', snowFillRatio: 0.02 })).toBe('ski-mtn-1');
		expect(skiMountainIconId({ snowModelStatus: 'available', snowFillRatio: 0 })).toBe('ski-mtn-0');
	});

	it('formats snowfall label badge for 24h >= 1cm, else 48h >= 1cm, else name only', () => {
		expect(skiAreaLabel({ name: 'Tignes', snowfall24hCm: 11.6, snowfall48hCm: 24 })).toBe('Tignes · +12cm');
		expect(skiAreaLabel({ name: 'Tignes', snowfall24hCm: 0.4, snowfall48hCm: 7.2 })).toBe('Tignes · +7cm');
		expect(skiAreaLabel({ name: 'Tignes', snowfall24hCm: 0.4, snowfall48hCm: 0.9 })).toBe('Tignes');
		expect(skiAreaLabel({ name: 'Tignes', snowfall24hCm: null, snowfall48hCm: null })).toBe('Tignes');
	});
});

describe('filterSkiAreasForMap', () => {
	const alpsBox: Box = [5, 44, 8.5, 46.5];
	const baseArea = (over: Partial<SkiAreaSummary>): SkiAreaSummary => ({
		id: 'ski-1',
		name: 'Area 1',
		lat: 45.4,
		lon: 6.6,
		country: 'FR',
		footM: 1400,
		topM: 2800,
		lifts: 10,
		liftKinds: { drag: 5, chair: 5, gondola: 0, other: 0 },
		massifCode: 9,
		massifName: 'Vanoise',
		snowModelStatus: 'available',
		footDepthCm: 20,
		topDepthCm: 100,
		snowlineM: 1400,
		snowFillRatio: 1,
		snowfall24hCm: null,
		snowfall48hCm: null,
		...over
	});

	const areas: SkiAreaSummary[] = [
		baseArea({ id: 'ski-small', name: 'Small Hill', lat: 45.41, lon: 6.61, lifts: 4 }),
		baseArea({
			id: 'ski-major',
			name: 'Major Resort',
			lat: 45.4,
			lon: 6.6,
			lifts: 120,
			snowfall24hCm: 15
		}),
		baseArea({
			id: 'ski-far',
			name: 'Zermatt',
			lat: 46.02,
			lon: 7.75,
			lifts: 52,
			snowModelStatus: 'outside_coverage',
			snowFillRatio: null
		}),
		baseArea({ id: 'ski-pyrenees', name: 'Cauterets', lat: 42.88, lon: -0.11, lifts: 15 })
	];

	it('returns empty below zoom 6 and prioritizes higher lift counts at zoom 6..9', () => {
		expect(filterSkiAreasForMap(areas, alpsBox, 5.5).features).toEqual([]);

		const z6 = filterSkiAreasForMap(areas, alpsBox, 6);
		const ids = z6.features.map((f) => f.properties?.id);
		expect(ids).toEqual(['ski-major', 'ski-far']);
		expect(z6.features[0].properties).toMatchObject({
			label: 'Major Resort · +15cm',
			icon: 'ski-mtn-20',
			sortKey: -120
		});
		expect(z6.features[1].properties).toMatchObject({
			label: 'Zermatt',
			icon: 'ski-mtn-unknown',
			sortKey: -52
		});
	});

	it('reveals nearby smaller domains when zoomed in (>= 10)', () => {
		const z10 = filterSkiAreasForMap(areas, alpsBox, 10);
		expect(z10.features.map((f) => f.properties?.id)).toEqual(['ski-major', 'ski-far', 'ski-small']);
	});
});

describe('readSkiSnowSummary, /data/ski.json & point elevation plumbing', () => {
	let fetches: string[];

	beforeEach(() => {
		vi.resetModules();
		fetches = [];
		vi.doMock('$app/env/private', () => ({
			VIGIE_API_URL: 'http://vigie-api.test',
			VIGIE_POINT_LOOKUPS_PER_DAY: '50',
			VIGIE_ME_POINT_LOOKUPS_PER_DAY: '50',
			VIGIE_TV_POINT_LOOKUPS_PER_DAY: '50',
			VIGIE_POINT_FINE_FORECAST: undefined,
			VIGIE_HIKING: undefined,
			VIGIE_TOWN_LOOKUPS_PER_DAY: '50',
			VIGIE_AURORA_LOOKUPS_PER_DAY: '50',
			VIGIE_WARM_LOOKUPS_PER_DAY: '50',
			VIGIE_ROUTE_WEATHER_LOOKUPS_PER_DAY: '50'
		}));
		vi.doMock('#lib/server/accounts.js', () => ({
			SESSION_COOKIE: 'vigie-session',
			sessionUser: vi.fn(async () => null)
		}));
		vi.doMock('#lib/server/db.js', () => ({
			accountsEnabled: () => false,
			db: vi.fn()
		}));
	});

	afterEach(() => {
		vi.unstubAllGlobals();
		vi.doUnmock('$app/env/private');
		vi.doUnmock('#lib/server/accounts.js');
		vi.doUnmock('#lib/server/db.js');
	});

	it('merges /v1/ski/snowfall when snow-summary lacks snowfall values and caches 15 min', async () => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = String(input);
				fetches.push(url);
				if (url.endsWith('/v1/ski/snow-summary')) {
					return new Response(
						JSON.stringify({
							status: 'ok',
							generated_utc: 1796000000,
							generated_at: '2026-12-09T12:00:00Z',
							model_date: '2026-12-09',
							osm_data_utc: '2026-11-28T00:00:00Z',
							ign_read_utc: '2026-11-28T00:00:00Z',
							count: 1,
							areas: [
								{
									id: 'ski-tignes-1111',
									name: 'Tignes',
									lat: 45.47,
									lon: 6.91,
									country: 'FR',
									foot_m: 1550,
									top_m: 3456,
									lifts: 78,
									lift_kinds: { drag: 20, chair: 40, gondola: 18, other: 0 },
									massif_code: 10,
									massif_name: 'Haute-Tarentaise',
									snow_model_status: 'available',
									foot_depth_cm: 15,
									top_depth_cm: 130,
									snowline_m: 1550,
									snow_fill_ratio: 1,
									snowfall_24h_cm: null,
									snowfall_48h_cm: null
								}
							],
							derived: ['snow_fill_ratio'],
							attribution: 'Météo-France',
							note: 'Not for safety.'
						}),
						{ status: 200, headers: { 'content-type': 'application/json' } }
					);
				}
				return new Response(
					JSON.stringify({
						status: 'ok',
						areas: [{ id: 'ski-tignes-1111', snowfall_24h_cm: 12.4, snowfall_48h_cm: 27.1 }]
					}),
					{ status: 200, headers: { 'content-type': 'application/json' } }
				);
			})
		);

		const { GET } = await import('../routes/data/ski.json/+server');
		const res = await GET({} as Parameters<typeof GET>[0]);
		expect(res.status).toBe(200);
		expect(res.headers.get('cache-control')).toContain('public, max-age=300');
		const body = await res.json();
		expect(body.areas[0]).toMatchObject({
			id: 'ski-tignes-1111',
			snowfall24hCm: 12.4,
			snowfall48hCm: 27.1
		});
		expect(fetches).toEqual([
			'http://vigie-api.test/v1/ski/snow-summary',
			'http://vigie-api.test/v1/ski/snowfall'
		]);

		// Second call hits server cache.
		await GET({} as Parameters<typeof GET>[0]);
		expect(fetches).toHaveLength(2);
	});

	it('falls back cleanly on 404 for ski-snow-summary', async () => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async () => new Response(null, { status: 404 }))
		);
		const { GET } = await import('../routes/data/ski.json/+server');
		const res = await GET({} as Parameters<typeof GET>[0]);
		expect(res.status).toBe(200);
		expect(res.headers.get('cache-control')).toBe('no-store');
		expect(await res.json()).toMatchObject({ status: 'unavailable', areas: [] });
	});

	it('quantizes and validates optional ?elevation= in getPoint and /data/point.json', async () => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				fetches.push(String(input));
				return new Response(
					JSON.stringify({
						coordinates: { lat: 45.45, lon: 6.9 },
						utc_offset_s: 3600,
						current: { temp_c: -4 }
					}),
					{ status: 200, headers: { 'content-type': 'application/json' } }
				);
			})
		);

		const { GET } = await import('../routes/data/point.json/+server');
		const req = (query: string) =>
			GET({
				url: new URL(`http://site.test/data/point.json?${query}`),
				cookies: { get: () => undefined },
				getClientAddress: () => '203.0.113.1'
			} as unknown as Parameters<typeof GET>[0]);

		// Valid summit elevation quantized to 50m (3230 -> 3250) and distinct from ground cache.
		const resEle = await req('lat=45.47&lon=6.91&elevation=3230');
		expect(resEle.status).toBe(200);
		expect(fetches[0]).toContain('elevation=3250');

		// 3240 also quantizes to 3250 and hits the same cache entry.
		await req('lat=45.47&lon=6.91&elevation=3240');
		expect(fetches).toHaveLength(1);

		// Ground lookup uses a separate cache entry without elevation param.
		await req('lat=45.47&lon=6.91');
		expect(fetches).toHaveLength(2);
		expect(fetches[1]).not.toContain('elevation=');

		// Invalid elevation params return HTTP 400.
		await expect(req('lat=45.47&lon=6.91&elevation=abc')).rejects.toMatchObject({ status: 400 });
		await expect(req('lat=45.47&lon=6.91&elevation=5000')).rejects.toMatchObject({ status: 400 });
		await expect(req('lat=45.47&lon=6.91&elevation=-1')).rejects.toMatchObject({ status: 400 });
		await expect(req('lat=45.47&lon=6.91&elevation=')).rejects.toMatchObject({ status: 400 });
	});
});

describe('the snow of an area', () => {
	it('names a depth known alone, never a bare figure that could be either, and is nothing when neither is known', () => {
		expect(snowDepths('fr', { footDepthCm: 40, topDepthCm: 120 })).toBe('40 → 120 cm');
		expect(snowDepths('fr', { footDepthCm: null, topDepthCm: 120 })).toBe('Sommet 120 cm');
		expect(snowDepths('fr', { footDepthCm: 40, topDepthCm: null })).toBe('Pied 40 cm');
		expect(snowDepths('fr', { footDepthCm: 0, topDepthCm: null })).toBe('Pied 0 cm');
		expect(snowDepths('en', { footDepthCm: null, topDepthCm: 120 })).toBe('Top 120 cm');
		expect(snowDepths('en', { footDepthCm: 40, topDepthCm: null })).toBe('Foot 40 cm');
		expect(snowDepths('fr', { footDepthCm: null, topDepthCm: null })).toBe('');
	});

	it('is written so on the list of the massifs and the neighbours of an area', () => {
		const list = readFileSync('src/routes/mountain/+page.svelte', 'utf8');
		expect(list).toContain('=> snowDepths(lang, a);');
		const area = readFileSync('src/routes/mountain/[id]/+page.svelte', 'utf8');
		expect(area).toContain(
			'{#if snowDepths(lang, n)}<span class="data depth">{snowDepths(lang, n)}</span>{/if}'
		);
		expect(area).not.toMatch(/\{n\.(top|foot)DepthCm/);
	});
});
