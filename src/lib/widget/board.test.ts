import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { holdDictionaries } from '../i18n';
import { pointFromApi } from '../transform';
import type { HourlyWeatherPoint, PointWeather } from '../types';
import {
	atNight,
	barHeight,
	boardPalette,
	dayColumns,
	friseColumns,
	glow,
	gustWritten,
	headTile,
	hourSlots,
	MEASURED_FOR_S,
	measuredNow,
	mix,
	pillWords,
	RAIN_BAR_MIN,
	rainBars,
	rainColour,
	rainFirst,
	rainHalfHour,
	rainHeadOf,
	rainMargin,
	windowSpan,
	aboutMinutes,
	rainNote,
	rainStrength,
	ratedPeak,
	snowAt,
	stepHeight,
	BOLT_PATH,
	stormColour,
	stormLevel,
	stormOfDay,
	tempColour,
	wmoKind,
	type RainStrength
} from './board';
import { fmt, friseSvg, hourLabel, iconSvg } from './boardArt';
import { strengthWords } from './text';
import { contrast, readableOn } from './stripTones';
import { ICON_BOX, ICONS } from './familyIcons';
import type { VigilanceView } from './model';

const root = join(import.meta.dirname, '..', '..', '..');
const fixture = (name: string) => JSON.parse(readFileSync(join(root, 'e2e', 'fixtures', name), 'utf-8'));

// A place in Bordeaux (UTC+1 in November) at 14:10 local, with hours from 14:00 and a rain of the hour by PIAF.
const OFFSET = 3600;
const MIDNIGHT = Date.parse('2026-11-27T00:00:00Z') / 1000 - OFFSET;
const NOW = MIDNIGHT + 14 * 3600 + 10 * 60;

const hour = (i: number, over: Partial<HourlyWeatherPoint> = {}): HourlyWeatherPoint => ({
	t: MIDNIGHT + (14 + i) * 3600,
	tempC: 12 - i * 0.25,
	feelsLikeC: null,
	dewPointC: null,
	precipMm: i === 1 ? 0.4 : i === 2 ? 0.8 : 0,
	precipProbPct: i < 4 ? 60 : 10,
	windKmh: 20 + i,
	windGustKmh: 40 + i,
	windDeg: 250,
	cloudCoverPct: 80,
	cloudLowPct: null,
	cloudMidPct: null,
	cloudHighPct: null,
	pressureHpa: null,
	uvIndex: null,
	shortwaveWm2: null,
	weatherCode: i === 2 ? 61 : 3,
	isDay: 14 + i < 17 || 14 + i > 31,
	...over
});

const place = (over: Partial<PointWeather> = {}): PointWeather => {
	const base = pointFromApi(fixture('point.json'));
	return {
		...base,
		utcOffsetS: OFFSET,
		generated: NOW - 60,
		hourly: Array.from({ length: 30 }, (_, i) => hour(i)),
		daily: [
			'2026-11-26',
			'2026-11-27',
			'2026-11-28',
			'2026-11-29',
			'2026-11-30',
			'2026-12-01',
			'2026-12-02'
		].map((date, i) => ({
			date,
			code: [3, 61, 2, 0, 80, 3, 3][i],
			tminC: 4 + i,
			tmaxC: 11 + i,
			rainMm: [0, 6.5, 0.2, 0, 12, 0, 0][i],
			rainProbabilityPct: null,
			windMaxKmh: 30,
			uvMax: null
		})),
		rain: {
			stepMinutes: 15,
			mmPerStep: [0, 0.2, 0.4, 0.1],
			expected60: true,
			maxMmH: 2.5,
			attribution: 'Météo-France (PIAF)',
			// The first step started at 14:08: it is in progress, none is over.
			startUtc: MIDNIGHT + 14 * 3600 + 8 * 60,
			rate5mMmH: [0, 0, 0, 0, 0, 0, 0, 0, 0.4, 1.2, 2.5, 0.8]
		},
		...over
	};
};

describe('the icons of the family', () => {
	it('are the drawings of the Home Assistant card, the Meridien set', () => {
		const card = readFileSync(join(root, 'static', 'ha-card', 'vigie-card.js'), 'utf-8');
		const a = card.indexOf('const ICON_SETS = ');
		const b = card.indexOf('// </icons>');
		const literal = card
			.slice(a + 'const ICON_SETS = '.length, b)
			.trim()
			.replace(/;$/, '');
		const sets = new Function(`return (${literal});`)() as {
			meridien: { box: string; icons: Record<string, string> };
		};
		expect(ICON_BOX).toBe(sets.meridien.box);
		expect({ ...ICONS }).toEqual(sets.meridien.icons);
	});

	it('are coloured by the palette and get ids of their own for their masks', () => {
		const P = boardPalette('dark');
		const one = iconSvg(P, 'lune', 22),
			two = iconSvg(P, 'lune', 22);
		expect(one).toContain(`color="${P.icon.moon}"`);
		expect(one).not.toContain('@');
		const id = (s: string) => /mask id="([^"]+)"/.exec(s)?.[1];
		expect(id(one)).not.toBe(id(two));
		expect(iconSvg(P, null, 22)).toBe('');
	});
});

describe('the sky', () => {
	it('picks the icon of a weather code as the card does, and its night drawing', () => {
		expect(wmoKind(0)).toBe('soleil');
		expect(wmoKind(2)).toBe('eclaircies');
		expect(wmoKind(65)).toBe('pluie_forte');
		expect(wmoKind(81)).toBe('averses');
		expect(wmoKind(99)).toBe('orage_grele');
		expect(wmoKind(null)).toBeNull();
		expect(atNight('soleil', false)).toBe('lune');
		expect(atNight('pluie', false)).toBe('pluie');
		expect(atNight('soleil', true)).toBe('soleil');
		for (let code = 0; code <= 99; code++) {
			const kind = wmoKind(code);
			if (kind) expect(ICONS[kind]).toBeTruthy();
		}
	});

	it('tints a column grey to gold with its sun, navy at night', () => {
		const P = boardPalette('dark');
		const sunny = glow(P, 0.9, true),
			grey = glow(P, 0, true),
			dark = glow(P, null, false);
		expect(sunny).toHaveLength(3);
		expect(sunny[0].colour).not.toBe(grey[0].colour);
		expect(dark[0].colour).toContain('111,143,224');
	});

	it('colours a temperature from the one table of the card, the frost apart, readable where it is written', () => {
		const P = boardPalette('dark'),
			L = boardPalette('light');
		// Worked out apart (the card's marks, mixed, then made to read at 4.5:1 on the grounds of the theme).
		expect(tempColour(P, 12)).toBe('#dae2ff');
		expect(tempColour(P, 1)).toBe('#6d97ff');
		expect(tempColour(P, 0)).toBe('#d4c6ff');
		expect(tempColour(P, -20)).toBe('#d86bf2');
		expect(tempColour(P, 50).toLowerCase()).toBe('#ff6666');
		// On the columns, the widget's own grounds among them: the worst is a sunny column on the sky under its glass (#575d54).
		expect(tempColour(P, -20, 'column')).toBe('#efc4fa');
		expect(tempColour(L, 0)).toBe('#6d4fd1');
		expect(tempColour(L, 12)).toBe('#5a656a');
		expect(tempColour(L, 50).toLowerCase()).toBe('#be1e2d');
		// Frost is what is written « 0° » or below: 0.4 °C written « 0° » is frost, written « 0,4° » it takes the colour of 1 °C;
		// 0.6 °C is written « 1° »; « -0,4° » and « 0,0° » are frost.
		expect(tempColour(P, 0.4)).toBe(tempColour(P, 0));
		expect(tempColour(P, 0.6)).toBe(tempColour(P, 1));
		expect(tempColour(P, -0.4)).toBe(tempColour(P, 0));
		expect(tempColour(P, 0.04, 'page', 1)).toBe(tempColour(P, 0));
		expect(tempColour(P, 0.4, 'page', 1)).toBe(tempColour(P, 1));
		expect(tempColour(P, null)).toBe(P.t2);
	});
});

describe('the hours', () => {
	it('groups them by three from the current hour, as the card does', () => {
		const slots = hourSlots(place(), NOW, 3, 8);
		expect(slots).toHaveLength(8);
		expect(slots[0].ts).toBe(MIDNIGHT + 14 * 3600);
		expect(slots[0].temp).toBe(12);
		expect(slots[0].mm).toBeCloseTo(1.2);
		expect(slots[0].kind).toBe('pluie');
		expect(slots[0].chance).toBe(60);
		expect(slots[0].gust).toBe(42);
		expect(slots[0].deg).toBeCloseTo(250);
		expect(slots[1].day).toBe(false);
		expect(slots[1].sun).toBeNull();
	});

	it('gives six hour by hour, and none with fewer than four slots', () => {
		expect(hourSlots(place(), NOW, 1, 6)).toHaveLength(6);
		expect(hourSlots(place({ hourly: [hour(0), hour(1), hour(2)] }), NOW, 1, 6)).toEqual([]);
		expect(hourSlots(place({ hourly: null }), NOW, 3, 8)).toEqual([]);
	});

	it('writes the hours at the place, by its offset', () => {
		expect(hourLabel('fr', MIDNIGHT + 14 * 3600, OFFSET)).toBe('14 h');
		expect(hourLabel('en', MIDNIGHT + 14 * 3600, OFFSET)).toBe('14:00');
		expect(hourLabel('fr', MIDNIGHT + 14 * 3600 + 35 * 60, OFFSET)).toBe('14 h 35');
		expect(hourLabel('fr', MIDNIGHT + 14 * 3600, OFFSET, true)).toBe('14');
		expect(fmt('fr', 0.84, 1)).toBe('0,8');
		expect(fmt('en', 0.84, 1)).toBe('0.8');
		expect(fmt('fr', 12.4)).toBe('12');
	});
});

describe('the days', () => {
	it('start today at the place, the first one named so', () => {
		const days = dayColumns(place(), NOW, 'fr', 5);
		expect(days.map((d) => d.date)).toEqual([
			'2026-11-27',
			'2026-11-28',
			'2026-11-29',
			'2026-11-30',
			'2026-12-01'
		]);
		expect(days[0].name).toBe('Auj.');
		expect(days[1].name).toBe('Sam 28');
		expect(days[1].short).toBe('Sam');
		expect(dayColumns(place(), NOW, 'en', 5)[0].name).toBe('Today');
		expect(days[0].kind).toBe('pluie');
		expect(dayColumns(place({ daily: [] }), NOW, 'fr')).toEqual([]);
	});

	it('name no other day so when today has no temperature', () => {
		const cut = place({
			daily: place().daily.map((d) => (d.date === '2026-11-27' ? { ...d, tminC: null } : d))
		});
		expect(dayColumns(cut, NOW, 'fr', 3).map((d) => [d.name, d.today])).toEqual([
			['Sam 28', false],
			['Dim 29', false],
			['Lun 30', false]
		]);
		// After the box of the hour the columns start from tomorrow, which must not be taken off in the place of today.
		expect(friseColumns(cut, NOW, 'fr', 'days', 3, true).map((d) => d.name)).toEqual(['Sam', 'Dim', 'Lun']);
	});
});

describe('the rain of the hour', () => {
	it('reads the 5-minute rates from the start of the steps, and when the first rain comes', () => {
		const bars = rainBars(place(), NOW);
		expect(bars).toHaveLength(12);
		expect(bars[0].minutes).toBe(5);
		expect(bars[0].known).toBe(true);
		// The first wet step starts at 14:48: in 38 minutes.
		expect(rainFirst(bars, NOW)).toBe(38);
	});

	it('leaves out the steps already over, and counts from now when the answer does not say when they start', () => {
		const later = NOW + 20 * 60;
		expect(rainBars(place(), later)).toHaveLength(8);
		const older = place();
		older.rain = { ...older.rain!, startUtc: null, rate5mMmH: null };
		const bars = rainBars(older, NOW);
		expect(bars).toHaveLength(4);
		expect(bars[1].r).toBeCloseTo(0.8);
		expect(rainFirst(bars, NOW)).toBe(15);
	});

	it('says none for a dry hour and nothing without a nowcast', () => {
		const dry = place();
		dry.rain = { ...dry.rain!, rate5mMmH: new Array(12).fill(0) };
		expect(rainFirst(rainBars(dry, NOW), NOW)).toBe(-1);
		expect(rainFirst(rainBars(place({ rain: null }), NOW), NOW)).toBeNull();
	});

	// The rain of now as Météo-France's radar measured it (ADR 0082, 0100 and 0101 of vigie-api), as the card reads it
	// (`measuredNow`, `nowcastBars`): its latest image says the step of now, which in the steps is a forecast made before it.
	const measured = (over: Partial<NonNullable<PointWeather['rain']>>, rates?: number[]) => {
		const p = place();
		p.rain = {
			...p.rain!,
			...(rates ? { rate5mMmH: rates } : {}),
			wetNowSource: 'radar',
			radarUtc: NOW - 5 * 60,
			radarMmH: 0,
			radarNearMmH: 0,
			...over
		};
		return p;
	};

	it('makes the step of now wet where the radar measured rain, at the strongest class within 1 km', () => {
		const p = measured({ wetNow: true, radarMmH: 0.5, radarNearMmH: 4 });
		expect(measuredNow(p.rain, NOW)).toBe(true);
		const bars = rainBars(p, NOW);
		expect(bars[0].at).toBeLessThanOrEqual(NOW);
		expect(bars[0].r).toBe(4);
		expect(bars[0].noRate).toBeUndefined();
		// The steps after it are the forecast's.
		expect(bars.slice(1)).toEqual(rainBars(place(), NOW).slice(1));
		expect(rainFirst(bars, NOW, measuredNow(p.rain, NOW))).toBe(0);
		expect(rainNote(p, bars, NOW)).toEqual({ kind: 'strength', first: 'moderate', peak: 'moderate' });
		// The pixel of the place alone, when it is the strongest.
		expect(rainBars(measured({ wetNow: true, radarMmH: 2, radarNearMmH: 1 }), NOW)[0].r).toBe(2);
	});

	it('makes it wet with no rate known where the rain of now is a shower the radar saw within 5 km (P2, ADR 0100)', () => {
		// Neither the place nor 1 km around it has a class, and the step of the forecast is dry: wet at the first class, so that
		// it counts as rain, but with no rate (`noRate`, the card's): never a figure, never a strength.
		const p = measured({ wetNow: true, radarMmH: 0, radarNearMmH: 0 });
		const bars = rainBars(p, NOW);
		expect(bars[0]).toMatchObject({ r: 0.1, noRate: true });
		expect(bars.slice(1).some((b) => b.noRate)).toBe(false);
		expect(rainFirst(bars, NOW, measuredNow(p.rain, NOW))).toBe(0);
		// The peak and the strengths are those of the steps known, after it: « Il pleut / puis faible, puis modérée ».
		expect(ratedPeak(bars)).toBe(2.5);
		expect(rainNote(p, bars, NOW)).toEqual({
			kind: 'strength',
			first: 'light',
			peak: 'moderate',
			after: true
		});
		// Alone in the hour: « Il pleut » with no strength and no peak.
		const alone = measured({ wetNow: true, radarMmH: 0, radarNearMmH: 0 }, new Array(12).fill(0));
		const only = rainBars(alone, NOW);
		expect(only.filter((b) => b.r > 0)).toEqual([only[0]]);
		expect(only[0].noRate).toBe(true);
		expect(ratedPeak(only)).toBe(0);
		expect(rainNote(alone, only, NOW)).toBeNull();
		// A rate the steps already gave, or the radar within 1 km, is a rate known.
		const stepped = measured({ wetNow: true, radarMmH: 0, radarNearMmH: 0 }, [0.4, ...new Array(11).fill(0)]);
		expect(rainBars(stepped, NOW)[0].r).toBe(0.4);
		expect(rainBars(stepped, NOW)[0].noRate).toBeUndefined();
		expect(
			rainBars(measured({ wetNow: true, radarMmH: 0, radarNearMmH: 0.1 }), NOW)[0].noRate
		).toBeUndefined();
	});

	it('draws a step wet with no rate known as tall as the smallest bar of a rain, 2 px above a dry step', () => {
		const only = rainBars(
			measured({ wetNow: true, radarMmH: 0, radarNearMmH: 0 }, new Array(12).fill(0)),
			NOW
		);
		expect(RAIN_BAR_MIN).toBe(4);
		for (const h of [18, 22, 38, 40]) {
			expect(stepHeight(only[0], h)).toBe(RAIN_BAR_MIN);
			// Over the dry steps of 3 px of the widget's frise: 5 px, as the card's tile (5 over 3).
			expect(stepHeight(only[0], h, 3)).toBe(5);
			expect(stepHeight(only[0], h, 2)).toBe(RAIN_BAR_MIN);
			// The same step with a rate of 0.1 measured: a bar of a rain, taller than the mark.
			expect(stepHeight({ ...only[0], noRate: undefined }, h)).toBeGreaterThan(RAIN_BAR_MIN);
			// A dry step keeps its height, a wet one the bar's.
			expect(stepHeight(only[1], h, 3)).toBe(3);
			expect(stepHeight({ ...only[1], r: 2.5 }, h)).toBe(barHeight(2.5, h));
		}
	});

	it('keeps the stronger of the two where the steps already said more than the radar', () => {
		const p = measured(
			{ wetNow: true, radarMmH: 0.5, radarNearMmH: 0.5 },
			[3, 0, 0, 0, 0, 0, 0, 0, 0.4, 1.2, 2.5, 0.8]
		);
		expect(rainBars(p, NOW)[0].r).toBe(3);
	});

	it('makes the step of now dry where the radar measured none, whatever the steps said', () => {
		const p = measured({ wetNow: false }, [1.2, 0, 0, 0, 0, 0, 0, 0, 0.4, 1.2, 2.5, 0.8]);
		const bars = rainBars(p, NOW);
		expect(bars[0].r).toBe(0);
		expect(rainFirst(bars, NOW, measuredNow(p.rain, NOW))).toBe(38);
		// Without the radar, the same steps say it rains now.
		const steps = place();
		steps.rain = { ...steps.rain!, rate5mMmH: [1.2, 0, 0, 0, 0, 0, 0, 0, 0.4, 1.2, 2.5, 0.8] };
		expect(rainFirst(rainBars(steps, NOW), NOW)).toBe(0);
	});

	it('leaves the steps as they are when the radar was not read, or more than 20 minutes ago, or the steps said it', () => {
		const plain = rainBars(place(), NOW);
		const stale = measured({ wetNow: true, radarNearMmH: 4, radarUtc: NOW - MEASURED_FOR_S - 1 });
		expect(measuredNow(stale.rain, NOW)).toBeNull();
		expect(rainBars(stale, NOW)).toEqual(plain);
		// At 20 minutes exactly the image still says it.
		expect(measuredNow(measured({ wetNow: true, radarUtc: NOW - MEASURED_FOR_S }).rain, NOW)).toBe(true);
		// 20 minutes, as the card: an image of 21 minutes is not read, nor one of 59.
		expect(MEASURED_FOR_S).toBe(1200);
		expect(measuredNow(measured({ wetNow: true, radarUtc: NOW - 1201 }).rain, NOW)).toBeNull();
		expect(measuredNow(measured({ wetNow: true, radarUtc: NOW - 59 * 60 }).rain, NOW)).toBeNull();
		const forecast = measured({ wetNow: true, wetNowSource: 'forecast' });
		expect(measuredNow(forecast.rain, NOW)).toBeNull();
		expect(rainBars(forecast, NOW)).toEqual(plain);
		const older = measured({ wetNow: true, radarUtc: null });
		expect(measuredNow(older.rain, NOW)).toBeNull();
		expect(measuredNow(place().rain, NOW)).toBeNull();
		expect(measuredNow(null, NOW)).toBeNull();
	});

	it('says it rains now where the radar measured rain, even where the answer has no steps', () => {
		const p = measured({ wetNow: true, radarNearMmH: 1, mmPerStep: null, rate5mMmH: null });
		expect(rainBars(p, NOW)).toEqual([]);
		expect(rainFirst(rainBars(p, NOW), NOW, measuredNow(p.rain, NOW))).toBe(0);
		expect(rainFirst([], NOW, false)).toBeNull();
		expect(rainFirst([], NOW, null)).toBeNull();
	});

	it('reads the rain of now of the API’s answer', () => {
		const raw = fixture('point.json');
		raw.rain_nowcast = {
			...raw.rain_nowcast,
			wet_now: true,
			wet_now_source: 'radar',
			radar_utc: 1797790000,
			radar_mm_h: 0.5,
			radar_near_mm_h: 2,
			radar_far_mm_h: 4
		};
		expect(pointFromApi(raw).rain).toMatchObject({
			wetNow: true,
			wetNowSource: 'radar',
			radarUtc: 1797790000,
			radarMmH: 0.5,
			radarNearMmH: 2
		});
		raw.rain_nowcast = { ...raw.rain_nowcast, wet_now: 'yes', wet_now_source: 'model', radar_utc: null };
		expect(pointFromApi(raw).rain).toMatchObject({ wetNow: null, wetNowSource: null, radarUtc: null });
	});
});

describe('the frise of the small widget', () => {
	it('says how strong the rain of the hour is: light under 2 mm/h, moderate under 8, heavy from 8', () => {
		expect(rainStrength(0.4)).toBe('light');
		expect(rainStrength(1.9)).toBe('light');
		expect(rainStrength(2)).toBe('moderate');
		expect(rainStrength(7.9)).toBe('moderate');
		expect(rainStrength(8)).toBe('heavy');
		expect(rainNote(place(), rainBars(place(), NOW), NOW)).toEqual({
			kind: 'strength',
			first: 'light',
			peak: 'moderate'
		});
	});

	it('says the strengths in its words, after « puis » when the first wet step has no rate known (the card’s then_on)', () => {
		const note = (first: RainStrength, peak: RainStrength, after?: true) =>
			({ kind: 'strength', first, peak, ...(after ? { after } : {}) }) as const;
		expect(strengthWords('fr', note('light', 'light'))).toBe('faible');
		expect(strengthWords('fr', note('light', 'heavy'))).toBe('faible, puis forte');
		expect(strengthWords('fr', note('heavy', 'heavy', true))).toBe('puis forte');
		expect(strengthWords('fr', note('light', 'moderate', true))).toBe('puis faible, puis modérée');
		expect(strengthWords('en', note('heavy', 'heavy', true))).toBe('then heavy');
		expect(strengthWords('en', note('light', 'heavy'))).toBe('light, then heavy');
		// The rain of now seen only within 5 km, then a heavy rain: « Il pleut / puis forte », as the card.
		const p = place();
		p.rain = {
			...p.rain!,
			rate5mMmH: [0, 9, 9, ...new Array(9).fill(0)],
			wetNowSource: 'radar',
			wetNow: true,
			radarUtc: NOW - 5 * 60,
			radarMmH: 0,
			radarNearMmH: 0
		};
		const n = rainNote(p, rainBars(p, NOW), NOW);
		expect(n).toEqual({ kind: 'strength', first: 'heavy', peak: 'heavy', after: true });
		expect(strengthWords('fr', n as Extract<typeof n, { kind: 'strength' }>)).toBe('puis forte');
	});

	it('after a dry hour, says when the next rain comes, from the hours after the nowcast', () => {
		const dry = place();
		dry.rain = { ...dry.rain!, rate5mMmH: new Array(12).fill(0) };
		// The nowcast ends at 15:08, the hour of 15:00 is wet: the next rain is said from the end of the hour, 15:10.
		expect(rainNote(dry, rainBars(dry, NOW), NOW)).toEqual({ kind: 'next', at: NOW + 3600 });
		// Without a nowcast, the hours alone.
		expect(rainNote(place({ rain: null }), [], NOW)).toEqual({ kind: 'next', at: NOW + 3600 });
	});

	it('says until when it stays dry, and nothing without any rain to read', () => {
		const dry = place({ hourly: Array.from({ length: 30 }, (_, i) => hour(i, { precipMm: 0 })) });
		dry.rain = { ...dry.rain!, rate5mMmH: new Array(12).fill(0) };
		expect(rainNote(dry, rainBars(dry, NOW), NOW)).toEqual({
			kind: 'dry',
			until: MIDNIGHT + 44 * 3600
		});
		expect(rainNote(place({ rain: null, hourly: null }), [], NOW)).toBeNull();
	});

	// Martinique, Guadeloupe: Météo-France's radar extended by Vigie gives the next half hour only, six rates of 5 minutes.
	const halfHour = (rates: number[]): PointWeather => {
		const p = place();
		p.rain = { ...p.rain!, startUtc: NOW - 60, mmPerStep: [0, 0], rate5mMmH: rates, horizonMinutes: 30 };
		return p;
	};

	it('knows a half hour from an hour, and an older API as an hour', () => {
		expect(rainHalfHour(halfHour(new Array(6).fill(0)).rain)).toBe(true);
		expect(rainHalfHour({ ...place().rain!, horizonMinutes: 60 })).toBe(false);
		expect(rainHalfHour(place().rain)).toBe(false);
		expect(rainHalfHour(null)).toBe(false);
	});

	it('after a dry half hour, says the next rain from the end of the half hour, not of the hour', () => {
		const dry = halfHour(new Array(6).fill(0));
		const bars = rainBars(dry, NOW);
		expect(bars).toHaveLength(6);
		expect(rainFirst(bars, NOW)).toBe(-1);
		// The half hour ends at 14:39; the hour of 15:00 is wet: from 15:00 (over an hour it would be from 15:10).
		expect(rainNote(dry, bars, NOW)).toEqual({ kind: 'next', at: MIDNIGHT + 15 * 3600 });
		const wet = halfHour([0, 0, 1.2, 1.2, 0, 0]);
		expect(rainFirst(rainBars(wet, NOW), NOW)).toBe(9);
	});

	it('tells snow by the weather of its hour', () => {
		const snowy = place({ hourly: Array.from({ length: 30 }, (_, i) => hour(i, { weatherCode: 73 })) });
		expect(snowAt(snowy, NOW + 38 * 60)).toBe(true);
		expect(snowAt(place(), NOW + 38 * 60)).toBe(false);
	});

	it('follows the box of the hour with the next hours or the days from tomorrow', () => {
		const hours = friseColumns(place(), NOW, 'fr', 'hours', 5, true);
		expect(hours.map((x) => x.ts)).toEqual([15, 16, 17, 18, 19].map((h) => MIDNIGHT + h * 3600));
		expect(hours[0].mm).toBeCloseTo(0.4);
		expect(hours[0].low).toBeNull();
		const days = friseColumns(place(), NOW, 'fr', 'days', 5, true);
		expect(days.map((d) => d.name)).toEqual(['Sam', 'Dim', 'Lun', 'Mar', 'Mer']);
		expect(days[0]).toMatchObject({ high: 13, low: 6, mm: null });
		// Without a box, from now and from today.
		expect(friseColumns(place(), NOW, 'fr', 'hours', 6, false)[0].ts).toBe(MIDNIGHT + 14 * 3600);
		expect(friseColumns(place(), NOW, 'fr', 'days', 6, false)[0].name).toBe('Auj.');
		expect(friseColumns(place({ hourly: null, daily: [] }), NOW, 'fr', 'days', 5, true)).toEqual([]);
	});

	it('draws a column each, the rain of an hour under its temperature and a narrow day as its high over its low', () => {
		const P = boardPalette('dark');
		const hours = friseSvg(P, 'fr', friseColumns(place(), NOW, 'fr', 'hours', 5, true), 165, 70, {
			offsetS: OFFSET
		});
		expect(hours.match(/<rect [^>]*fill="url\(#/g)).toHaveLength(5);
		expect(hours).toContain(`>${hourLabel('fr', MIDNIGHT + 15 * 3600, OFFSET)}<`);
		expect(hours).toContain('>0,4<');
		const days = friseSvg(P, 'fr', friseColumns(place(), NOW, 'fr', 'days', 5, true), 165, 70, {
			offsetS: OFFSET
		});
		expect(days).toContain('>Sam<');
		expect(days).toContain('>13°<');
		expect(days).toContain('>6°<');
		expect(friseSvg(P, 'fr', [], 165, 70, { offsetS: 0 })).toBe('');
	});

	it('writes the hour or the day of a column on a tile of its own, by the sun of its column, as the card’s headers', () => {
		const cols = friseColumns(place(), NOW, 'fr', 'hours', 5, true);
		for (const theme of ['dark', 'sky', 'light'] as const) {
			const P = boardPalette(theme);
			const svg = friseSvg(P, 'fr', cols, 165, 70, { offsetS: OFFSET });
			const tiles = [...svg.matchAll(/<rect [^>]*fill="(#[0-9a-f]{6})" data-head=""\/>/g)].map((m) => m[1]);
			expect(tiles).toEqual(cols.map((c) => headTile(P, c.sun, c.day)));
			// The hour on its tile: white on the dark ones, its ink made to read on the light one.
			for (const [i, c] of cols.entries()) {
				const label = hourLabel('fr', c.ts!, OFFSET);
				const ink = svg.match(new RegExp(`fill="(#[0-9A-Fa-f]{6})" text-anchor="middle">${label}<`))![1];
				expect(contrast(ink, tiles[i]), `${theme} ${label}`).toBeGreaterThanOrEqual(4.5);
				if (theme !== 'light') expect(ink).toBe('#F6F8FB');
			}
			expect(svg).not.toContain('data-glass');
		}
	});

	it('ends its tile where the icon and the bolt of a storm begin, at every size of the widget', () => {
		const stormy = friseColumns(place(), NOW, 'fr', 'hours', 5, true).map((c) => ({ ...c, storm: 2 }));
		for (const look of [{}, { icon: 28, temp: 17, label: 12 }])
			for (const theme of ['dark', 'sky', 'light'] as const) {
				const svg = friseSvg(boardPalette(theme), 'fr', stormy, 260, 120, { offsetS: OFFSET, ...look });
				const tiles = [
					...svg.matchAll(/<rect [^>]*y="([\d.]+)" [^>]*height="([\d.]+)" [^>]*data-head=""\/>/g)
				].map((m) => Number(m[1]) + Number(m[2]));
				const icons = [...svg.matchAll(/<svg x="[\d.-]+" y="([\d.-]+)" width/g)].map((m) => Number(m[1]));
				// The bolt is drawn at half size from its path's top (y 2): its top is its translation + 1.
				const bolts = [...svg.matchAll(/translate\([\d.-]+ ([\d.-]+)\) scale\(0\.5\)/g)].map(
					(m) => Number(m[1]) + 1
				);
				expect(tiles.length).toBe(stormy.length);
				expect(icons.length).toBe(stormy.length);
				expect(bolts.length).toBe(stormy.length);
				for (const [i, bottom] of tiles.entries()) {
					expect(bottom, `${theme} icon ${i}`).toBeLessThanOrEqual(icons[i] + 0.05);
					expect(bottom, `${theme} bolt ${i}`).toBeLessThanOrEqual(bolts[i] + 0.05);
				}
			}
	});

	it('takes the tile from the plain glass at night to the dark gold in full sun (grey to gold in the light theme)', () => {
		for (const [theme, glass, sun] of [
			['dark', '#22304a', '#8a680f'],
			['light', '#e2e8ef', '#f2c75a']
		] as const) {
			const P = boardPalette(theme);
			expect(headTile(P, 1, false)).toBe(glass);
			expect(headTile(P, 0, true)).toBe(glass);
			expect(headTile(P, 1, true)).toBe(sun);
			expect(headTile(P, 0.5, true)).toBe(mix(glass, sun, 0.5));
			// An hour of unknown sun counts as a little (0.3), as its glow does.
			expect(headTile(P, null, true)).toBe(mix(glass, sun, 0.3));
			// White, or the hour's ink, reads at 4.5:1 or more on every tile, from the night to the full sun.
			for (let k = 0; k <= 20; k++) {
				const tile = headTile(P, k / 20, true);
				const ink = theme === 'dark' ? '#F6F8FB' : readableOn(P.t2, [tile]);
				expect(contrast(ink, tile)).toBeGreaterThanOrEqual(4.5);
			}
		}
		expect(headTile(boardPalette('sky'), 1, true)).toBe('#8a680f');
	});

	it('draws the glass of the sky’s theme under its columns, first', () => {
		const svg = friseSvg(
			boardPalette('sky'),
			'fr',
			friseColumns(place(), NOW, 'fr', 'hours', 5, true),
			165,
			70,
			{
				offsetS: OFFSET,
				glass: 'rgba(10,18,32,0.44)'
			}
		);
		expect(svg).toMatch(
			/^<svg [^>]*><defs>.*<\/defs><rect x="0" y="0" width="165" height="70" rx="8" fill="rgba\(10,18,32,0.44\)" data-glass=""\/>/
		);
	});
});

describe('the pill of the warning', () => {
	const view = (over: Partial<VigilanceView>): VigilanceView => ({
		state: 'warnings',
		level: 'YELLOW',
		labels: ['Vent'],
		until: null,
		more: 0,
		...over
	});

	it('names the phenomenon and its level, and the others as +n', () => {
		expect(pillWords('fr', view({}))).toBe('Vent jaune');
		expect(pillWords('en', view({ labels: ['Wind'] }))).toBe('Yellow wind');
		expect(pillWords('fr', view({ level: 'ORANGE', labels: ['Vent', 'Orages'], more: 1 }))).toBe(
			'Vent orange +2'
		);
		expect(pillWords('fr', view({ labels: [] }))).toBe('Vigilance jaune');
		expect(pillWords('fr', view({ labels: ['Avalanches'] }), true)).toBe('Avalanches');
		expect(pillWords('en', view({ labels: ['Wind', 'Storms'] }), true)).toBe('Wind +1');
		expect(pillWords('fr', view({ state: 'none', level: null, labels: [] }))).toBeNull();
	});

	it('names the level after the phenomenon in the languages translated from English', () => {
		const words = { Yellow: 'Gelb', '{level} warning': 'Warnstufe {level}' };
		holdDictionaries({}, { de: words, es: { Yellow: 'Amarillo', '{level} warning': 'Aviso {level}' } });
		expect(pillWords('de', view({ labels: ['Wind'] }))).toBe('Wind · Gelb');
		expect(pillWords('es', view({ labels: ['Tormentas'], more: 1 }))).toBe('Tormentas · amarillo +1');
		expect(pillWords('es', view({ labels: [] }))).toBe('Aviso amarillo');
		holdDictionaries({}, { de: {}, es: {} });
	});
});

// The head of the rain of the hour on the pages of the site (home, « Ici », the tip of a town, a mountain), as the card's rain tile:
// the radar's rain of now first (`wet_now`), snow rather than rain when the weather of that moment is snow.
describe('the head of the rain of the hour', () => {
	const radar = (wetNow: boolean, rates: number[], over: Partial<PointWeather> = {}) => {
		const p = place(over);
		p.rain = {
			...p.rain!,
			rate5mMmH: rates,
			wetNow,
			wetNowSource: 'radar',
			radarUtc: NOW - 5 * 60,
			radarMmH: wetNow ? 0.5 : 0,
			radarNearMmH: wetNow ? 2 : 0
		};
		return p;
	};
	const head = (p: PointWeather) =>
		rainHeadOf(p, rainFirst(rainBars(p, NOW), NOW, measuredNow(p.rain, NOW)), NOW);
	const DRY = new Array(12).fill(0);
	const LATER = [1.2, 0, 0, 0, 0, 0, 0, 0, 0.4, 1.2, 2.5, 0.8];

	it('says it rains when the radar measured rain now, though every step is dry', () => {
		expect(head(radar(true, DRY))).toEqual({ key: 'towns.rainNow' });
	});

	it('does not say it rains when the radar measured none now, though the step of now is wet', () => {
		expect(head(radar(false, LATER))).toMatchObject({ key: 'towns.rainIn', minutes: 45 });
	});

	it('says it snows, now or in so many minutes, where the weather of that hour is snow (code 73)', () => {
		const snowy = { hourly: Array.from({ length: 30 }, (_, i) => hour(i, { weatherCode: 73 })) };
		expect(head(radar(true, DRY, snowy))).toEqual({ key: 'towns.snowNow' });
		expect(head(radar(false, LATER, snowy))).toMatchObject({ key: 'towns.snowIn', minutes: 45 });
		// The same rain under a rain code is rain.
		const rainy = { hourly: Array.from({ length: 30 }, (_, i) => hour(i, { weatherCode: 63 })) };
		expect(head(radar(true, DRY, rainy))).toEqual({ key: 'towns.rainNow' });
		// Without hours, the weather of now says it.
		const now73 = place({ hourly: [] });
		now73.current = { ...now73.current!, code: 73 };
		now73.rain = radar(true, DRY).rain;
		expect(head(now73)).toEqual({ key: 'towns.snowNow' });
	});

	it('says about when the first real rain starts and the window it is likely in, not the first drops', () => {
		// 0.4 mm/h at 14:48, then 1.2 at 14:53, 43 minutes from 14:10: 30 minutes either way.
		const start = NOW + 43 * 60;
		expect(head(radar(false, LATER))).toEqual({
			key: 'towns.rainIn',
			minutes: 45,
			window: { at: start, from: start - 1800, to: start + 1800, fromNow: false }
		});
		// 0.8 mm/h at 14:18, in 8 minutes: 15 minutes either way starts now.
		const close = [0, 0, 0.8, 0, 0, 0, 0, 0, 0, 0, 0, 0];
		expect(head(radar(false, close))).toEqual({
			key: 'towns.rainIn',
			minutes: 10,
			window: { at: NOW + 8 * 60, from: NOW, to: NOW + 23 * 60, fromNow: true }
		});
	});

	it('says only that a few drops are possible when no step is above 0.7 mm/h', () => {
		const drops = [0, 0, 0.3, 0.7, 0, 0, 0, 0, 0, 0, 0, 0];
		expect(head(radar(false, drops))).toEqual({ key: 'towns.rainLight' });
		const snowy = { hourly: Array.from({ length: 30 }, (_, i) => hour(i, { weatherCode: 73 })) };
		expect(head(radar(false, drops, snowy))).toEqual({ key: 'towns.snowLight' });
	});

	it('gives the strength of the rain announced, not of the drops before it, and none for a few drops', () => {
		const note = (p: PointWeather) => rainNote(p, rainBars(p, NOW), NOW, head(p));
		const heavy = radar(false, [0, 0, 0.2, 0, 0, 0, 0, 0, 10, 0, 0, 0]);
		expect(note(heavy)).toEqual({ kind: 'strength', first: 'heavy', peak: 'heavy' });
		expect(note(radar(false, [0, 0, 0.3, 0.7, 0, 0, 0, 0, 0, 0, 0, 0]))).toBeNull();
	});

	it('gives no window where the margins were not measured: quarter hours, the half hour of the Antilles', () => {
		const quarters = radar(false, []);
		quarters.rain = { ...quarters.rain!, rate5mMmH: null };
		const q = head(quarters);
		expect(q?.key).toBe('towns.rainIn');
		expect(q?.minutes! % 5).toBe(0);
		expect(q?.window).toBeUndefined();
		const half = radar(false, [0, 0, 0.5, 0.5, 0, 0]);
		half.rain = { ...half.rain!, horizonMinutes: 30 };
		expect(head(half)).toEqual({ key: 'towns.rainIn', minutes: 10 });
	});

	it('widens the margin with the time ahead, rounds to 5 minutes and never says 0', () => {
		expect([1, 16, 17, 36, 37, 56].map(rainMargin)).toEqual([15, 15, 20, 20, 30, 30]);
		expect([1, 11, 13, 42].map(aboutMinutes)).toEqual([5, 10, 15, 40]);
	});

	it('draws the window on the bars, cut at their ends', () => {
		const bars = rainBars(radar(false, LATER), NOW);
		const [t0, t1] = [bars[0].at, bars.at(-1)!.at + 300];
		expect(windowSpan(bars, { at: t1, from: t0 + (t1 - t0) / 2, to: t1 + 900, fromNow: false }, 100)).toEqual(
			{
				x: 50,
				width: 50
			}
		);
		expect(windowSpan(bars, { at: t0, from: t0 - 900, to: t0 + (t1 - t0) / 4, fromNow: false }, 100)).toEqual(
			{ x: 0, width: 25 }
		);
		expect(windowSpan(bars, undefined, 100)).toBeNull();
		expect(windowSpan([], { at: t0, from: t0, to: t1, fromNow: true }, 100)).toBeNull();
	});

	it('reads the snow at the hour the rain starts, not at the hour of now', () => {
		// The step of 15:03 alone is wet: 53 minutes from 14:10. Rain at 14:00 and snow from 15:00, then the reverse.
		const late = [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1.2];
		const turning = (now: number, after: number) => ({
			hourly: Array.from({ length: 30 }, (_, i) => hour(i, { weatherCode: i === 0 ? now : after }))
		});
		expect(head(radar(false, late, turning(61, 73)))).toMatchObject({ key: 'towns.snowIn', minutes: 55 });
		expect(head(radar(false, late, turning(73, 61)))).toMatchObject({ key: 'towns.rainIn', minutes: 55 });
	});

	it('takes the codes 71 to 77, 85 and 86 as snow, as the card; the freezing rain (66, 67) and the showers of rain are rain', () => {
		const under = (code: number) => ({
			hourly: Array.from({ length: 30 }, (_, i) => hour(i, { weatherCode: code }))
		});
		for (const code of [71, 73, 75, 77, 85, 86])
			expect(head(radar(true, DRY, under(code))), `${code}`).toEqual({ key: 'towns.snowNow' });
		for (const code of [61, 66, 67, 80, 82])
			expect(head(radar(true, DRY, under(code))), `${code}`).toEqual({ key: 'towns.rainNow' });
	});

	it('says a dry hour, or a dry half hour where the nowcast covers 30 minutes, and nothing without a nowcast', () => {
		expect(head(radar(false, DRY))).toEqual({ key: 'towns.dryHour' });
		const half = radar(false, DRY.slice(0, 6));
		half.rain = { ...half.rain!, horizonMinutes: 30 };
		expect(head(half)).toEqual({ key: 'towns.dryHalfHour' });
		expect(rainHeadOf(place({ rain: null }), null, NOW)).toBeNull();
	});
});

describe('the colour of a bar of rain', () => {
	it('is the class of its rate on the one scale of the rain, in each theme', () => {
		const at = [0, 0.1, 0.5, 1, 2, 4, 8, 15.9, 16, 32];
		expect(at.map((r) => rainColour(boardPalette('dark'), r))).toEqual([
			'#CFE6FF',
			'#CFE6FF',
			'#A0CCFF',
			'#70B0FF',
			'#4A94FF',
			'#2F78F2',
			'#3A5BDD',
			'#3A5BDD',
			'#FF8C42',
			'#EF4452'
		]);
		expect([0, 2, 16].map((r) => rainColour(boardPalette('light'), r))).toEqual([
			'#356d8b',
			'#1d56c0',
			'#a84300'
		]);
	});
});

describe('the gust after a wind', () => {
	it('is written from 5 km/h above the wind, as on the card, and never when either is unknown', () => {
		expect(gustWritten(14, 19)).toBe(true);
		expect(gustWritten(14, 18.9)).toBe(false);
		expect(gustWritten(30, 30)).toBe(false);
		expect(gustWritten(null, 60)).toBe(false);
		expect(gustWritten(20, null)).toBe(false);
	});
});

describe('the storms', () => {
	const stormy = place({
		stormHours: [
			{ t: MIDNIGHT + 10 * 3600, level: 3 },
			{ t: MIDNIGHT + 15 * 3600, level: 2 },
			{ t: MIDNIGHT + 29 * 3600, level: 3 }
		]
	});

	it('give each hour the highest level of the stormy hours it overlaps', () => {
		expect(stormLevel(stormy, MIDNIGHT + 15 * 3600, MIDNIGHT + 16 * 3600)).toBe(2);
		expect(stormLevel(stormy, MIDNIGHT + 14 * 3600, MIDNIGHT + 15 * 3600)).toBe(0);
		expect(stormLevel(stormy, MIDNIGHT + 14 * 3600, MIDNIGHT + 30 * 3600)).toBe(3);
		expect(hourSlots(stormy, NOW, 1, 6).map((x) => x.storm)).toEqual([0, 2, 0, 0, 0, 0]);
	});

	it('give each day the highest level of its hours not past, by the date of the place', () => {
		// Today the strong storm of 10:00 is past: the likely one of 15:00 is left. Tomorrow, the strong one of 05:00.
		expect(stormOfDay(stormy, '2026-11-27', NOW)).toBe(2);
		expect(stormOfDay(stormy, '2026-11-28', NOW)).toBe(3);
		expect(stormOfDay(stormy, '2026-11-29', NOW)).toBe(0);
		expect(dayColumns(stormy, NOW, 'fr', 5).map((d) => d.storm)).toEqual([2, 3, 0, 0, 0]);
	});

	it('give a slot of several hours the storm of any of them, not of its first alone', () => {
		// Slots of three hours from 14:00: the likely storm of 15:00 is in the first, the strong one of 05:00 tomorrow in the
		// slot of 05:00.
		const slots = hourSlots(stormy, NOW, 3, 8);
		expect(slots[0].storm).toBe(2);
		expect(slots.map((x) => x.storm)).toEqual([2, 0, 0, 0, 0, 3, 0, 0]);
	});

	it('count a stormy hour in the day of the place, not of UTC, across midnight', () => {
		// 23:00 UTC tonight is 00:00 tomorrow at the place (UTC+1).
		const late = place({ stormHours: [{ t: MIDNIGHT + 24 * 3600, level: 3 }] });
		expect(stormOfDay(late, '2026-11-27', NOW)).toBe(0);
		expect(stormOfDay(late, '2026-11-28', NOW)).toBe(3);
	});

	it('draw the bolt of a stormy column of the frise in the colour of its level', () => {
		const P = boardPalette('dark');
		expect(stormColour(P, 3)).toBe(P.orange);
		expect(stormColour(P, 2)).toBe(P.yellow);
		expect(stormColour(P, 1)).toBe(`${P.yellow}73`);
		const days = friseColumns(stormy, NOW, 'fr', 'days', 4, false);
		expect(days.map((d) => d.storm)).toEqual([2, 3, 0, 0]);
		const svg = friseSvg(P, 'fr', days, 200, 80, { offsetS: OFFSET });
		expect(svg.match(/data-storm="\d"/g)).toEqual(['data-storm="2"', 'data-storm="3"']);
		expect(svg).toContain(`data-storm="3"><path d="${BOLT_PATH}" fill="${P.orange}"/>`);
		expect(
			friseSvg(P, 'fr', friseColumns(place(), NOW, 'fr', 'days', 4, false), 200, 80, { offsetS: OFFSET })
		).not.toContain('data-storm');
	});
});
