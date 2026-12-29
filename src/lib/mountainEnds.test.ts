import { readFileSync, writeFileSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import { holdDictionaries } from './i18n';
import en from './i18n/en.js';
import fr from './i18n/fr.js';
import { mountainFall, type EndHour, type MountainEnds, type RadarNow } from './mountainEnds';
import { between, momentOf, weatherOf, withFall, type SnowAbove } from './scene/light';
import { altitudesSeen, readMountain, seenAt } from './scene/relief';
import { SCENES } from './scene/scenes';
import { mountainEndsFromApi } from './transform';
import { skyLabel } from './weather';

holdDictionaries({ fr, en });

// The Android app draws the snow of the summits over the rain of the village by the same rules (`DrawnScenes.snowAbove`). Both are
// checked against `e2e/fixtures/mountain-falls.json`: a rule changed here is changed there too, and the figures written again with
// `UPDATE_SCENES=1 npx vitest run src/lib/mountainEnds.test.ts`.
const FIXTURE = new URL('../../e2e/fixtures/mountain-falls.json', import.meta.url);
const T = 1_798_542_000;
const round = (v: number, digits: number) => Number(v.toFixed(digits)) + 0;

type End = [code: number | null, tempC: number | null, mm: number | null];
const endOf = ([weatherCode, tempC, precipMm]: End): EndHour => ({ weatherCode, tempC, precipMm });
/** The hour of an area at 1,031 to 2,476 m (La Clusaz), read at 1,050 and at 2,500 m. */
const endsOf = (top: End, foot: End, isoM: number | null): MountainEnds => ({
	footM: 1031,
	topM: 2476,
	readFootM: 1050,
	readTopM: 2500,
	hours: [{ t: T, top: endOf(top), foot: endOf(foot), isoM }]
});
/** What is drawn of an hour, and what is said of it, its code being that of the foot. */
function shown(top: End, foot: End, isoM: number | null, radar: RadarNow | null = null) {
	const fall = mountainFall('fr', endsOf(top, foot, isoM), T, foot[0], radar),
		code = fall ? fall.code : foot[0],
		sky = weatherOf({ code: foot[0], mm: foot[2], windKmh: 10 }),
		weather = fall ? withFall(sky, fall) : sky,
		words = code == null ? 'Ciel non connu' : skyLabel('fr', code);
	return { weather, code, words: fall ? fall.said(words) : words, bare: fall ? fall.said('{sky}') : '{sky}' };
}

const TOPS: End[] = [
	[73, -7, 2.7],
	[71, 0.4, 0.2],
	[75, 2.4, 1.2],
	[61, 2.4, 1.2],
	[3, -7, 0],
	[95, -2, 4],
	[66, -1, 1.5],
	[56, -1, 0.05]
];
const FEET: End[] = [
	[63, 3.1, 2.7],
	[51, 0.6, 0.3],
	[73, 2.2, 1.5],
	[63, -1.5, 0.8],
	[95, 6, 5.5],
	[2, 4, 0],
	[66, -1, 1.5],
	[56, 0.5, 0.2],
	[66, -1, 0.05],
	[63, 4, null]
];
const ISOS = [null, 600, 1540, 2100, 2900];
const DRY: RadarNow = { wet: false, mmH: 0 },
	WET: RadarNow = { wet: true, mmH: 1.2 };
/** The hour under way: the codes are those of now, which the API set by the radar; the amounts are the forecast's. */
const NOW: [RadarNow, top: End, foot: End][] = [
	[DRY, [73, -7, 1], [3, 4, 1]],
	[DRY, [73, -7, null], [3, 4, null]],
	// The snow and the drizzle a radar misses stay the model's.
	[DRY, [73, -7, 0.4], [71, -1, 0.3]],
	[DRY, [73, -7, 0.4], [51, 4, 0.3]],
	[DRY, [73, -7, 0.4], [66, -1, 0.05]],
	[DRY, [66, -1, 0.3], [3, 4, 0.2]],
	[WET, [73, -7, 0.2], [63, 4, 0]],
	[WET, [73, -7, 0], [63, 4, 0.2]],
	[WET, [73, -7, null], [61, 4, null]],
	[WET, [63, 3.5, 0], [63, 5, 0]],
	[WET, [73, -7, 2], [66, -1, 0]]
];

function figure(top: End, foot: End, isoM: number | null, radar: RadarNow | null = null) {
	const { weather, code, bare } = shown(top, foot, isoM, radar),
		{ cloud, rain, snow, storm, snowAbove } = weather;
	return {
		...(radar && { radar }),
		top,
		foot,
		isoM,
		cloud,
		rain,
		snow,
		storm,
		above: snowAbove ? [snowAbove.mm, round(snowAbove.fromM, 3)] : null,
		// Its sky is named by each in its own words.
		code,
		words: bare
	};
}
function figures() {
	return {
		hours: TOPS.flatMap((top) => FEET.flatMap((foot) => ISOS.map((isoM) => figure(top, foot, isoM)))),
		now: NOW.map(([radar, top, foot]) => figure(top, foot, 1540, radar)),
		seen: Object.fromEntries(
			SCENES.map((s) => {
				const raw = gunzipSync(readFileSync(new URL(`./scene/data/${s.file}.bin`, import.meta.url)));
				const seen = altitudesSeen(
					readMountain(raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength) as ArrayBuffer)
				);
				return [
					s.file,
					[0, 800, 1234, 1540, 2000, 2450, 3100, 5000].map((m) => [m, round(seenAt(seen, m), 4)])
				];
			})
		)
	};
}

it('is drawn and said as in the Android app', () => {
	const now = figures();
	if (process.env.UPDATE_SCENES)
		writeFileSync(
			FIXTURE,
			`{\n"hours": [\n${now.hours.map((h) => JSON.stringify(h)).join(',\n')}\n],\n"now": [\n${now.now.map((h) => JSON.stringify(h)).join(',\n')}\n],\n"seen": ${JSON.stringify(now.seen)}\n}\n`
		);
	expect(now).toEqual(JSON.parse(readFileSync(FIXTURE, 'utf-8')));
});

describe('snow on the summits and not on the village', () => {
	it('is added to the rain of the village, from the isotherm up', () => {
		const { weather, words } = shown([73, -4, 2.7], [63, 3.1, 1.2], 1540);
		expect(weather).toEqual({
			...weatherOf({ code: 63, mm: 1.2, windKmh: 10 }),
			snowAbove: { mm: 2.7, fromM: 1540, share: 1 }
		});
		expect(words).toBe('Neige en haut, pluie au pied');
	});

	it('is added to a dry sky, whose words stay', () => {
		const { weather, words } = shown([73, -7, 0.2], [3, 4, 0], null);
		expect([weather.rain, weather.snow]).toEqual([0, 0]);
		expect(weather.snowAbove).toEqual({ mm: 0.5, fromM: (1031 + 2476) / 2, share: 1 });
		expect(words).toBe('Couvert, neige en haut');
	});

	it('leaves the drawing as it is where the same falls everywhere, and where it does not snow on the top alone', () => {
		const snow: End = [73, -7, 1.5],
			rain: End = [61, 5, 1.5],
			none: End = [3, -7, 0];
		for (const [top, foot] of [
			[snow, snow],
			[rain, rain],
			[none, snow],
			[none, rain],
			[none, none]
		]) {
			const { weather, words } = shown(top, foot, 1540);
			expect(weather).toEqual(weatherOf({ code: foot[0], mm: foot[2], windKmh: 10 }));
			expect(words).toBe(skyLabel('fr', foot[0]!));
		}
	});

	it('says what falls on the village, not at the altitude the page is read at', () => {
		// Read at 3,135 m, above the village of La Grave: snow there, rain on the roofs.
		const fall = mountainFall('en', endsOf([73, -9, 2], [61, 4, 1.4], null), T, 73)!;
		expect(fall.code).toBe(63);
		expect(fall.said('Rain')).toBe('Snow up high, rain at the base');
		expect(withFall(weatherOf({ code: 73, mm: 2, windKmh: 10 }), fall)).toMatchObject({ rain: 1.4, snow: 0 });
		// A storm is never left out.
		const storm = mountainFall('en', endsOf([73, -9, 2], [95, 4, 1.4], null), T, 95)!;
		expect(storm.said('Storm')).toBe('Storm, snow up high');
	});

	it('says nothing it does not know', () => {
		const ends = endsOf([73, -7, 1], [63, 4, 1], 1540);
		expect(mountainFall('fr', null, T, 63)).toBeNull();
		// Past the hours read, and an hour that has not the kind of what falls.
		expect(mountainFall('fr', ends, T + 3600, 63)).toBeNull();
		expect(mountainFall('fr', endsOf([null, null, 1], [63, 4, 1], 1540), T, 63)).toBeNull();
		// An amount that is not given is not a dry hour.
		expect(mountainFall('fr', endsOf([73, -7, null], [63, 4, 1], 1540), T, 63)).toBeNull();
		expect(mountainFall('fr', endsOf([73, -7, 1], [63, 4, null], 1540), T, 63)).toBeNull();
	});

	it('never passes freezing rain for snow', () => {
		const foot = shown([73, -7, 1], [66, -1, 1.5], null);
		expect(foot.words).toBe('Pluie verglaçante, neige en haut');
		expect([foot.weather.rain, foot.weather.snow, foot.code]).toEqual([1.5, 0, 66]);
		expect(shown([66, -1, 1.5], [63, 4, 1], null).words).toBe('Pluie, pluie verglaçante en haut');
		expect(shown([66, -1, 1.5], [66, -1, 1.5], null).words).toBe('Pluie verglaçante');
		// Little of it is enough, even none by the rounded amounts: its code is not erased, at the foot nor at the top.
		for (const mm of [0.05, 0]) {
			const trace = shown([73, -7, 1], [66, -1, mm], null);
			expect(trace.words).toBe('Pluie verglaçante, neige en haut');
			expect([trace.weather.rain, trace.weather.snowAbove?.mm, trace.code]).toEqual([0.3, 1, 66]);
			expect(shown([66, -1, mm], [3, 4, 0], null).words).toBe('Couvert, pluie verglaçante en haut');
		}
		// Nor by a radar that sees nothing, where the page reads another code higher up.
		expect(mountainFall('fr', endsOf([73, -7, 1], [66, -1, 0.05], null), T, 3, DRY)?.code).toBe(66);
		// At the altitude the page reads and not at the foot: its code stays the only word of it.
		expect(mountainFall('fr', endsOf([73, -7, 1], [63, 4, 1], null), T, 66)).toBeNull();
	});

	it('lets the radar say whether something falls now', () => {
		// Dry: the API took the rain of the forecast back, but not its amount.
		const dry = shown([73, -7, 1], [3, 4, 1], 1540, DRY);
		expect(dry.words).toBe('Couvert');
		expect(dry.weather).toEqual(weatherOf({ code: 3, mm: 1, windKmh: 10 }));
		// Read higher up by the page, where the model has snow (La Grave, 3,135 m): nothing is known to fall at either end, so the
		// drawing and its words stay those of that altitude, its snow falling on the village too.
		expect(mountainFall('fr', endsOf([73, -7, 1], [3, 4, 1], 1540), T, 73, DRY)).toBeNull();
		// Wet, and nothing forecast at the foot.
		const wet = shown([73, -7, 0.2], [63, 4, 0], 1540, WET);
		expect(wet.words).toBe('Neige en haut, pluie au pied');
		expect([wet.weather.rain, wet.weather.snowAbove?.mm]).toEqual([1.2, 0.5]);
	});

	it('comes, goes and moves with the hours', () => {
		const at = (mm: number, fromM: number): SnowAbove => ({ mm, fromM, share: 1 });
		const low = at(2, 1400),
			high = at(4, 2000);
		const moment = (snowAbove?: SnowAbove) =>
			momentOf({ lat: 45.9, lon: 6.4 }, T, 3600, {
				...weatherOf({ code: 61, mm: 1, windKmh: 10 }),
				...(snowAbove && { snowAbove })
			});
		const quarter = (from?: SnowAbove, to?: SnowAbove) =>
			between({ lat: 45.9, lon: 6.4 }, moment(from), moment(to), 0.25).weather.snowAbove;
		expect(quarter(low, high)).toEqual(at(2.5, 1550));
		expect(quarter(low)).toEqual({ ...low, share: 0.75 });
		expect(quarter(undefined, high)).toEqual({ ...high, share: 0.25 });
		expect(quarter()).toBeUndefined();
		// The light is that of the village: this snow changes nothing of it.
		expect(moment(low).light).toEqual(moment().light);
	});
});

describe('the answer of `/v1/points` at the top and at the foot', () => {
	const iso = (t: number) => new Date(t * 1000).toISOString();
	const hour = (t: number, temp_c: number, weather_code: number, more = {}) => ({
		time_utc: iso(t),
		temp_c,
		weather_code,
		precipitation_mm: 1,
		freezing_level_m: 1600,
		...more
	});
	const body = {
		server_utc: T + 600,
		places: [
			{
				elevation_m: 2500,
				current: { temp_c: -6.4, weather_code: 75 },
				hourly: [hour(T, -5, 73), hour(T + 3600, -5, 73)]
			},
			{ elevation_m: 1050, current: null, hourly: [hour(T, 3, 63), hour(T + 7200, 3, 63)] }
		]
	};
	const area = { footM: 1031, topM: 2476 };

	it('joins the two ends by their hours, the one under way as it is now', () => {
		expect(mountainEndsFromApi(body, area)).toEqual({
			...area,
			readFootM: 1050,
			readTopM: 2500,
			hours: [
				{
					t: T,
					top: { tempC: -6.4, weatherCode: 75, precipMm: 1 },
					foot: { tempC: 3, weatherCode: 63, precipMm: 1 },
					isoM: 1600
				}
			]
		});
	});

	it('is nothing without both ends at their altitudes', () => {
		const [top, foot] = body.places;
		expect(mountainEndsFromApi({ ...body, places: [top] }, area)).toBeNull();
		expect(mountainEndsFromApi({ ...body, places: [top, { ...foot, hourly: [] }] }, area)).toBeNull();
		expect(mountainEndsFromApi({ ...body, places: [top, { ...foot, elevation_m: null }] }, area)).toBeNull();
	});
});
