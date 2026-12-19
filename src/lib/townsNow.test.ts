import { describe, expect, it } from 'vitest';
import { cellKey, rainShown } from './townWeather';
import { snapToGrid } from './near';
import { TOWNS_NOW_MAX_AGE_S, townNowReading, townsNowFromApi, townsNowReadings } from './townsNow';

// 2026-12-18 12:00 UTC.
const NOW = Date.UTC(2026, 11, 18, 12) / 1000;

/** The fields of `GET /v1/towns/weather` as the API gives them today, `rain_3h_mm` added at the end. */
const FIELDS = [
	'id',
	'name',
	'name_fr',
	'country',
	'lat',
	'lon',
	'population',
	'source',
	'time_utc',
	'temp_c',
	'weather_code',
	'is_day',
	'wind_kmh',
	'wind_dir_deg',
	'gust_kmh',
	'rain_1h_mm',
	'rain_3h_mm'
];

/** A town of the API's list: what it gives for a town, with `over` replacing some values by field name. */
function town(over: Record<string, unknown> = {}, fields: string[] = FIELDS): unknown[] {
	const base: Record<string, unknown> = {
		id: 'fr-paris',
		name: 'Paris',
		name_fr: 'Paris',
		country: 'FR',
		lat: 48.8566,
		lon: 2.3522,
		population: 2_165_423,
		source: 'meteofrance',
		time_utc: NOW - 600,
		temp_c: 9.4,
		weather_code: 61,
		is_day: true,
		wind_kmh: 12.5,
		wind_dir_deg: 250,
		gust_kmh: 20.1,
		rain_1h_mm: 0.3,
		rain_3h_mm: 1.4,
		...over
	};
	return fields.map((f) => base[f] ?? null);
}

function body(towns: unknown[][], over: Record<string, unknown> = {}, fields: string[] = FIELDS) {
	return {
		status: 'ok',
		generated_utc: NOW - 300,
		generated_at: '2026-12-18T11:55:00Z',
		stale: false,
		count: towns.length,
		read_count: towns.length,
		grid_deg: 0.05,
		fields,
		units: {},
		sources: {},
		towns,
		note: 'A note.',
		attribution: 'Weather: Météo-France, Open-Meteo.',
		...over
	};
}

describe('the cell of a town of the API list', () => {
	// What `snap_to_grid` of the API gives (Python's round, a half to the even number), where JavaScript's Math.round differs for
	// 22 of the 2,165 towns of the list on 2026-12-18 (1,933 cells of the API, 1,937 by the page's rounding).
	it.each([
		[23.725, 23.7],
		[-1.475, -1.5],
		[10.625, 10.6],
		[0.025, 0],
		[-0.025, 0],
		[0.075, 0.05],
		[48.8566, 48.85]
	])('works out %s as the API does: %s', (value, node) => {
		expect(snapToGrid({ lat: value, lon: 0 }).lat).toBe(node);
		expect(snapToGrid({ lat: 0, lon: value }).lon).toBe(node);
	});

	it('wraps a longitude past 180 and keeps the latitude within -90 and 90, as the API does', () => {
		expect(snapToGrid({ lat: 90.02, lon: 180.04 })).toEqual({ lat: 90, lon: -179.95 });
		expect(snapToGrid({ lat: -90.02, lon: -180.04 })).toEqual({ lat: -90, lon: 179.95 });
	});

	it("puts a town on the cell of the API, not on the page's own rounding", () => {
		const answer = townsNowFromApi(
			body([town({ lat: 43.49, lon: -1.475 }), town({ id: 'x', lat: 23.725, lon: 90.4 })]),
			NOW
		);
		if (!answer.usable) throw new Error('not usable');
		const row = (i: number) => Object.fromEntries(answer.fields.map((f, k) => [f, answer.towns[i][k]]));
		expect([row(0).lat, row(0).lon]).toEqual([43.5, -1.5]);
		expect([row(1).lat, row(1).lon]).toEqual([23.7, 90.4]);
		// And what the page looks it up with is that cell.
		expect([...townsNowReadings(answer).keys()]).toEqual([
			cellKey({ lat: 43.5, lon: -1.5 }),
			cellKey({ lat: 23.7, lon: 90.4 })
		]);
	});

	it('takes the cell the API publishes (`grid_lat`, `grid_lon`) over any rounding of its own', () => {
		const withGrid = [...FIELDS, 'grid_lat', 'grid_lon'];
		const answer = townsNowFromApi(
			body([town({ grid_lat: 43.55, grid_lon: -1.45 }, withGrid)], {}, withGrid),
			NOW
		);
		if (!answer.usable) throw new Error('not usable');
		expect([answer.towns[0][0], answer.towns[0][1]]).toEqual([43.55, -1.45]);
	});

	it("does not read an API on another grid than the page's 0.05°", () => {
		expect(townsNowFromApi(body([town()], { grid_deg: 0.1 }), NOW)).toEqual({
			usable: false,
			reason: 'unreadable'
		});
	});

	it('does not read an answer that does not say its grid, or says it with something that is not a number', () => {
		const noGrid = body([town()]) as Record<string, unknown>;
		delete noGrid.grid_deg;
		for (const answer of [
			noGrid,
			body([town()], { grid_deg: null }),
			body([town()], { grid_deg: '0.05' }),
			body([town()], { grid_deg: Number.NaN })
		])
			expect(townsNowFromApi(answer, NOW)).toEqual({ usable: false, reason: 'unreadable' });
		expect(townsNowFromApi(body([town()], { grid_deg: 0.05 }), NOW).usable).toBe(true);
	});
});

describe('the snapshot of the towns as the site serves it', () => {
	it('reads each value by the name of its field, in whatever order and with whatever more the API gives', () => {
		const shuffled = [...FIELDS].reverse();
		const a = townsNowFromApi(body([town({}, shuffled)], {}, shuffled), NOW);
		const b = townsNowFromApi(body([town()]), NOW);
		expect(a).toEqual(b);
		expect(b).toMatchObject({
			usable: true,
			generatedUtc: NOW - 300,
			attribution: 'Weather: Météo-France, Open-Meteo.'
		});
		if (!b.usable) throw new Error('not usable');
		// The cell of the town (the node of the grid), its time and what a pill draws, nothing of the town's names or population.
		const row = Object.fromEntries(b.fields.map((f, i) => [f, b.towns[0][i]]));
		expect(row).toEqual({
			lat: 48.85,
			lon: 2.35,
			timeUtc: NOW - 600,
			tempC: 9.4,
			weatherCode: 61,
			isDay: true,
			windKmh: 12.5,
			windDeg: 250,
			gustKmh: 20.1,
			rain3hMm: 1.4
		});
	});

	it('keeps a value the source did not give as null: no zero, no default', () => {
		const answer = townsNowFromApi(
			body([
				town({
					weather_code: null,
					is_day: null,
					wind_kmh: null,
					wind_dir_deg: null,
					gust_kmh: null,
					rain_3h_mm: null
				})
			]),
			NOW
		);
		if (!answer.usable) throw new Error('not usable');
		const row = Object.fromEntries(answer.fields.map((f, i) => [f, answer.towns[0][i]]));
		expect(row).toMatchObject({
			tempC: 9.4,
			weatherCode: null,
			isDay: null,
			windKmh: null,
			windDeg: null,
			gustKmh: null,
			rain3hMm: null
		});
	});

	it('leaves out a town with no temperature, no time or an old reading: its cell is read as before', () => {
		const answer = townsNowFromApi(
			body([
				town({ id: 'a', lat: 48.85, lon: 2.35 }),
				town({ id: 'b', lat: 45.76, lon: 4.83, temp_c: null }),
				town({ id: 'c', lat: 43.3, lon: 5.37, time_utc: null }),
				town({ id: 'd', lat: 44.84, lon: -0.58, time_utc: NOW - TOWNS_NOW_MAX_AGE_S - 1 }),
				town({ id: 'e', lat: 47.22, lon: -1.55, time_utc: NOW - TOWNS_NOW_MAX_AGE_S })
			]),
			NOW
		);
		if (!answer.usable) throw new Error('not usable');
		expect(answer.towns.map((r) => [r[0], r[1]])).toEqual([
			[48.85, 2.35],
			[47.2, -1.55]
		]);
	});

	it('gives a cell once, the first town of it standing (the most populated)', () => {
		const answer = townsNowFromApi(
			body([
				town({ id: 'a', lat: 48.8566, lon: 2.3522, temp_c: 9 }),
				town({ id: 'b', lat: 48.8601, lon: 2.3499, temp_c: 11 })
			]),
			NOW
		);
		if (!answer.usable) throw new Error('not usable');
		expect(answer.towns).toHaveLength(1);
		expect(answer.towns[0][3]).toBe(9);
	});

	it('invents no date: an answer the API did not date has none', () => {
		const answer = townsNowFromApi(body([town()], { generated_utc: null }), NOW);
		expect(answer).toMatchObject({ usable: true, generatedUtc: null });
	});

	it('is not usable, and says why, when the API has no fresh answer or not the rain of 3 hours', () => {
		const noRain = FIELDS.filter((f) => f !== 'rain_3h_mm');
		expect(townsNowFromApi(body([town({}, noRain)], {}, noRain), NOW)).toEqual({
			usable: false,
			reason: 'no_rain_3h'
		});
		expect(townsNowFromApi(body([town()], { stale: true }), NOW)).toEqual({ usable: false, reason: 'stale' });
		expect(townsNowFromApi(body([town()], { status: 'pending' }), NOW)).toEqual({
			usable: false,
			reason: 'not_ok'
		});
		expect(townsNowFromApi(body([town()], { status: 'not_configured' }), NOW)).toEqual({
			usable: false,
			reason: 'not_ok'
		});
		expect(townsNowFromApi(body([]), NOW)).toEqual({ usable: false, reason: 'empty' });
		expect(townsNowFromApi(body([town({ temp_c: null })]), NOW)).toEqual({ usable: false, reason: 'empty' });
		for (const junk of [null, 'x', 42, {}, { fields: [], towns: 3 }])
			expect(townsNowFromApi(junk, NOW)).toEqual({ usable: false, reason: 'unreadable' });
		const noPlace = FIELDS.filter((f) => f !== 'lat');
		expect(townsNowFromApi(body([town({}, noPlace)], {}, noPlace), NOW)).toEqual({
			usable: false,
			reason: 'unreadable'
		});
	});
});

describe('what a pill shows of a row of the snapshot', () => {
	const fields = [
		'lat',
		'lon',
		'timeUtc',
		'tempC',
		'weatherCode',
		'isDay',
		'windKmh',
		'windDeg',
		'gustKmh',
		'rain3hMm'
	];

	it('draws the sky, the temperature, the rain of 3 hours and a strong gust', () => {
		const r = townNowReading([48.85, 2.35, NOW, 9.4, 61, true, 34, 290, 58, 1.4], fields)!;
		expect(r).toMatchObject({
			kind: 'pluie',
			temp: 9.4,
			tempMin: null,
			rainMm: 1.4,
			wind: 58,
			windDeg: 290,
			day: true
		});
		expect(rainShown(r)).toBe(true);
	});

	it('draws the night icon at night, and nothing of a wind that is not strong', () => {
		const r = townNowReading([48.85, 2.35, NOW, 3, 0, false, 12, 90, 25, 0], fields)!;
		expect(r.day).toBe(false);
		expect(r.kind).not.toBe('soleil');
		expect(r.wind).toBeNull();
		expect(rainShown(r)).toBe(false);
	});

	it('shows the mean wind when there is no gust and it is strong, and the gust alone when it is', () => {
		expect(townNowReading([0, 0, NOW, 5, 3, true, 40, 10, null, 0], fields)!.wind).toBe(40);
		expect(townNowReading([0, 0, NOW, 5, 3, true, null, 10, 50, 0], fields)!.wind).toBe(50);
	});

	it('draws what it knows and nothing it does not: a missing code, rain or wind is absent, not a number', () => {
		const r = townNowReading([48.85, 2.35, NOW, 9.4, null, null, null, null, null, null], fields)!;
		expect(r.kind).toBeNull();
		expect(r.wind).toBeNull();
		expect(r.windDeg).toBeNull();
		expect(rainShown(r)).toBe(false);
	});

	it('keeps a rain the API did not give unknown, not zero, up to the drawing', () => {
		const r = townNowReading([48.85, 2.35, NOW, 9.4, 61, true, 10, 90, 15, null], fields)!;
		expect(r.rainMm).toBeNull();
		expect(rainShown(r)).toBe(false);
	});

	it('does not take a day or night the API did not give for day: the Sun at the cell at the time of the row says', () => {
		// 2026-12-18 00:00 UTC is night in Paris, 12:00 UTC is day.
		const midnight = Date.UTC(2026, 11, 18, 0) / 1000;
		const night = townNowReading([48.85, 2.35, midnight, 3, 0, null, 10, 90, 15, 0], fields)!;
		expect(night.day).toBe(false);
		expect(night.kind).toBe('lune');
		const noon = townNowReading([48.85, 2.35, NOW, 9, 0, null, 10, 90, 15, 0], fields)!;
		expect(noon.day).toBe(true);
		expect(noon.kind).toBe('soleil');
		// Without the time of the row, a sky that is drawn differently by night has no icon; one drawn the same keeps it.
		const noTime = ['lat', 'lon', 'tempC', 'weatherCode'];
		expect(townNowReading([48.85, 2.35, 9, 0], noTime)).toMatchObject({ day: null, kind: null, temp: 9 });
		expect(townNowReading([48.85, 2.35, 9, 3], noTime)).toMatchObject({ day: null, kind: 'couvert' });
	});

	it('draws no pill for a row without a temperature, and reads the same row in another order of fields', () => {
		expect(townNowReading([48.85, 2.35, NOW, null, 61, true, 1, 1, 1, 1], fields)).toBeNull();
		const other = ['rain3hMm', 'tempC', 'weatherCode', 'lat', 'lon'];
		expect(townNowReading([2.2, 9.4, 61, 48.85, 2.35], other)).toMatchObject({
			temp: 9.4,
			rainMm: 2.2,
			kind: 'pluie'
		});
	});

	it('keys the readings by the cell of the weather grid, as the page looks a town up', () => {
		const answer = townsNowFromApi(
			body([town({ lat: 48.8566, lon: 2.3522 }), town({ id: 'lyon', lat: 45.764, lon: 4.8357, temp_c: 7 })]),
			NOW
		);
		const readings = townsNowReadings(answer);
		expect([...readings.keys()].sort()).toEqual(['45.75,4.85', '48.85,2.35']);
		// A town of the base map a little off the town of the list falls in the same cell, or it is not covered.
		expect(readings.get(cellKey({ lat: 48.86, lon: 2.34 }))?.reading.temp).toBe(9.4);
		expect(readings.get(cellKey({ lat: 48.86, lon: 2.34 }))?.timeUtc).toBe(NOW - 600);
		expect(readings.get(cellKey({ lat: 48.9, lon: 2.35 }))).toBeUndefined();
		expect(townsNowReadings({ usable: false, reason: 'stale' }).size).toBe(0);
	});
});
