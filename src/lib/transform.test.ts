import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
	firesFromApi,
	forecastFromApi,
	hazardsFromApi,
	pickText,
	pointFromApi,
	roundGeometry,
	servedFromApi,
	uncoveredFromApi,
	shapeKey,
	slug,
	warningsFromApi
} from './transform';

const fixture = (name: string): unknown =>
	JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', `${name}.json`), 'utf-8'));

describe('hazardsFromApi', () => {
	it('keeps every point hazard of a real answer, with its own values', () => {
		const raw = fixture('hazards') as { features: { id: string; properties: Record<string, unknown> }[] };
		const data = hazardsFromApi(raw);
		expect(data.items.length).toBe(raw.features.length);
		const first = raw.features[0];
		const item = data.items.find((h) => h.id === first.id)!;
		expect(item.title).toBe(first.properties.title);
		expect(item.level).toBe(first.properties.severity);
		expect(item.value).toBe(first.properties.value_primary ?? null);
		expect(data.attribution).toBeTruthy();
	});

	it('leaves unknown values null instead of filling them', () => {
		const data = hazardsFromApi({
			features: [
				{
					type: 'Feature',
					id: 'x1',
					geometry: { type: 'Point', coordinates: [1, 2] },
					properties: { title: 'T' }
				}
			]
		});
		expect(data.items[0]).toMatchObject({
			level: null,
			value: null,
			unit: null,
			depthKm: null,
			tsunami: null,
			time: null
		});
	});

	it('drops a feature with no id, no title or no point', () => {
		const data = hazardsFromApi({
			features: [
				{ type: 'Feature', geometry: { type: 'Point', coordinates: [1, 2] }, properties: { title: 'no id' } },
				{ type: 'Feature', id: 'a', geometry: { type: 'Point', coordinates: [1, 2] }, properties: {} },
				{ type: 'Feature', id: 'b', geometry: null, properties: { title: 'no point' } }
			]
		});
		expect(data.items).toEqual([]);
	});
});

describe('warningsFromApi', () => {
	it('shares one shape between the warnings of the same territory', () => {
		const raw = fixture('warnings-FR') as {
			features: { geometry: unknown; properties: Record<string, unknown> }[];
		};
		const { data, details } = warningsFromApi('FR', raw);
		expect(data.warnings.length).toBe(raw.features.length);
		expect(details.size).toBe(raw.features.length);
		const placed = raw.features.filter((f) => f.geometry).length;
		expect(data.warnings.filter((w) => w.shape).length).toBe(placed);
		expect(Object.keys(data.shapes).length).toBeLessThanOrEqual(placed);
		for (const w of data.warnings) if (w.shape) expect(data.shapes[w.shape]).toBeDefined();
	});

	it('keeps the official texts unchanged', () => {
		const raw = fixture('warnings-FR') as { features: { properties: Record<string, unknown> }[] };
		const { details } = warningsFromApi('FR', raw);
		for (const f of raw.features) {
			const texts = f.properties.texts as { description?: string | null; instruction?: string | null }[];
			const detail = [...details.values()].find(
				(d) =>
					d.identifier === f.properties.identifier &&
					d.area === ((f.properties.area as { description?: string }).description ?? null)
			)!;
			texts.forEach((text, i) => {
				expect(detail.texts[i].description).toBe(text.description ?? null);
				expect(detail.texts[i].instruction).toBe(text.instruction ?? null);
			});
		}
	});

	it('gives each area of a message its own id, and keeps the id the API gives it', () => {
		const raw = fixture('warnings-FR') as { features: { id: string; properties: Record<string, unknown> }[] };
		const { data } = warningsFromApi('FR', raw);
		expect(new Set(data.warnings.map((w) => w.id)).size).toBe(raw.features.length);
		expect(data.warnings.map((w) => w.apiId)).toEqual(raw.features.map((f) => f.id));
	});

	it('lists the warnings that cannot be placed, with no shape', () => {
		const { data } = warningsFromApi('US', fixture('warnings-US'));
		expect(data.warnings.some((w) => w.shape === null)).toBe(true);
	});

	it('reads the coverage of an unavailable source', () => {
		const { data } = warningsFromApi('CA', fixture('warnings-CA'));
		expect(data.coverage.length).toBeGreaterThan(0);
		expect(data.coverage[0].country).toBe('CA');
	});
});

describe('helpers', () => {
	it('shapeKey groups by territory code, else by warning', () => {
		expect(shapeKey('a', 'geocode:NUTS3:FR832')).toBe('geocode:NUTS3:FR832');
		expect(shapeKey('a', 'polygon')).toBe('w:a');
		expect(shapeKey('a', null)).toBe('w:a');
	});

	it('pickText prefers the reader language, then English, and never invents one', () => {
		const texts = [
			{ language: 'de-DE', headline: 'de' },
			{ language: 'en', headline: 'en' },
			{ language: 'fr', headline: 'fr' }
		];
		expect(pickText(texts, 'fr')?.headline).toBe('fr');
		expect(pickText(texts.slice(0, 2), 'fr')?.headline).toBe('en');
		expect(pickText([texts[0]], 'fr')?.headline).toBe('de');
		expect(pickText([], 'fr')).toBeNull();
	});

	it('roundGeometry rounds nested coordinates', () => {
		const g = roundGeometry({ type: 'LineString', coordinates: [[1.23456, 2.34567]] });
		expect(g).toEqual({ type: 'LineString', coordinates: [[1.235, 2.346]] });
	});

	it('slug removes accents and punctuation', () => {
		expect(slug('Pyrénées-Atlantiques')).toBe('pyrenees-atlantiques');
		expect(slug("Côte-d'Or")).toBe('cote-d-or');
	});
});

describe('pointFromApi', () => {
	it('keeps the values of a real answer as they are', () => {
		const raw = fixture('point') as Record<string, any>;
		const point = pointFromApi(raw);
		expect(point.lat).toBe(raw.coordinates.lat);
		expect(point.lon).toBe(raw.coordinates.lon);
		expect(point.current?.tempC).toBe(raw.current.temp_c);
		expect(point.current?.code).toBe(raw.current.weather_code);
		expect(point.daily.length).toBe(raw.daily.length);
		expect(point.daily[0].tmaxC).toBe(raw.daily[0].tmax);
		expect(point.rain?.mmPerStep).toEqual(raw.rain_nowcast.mm_per_step);
		expect(point.air?.eaqi).toBe(raw.air_quality.european_aqi);
		expect(point.river?.maxM3s).toBe(raw.flood_risk.river_discharge_max_m3s);
		// All zeros: no river in the cell. A dry day of a river that may flow in the week is told.
		const flood = (today: number, max: number) =>
			pointFromApi({
				...raw,
				flood_risk: {
					...raw.flood_risk,
					river_discharge_m3s: today,
					river_discharge_mean_m3s: 0,
					river_discharge_max_m3s: max
				}
			}).river;
		expect(flood(0, 0)).toBeNull();
		expect(flood(0, 0.4)?.todayM3s).toBe(0);
		expect(point.attribution).toBe(raw.weather_attribution);
	});

	it('reads the short-term levels of the API and leaves the point without them when it has none', () => {
		const withLevels = pointFromApi({
			coordinates: { lat: 50.6, lon: 3.1 },
			daily: [],
			short_term: {
				run_utc: 1794988800,
				gusts: { level: 'strong', max_kmh: 74, at_utc: 1794996000 },
				hail: { level: 'none', max_kg_m2: 2.2, first_at_utc: null },
				visibility: { level: 'mystery', min_m: 800, first_at_utc: 1794999600 },
				precipitation: [
					{ kind: 'rain', first_at_utc: 1794992400 },
					{ kind: 'snow', first_at_utc: 1795000000 },
					{ kind: 'unknown', first_at_utc: 1795000900 }
				],
				steps: [
					{
						time_utc: 1794990600,
						wind_gust_kmh: 41,
						hail_kg_m2: 0,
						visibility_m: 20000,
						precipitation: 'rain',
						rain_mm: 0.4
					},
					{
						time_utc: 1794989700,
						wind_gust_kmh: 38,
						hail_kg_m2: 0,
						visibility_m: 20000,
						precipitation: 'none',
						rain_mm: 0
					},
					{ wind_gust_kmh: 99 }
				],
				attribution: 'Weather data by Météo-France (AROME-PI)'
			}
		});
		// The steps of 15 minutes, soonest first; one without its time is left out.
		expect(withLevels.shortTerm?.steps?.map((p) => [p.t, p.gustKmh, p.rainMm])).toEqual([
			[1794989700, 38, 0],
			[1794990600, 41, 0.4]
		]);
		expect(withLevels.shortTerm?.gust).toEqual({ level: 'strong', maxKmh: 74, at: 1794996000 });
		expect(withLevels.shortTerm?.hail.level).toBe('none');
		expect(withLevels.shortTerm?.visibility.level).toBe('none'); // a level the page does not know is no signal
		expect(withLevels.shortTerm?.precipitation).toEqual([{ kind: 'snow', first: 1795000000 }]); // rain is already above
		expect(withLevels.shortTerm?.attribution).toBe('Weather data by Météo-France (AROME-PI)');
		expect(pointFromApi({ coordinates: { lat: 1, lon: 2 }, daily: [] }).shortTerm).toBeNull();
		expect(
			pointFromApi({ coordinates: { lat: 1, lon: 2 }, daily: [], short_term: {} }).shortTerm?.gust.level
		).toBe('none');
	});

	it('reads the ensemble probabilities of the next hours, and none when the API gave no usable window', () => {
		const window = (to: number, over: Record<string, unknown> = {}) => ({
			to_utc: to,
			rain_1mm_pct: 40,
			rain_5mm_pct: 10,
			snow_1mm_pct: 0,
			gust_30kt_pct: 20,
			gust_50kt_pct: 0,
			hail_pct: 3,
			storm_pct: 7,
			...over
		});
		const point = pointFromApi({
			coordinates: { lat: 50.6, lon: 3.1 },
			daily: [],
			probabilities: {
				short_range: {
					run_utc: 1794970800,
					windows: [
						window(1795014000),
						window(1795003200, { rain_1mm_pct: 150, hail_pct: null }),
						{ rain_1mm_pct: 5 }
					]
				},
				long_range: { windows: [{ to_utc: 1795068000, rain_1mm_pct: 100 }] },
				attribution: 'Source: Météo-France (Licence Ouverte 2.0)'
			}
		});
		// Soonest first, a window without its end is dropped, a value out of 0..100 is unknown (never shown), the long range is not kept.
		expect(point.probabilities?.windows.map((w) => w.to)).toEqual([1795003200, 1795014000]);
		expect(point.probabilities?.windows[0]).toMatchObject({ rain1Pct: null, hailPct: null, stormPct: 7 });
		expect(point.probabilities?.windows[1]).toMatchObject({ rain1Pct: 40, rain5Pct: 10, gust30ktPct: 20 });
		expect(point.probabilities?.runUtc).toBe(1794970800);
		expect(point.probabilities?.attribution).toBe('Source: Météo-France (Licence Ouverte 2.0)');
		const none = { coordinates: { lat: 1, lon: 2 }, daily: [] };
		expect(pointFromApi(none).probabilities).toBeNull();
		expect(
			pointFromApi({ ...none, probabilities: { short_range: null, long_range: null } }).probabilities
		).toBeNull();
		expect(
			pointFromApi({ ...none, probabilities: { short_range: { windows: [] } } }).probabilities
		).toBeNull();
	});

	it('leaves out the radar and the heuristic flood level, and keeps unknown blocks null', () => {
		const point = pointFromApi({
			coordinates: { lat: 1, lon: 2 },
			current: null,
			daily: [{ date: '2026-10-20' }, { code: 3 }],
			rain_nowcast: { radar_tile_url_template: 'https://example.org/{z}', mm_per_step: null },
			flood_risk: { flood_alert_level: 'RED', river_discharge_m3s: 3 },
			space_weather: { solar_kp: 2 }
		});
		expect(point.current).toBeNull();
		expect(point.daily).toEqual([
			{
				date: '2026-10-20',
				code: null,
				tminC: null,
				tmaxC: null,
				rainMm: null,
				rainProbabilityPct: null,
				windMaxKmh: null,
				uvMax: null,
				snowfallCm: null,
				gustMaxKmh: null,
				windDeg: null,
				rainPeakMmH: null,
				sunshineH: null,
				heavyNightMm: null
			}
		]);
		// The rain of a night is kept only when the API calls it heavy.
		const night = (rain_mm: number, heavy: boolean) => ({
			date: '2026-10-20',
			night_rain: { rain_mm, peak_mm_h: 2, heavy }
		});
		expect(
			pointFromApi({ daily: [night(11.2, true), night(6, false)] }).daily.map((d) => d.heavyNightMm)
		).toEqual([11.2, null]);
		expect(JSON.stringify(point)).not.toContain('example.org');
		expect(JSON.stringify(point)).not.toContain('RED');
		expect(point.rain?.mmPerStep).toBeNull();
		expect(point.river).toEqual({
			todayM3s: 3,
			meanM3s: null,
			maxM3s: null,
			stale: false,
			attribution: null
		});
		expect(point.air).toBeNull();
		expect(point.marine).toBeNull();
		expect(point.space?.kp).toBe(2);
	});

	it('reads the 5-minute rates of the rain of the hour and when its steps start, and leaves them out when wrong', () => {
		const rain = (extra: Record<string, unknown>) =>
			pointFromApi({
				coordinates: { lat: 44.84, lon: -0.58 },
				rain_nowcast: { interval_minutes: 15, mm_per_step: [0, 0.2, 0.4, 0], ...extra }
			}).rain;
		const piaf = rain({ start_utc: 1795100400, rate_5m_mm_h: [0, 0, 0.4, 1.2, 2.5, 0.8, 0, 0, 0, 0, 0, 0] });
		expect(piaf?.startUtc).toBe(1795100400);
		expect(piaf?.rate5mMmH).toHaveLength(12);
		expect(piaf?.rate5mMmH?.[4]).toBe(2.5);
		const older = rain({});
		expect(older?.startUtc).toBeNull();
		expect(older?.rate5mMmH).toBeNull();
		expect(rain({ start_utc: 'soon', rate_5m_mm_h: [0, 'x'] })).toMatchObject({
			startUtc: null,
			rate5mMmH: null
		});
	});

	it('reads how long the rain steps cover: the half hour of the Antilles, else none from an older API', () => {
		const rain = (extra: Record<string, unknown>) =>
			pointFromApi({
				coordinates: { lat: 14.6, lon: -61.07 },
				rain_nowcast: { interval_minutes: 15, mm_per_step: [0, 0.1], ...extra }
			}).rain;
		const half = rain({ horizon_minutes: 30, rate_5m_mm_h: [0, 0, 0, 0.4, 0.4, 0.4] });
		expect(half?.horizonMinutes).toBe(30);
		expect(half?.rate5mMmH).toHaveLength(6);
		expect(rain({})?.horizonMinutes).toBeNull();
		expect(rain({ horizon_minutes: 'half' })?.horizonMinutes).toBeNull();
	});

	it('reads the temperature of the sea of the marine block, and a missing or wrong one as none', () => {
		const marine = (extra: Record<string, unknown>) =>
			pointFromApi({ coordinates: { lat: 43.66, lon: -1.44 }, marine: { wave_height_m: 0.5, ...extra } })
				.marine;
		expect(marine({ sea_surface_temperature_c: 16.8 })?.seaTempC).toBe(16.8);
		expect(marine({})?.seaTempC).toBeNull();
		expect(marine({ sea_surface_temperature_c: 'warm' })?.seaTempC).toBeNull();
	});
});

describe('pointFromApi, the bounds of the temperature of a day', () => {
	const days = [{ date: '2026-12-28' }, { date: '2026-12-29' }];
	const range = { date: '2026-12-29', tmin_low: -1.2, tmin_high: 4, tmax_low: 9, tmax_high: 14.1 };

	it('gives them to their own day, and leaves the key out elsewhere', () => {
		const [first, second] = pointFromApi({ daily: days, temperature_range: { days: [range] } }).daily;
		expect(first).not.toHaveProperty('tempRange');
		expect(second.tempRange).toEqual({ lowest: [-1.2, 4], highest: [9, 14.1] });
	});

	it('gives none for a day with a bound missing, and from an API without them', () => {
		const cut = pointFromApi({ daily: days, temperature_range: { days: [{ ...range, tmax_low: null }] } });
		expect(cut).toEqual(pointFromApi({ daily: days }));
		expect(cut.daily[1]).not.toHaveProperty('tempRange');
	});
});

describe('pointFromApi, the storms of the day and the snow of the days', () => {
	const base = { coordinates: { lat: 45.9, lon: 6.85 } };
	it('keeps the peak of the next 24 hours at "possible" and above, and its credit', () => {
		const point = pointFromApi({
			...base,
			daily: [],
			storms: {
				next_24h: { level: 'likely', peak_per_100km2: 2.59, peak_to_utc: 1797717600, from_utc: 1, to_utc: 2 },
				attribution: 'Source: Météo-France, modèle AROME'
			}
		});
		expect(point.storms).toEqual({
			level: 'likely',
			peakPer100km2: 2.59,
			peakToUtc: 1797717600,
			attribution: 'Source: Météo-France, modèle AROME'
		});
		expect(pointFromApi({ ...base, daily: [], storms: { next_24h: null } }).storms).toBeNull();
		expect(pointFromApi({ ...base, daily: [], storms: { next_24h: { level: 'huge' } } }).storms).toBeNull();
		expect(pointFromApi({ ...base, daily: [] }).storms).toBeNull();
	});
	it('reads the snow, the gust and the wind of each day, and makes none up', () => {
		const point = pointFromApi({
			...base,
			daily: [{ date: '2026-12-19', snowfall_cm: 0.1, gust_max: 27.7, wind_deg: 153 }, { date: '2026-12-20' }]
		});
		expect(point.daily[0]).toMatchObject({ snowfallCm: 0.1, gustMaxKmh: 27.7, windDeg: 153 });
		expect(point.daily[1]).toMatchObject({ snowfallCm: null, gustMaxKmh: null, windDeg: null });
	});
});

describe('forecastFromApi', () => {
	it('keeps the cone, the track, the positions and the warnings of a real storm advisory', () => {
		const raw = fixture('forecast-nhc_al092026') as Record<string, any>;
		const forecast = forecastFromApi('nhc_al092026', raw);
		const kinds = forecast.features.features.map((f) => f.properties?.kind);
		expect(kinds.filter((k) => k === 'cone').length).toBe(1);
		expect(kinds.filter((k) => k === 'track').length).toBe(1);
		expect(kinds.filter((k) => k === 'position').length).toBe(5);
		expect(kinds.filter((k) => k === 'watch_warning').length).toBe(3);
		expect(forecast.advisory).toBe('13A');
		expect(forecast.issued).toBe(raw.issued_utc);
		expect(forecast.advisoryUrl).toBe(raw.advisory_url);
		expect(forecast.bbox).toEqual(raw.bbox);
		expect(forecast.attribution).toContain('National Hurricane Center');
		const first = forecast.features.features.find((f) => f.properties?.kind === 'position')!;
		expect(first.properties?.wind_kt).toBe(95);
		expect(forecast.messages).toEqual([]);
	});

	it('keeps the arrival times of a tsunami and the official messages it comes from', () => {
		const forecast = forecastFromApi('tsunami_pheb_26282000', fixture('forecast-tsunami_pheb_26282000'));
		const eta = forecast.features.features.filter((f) => f.properties?.kind === 'eta');
		expect(eta.length).toBe(4);
		expect(eta.every((f) => typeof f.properties?.eta_utc === 'number')).toBe(true);
		expect(forecast.messages).toEqual(['PHEB-3-26282000']);
	});

	it('says why there is nothing, and frames nothing', () => {
		const forecast = forecastFromApi('x', { features: [], reason: 'No forecast for this hazard' });
		expect(forecast.features.features).toEqual([]);
		expect(forecast.reason).toBe('No forecast for this hazard');
		expect(forecast.bbox).toBeNull();
	});
});

describe('hazardsFromApi and forecasts', () => {
	it('reads has_forecast, false when the API does not say', () => {
		const data = hazardsFromApi(fixture('hazards-storms'));
		expect(data.items.map((h) => [h.id, h.hasForecast])).toEqual([
			['nhc_al092026', true],
			['tsunami_pheb_26282000', true]
		]);
		expect(hazardsFromApi(fixture('hazards')).items.every((h) => h.hasForecast === false)).toBe(true);
	});
});

describe('servedFromApi', () => {
	it('keeps the countries of a real answer, with their sources and licence', () => {
		const raw = fixture('vigilances-countries') as unknown as Record<string, unknown>[];
		const served = servedFromApi(raw);
		// With ?uncovered=true the answer lists every country; only the covered ones are served.
		expect(served.length).toBe(raw.filter((c) => c.covered !== false).length);
		expect(served.length).toBeGreaterThan(0);
		expect(served.map((c) => c.country)).toContain('MX');
		expect(served.find((c) => c.country === 'NZ')?.licenceVerified).toBe(false);
		expect(served.find((c) => c.country === 'FR')?.licenceVerified).toBe(true);
	});

	it('drops an entry with no valid code and reads a missing licence as not confirmed', () => {
		expect(servedFromApi({ not: 'a list' })).toEqual([]);
		expect(servedFromApi([{ country: 'fr', sources: ['x', 3] }, { country: 'France' }, {}])).toEqual([
			{ country: 'FR', sources: ['x'], licenceVerified: false }
		]);
	});

	it('lists the countries the API does not serve, with its reason', () => {
		const raw = fixture('vigilances-countries') as unknown as Record<string, unknown>[];
		const uncovered = uncoveredFromApi(raw);
		expect(uncovered.length).toBe(raw.filter((c) => c.covered === false).length);
		const served = new Set(servedFromApi(raw).map((c) => c.country));
		expect(uncovered.some((u) => served.has(u.country))).toBe(false);
		const jp = raw.find((c) => c.country === 'JP');
		expect(uncovered.find((u) => u.country === 'JP')).toEqual({
			country: 'JP',
			reasonCode: jp?.reason_code ?? null,
			reason: jp?.reason ?? null
		});
		expect(
			uncoveredFromApi([
				{ country: 'JP', covered: true },
				{ country: 'X', covered: false }
			])
		).toEqual([]);
	});
});

describe('fires', () => {
	it('sums up the fires near a point as the API gave them, nothing near meaning zero', () => {
		const raw = fixture('point') as Record<string, any>;
		const point = pointFromApi(raw);
		expect(point.fires?.count).toBe(raw.fires_nearby.count_24h);
		expect(point.fires?.radiusKm).toBe(raw.fires_nearby.radius_km);
		expect(point.fires?.nearestKm).toBe(raw.fires_nearby.nearest_km ?? null);
		expect(point.fires?.readAt).toBe(raw.fires_nearby.data_read_utc);
		expect(point.fires?.attribution).toContain('FIRMS');
		expect(point.fires?.disclaimer).toBeTruthy();
		expect(pointFromApi({ fires_nearby: null }).fires).toBeNull();
		const near = pointFromApi({
			fires_nearby: {
				radius_km: 50,
				count_24h: 82,
				nearest_km: 11,
				max_frp_mw: 73.12,
				latest_utc: 1792497060
			}
		}).fires;
		expect(near).toMatchObject({
			count: 82,
			nearestKm: 11,
			maxFrpMw: 73.12,
			latest: 1792497060,
			readAt: null,
			stale: false
		});
	});

	it('keeps of a grid the count, the highest power and the latest time of each cell', () => {
		const raw = fixture('fires-grid') as Record<string, any>;
		const tile = firesFromApi(raw, 'cells');
		expect(tile.features.features).toHaveLength(raw.features.length);
		const [first] = raw.features;
		expect(tile.features.features[0].properties).toEqual({
			n: first.properties.count,
			frp: first.properties.max_frp_mw,
			t: first.properties.latest_utc
		});
		expect(tile.attribution).toBe(raw.metadata.attribution);
		expect(tile.disclaimer).toBe(raw.metadata.disclaimer);
		expect(tile.windowHours).toBe(raw.metadata.window_hours);
	});

	it('keeps of a detection its time, power, confidence, satellite and day or night, to about 10 m', () => {
		const raw = fixture('fires') as Record<string, any>;
		const tile = firesFromApi(raw, 'dots');
		expect(tile.truncated).toBe(raw.metadata.truncated);
		const [first] = raw.features;
		const [kept] = tile.features.features;
		expect(kept.properties).toEqual({
			t: first.properties.acq_utc,
			frp: first.properties.frp_mw,
			c: first.properties.confidence,
			s: first.properties.satellite,
			d: first.properties.daynight
		});
		const [lon, lat] = (kept.geometry as { coordinates: number[] }).coordinates;
		expect(Math.abs(lon - first.geometry.coordinates[0])).toBeLessThanOrEqual(0.00005);
		expect(Math.abs(lat - first.geometry.coordinates[1])).toBeLessThanOrEqual(0.00005);
	});

	it('leaves out what the API did not give, and drops a feature without a position', () => {
		const tile = firesFromApi(
			{
				features: [
					{
						geometry: { type: 'Point', coordinates: [10, 20] },
						properties: { acq_utc: 5, frp_mw: null, confidence: 'odd' }
					},
					{ geometry: null, properties: { acq_utc: 6 } }
				]
			},
			'dots'
		);
		expect(tile.features.features).toHaveLength(1);
		expect(tile.features.features[0].properties).toEqual({ t: 5 });
		expect(tile.attribution).toBeNull();
		expect(
			firesFromApi({ features: [{ geometry: { coordinates: [1, 2] }, properties: { count: 0 } }] }, 'cells')
				.features.features
		).toHaveLength(0);
	});
});

describe('places near a hazard', () => {
	it('keeps the named places of a real answer, nearest first', () => {
		const raw = fixture('hazards') as Record<string, any>;
		const { items } = hazardsFromApi(raw);
		const near = raw.features.find((f: any) => f.properties.near_places?.length);
		expect(items.find((h) => h.id === near.id)?.nearPlaces).toEqual(
			near.properties.near_places.map((p: any) => ({
				name: p.name,
				kind: p.kind,
				distanceKm: p.distance_km,
				...(Array.isArray(p.sources) && p.sources.length ? { sources: p.sources } : {})
			}))
		);
	});

	it('tells nothing near ([]) from not compared (null), leaves out unnamed places, and keeps active fires and disclaimer', () => {
		const parsed = (nearPlaces: unknown, metadata?: Record<string, unknown>) =>
			hazardsFromApi({
				metadata,
				features: [
					{
						type: 'Feature',
						id: 'q',
						geometry: { type: 'Point', coordinates: [-80.5, 7.3] },
						properties: { title: 'M 7.7', category: 'EARTHQUAKE', near_places: nearPlaces }
					}
				]
			});
		const hazard = (nearPlaces: unknown) => parsed(nearPlaces).items[0].nearPlaces;
		expect(hazard(undefined)).toBeNull();
		expect(hazard(null)).toBeNull();
		expect(hazard([])).toEqual([]);
		expect(
			hazard([
				{ name: 'Azuero Fault Zone', kind: 'fault', distance_km: 4.3, sources: ['GEM'] },
				{ name: null, kind: 'fault', distance_km: 6 },
				{
					name: '2 active fires within 25 km (FRP 42 MW)',
					kind: 'fire',
					distance_km: 12.4,
					sources: ['NASA FIRMS (VIIRS)']
				}
			])
		).toEqual([
			{ name: 'Azuero Fault Zone', kind: 'fault', distanceKm: 4.3, sources: ['GEM'] },
			{
				name: '2 active fires within 25 km (FRP 42 MW)',
				kind: 'fire',
				distanceKm: 12.4,
				sources: ['NASA FIRMS (VIIRS)']
			}
		]);
		expect(parsed([], { disclaimer: 'NASA FIRMS disclaimer' }).disclaimer).toBe('NASA FIRMS disclaimer');
	});
});

describe('point drought and disclaimer metadata', () => {
	it('parses point.drought and top-level disclaimer when present', () => {
		const raw = fixture('point') as Record<string, any>;
		const droughtRaw = fixture('drought-fr') as Record<string, any>;
		const parsed = pointFromApi({
			...raw,
			disclaimer: 'Satellite fire pixels are thermal anomalies.',
			drought: {
				status: 'available',
				max_level: droughtRaw.max_level,
				restrictions_in_force: droughtRaw.restrictions_in_force,
				department: droughtRaw.department,
				zones: droughtRaw.zones,
				availability: droughtRaw.availability,
				as_of: droughtRaw.as_of,
				attribution: droughtRaw.attribution
			}
		});
		expect(parsed.disclaimer).toBe('Satellite fire pixels are thermal anomalies.');
		expect(parsed.drought?.status).toBe('available');
		expect(parsed.drought?.zones).toHaveLength(2);
	});

	it('keeps the avalanche summary of the point, and none where the API gives none', () => {
		const raw = fixture('point') as Record<string, any>;
		const bulletin = fixture('avalanches-chamonix') as Record<string, any>;
		const inMassif = pointFromApi({
			...raw,
			avalanche: {
				status: bulletin.status,
				covered_by: bulletin.covered_by,
				region_name: bulletin.region_name,
				max_danger_level: bulletin.max_danger_level,
				stale: false,
				attribution: bulletin.attribution
			}
		});
		expect(inMassif.avalanche).toMatchObject({ status: 'active', regionName: 'Mont-Blanc', maxLevel: 3 });
		expect(pointFromApi(raw).avalanche).toBeNull();
		expect(pointFromApi({ ...raw, avalanche: { status: 'surprise' } }).avalanche).toBeNull();
	});

	it('parses medium_hourly when present and defaults to [] when absent', () => {
		const withoutMed = pointFromApi({ coordinates: { lat: 48.85, lon: 2.35 }, daily: [] });
		expect(withoutMed.mediumHourly).toEqual([]);

		const t0 = 1795400000;
		const withMed = pointFromApi({
			coordinates: { lat: 48.85, lon: 2.35 },
			daily: [],
			medium_hourly: [
				{
					time_utc: t0 + 10800,
					temp_c: 11.2,
					precipitation_mm: 0.4,
					wind_kmh: 18,
					wind_gust_kmh: 32,
					wind_deg: 210,
					weather_code: 3,
					is_day: true
				},
				{
					time_utc: t0,
					temp_c: 13.5,
					precipitation_mm: 0,
					wind_kmh: 12,
					wind_gust_kmh: 22,
					wind_deg: 190,
					weather_code: 2,
					is_day: true
				}
			]
		});
		expect(withMed.mediumHourly?.map((h) => h.t)).toEqual([t0, t0 + 10800]);
		expect(withMed.mediumHourly?.[0]).toMatchObject({ tempC: 13.5, windGustKmh: 22, weatherCode: 2 });
		expect(withMed.mediumHourly?.[1]).toMatchObject({ tempC: 11.2, precipMm: 0.4, windDeg: 210 });
	});
});
