import { describe, expect, it } from 'vitest';
import {
	beachKey,
	beachTides,
	beachTidesFromApi,
	franceZone,
	pillLine,
	placeSaid,
	snowAt,
	snowMark,
	tideMark,
	zoneOffset
} from './placeMarks';

const START = Date.UTC(2026, 11, 25, 18) / 1000;
/** Two curves as `GET /v1/beaches/tides` gives them: the Landes, and Nice, which hardly has a tide. */
const api = (over: Record<string, unknown> = {}) => ({
	status: 'ok',
	start_utc: START,
	end_utc: START + 54 * 3600,
	count: 4,
	curves: [
		[
			[-20, 0, -180],
			[360, 1, 200],
			[730, 0, -190],
			[1100, 1, 190]
		],
		[
			[-100, 0, -6],
			[280, 1, 8]
		]
	],
	fields: ['place_id', 'lat', 'lon', 'curve'],
	beaches: [
		['beach-hossegor', 43.664, -1.444, 0],
		['beach-capbreton', 43.641, -1.446, 0],
		['beach-lake', 43.68, -1.41, null],
		['beach-nice', 43.694, 7.26, 1]
	],
	attribution: 'Tide: test.',
	...over
});
const at = (h: number, m = 0) => START + h * 3600 + m * 60;
const HOSSEGOR = { lat: 43.664, lon: -1.444 };

describe('the tides of the beaches', () => {
	it('are served without the identifiers nor the beaches of lakes, whatever the order of the fields', () => {
		const answer = beachTidesFromApi(api());
		expect(answer).toMatchObject({ usable: true, startUtc: START, attribution: 'Tide: test.' });
		expect(answer.usable && answer.beaches).toEqual([
			[43.664, -1.444, 0],
			[43.641, -1.446, 0],
			[43.694, 7.26, 1]
		]);
		const turned = api({
			fields: ['curve', 'lon', 'lat', 'place_id'],
			beaches: api().beaches.map((row) => [...row].reverse())
		});
		expect(beachTidesFromApi(turned)).toEqual(answer);
	});

	it('are not usable from an older API or an answer of another shape', () => {
		for (const body of [
			null,
			'x',
			{ detail: 'Not Found' },
			api({ fields: ['place_id', 'curve'] }),
			api({ start_utc: null })
		])
			expect(beachTidesFromApi(body)).toEqual({ usable: false });
		expect(beachTides({ usable: false }).size).toBe(0);
	});

	it('leave out a beach whose curve is broken or missing, and invent none', () => {
		const answer = beachTidesFromApi(api({ curves: [[[0, 0, 'x']], [[0, 0, 1]]] }));
		expect(answer.usable && answer.beaches).toEqual([]);
	});
});

describe('the sea at a beach at an instant', () => {
	const of = beachTides(beachTidesFromApi(api()));
	const sea = (t: number, p = HOSSEGOR) => tideMark(of.get(beachKey(p)), t);

	it('rises from the low to the high water, then falls', () => {
		expect(sea(at(0, -20))).toEqual({ full: 0, rising: true, next: at(6) });
		expect(sea(at(2, 50))).toEqual({ full: 0.5, rising: true, next: at(6) });
		expect(sea(at(6))).toEqual({ full: 1, rising: false, next: at(12, 10) });
		const later = sea(at(8))!;
		expect(later.rising).toBe(false);
		expect(later.full).toBeGreaterThan(0.7);
	});

	it('is not told outside the curve, without one, nor where there is hardly any tide', () => {
		expect(sea(at(-1))).toBeNull();
		expect(sea(at(19))).toBeNull();
		expect(sea(NaN)).toBeNull();
		expect(sea(at(2), { lat: 43.68, lon: -1.41 })).toBeNull();
		expect(sea(at(2), { lat: 43.694, lon: 7.26 })).toBeNull();
	});

	it('is written with the hour of its next turn, on the clock of the beach', () => {
		const tide = sea(at(2))!; // the next high water at 00:00 UTC
		expect(pillLine('fr', { ...HOSSEGOR, tide })).toBe('haute 1\u00a0h');
		expect(pillLine('en', { ...HOSSEGOR, tide })).toBe('high 01:00');
		expect(pillLine('en', { lat: 16.2, lon: -61.5, tide })).toBe('high 20:00');
		expect(placeSaid('fr', { ...HOSSEGOR, tide })).toBe('la mer monte, haute à 1\u00a0h');
		expect(pillLine('fr', { ...HOSSEGOR, tide: sea(at(7)) })).toBe('basse 7\u00a0h\u00a010');
		expect(pillLine('fr', { ...HOSSEGOR, tide: null })).toBeNull();
		expect(placeSaid('fr', HOSSEGOR)).toBeNull();
	});
});

describe('the snow of a ski area', () => {
	const area = { snowModelStatus: 'available', snowFillRatio: 0.62, topDepthCm: 158 };
	const line = (over: object) => pillLine('fr', { lat: 46, lon: 6.7, snow: snowMark({ ...area, ...over }) });

	it('is its share of the slope and its depth at the top', () => {
		expect(snowMark(area)).toEqual({ fill: 0.62, topCm: 158 });
		expect(line({})).toBe('neige 1,6\u00a0m');
		expect(line({ topDepthCm: 35 })).toBe('neige 35\u00a0cm');
		expect(line({ topDepthCm: 0, snowFillRatio: 0 })).toBe('sans neige');
		expect(pillLine('en', { lat: 46, lon: 6.7, snow: snowMark(area) })).toBe('snow 1.6\u00a0m');
	});

	it('keeps its peaks without the depth for another day, then for a model that stopped, and is not drawn past 15 days', () => {
		const now = Date.UTC(2026, 11, 26, 12) / 1000;
		const mark = snowMark(area);
		const white = { fill: 0.62, topCm: null };
		expect(snowAt(mark, '2026-12-25', now, now)).toEqual(mark);
		expect(snowAt(mark, '2026-12-23', now, now + 6 * 3600)).toEqual(mark);
		expect(snowAt(mark, '2026-12-25', now, now + 20 * 3600)).toEqual(white);
		expect(snowAt(mark, '2026-12-25', now, null)).toEqual(white);
		expect(snowAt(mark, '2026-12-22', now, now)).toEqual(white);
		expect(snowAt(mark, '2026-12-11', now, now)).toEqual(white);
		for (const day of ['2026-12-10', null]) expect(snowAt(mark, day, now, now)).toBeNull();
		expect(snowAt(null, '2026-12-25', now, now)).toBeNull();
	});

	it('is said with the day of its model on a card', () => {
		const said = placeSaid('fr', { lat: 46, lon: 6.7, snow: { ...snowMark(area), day: '2026-12-16' } });
		expect(said).toBe('neige au sommet 1,6\u00a0m (modèle du 16 déc. 2026)');
	});

	it('is unknown outside the snow model, never bare', () => {
		for (const snowModelStatus of ['outside_coverage', 'unavailable']) {
			expect(snowMark({ ...area, snowModelStatus })).toEqual({ fill: null, topCm: null });
			expect(line({ snowModelStatus })).toBeNull();
		}
	});
});

describe('the clock of a beach of France', () => {
	it.each([
		['Biarritz', 43.48, -1.56, 'Europe/Paris', 1],
		['Bonifacio', 41.39, 9.16, 'Europe/Paris', 1],
		['Saint-Pierre-et-Miquelon', 46.78, -56.17, 'America/Miquelon', -3],
		['Saint-Martin', 18.07, -63.08, 'America/Martinique', -4],
		['Cayenne', 4.93, -52.3, 'America/Cayenne', -3],
		['Mayotte', -12.8, 45.2, 'Indian/Mayotte', 3],
		['La Réunion', -21.1, 55.3, 'Indian/Reunion', 4]
	])('%s', (_name, lat, lon, zone, hours) => {
		expect(franceZone(lat, lon)).toBe(zone);
		expect(zoneOffset(zone, START)).toBe(hours * 3600);
	});
});
