// A day hour by hour (/home/day), as the Android app shows it: the days that can be opened, the 24 hours of one, and one sentence
// worked out on the hours drawn, by the same rules as the app's `Frise` and `Words`, so that both say the same thing of the same
// answer. Pure: numbers of the answer and the words of the dictionary, no clock of its own.
import { number, percent } from './format';
import { type Lang, inLang, t, type translator } from './i18n';
import { rainAhead, likelyRain, SNOW, WET } from './rainAhead';
import { gustWords, STRONG_GUST, strongWind } from './strongGusts';
import { dayStart, nightsOf, sunElevation } from './timeLoupe';
import type { PointWeather, ShortTermStep, StepSeries } from './types';
import { skyLabel } from './weather';
import { measuredNow, rainBars, rainFirst, rainHeadOf } from './widget/board';
import { saidDry, wetDay } from './widget/stripTones';

type Translate = ReturnType<typeof translator>;

export const HOURS = 24;
/** The most days a page goes through, today included: what `daily` gives. */
export const DAYS = 14;

/** What the answer says of an hour; what it does not say stays null, never spread from the figure of the day. */
export interface DayHour {
	/** The start of the hour, epoch seconds UTC. */
	t: number;
	tempC: number | null;
	feelsC: number | null;
	mm: number | null;
	chance: number | null;
	windKmh: number | null;
	gustKmh: number | null;
	windDeg: number | null;
	code: number | null;
	isDay: boolean;
}

const mod = (a: number, b: number) => ((a % b) + b) % b;
const known = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);

/** The date of an instant at the place, `YYYY-MM-DD`. */
export const dateAt = (t: number, offsetS: number) =>
	new Date((t + offsetS) * 1000).toISOString().slice(0, 10);
/** The date `n` days after another. */
export const addDays = (date: string, n: number) =>
	new Date(Date.parse(`${date}T00:00:00Z`) + n * 86_400_000).toISOString().slice(0, 10);
/** The hour of the day at the place, 0 to 23. */
export const hourAt = (t: number, offsetS: number) => Math.floor(mod(t + offsetS, 86_400) / 3600);
/** The start of the hour `t` is in, round at the place: where the offset has half hours, the hours start at half past in UTC. */
const hourFloor = (t: number, offsetS: number) => t - mod(t + offsetS, 3600);

/** The dates that can be opened: today, then each following day the answer gives, up to the first one missing. */
export function openDays(w: PointWeather, now: number): string[] {
	const offset = w.utcOffsetS ?? 0;
	const served = new Set([
		...w.daily.map((d) => d.date),
		...(w.hourly ?? []).map((h) => dateAt(h.t, offset))
	]);
	const today = dateAt(now, offset);
	const out = [today];
	while (out.length < DAYS && served.has(addDays(today, out.length))) out.push(addDays(today, out.length));
	return out;
}

/** The first hour of a day's strip: the hour under way for today (no hour gone by is served), else midnight at the place. */
export function stripStart(date: string, now: number, offsetS: number): number {
	return date <= dateAt(now, offsetS) ? hourFloor(now, offsetS) : dayStart(date, offsetS);
}

/**
 * The column, in the strip of `date`, of an hour counted from the midnight that day begins with: today's strip goes past the next
 * one, so its « 3 h » is 27. Without one, the hour under way for today and noon for another day. An hour gone by since is the one
 * under way, as in the app, never the same hour of tomorrow.
 */
export function columnOf(date: string, hour: number | null, now: number, offsetS: number): number {
	const today = date <= dateAt(now, offsetS);
	if (hour == null) return today ? 0 : 12;
	if (!today) return mod(hour, HOURS);
	const i = hour - hourAt(now, offsetS);
	return i >= 0 && i < HOURS ? i : 0;
}

/** The hour asked of `from`, counted from the midnight of `date`: a page left open past midnight shows the next day. */
export const hourFrom = (hour: number | null, from: string | null, date: string): number | null =>
	hour == null || from == null || from >= date
		? hour
		: hour - (Date.parse(`${date}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / 3_600_000;

/**
 * Every hour served, by its start: `hourly` (72 hours, everything), then the series of 14 days (the temperature, the rain, the
 * weather code), which have no wind, no gust, no chance of rain and no feeling.
 */
export function servedHours(w: PointWeather): Map<number, DayHour> {
	const out = new Map<number, DayHour>();
	const lit = (t: number) => sunElevation(w.lat, w.lon, t + 1800) > -0.833;
	for (const h of w.hourly ?? [])
		out.set(h.t, {
			t: h.t,
			tempC: h.tempC,
			feelsC: h.feelsLikeC,
			mm: h.precipMm,
			chance: h.precipProbPct,
			windKmh: h.windKmh,
			gustKmh: h.windGustKmh,
			windDeg: h.windDeg,
			code: h.weatherCode,
			isDay: h.isDay ?? lit(h.t)
		});
	const first = new Set(out.keys());
	const add = (series: StepSeries | null | undefined, key: 'tempC' | 'mm' | 'code') => {
		if (!series || series.stepS !== 3600) return;
		series.values.forEach((v, i) => {
			const t = series.startUtc + i * 3600;
			if (!known(v) || first.has(t)) return;
			const at = out.get(t) ?? {
				t,
				tempC: null,
				feelsC: null,
				mm: null,
				chance: null,
				windKmh: null,
				gustKmh: null,
				windDeg: null,
				code: null,
				isDay: lit(t)
			};
			at[key] = v;
			out.set(t, at);
		});
	};
	add(w.tempHourly, 'tempC');
	add(w.rainHourly, 'mm');
	add(w.codeHourly, 'code');
	return out;
}

/** Whether `current`, its weather code above all, still stands for the hour under way: read less than an hour ago. */
export const currentStands = (w: Pick<PointWeather, 'generated'>, now: number): boolean =>
	w.generated != null && Math.abs(now - w.generated) < 3600;
/**
 * The hours served with the one under way told as « Maintenant » on the home page: its temperature, wind and sky are those of
 * `current`, read less than an hour ago, and not the forecast of that hour, so that « maintenant » is one figure everywhere. The rain
 * and its chance stay those of the hour.
 */
export function withCurrent(
	served: Map<number, DayHour>,
	w: PointWeather,
	now: number
): Map<number, DayHour> {
	const c = w.current;
	const t = hourFloor(now, w.utcOffsetS ?? 0);
	const hour = served.get(t);
	if (!c || !hour || !currentStands(w, now)) return served;
	const wind = known(c.windKmh);
	return new Map(served).set(t, {
		...hour,
		tempC: c.tempC ?? hour.tempC,
		// A feeling, a gust and a direction go with their own temperature and wind.
		feelsC: known(c.tempC) ? c.feelsLikeC : hour.feelsC,
		windKmh: c.windKmh ?? hour.windKmh,
		gustKmh: wind ? c.gustKmh : hour.gustKmh,
		windDeg: wind ? c.windDeg : hour.windDeg,
		code: c.code ?? hour.code
	});
}

/**
 * Whether the rain of an hour can be written beside its sky: no « sec » under « Pluie faible », when it rains now in an hour forecast
 * dry. From 51 on, every WMO code is drizzle, rain, snow or a storm.
 */
export const rainAgrees = (h: DayHour): boolean => h.mm != null && !(h.mm < WET && (h.code ?? 0) >= 51);

/** The 24 hours from `start`: null for an hour the answer does not serve. */
export const stripHours = (served: Map<number, DayHour>, start: number): (DayHour | null)[] =>
	Array.from({ length: HOURS }, (_, i) => served.get(start + i * 3600) ?? null);

/**
 * The lowest and highest of a day, from midnight to midnight, when each of its hours is served: what its curve draws. The
 * band of the days says them when the low of the night and the high of the daylight are not given (`lowOf`, `highOf`); null else
 * (today, the last days), where the figures of `daily` stand.
 */
export function dayExtremes(
	served: Map<number, DayHour>,
	date: string,
	now: number,
	offsetS: number
): { lo: number; hi: number } | null {
	if (date <= dateAt(now, offsetS)) return null;
	const temps = stripHours(served, dayStart(date, offsetS)).map((h) => h?.tempC ?? null);
	return temps.every(known) ? { lo: Math.min(...temps), hi: Math.max(...temps) } : null;
}

/**
 * The two figures of a day in the band: a list of days, it says the low of the night and the high of the daylight as the days of the
 * home page do; not given, those of the 24 hours (`own`, `dayExtremes`), else those of `daily`.
 */
export const bandFigures = (
	given: PointWeather['daily'][number] | undefined,
	own: { lo: number; hi: number } | null
): { lo: number | null; hi: number | null } => ({
	lo: given?.nightLow?.whole ? given.nightLow.c : (own?.lo ?? given?.tminC ?? null),
	hi: given?.dayHigh?.whole ? given.dayHigh.c : (own?.hi ?? given?.tmaxC ?? null)
});

/**
 * The strongest wind and gust of a day whose hours do not all have theirs: never under what one of its hours says. The gust is said
 * where its `figure`, as written in the visitor's unit, is not that of the wind.
 */
export function dayWind(
	day: PointWeather['daily'][number] | undefined,
	hours: (DayHour | null)[],
	figure: (kmh: number) => string = (kmh) => String(Math.round(kmh))
): { wind: number; gust: number | null } | null {
	if (!known(day?.windMaxKmh) || hours.every((h) => known(h?.windKmh) && known(h?.gustKmh))) return null;
	const wind = Math.max(day.windMaxKmh, ...hours.map((h) => h?.windKmh ?? 0));
	const gust = Math.max(day.gustMaxKmh ?? 0, ...hours.map((h) => h?.gustKmh ?? 0));
	return { wind, gust: gust > wind && figure(gust) !== figure(wind) ? gust : null };
}

/** The sunrise, the sunset and the length of the day; what does not happen that day (polar day and night) is null. */
export function dayOfSun(lat: number, lon: number, date: string, offsetS: number) {
	const a = dayStart(date, offsetS),
		b = a + 86_400;
	const nights = nightsOf(lat, lon, a, b);
	return {
		rise: nights.find(([, to]) => to < b)?.[1] ?? null,
		set: nights.findLast(([from]) => from > a)?.[0] ?? null,
		lengthS: 86_400 - nights.reduce((s, [from, to]) => s + to - from, 0)
	};
}

// --- the sentences -------------------------------------------------------------------------------------------------------------------

/** How a sentence writes its figures: the page's own (`placeFormat`), so that they follow the visitor's units. */
export interface Say {
	lang: Lang;
	tr: Translate;
	/** How far the clock of the place is ahead of UTC. */
	offsetS: number;
	hour: (t: number) => string;
	deg: (c: number) => string;
	wind: (kmh: number) => string;
	mm: (v: number) => string;
	sky: (code: number) => string;
}

/** From this code on, every WMO code is drizzle, rain, snow or a storm. */
const FALLS = 51;
/** The last code of drizzle, freezing drizzle included. */
const LAST_DRIZZLE = 57;
/** Snow, what freezes and storms: drawn whatever the amount, where drizzle and rain are not. */
export const KEPT = (code: number): boolean =>
	[56, 57, 66, 67].includes(code) || SNOW.has(code) || code >= 95;

/** What the nowcast says of the hour to come: its rain in words, or until when it sees none. Both null without a nowcast. */
export interface SoonSaid {
	rain: string | null;
	dryTo: number | null;
}

/** The hour to come in the words of the tile « Pluie dans l'heure » (`rainHeadOf`), so that the sentence over it never says another thing. */
export function soonSaid(w: PointWeather, now: number, say: Say): SoonSaid {
	const bars = rainBars(w, now);
	const head = rainHeadOf(w, rainFirst(bars, now, measuredNow(w.rain, now)), now);
	if (!head) return { rain: null, dryTo: null };
	if (head.key !== 'towns.dryHour' && head.key !== 'towns.dryHalfHour')
		return { rain: say.tr(head.key, { minutes: head.minutes ?? 0 }), dryTo: null };
	const last = bars.at(-1);
	return { rain: null, dryTo: last?.known ? last.at + last.minutes * 60 : null };
}

/**
 * The 12 hours from now in one sentence; null when the rain is not known up to the first one of them: nothing is claimed dry without
 * data. `soon` (the radar and its forecast of the hour) speaks first, then the quarter hours of AROME-PI, then the hours
 * (`rainAhead`): an hour forecast wet is not rain now where a finer source sees none. Nor is anything said dry under a sky of drizzle,
 * rain or snow (`sky`, that of now) of which the hour has no amount, or which the radar can miss (drizzle, snow): that sky is said.
 * The dry spell ends where rain is likely all the same (`likelyRain`), and a rain that has an amount is said after it. `hours` goes on
 * past the 12: a strong wind is followed to its end (`strongWind`).
 */
export function next12Hours(
	hours: (DayHour | null)[],
	say: Say,
	soon: SoonSaid = { rain: null, dryTo: null },
	now: number = hours[0]?.t ?? 0,
	quarters: ShortTermStep[] = [],
	sky: SkyNow = { code: hours[0]?.code ?? null, read: false }
): string | null {
	const end = now + 12 * 3600;
	const h = hours.filter((x): x is DayHour => x != null && x.t < end && x.t + 3600 > now);
	const ahead = soon.rain == null ? rainAhead(hours, quarters, soon.dryTo, now, end) : null;
	if (soon.rain == null && !ahead) return null;
	const head =
		soon.rain ??
		(!ahead!.dry
			? say.tr(ahead!.snow ? 'towns.snowNow' : (ahead!.rate ?? Infinity) >= 1 ? 'day.raining' : 'day.drops')
			: skyOverDry(h.find((x) => x.t <= now)?.mm ?? null, sky, soon.dryTo != null)
				? say.sky(sky.code!)
				: dryWords(hours, ahead!.until, ahead!.snow, Math.max(now, soon.dryTo ?? now), now, end, say));
	const wind = strongWind(hours, now);
	return `${head}${wind ? gustWords(wind, now, say) : ''}.`;
}

/** « Sec jusqu'à 9 h, puis pluie possible (77 %) »: the dry spell from `now` to `until` (null: to `end`); a radar sees it dry to `seen`, `snow` ends it. */
function dryWords(
	hours: (DayHour | null)[],
	until: number | null,
	snow: boolean,
	seen: number,
	now: number,
	end: number,
	say: Say
): string {
	const likely = likelyRain(hours, seen, until ?? end);
	if (!likely) return until == null ? say.tr('day.dry12') : say.tr('day.dryUntil', { h: say.hour(until) });
	const pct = percent(say.lang, likely.pct);
	const p = likely.to - likely.from > 3600 ? say.tr('day.atMost', { p: pct }) : pct;
	const then = until == null ? '' : say.tr(snow ? 'day.thenSnow' : 'day.thenRain', { h: say.hour(until) });
	const head =
		likely.from > now
			? say.tr('day.dryThenLikely', { h: say.hour(likely.from), p })
			: likely.to === until
				? say.tr('day.likelyNow', { p })
				: likely.to >= end
					? say.tr('day.likely12', { p })
					: say.tr('day.likelyUntil', { p, h: say.hour(likely.to) });
	return `${head}${then}`;
}

/** The weather code of now, and whether it was read now rather than forecast for the hour. */
export interface SkyNow {
	code: number | null;
	read: boolean;
}

/**
 * Whether the sky of now is said rather than « sec »: `mm` is the rain of the hour under way, `radar` whether one sees it dry. Without
 * a radar, the weather read now is said over a forecast dry.
 */
const skyOverDry = (mm: number | null, { code, read }: SkyNow, radar: boolean): boolean =>
	code != null &&
	code >= FALLS &&
	((known(mm) && mm < WET) || (!radar && (!known(mm) || read)) || code <= LAST_DRIZZLE || SNOW.has(code));

/**
 * The weather of a day's line. Today's drizzle, rain or snow that is not there yet is said with when it comes (« Bruine ce soir »):
 * the line is read under the weather of now, and « Ciel clair » then « Bruine » on one screen look like a contradiction. The part of
 * the day is the first with two hours of it, so that a rain starting at 17 h is this evening's; the first hour's when none has two.
 * Only the hours of that very weather count: a storm at 17 h is not this morning's because a drizzle is. Without one still to come, or
 * with rain now or within the hour, nothing more is said than the day's own word.
 */
export function daySky(lang: Lang, w: PointWeather, d: PointWeather['daily'][number], now: number): string {
	const label = skyLabel(lang, d.code);
	const offset = w.utcOffsetS ?? 0;
	if ((d.code ?? 0) < FALLS || d.date !== dateAt(now, offset)) return label;
	const code = w.current?.code;
	const soon = rainFirst(rainBars(w, now), now, measuredNow(w.rain, now)) ?? -1;
	if (code == null || code >= FALLS || soon >= 0) return label;
	const falls = [...servedHours(w).values()]
		.filter((h) => h.t + 3600 > now && dateAt(h.t, offset) === d.date && kindOf(h.code) === kindOf(d.code))
		.sort((a, b) => a.t - b.t)
		.map((h) => ({ t: h.t, own: h.code === d.code, part: partOfDay(hourAt(h.t, offset)) }));
	const parts = falls.filter((h) => h.own).map((h) => h.part);
	const part = parts.find((p, i) => parts.indexOf(p) < i) ?? parts[0];
	// It falls before that part of the day, by more than the hour that leads into it: « ce soir » would send someone out in the rain of
	// 14 h, under another code.
	const first = falls.findIndex((h) => h.part === part);
	const early = first > 1 || (first === 1 && falls[1].t - falls[0].t > 3600);
	return part && !early ? `${label} ${t(lang, part)}` : label;
}

/** What falls under a code: a storm, snow, or rain (drizzle and showers too); null when nothing does. */
const kindOf = (code: number | null) =>
	code == null || code < FALLS ? null : code >= 95 ? 'storm' : SNOW.has(code) ? 'snow' : 'rain';

const partOfDay = (hour: number): Parameters<typeof t>[1] =>
	hour < 5
		? 'auroraAlert.tonight'
		: hour < 12
			? 'snowAlert.today.morning'
			: hour < 18
				? 'snowAlert.today.afternoon'
				: 'snowAlert.today.evening';

/**
 * A whole day in one sentence, from the hours its strip draws; null when the rain or the temperature of one is unknown. Hours without
 * rain in a day (`given`) whose chance of rain is one in two or more (`saidDry`) are not said dry: the sentence says that chance. Nor
 * are they in a day given with rain or snow, which falls too little at a time to wet an hour: the sky of that day is said, or its snow.
 * A day given with snow, freezing rain or a storm says so even without an amount: it is drawn with it (`KEPT`).
 */
export function wholeDay(
	hours: (DayHour | null)[],
	say: Say,
	given?: PointWeather['daily'][number]
): string | null {
	if (!hours.length || !hours.every((x): x is DayHour => known(x?.mm) && known(x?.tempC))) return null;
	const h = hours as DayHour[];
	const wet = h.flatMap((x, i) => (x.mm! >= WET ? [i] : []));
	let head = saidDry(0, given?.rainProbabilityPct)
		? say.tr('day.dryAll')
		: `${say.tr('day.rainChance')} ${percent(say.lang, given?.rainProbabilityPct)}`;
	const kept = KEPT(given?.code ?? 0) && saidDry(0, given?.rainProbabilityPct);
	if (!wet.length && given && (wetDay(given.rainMm) || given.snowfallCm || kept)) {
		// Only where the code says nothing that falls: a trace of snow never hides freezing rain, rain or a storm.
		const snows = !!given.snowfallCm && (given.code ?? 0) < FALLS;
		if (!snows && !known(given.code)) return null;
		const mm =
			wetDay(given.rainMm) && !snows && !SNOW.has(given.code ?? -1)
				? `, ${say.mm(Math.round(given.rainMm))}`
				: '';
		head = `${snows ? say.tr('day.snow') : say.sky(given.code!)}${mm}`;
	}
	if (wet.length) {
		const first = wet[0],
			last = wet[wet.length - 1];
		const total = h.reduce((s, x) => s + x.mm!, 0);
		const steady = wet.length >= 0.7 * (last - first + 1);
		const snow = wet.filter((i) => SNOW.has(h[i].code ?? -1)).length * 2 > wet.length;
		const what = snow ? 'day.snow' : total < 0.5 ? 'day.drops' : steady ? 'day.rain' : 'day.showers';
		const whole = first === 0 && last === h.length - 1;
		const span = {
			from: say.hour(h[first].t),
			to: last === h.length - 1 ? say.tr('day.midnight') : say.hour(h[last].t + 3600)
		};
		head = `${say.tr(what)} ${
			whole
				? say.tr(steady ? 'day.allDay' : 'day.onAndOff')
				: say.tr(steady ? 'day.fromTo' : 'day.between', span)
			// The water of the snow is no height of snow: its millimetres are left to the strip.
		}${snow || total < 0.5 ? '' : `, ${say.mm(total)}`}`;
	}
	const temps = h.map((x) => x.tempC!);
	const range = say.tr('day.range', { lo: say.deg(Math.min(...temps)), hi: say.deg(Math.max(...temps)) });
	// The strongest gust is one of the whole day, never of the hours known alone.
	const top = h.every((x) => known(x.gustKmh)) ? h.reduce((a, x) => (x.gustKmh! > a.gustKmh! ? x : a)) : null;
	const gust =
		top && top.gustKmh! >= STRONG_GUST
			? say.tr('day.gustsAt', { v: say.wind(top.gustKmh!), h: say.hour(top.t) })
			: '';
	return `${head}, ${range}${gust}.`;
}

/** One day of `daily` in a sentence, where its hours are not all served. */
export function daySentence(d: PointWeather['daily'][number] | undefined, say: Say): string | null {
	if (!d || !known(d.code) || !known(d.tminC) || !known(d.tmaxC)) return null;
	const rain = known(d.rainMm) && d.rainMm >= 0.5 ? `, ${say.mm(Math.round(d.rainMm))}` : '';
	return `${say.sky(d.code)}, ${say.tr('day.range', { lo: say.deg(d.tminC), hi: say.deg(d.tmaxC) })}${rain}.`;
}

/**
 * The sky of now: that of `current` while it was read in the hour under way, else that forecast for the hour. An answer read before
 * that hour began says the weather of its own time.
 */
function skyNow(w: PointWeather, own: (DayHour | null)[], now: number): SkyNow {
	const start = hourFloor(now, w.utcOffsetS ?? 0);
	const read = w.generated != null && w.generated >= start && w.current?.code != null;
	return { code: read ? w.current!.code : (own.find((h) => h?.t === start)?.code ?? null), read };
}

/** The sentence at the head of a day. */
export function sentenceOf(
	w: PointWeather,
	date: string,
	hours: (DayHour | null)[],
	now: number,
	say: Say
): string | null {
	const today = date <= dateAt(now, w.utcOffsetS ?? 0);
	const given = w.daily.find((d) => d.date === date);
	// The lowest and highest of the curve where it is whole, so that the sentence never says another figure than the strip.
	const temps = today ? [] : hours.map((h) => h?.tempC ?? null);
	const whole = temps.length > 0 && temps.every(known);
	// The clock of a page moves by the minute: it may be a little behind the answer.
	const at = Math.max(now, w.generated ?? now);
	// The first hour drawn has the weather of now (`withCurrent`), which is not what its rain is made of; read before that hour, nor is
	// it that of its gusts.
	const served = servedHours(w);
	const before = w.generated != null && w.generated < hourFloor(at, w.utcOffsetS ?? 0);
	const own = hours.map((h) => {
		const forecast = h && served.get(h.t);
		return !forecast ? h : before ? forecast : { ...h, code: forecast.code };
	});
	// The gusts are served past the hours drawn: the wind of today may end there.
	const last = own.findLast((h) => h != null)?.t ?? Infinity;
	const after = [...served.values()].filter((h) => h.t > last && h.gustKmh != null).sort((a, b) => a.t - b.t);
	return (
		(today
			? next12Hours(
					[...own, ...after],
					say,
					soonSaid(w, now, say),
					at,
					w.shortTerm?.steps ?? [],
					skyNow(w, own, at)
				)
			: wholeDay(hours, say, given)) ??
		daySentence(
			given && whole ? { ...given, tminC: Math.min(...temps), tmaxC: Math.max(...temps) } : given,
			say
		)
	);
}

// --- the address ---------------------------------------------------------------------------------------------------------------------

/**
 * The day and the hour a page was opened on: `?d=2026-12-24&h=16`, the hour counted from the midnight that day begins with, at
 * the place (up to 47: today's strip goes past the next midnight). The place stays in the fragment, which never leaves the browser. What cannot be read is left out.
 */
export function readChoice(query: URLSearchParams): { date: string | null; hour: number | null } {
	const d = query.get('d') ?? '';
	const h = query.get('h') ?? '';
	const real = /^\d{4}-\d{2}-\d{2}$/.test(d) && !Number.isNaN(Date.parse(`${d}T00:00:00Z`));
	return {
		date: real && addDays(d, 0) === d ? d : null,
		hour: /^\d{1,2}$/.test(h) && Number(h) < 2 * HOURS ? Number(h) : null
	};
}

/** The address of a day (and an hour) at the place of `hash`; without a date, the day under way when it is opened. */
export const dayHref = (hash: string, date: string | null, hour: number | null = null) =>
	`/home/day${date == null ? '' : `?d=${date}${hour == null ? '' : `&h=${hour}`}`}${hash}`;

/** « 10 mm », « 0,4 mm »: a height of rain in a sentence, whole from 10 mm on. */
export const mmWords = (lang: Lang, v: number) => `${number(lang, v, v >= 10 ? 0 : 1)}\u00a0mm`;

/** The sky of an hour in words, a clear one at night said as the app does. */
export const hourSky = (lang: Lang, h: DayHour) =>
	h.code == null
		? null
		: h.code === 0 && !h.isDay
			? inLang(lang, { fr: 'Nuit claire', en: 'Clear night' })
			: skyLabel(lang, h.code);
