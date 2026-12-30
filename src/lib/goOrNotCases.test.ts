import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import type { DayHour } from './dayPage';
import { beachWords } from './followedBeach.svelte';
import {
	BEACH_MAX_AGE_S,
	TRIP_MAX_AGE_S,
	beachAnswer,
	followedBeach,
	roughOffsetS,
	tripAnswer,
	type GoAnswer
} from './goOrNot';
import { areaFor, inSnowSeason, mountainAnswer, noonOf, type Dangers } from './goMountain';
import { goWords } from './goOrNotWords';
import { beachSeenAt, darkAt, hourShown, mountainShown, weatherPicked, weatherShown } from './goScene';
import type { EndHour, MountainEnds } from './mountainEnds';
import { placeFormat } from './placeFormat';
import { zoneOffset } from './placeMarks';
import type { RouteProfile } from './route';
import type { SceneWeather } from './scene/light';
import type { SeaPlace } from './sea/places';
import { atSeaBeach, shoresFromApi } from './sea/shores';
import { evaluateRouteWindow, type RouteWindowResult } from './routeWindow';
import type { HourlyWeatherPoint, WarningSummary } from './types';

// The cases shared with the Android app (`GoOrNotCasesTest.kt`): the same answer and the same words from the same data.
interface Warned {
	level: WarningSummary['level'];
	phenomenon: string;
	from: number | null;
	to: number | null;
}
interface Expected {
	name: string;
	answer: Record<string, unknown> & { kind: string };
	fr: (string | null)[];
	en: (string | null)[];
}
type HourChange = Partial<HourlyWeatherPoint> & { from: number; to: number; every?: number };
interface BeachCase extends Expected {
	now: string;
	tomorrow?: boolean;
	hours?: HourChange[];
	light?: { from: number; to: number };
	warnings?: Warned[];
	storms?: { level: string; peak: number | null };
	warningsRead?: boolean;
	hoursRead?: boolean;
	old?: boolean;
	wetNow?: boolean;
	shown?: { h: number; sky: string };
}
type EndChange = Partial<EndHour> & { from: number; to: number };
interface MountainCase extends Expected {
	now: string;
	tomorrow?: boolean;
	top?: EndChange[];
	foot?: EndChange[];
	light?: { from: number; to: number };
	bulletins?: { level: number | null; from: number | null; until: number | null }[] | 'none' | 'unread';
	warnings?: Warned[];
	warningsRead?: boolean;
	endsRead?: boolean;
	old?: boolean;
	shown?: { h: number; sky: string };
}
interface FollowedCase {
	name: string;
	place: [number, number];
	beaches: [number, number][];
	lakes?: [number, number][];
	kept: [string, number, number][];
	answer: string | null;
}
interface TripCase extends Expected {
	rain: (number | null)[];
	warnings?: Warned[];
	warningsRead?: boolean;
	old?: boolean;
	profile?: RouteProfile;
	byFiveMinutes?: boolean;
	incomplete?: boolean;
	peakGustKmh?: number | null;
	hasHail?: boolean;
	hailUnread?: boolean;
	gustUnread?: boolean;
}
interface RouteCase extends Expected {
	profile?: RouteProfile;
	set: { at: (string | number)[]; to: unknown }[];
	score?: number[];
}
interface Age {
	s: number;
	old: boolean;
}
const doc = JSON.parse(readFileSync(new URL('../../e2e/fixtures/go-or-not.json', import.meta.url), 'utf-8'));
const OFFSET: number = doc.utcOffsetS;
const at = (h: number) => doc.dayStart + h * 3600;
const hourOf = (t: number) => (t - doc.dayStart) / 3600;

const warnings = (list: Warned[] = []) =>
	list.map(
		(w) =>
			({
				id: w.level,
				level: w.level,
				phenomenon: w.phenomenon,
				onset: w.from == null ? null : at(w.from),
				expires: null,
				ends: w.to == null ? null : at(w.to),
				texts: []
			}) as unknown as WarningSummary
	);

/** The answer as the file writes it: its hours those of the place, no more than the app gives. */
function told(a: GoAnswer) {
	if (a.kind === 'warning') return { kind: a.kind, level: a.warning.level };
	if (a.kind !== 'yes') return a;
	if (a.mountain) return { kind: a.kind, from: hourOf(a.from), to: hourOf(a.to), ...a.mountain };
	const { allDay: _, ...rest } = a;
	return {
		...rest,
		from: hourOf(a.from),
		to: hourOf(a.to),
		rainAt: a.rainAt == null ? null : hourOf(a.rainAt)
	};
}

const skyOf = (w: SceneWeather) => (w.storm ? 'storm' : w.rain > 0 ? 'rain' : w.cloud > 0.9 ? 'grey' : 'dry');

const words = (lang: 'fr' | 'en', a: GoAnswer) => {
	const f = placeFormat(lang);
	const w = goWords(lang, a, (t) => f.hour(t, OFFSET));
	return [w.head, w.line, w.more].map((s) => s?.replaceAll('\u00a0', ' ') ?? null);
};

function check(c: Expected, a: GoAnswer) {
	expect(told(a)).toEqual(c.answer);
	expect(words('fr', a)).toEqual(c.fr);
	expect(words('en', a)).toEqual(c.en);
}

// The home page compares the age of what it read with these.
describe('the age of a reading', () => {
	const age = '$s seconds: old $old';
	it.each(doc.ages.beach as Age[])(`the beach, ${age}`, ({ s, old }) =>
		expect(s > BEACH_MAX_AGE_S).toBe(old)
	);
	it.each(doc.ages.trip as Age[])(`the trip, ${age}`, ({ s, old }) => expect(s > TRIP_MAX_AGE_S).toBe(old));
});

describe('the cases of the beach', () => {
	it.each(doc.beach as BeachCase[])('$name', (c) => {
		const hourly = Array.from({ length: c.hoursRead === false ? 0 : 48 }, (_, h) => {
			const hour = { t: at(h), precipMm: 0, windGustKmh: 20, weatherCode: 1, isDay: true };
			if (c.light) hour.isDay = h % 24 >= c.light.from && h % 24 < c.light.to;
			for (const { from, to, every = 1, ...change } of c.hours ?? [])
				if (h >= from && h < to && (h - from) % every === 0) Object.assign(hour, change);
			return hour as HourlyWeatherPoint;
		});
		const [h, min] = c.now.split(':').map(Number);
		const list = warnings(c.warnings);
		const read = c.warningsRead !== false;
		const now = at(h) + min * 60;
		const peak = c.storms?.peak == null ? null : at(c.storms.peak);
		const said = beachAnswer(
			{
				hourly,
				utcOffsetS: OFFSET,
				storms: c.storms && {
					level: c.storms.level,
					peakPer100km2: 3,
					peakToUtc: peak,
					attribution: null
				},
				rain: c.wetNow ? { wetNow: true } : null
			} as never,
			!read ? 'failed' : list.length ? 'warnings' : 'none',
			list,
			!read,
			now,
			c.old
		);
		check(c, said.answer);
		expect(said.tomorrow).toBe(c.tomorrow ?? false);
		if (!c.shown) return;
		const hours = new Map(
			hourly.map((o) => [
				o.t,
				{ ...o, mm: o.precipMm, gustKmh: o.windGustKmh, code: o.weatherCode } as unknown as DayHour
			])
		);
		const t = hourShown(said, hours, now, peak);
		const sky = weatherShown(said, hours.get(t) ?? null, darkAt(list, t));
		expect({ h: hourOf(t), sky: skyOf(sky) }).toEqual(c.shown);
	});
});

describe('the cases of the mountain', () => {
	it.each(doc.mountain as MountainCase[])('$name', (c) => {
		const end = (h: number, tempC: number, changes: EndChange[] = []) => {
			const isDay = !c.light || (h % 24 >= c.light.from && h % 24 < c.light.to);
			const hour: EndHour = { tempC, feelsLikeC: tempC, precipMm: 0, windGustKmh: 20, weatherCode: 1, isDay };
			for (const { from, to, ...change } of changes) if (h >= from && h < to) Object.assign(hour, change);
			return hour;
		};
		const ends: MountainEnds | null =
			c.endsRead === false
				? null
				: {
						footM: 1000,
						topM: 2000,
						readFootM: 1000,
						readTopM: 2000,
						hours: Array.from({ length: 48 }, (_, h) => ({
							t: at(h),
							top: end(h, -5, c.top),
							foot: end(h, 0, c.foot),
							isoM: null
						}))
					};
		const written = c.bulletins ?? [{ level: 2, from: -8, until: 18 }];
		const dangers: Dangers =
			typeof written === 'string'
				? written
				: written.map(({ level, from, until }) => ({
						level,
						from: from === null ? null : at(from),
						until: until === null ? null : at(until)
					}));
		const [h, min] = c.now.split(':').map(Number);
		const now = at(h) + min * 60;
		const list = warnings(c.warnings);
		const read = c.warningsRead !== false;
		const official = !read ? 'failed' : list.length ? 'warnings' : 'none';
		const said = mountainAnswer(ends, () => OFFSET, dangers, official, list, !read, now, c.old);
		check(c, said.answer);
		expect(said.tomorrow).toBe(c.tomorrow ?? false);
		if (!c.shown) return;
		const { t, weather } = mountainShown(said, ends, now, list);
		const sky = weather.snow > 0 ? 'snow' : weather.fog ? 'fog' : skyOf(weather);
		expect({ h: hourOf(t), sky }).toEqual(c.shown);
	});
	type ClockCase = { name: string; now: string; nine: string; tomorrow: boolean; fr: string };
	it.each(doc.clockChange as ClockCase[])('$name', (c) => {
		// Fine hours from 09:00 to 17:00 by the clock of the day, rain in all the others: an hour off, the answer would not be all the day.
		const [now, nine] = [c.now, c.nine].map((t) => Date.parse(t) / 1000);
		const hours = Array.from({ length: 120 }, (_, i) => {
			const t = nine + (i - 48) * 3600;
			const precipMm = t >= nine && t < nine + 8 * 3600 ? 0 : 1;
			const end: EndHour = {
				tempC: 5,
				feelsLikeC: 5,
				precipMm,
				windGustKmh: 20,
				weatherCode: 1,
				isDay: true
			};
			return { t, top: end, foot: end, isoM: null };
		});
		const paris = (t: number) => zoneOffset('Europe/Paris', t);
		const held = [{ level: 2, from: null, until: nine + 9 * 3600 }];
		const said = mountainAnswer({ hours }, paris, held, 'none', [], false, now);
		expect(said.tomorrow).toBe(c.tomorrow);
		expect(said.answer).toMatchObject({ kind: 'yes', from: Math.max(nine, now), to: nine + 8 * 3600 });
		const offset = paris(noonOf(said.dayStart));
		const f = placeFormat('fr');
		const { line } = goWords('fr', said.answer, (t) => f.hour(t, offset));
		expect(line?.replaceAll('\u00a0', ' ')).toBe(c.fr);
	});
	it.each(doc.snowSeason as [string, boolean][])('the season at %s: %s', (when, told) => {
		expect(inSnowSeason(Date.parse(when) / 1000)).toBe(told);
	});
	type AreaCase = [string, [number, number], [number, number][], string | null];
	it.each(doc.areas.cases as AreaCase[])('%s', (_, place, followed, name) => {
		const [here, ...kept] = [place, ...followed].map(([lat, lon]) => ({ lat, lon }));
		const areas = (doc.areas.areas as [string, number, number, number | null][]).map(
			([name, lat, lon, dropM]) => ({
				name,
				lat,
				lon,
				dropM
			})
		);
		expect(areaFor(here, kept, areas)?.name ?? null).toBe(name);
	});
});

describe('the sky beside a warning, on a fine day', () => {
	it.each(doc.skies as [string, string][])('%s: %s', (phenomenon, sky) => {
		const [warning] = warnings([{ level: 'ORANGE', phenomenon, from: 12, to: 18 }]);
		const said = { dayStart: at(0), tomorrow: false, answer: { kind: 'warning', warning } as GoAnswer };
		const fine = { t: at(9), mm: 0, code: 0 } as DayHour;
		expect(skyOf(weatherShown(said, fine))).toBe(sky);
		// In the large landscape: the hour of the block, one of the warning, then one after it.
		const picked = (h: number) => skyOf(weatherPicked(said, at(9), at(h), fine, [warning]));
		expect([9, 12, 17, 18].map(picked)).toEqual([sky, sky, sky, 'dry']);
	});
});

describe('the beach answered for', () => {
	it.each(doc.followed as FollowedCase[])(
		'$name',
		({ place: [lat, lon], beaches, lakes = [], kept, answer }) => {
			// The lakes as the API lists them: beaches without a curve, their water said by the catalogue.
			const rows = [
				...beaches.map((at, i) => [`sea-${i}`, ...at, 0]),
				...lakes.map((at, i) => [`lake-${i}`, ...at, null])
			];
			const inland = new Set(lakes.map((_, i) => `lake-${i}`));
			const shores = shoresFromApi(
				{ fields: ['place_id', 'lat', 'lon', 'curve'], beaches: rows },
				[],
				inland
			)!;
			const list = kept.map(([name, lat, lon]) => ({ name, lat, lon }));
			const found = followedBeach({ lat, lon }, list, (p) => atSeaBeach(shores, p));
			expect(found?.name ?? null).toBe(answer);
		}
	);
	it.each(doc.names as [string, string | null, string][])('%s of %s', (name, commune, said) => {
		expect(beachWords(name, commune)).toBe(said);
	});
});

describe('the drawing of the block', () => {
	const rows = (at: Record<string, [number, number]>) => Object.entries(at);
	const shores = shoresFromApi(
		{
			fields: ['place_id', 'lat', 'lon', 'curve'],
			beaches: rows(doc.drawn.listed).map(([id, at]) => [id, ...at, 0])
		},
		rows(doc.drawn.sites).map(([id, [lat, lon]]) => ({ id, type: 'bathing', lat, lon }) as SeaPlace)
	)!;
	it.each(doc.drawn.cases as [string, number, number, string | null][])('%s', (_, lat, lon, file) => {
		expect(beachSeenAt(shores, { lat, lon })?.file ?? null).toBe(file);
	});
});

describe('the offset of a beach nothing was read of', () => {
	it.each(doc.offsets as [number, number][])('at %s: %s s', (lon, offsetS) => {
		expect(roughOffsetS(lon)).toBe(offsetS);
	});
});

describe('the cases of the trip', () => {
	it.each(doc.trip as TripCase[])('$name', (c) => {
		const slots = c.rain.map((r, i) => ({
			deltaMin: i * 5,
			departureUtc: at(12) + i * 300,
			score: (r ?? 0) * 4,
			incomplete: c.incomplete ?? r === null,
			peakRainMmH: r,
			peakGustKmh: c.peakGustKmh === undefined ? 20 : c.peakGustKmh,
			hasHail: c.hasHail ?? false,
			hailUnread: c.hailUnread ?? false,
			gustUnread: c.gustUnread ?? false
		}));
		const window = { slots, rainResolution: c.byFiveMinutes === false ? '60m' : '5m' };
		check(
			c,
			tripAnswer(
				window as unknown as RouteWindowResult,
				warnings(c.warnings),
				c.warningsRead !== false,
				c.profile ?? 'car',
				2400,
				c.old
			)
		);
	});
});

describe('the cases of the trip, from the answer of the server', () => {
	it.each(doc.route.cases as RouteCase[])('$name', (c) => {
		const { leave, durationS, samples } = doc.route;
		const weather = structuredClone(doc.route.weather);
		for (const { at: path, to } of c.set) {
			const last = path.at(-1)!;
			// eslint-disable-next-line @typescript-eslint/no-explicit-any
			path.slice(0, -1).reduce((o: any, k) => o[k], weather)[last] = to;
		}
		const profile: RouteProfile = c.profile ?? doc.route.profile;
		// As `windowResult` of `families/routeFamily.svelte.ts`.
		const window = evaluateRouteWindow({
			mode: 'soon',
			baseDepartureUtc: leave,
			profile,
			nowUtc: leave,
			hailSmallKgM2: weather.hailSmallKgM2,
			series: samples.map((s: { index: number; offsetS: number; cell001: string; cell005: string }) => ({
				sampleIndex: s.index,
				offsetS: s.offsetS,
				rainSoon: weather.cellSeries.rainSoon[s.cell001] ?? null,
				gustHailSoon: weather.cellSeries.gustHailSoon[s.cell005] ?? null,
				hourly: weather.cellSeries.points[s.cell005]?.hourly ?? null,
				warnings: weather.samples[s.index].warnings
			}))
		});
		check(c, tripAnswer(window, weather.warnings, weather.warningsRead === true, profile, durationS));
		if (c.score) expect(window.slots.map((s) => s.score)).toEqual(c.score);
	});
});
