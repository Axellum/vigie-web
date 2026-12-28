// The small widget of a place, « the frise » (piste F of the sketches of 2026-11-27, chosen by the author): the weather now and a
// discreet warning, then one band, the next hour as its twelve steps of rain followed by the next hours or days in « Lueur »
// columns, and the sentence of the rain under it. Pure: the rules are the Home Assistant card's own (`static/ha-card/vigie-card.js`:
// hourSlots, daysBlock, nowcastFirst, nowcastBars, rainTile, nextRain, glow), read from the site's copy of the answer
// (`PointWeather`), so that the card, the Android widgets and this page say one thing. The medium and large widgets are the card
// itself (CardWidget.svelte).
import { type Lang, inLang } from '../i18n';
import { inSentence } from '../langRules';
import { RAIN_HEAVY_FROM_MM_H, RAIN_MODERATE_FROM_MM_H } from '../rainBounds';
import type { HourlyWeatherPoint, PointWeather } from '../types';
import type { IconKind } from './familyIcons';
import { dayLabel, type VigilanceView } from './model';
import type { WidgetTheme } from './params';
import { highOf, lowOf } from '../timeLoupe';
import { RAIN_SCALE, scaleColour, tempTone, toneTheme, type ToneGround } from './stripTones';

// --- the palette ---------------------------------------------------------------------------------------------------------------------

export interface IconColours {
	sun: string;
	moon: string;
	cloud: string;
	darkCloud: string;
	water: string;
	snow: string;
	flash: string;
	mist: string;
}

/** The colours of the card's themes (its `PALETTES`): the texts, the levels, the rain and the glow (the temperature: `tempColour`). */
export interface BoardPalette {
	text: string;
	t2: string;
	t3: string;
	t4: string;
	rule: string;
	accent: string;
	/** The text on a coloured pill. */
	on: string;
	green: string;
	yellow: string;
	orange: string;
	red: string;
	wind: string;
	rain: string;
	glowNight: string;
	glowCloud: string;
	glowSun: string;
	glowStrength: number;
	/** A dry bar, the hollow of a dot. */
	hollow: string;
	/** The background under the drawings (the hollow dots of the days are punched in it). */
	card: string;
	icon: IconColours;
}

const DARK: BoardPalette = {
	text: '#F4F7FA',
	t2: '#CBD5DF',
	t3: '#A3B1C0',
	t4: '#7D8B9B',
	rule: '#2C3947',
	accent: '#3DDC97',
	on: '#10151C',
	green: '#6FE3B0',
	yellow: '#FFD25C',
	orange: '#FFA24D',
	red: '#FF6B5E',
	wind: '#7FD1FF',
	rain: '#58B4FF',
	glowNight: '#6F8FE0',
	glowCloud: '#A9B6C4',
	glowSun: '#FFC94A',
	glowStrength: 1,
	hollow: '#3A4654',
	card: '#19232E',
	icon: {
		sun: '#FFC83D',
		moon: '#EFE9CF',
		cloud: '#E3EAF2',
		darkCloud: '#8F9DB2',
		water: '#58B4FF',
		snow: '#FFFFFF',
		flash: '#FFD93D',
		mist: '#AAB6C4'
	}
};

const LIGHT: BoardPalette = {
	text: '#12171C',
	t2: '#37424E',
	t3: '#4F5C6A',
	t4: '#5F6B78',
	rule: '#D5DBE2',
	accent: '#0E8F5F',
	on: '#FFFFFF',
	green: '#1B8A5A',
	yellow: '#8A6400',
	orange: '#B45309',
	red: '#C22F2F',
	wind: '#0F78B0',
	rain: '#1E78D6',
	glowNight: '#4A68C4',
	glowCloud: '#8C9AAA',
	glowSun: '#F0B400',
	glowStrength: 0.8,
	hollow: '#C9D1DA',
	card: '#FFFFFF',
	icon: {
		sun: '#F2A900',
		moon: '#B9A642',
		cloud: '#B8C3CF',
		darkCloud: '#7D8B9B',
		water: '#1E78D6',
		snow: '#7FA6CC',
		flash: '#E0A800',
		mist: '#8C99A8'
	}
};

/** The palette of a theme of the widget: the card's dark one under the sky, with the sky's own gold for « now ». */
export function boardPalette(theme: WidgetTheme): BoardPalette {
	if (theme === 'light') return LIGHT;
	if (theme === 'sky') return { ...DARK, accent: '#FFC857', card: '#1B2A44' };
	return DARK;
}

const hex = (h: string) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
const clamp = (v: number, a: number, b: number) => Math.max(a, Math.min(b, v));
const num = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);
export const r1 = (v: number) => Math.round(v * 10) / 10;

/** Between two colours, `t` from 0 to 1. */
export function mix(a: string, b: string, t: number): string {
	const x = hex(a),
		y = hex(b);
	return `#${x
		.map((v, i) =>
			Math.round(v + (y[i] - v) * t)
				.toString(16)
				.padStart(2, '0')
		)
		.join('')}`;
}

/** A colour with an opacity. */
export function alpha(colour: string, a: number): string {
	const [r, g, b] = hex(colour);
	return `rgba(${r},${g},${b},${Math.round(a * 1000) / 1000})`;
}

/**
 * The colour of a temperature (°C): the one table of the card, frost apart (`tempTone` of ./stripTones), readable on the grounds
 * where it is written (`page`, or the « Lueur » columns); the colour of the faint text when unknown.
 */
export function tempColour(
	P: BoardPalette,
	t: number | null,
	where: ToneGround = 'page',
	digits = 0
): string {
	return tempTone(toneTheme(P.text), t, where, digits) ?? P.t2;
}

/** The colour of a bar of rain by its rate (mm/h), on the one scale of the rain (`RAIN_SCALE`); the first class under it. */
export const rainColour = (P: BoardPalette, mmH: number): string =>
	scaleColour(toneTheme(P.text), 'rain', Math.max(mmH, RAIN_SCALE[0][0])) ?? P.rain;

/**
 * The glow of a column, top to bottom (« Lueur »): the tint of its sky, grey to gold with its share of sun, navy at night, fading
 * downwards. Three stops, as the card's linear gradient.
 */
export function glow(
	P: BoardPalette,
	sun: number | null,
	day: boolean
): { offset: number; colour: string }[] {
	const s = clamp(num(sun) ? sun : 0.3, 0, 1);
	const col = day ? mix(P.glowCloud, P.glowSun, s) : P.glowNight;
	const a = (day ? 0.11 + 0.21 * s : 0.16) * P.glowStrength;
	return [
		{ offset: 0, colour: alpha(col, Math.min(0.62, a * 2.3)) },
		{ offset: 0.38, colour: alpha(col, a * 0.9) },
		{ offset: 1, colour: alpha(col, 0.03) }
	];
}

/**
 * The tile under the hour or the day of a column of the frise, as the card's headers (the owner's choice C on 2026-12-20, for the
 * card and then the widget): from the plain glass to a dark gold by the sun of its column in the dark themes, from grey to gold in
 * the light one; a night's column has the plain glass (or grey).
 */
export const HEAD_TILE: Record<'dark' | 'light', { glass: string; sun: string }> = {
	dark: { glass: '#22304A', sun: '#8A680F' },
	light: { glass: '#E2E8EF', sun: '#F2C75A' }
};
export function headTile(P: BoardPalette, sun: number | null, day: boolean): string {
	const t = HEAD_TILE[toneTheme(P.text)];
	return day ? mix(t.glass, t.sun, clamp(num(sun) ? sun : 0.3, 0, 1)) : t.glass.toLowerCase();
}

// --- the sky ------------------------------------------------------------------------------------------------------------------------

/** The icon of a WMO weather code, as the Meridien screen and the card choose it. */
export function wmoKind(code: number | null | undefined): IconKind | null {
	if (!num(code)) return null;
	if (code === 0) return 'soleil';
	if (code <= 2) return 'eclaircies';
	if (code === 45 || code === 48) return 'brouillard';
	if (code >= 51 && code <= 55) return 'bruine';
	if (code === 56 || code === 57 || code === 66 || code === 67) return 'pluie_verglacante';
	if (code === 65) return 'pluie_forte';
	if (code >= 51 && code <= 67) return 'pluie';
	if (code === 75) return 'neige_forte';
	if (code === 77) return 'grains_de_neige';
	if (code >= 71 && code <= 77) return 'neige';
	if (code === 80 || code === 81) return 'averses';
	if (code === 82) return 'averses_violentes';
	if (code === 85 || code === 86) return 'averses_neige';
	if (code === 96 || code === 99) return 'orage_grele';
	if (code >= 95) return 'orage';
	return 'couvert';
}

const NIGHT_ICON: Partial<Record<IconKind, IconKind>> = {
	soleil: 'lune',
	eclaircies: 'nuit_nuageuse',
	averses: 'averses_nuit',
	averses_neige: 'averses_neige_nuit'
};

/** The night drawing of a kind, when it has one. */
export const atNight = (kind: IconKind | null, isDay: boolean): IconKind | null =>
	kind && !isDay ? (NIGHT_ICON[kind] ?? kind) : kind;

/** The share of sun of a weather code, when the hours give no cloud cover. */
export const sunOfCode = (code: number | null | undefined) =>
	!num(code)
		? 0.3
		: code === 0
			? 0.9
			: code === 1
				? 0.75
				: code === 2
					? 0.5
					: code === 3
						? 0.12
						: code <= 48
							? 0.1
							: 0.06;

/** The share of sun of some hours: 1 - their cloud cover, over the hours of daylight; null without them. */
export function sunOfHours(hours: HourlyWeatherPoint[]): number | null {
	const lit = hours.filter((h) => h.isDay !== false && num(h.cloudCoverPct));
	return lit.length ? lit.reduce((a, h) => a + 1 - (h.cloudCoverPct as number) / 100, 0) / lit.length : null;
}

/** Where the wind of some hours comes from: the mean of their vectors, weighted by the speed. */
export function windFrom(hours: HourlyWeatherPoint[]): number | null {
	let x = 0,
		y = 0;
	for (const h of hours)
		if (num(h.windDeg) && num(h.windKmh)) {
			x += Math.sin((h.windDeg * Math.PI) / 180) * h.windKmh;
			y += Math.cos((h.windDeg * Math.PI) / 180) * h.windKmh;
		}
	return x || y ? ((Math.atan2(x, y) * 180) / Math.PI + 360) % 360 : null;
}

// --- the hours -----------------------------------------------------------------------------------------------------------------------

export interface Slot {
	/** The start of the slot (epoch seconds UTC). */
	ts: number;
	/** The temperature at its start. */
	temp: number;
	kind: IconKind | null;
	day: boolean;
	/** Its share of sun by day, null at night. */
	sun: number | null;
	/** The sum of its rain, mm. */
	mm: number | null;
	/** Its highest chance of rain, %. */
	chance: number | null;
	/** Its mean wind and highest gust, km/h. */
	wind: number | null;
	gust: number | null;
	/** Where its wind comes from, degrees. */
	deg: number | null;
	/** Its storm, the highest level of its hours (`stormLevel`): 0 none, 1 possible, 2 likely, 3 strong. */
	storm: number;
}

// --- the storms -----------------------------------------------------------------------------------------------------------------------

/**
 * The highest level of storm over [from, to) among the stormy hours of the answer (`stormHours`, one rule for every strip, the
 * card's `stormLevel`): 0 none, 1 possible, 2 likely, 3 strong.
 */
export function stormLevel(w: PointWeather | null, from: number, to: number): number {
	let r = 0;
	for (const h of w?.stormHours ?? []) if (h.t + 3600 > from && h.t < to) r = Math.max(r, h.level);
	return r;
}

/** The highest level of storm of a day, by the place's date, over its hours not past (the card's `stormOfDay`). */
export function stormOfDay(w: PointWeather | null, date: string, now: number): number {
	const offset = w?.utcOffsetS ?? 0;
	let r = 0;
	for (const h of w?.stormHours ?? [])
		if (h.t + 3600 > now && localDay(h.t, offset) === date) r = Math.max(r, h.level);
	return r;
}

/** The colour of a bolt by its level, as the card's: strong in orange, likely in yellow, possible a paler yellow. */
export const stormColour = (P: BoardPalette, level: number): string =>
	level >= 3 ? P.orange : level === 2 ? P.yellow : `${P.yellow}73`;

/** The words of a level of storm, for the name of its bolt (« Orage probable »). */
export const stormKey = (level: number) =>
	level >= 3
		? ('start.alert.storm.strong' as const)
		: level === 2
			? ('start.alert.storm.likely' as const)
			: ('start.alert.storm.possible' as const);

/** The card's bolt, `size` px, in `colour`: inline after a name, or placed by its parent. */
export const boltSvg = (size: number, colour: string): string =>
	`<svg class="bolt" width="${size}" height="${size}" viewBox="0 0 24 24" aria-hidden="true"><path d="${BOLT_PATH}" fill="${colour}"/></svg>`;
export const BOLT_PATH = 'M13 2 L4 14 H11 L10 22 L20 9 H13 Z';

const sum = (l: number[]) => l.reduce((a, b) => a + b, 0);
const values = (list: HourlyWeatherPoint[], key: keyof HourlyWeatherPoint) =>
	list.map((h) => h[key]).filter(num);

/** The hours of the answer from the current one on, with a temperature. */
function hoursFrom(w: PointWeather | null, now: number): HourlyWeatherPoint[] {
	const from = now - (now % 3600);
	return (w?.hourly ?? []).filter((h) => num(h.t) && h.t >= from && num(h.tempC));
}

/**
 * The next hours by `step` hours, at most `count` slots, as the card makes them: the temperature at the start of the slot, its
 * most significant weather (the highest WMO code), the sum of its rain, its highest chance, its mean wind and highest gust. Fewer
 * than four slots: none (the block is left out).
 */
export function hourSlots(w: PointWeather | null, now: number, step: number, count: number): Slot[] {
	const hours = hoursFrom(w, now);
	const n = Math.min(Math.floor(hours.length / step), count);
	if (n < 4) return [];
	const slots: Slot[] = [];
	for (let i = 0; i < n; i++) {
		const g = hours.slice(i * step, (i + 1) * step);
		const codes = values(g, 'weatherCode');
		const code = codes.length ? Math.max(...codes) : null;
		const day = g[0].isDay !== false;
		const mm = values(g, 'precipMm'),
			p = values(g, 'precipProbPct'),
			wind = values(g, 'windKmh'),
			gust = values(g, 'windGustKmh');
		slots.push({
			ts: g[0].t,
			temp: g[0].tempC as number,
			kind: atNight(wmoKind(code), day),
			day,
			sun: day ? (sunOfHours(g) ?? sunOfCode(code)) : null,
			mm: mm.length ? sum(mm) : null,
			chance: p.length ? Math.max(...p) : null,
			wind: wind.length ? sum(wind) / wind.length : null,
			gust: gust.length ? Math.max(...gust) : null,
			deg: windFrom(g),
			storm: stormLevel(w, g[0].t, g[g.length - 1].t + 3600)
		});
	}
	return slots;
}

// --- the days ------------------------------------------------------------------------------------------------------------------------

export interface DayColumn {
	date: string;
	/** The place's own today; none of the days is when the answer has no temperature for it. */
	today: boolean;
	/** `Auj.` for today, else the day and its number (`Ven 28`). */
	name: string;
	/** The day alone (`Ven`), for a narrow column. */
	short: string;
	kind: IconKind | null;
	tmax: number;
	tmin: number;
	/** The rain of the day, mm. */
	mm: number | null;
	sun: number;
	/** Its storm, the highest level of its hours not past (`stormOfDay`), 0 none. */
	storm: number;
}

/** The place's own date of an instant. */
const localDay = (t: number, offsetS: number) => new Date((t + offsetS) * 1000).toISOString().slice(0, 10);

/** The date of today at the place of an answer (`YYYY-MM-DD`). */
export const todayAt = (w: PointWeather, now: number): string => localDay(now, w.utcOffsetS ?? 0);

/** Today in an answer, by the date of the place: the answer may start with tomorrow, or have today without its temperatures. */
export const todayOf = (
	w: PointWeather | null | undefined,
	now: number
): PointWeather['daily'][number] | null => w?.daily.find((d) => d.date === todayAt(w, now)) ?? null;

/** The days from today on (by the place's date), at most `count`, each with its highest and lowest; fewer than two: none. */
export function dayColumns(w: PointWeather | null, now: number, lang: Lang, count = 5): DayColumn[] {
	if (!w) return [];
	const offset = w.utcOffsetS ?? 0;
	const today = localDay(now, offset);
	const hourly = w.hourly ?? [];
	const list = w.daily.filter((d) => d.date >= today && num(d.tmaxC) && num(d.tminC)).slice(0, count);
	if (list.length < 2) return [];
	return list.map((d) => {
		const isToday = d.date === today;
		const lit = hourly.filter((h) => num(h.t) && localDay(h.t, offset) === d.date && h.isDay === true);
		const short = dayLabel(lang, d.date);
		return {
			date: d.date,
			today: isToday,
			name: isToday ? inLang(lang, { fr: 'Auj.', en: 'Today' }) : `${short} ${Number(d.date.slice(8))}`,
			short: isToday ? inLang(lang, { fr: 'Auj.', en: 'Today' }) : short,
			kind: wmoKind(d.code),
			tmax: highOf(d) as number,
			tmin: lowOf(d) as number,
			mm: d.rainMm,
			sun: sunOfHours(lit) ?? sunOfCode(d.code),
			storm: stormOfDay(w, d.date, now)
		};
	});
}

// --- the rain of the hour ------------------------------------------------------------------------------------------------------------

export interface RainBar {
	/** The rate of the step, mm/h. */
	r: number;
	/** The start of the step (epoch seconds UTC). */
	at: number;
	minutes: number;
	/** False when the answer does not say when its steps start (an older API): the bars count from now. */
	known: boolean;
	/**
	 * A step wet with no rate known: the radar says it rains now with no class on the place nor within 1 km, over a dry step of the
	 * forecast (a shower it saw within 5 km, ADR 0100 of vigie-api). Its `r` is the first class, 0.1 mm/h, so that it counts as
	 * wet, never as a figure: it is drawn as a dashed outline (`stepHeight`, the card's `noRateMark`), written with no rate and
	 * said with no strength.
	 */
	noRate?: boolean;
}

/** How long a radar image says the rain of now: 20 minutes after the end of its 5 minutes (the card's `MEASURED_FOR_S`). */
export const MEASURED_FOR_S = 1200;

/**
 * Whether it rains now as the radar measured it (`rain_nowcast.wet_now` from the `radar`, ADR 0082 and 0100 of vigie-api: rain
 * measured on the place, or the forecast's step of now wet with a shower measured within 5 km), while its image is at most 20
 * minutes old: it says the step of now, which in the steps is a forecast made a quarter of an hour before. Null when the radar
 * was not read, or too long ago: the steps say it all. The card's `measuredNow`.
 */
export function measuredNow(rain: PointWeather['rain'] | null | undefined, now: number): boolean | null {
	if (rain?.wetNowSource !== 'radar' || typeof rain.wetNow !== 'boolean' || !num(rain.radarUtc)) return null;
	return now - rain.radarUtc <= MEASURED_FOR_S ? rain.wetNow : null;
}

/**
 * The rate of the step of now where the radar measured rain: the strongest class within 1 km, the pixel of the place included, as
 * the API reads the intensity of the rain of now (ADR 0101 of vigie-api); 0 for a rain of now the radar saw only within 5 km
 * (ADR 0100), whose rate is not known.
 */
const measuredRate = (rain: NonNullable<PointWeather['rain']>) =>
	Math.max(num(rain.radarMmH) ? rain.radarMmH : 0, num(rain.radarNearMmH) ? rain.radarNearMmH : 0);

/**
 * The steps of the nowcast still to come, the one in progress included, as the card reads them: twelve 5-minute rates (PIAF, in
 * France) or the 15-minute amounts of Open-Meteo, as rates. The step of now is the radar's when it was read (`measuredNow`):
 * rain measured makes it wet, at the rate measured if the steps said less, or with no rate known (`noRate`) when neither the radar
 * nor the steps give one; no rain measured makes it dry, whatever the steps said.
 */
export function rainBars(w: PointWeather | null, now: number): RainBar[] {
	const rain = w?.rain;
	const rates = rain?.rate5mMmH?.length ? rain.rate5mMmH : null;
	const steps = rain?.mmPerStep?.length ? rain.mmPerStep : null;
	if (!rain || (!rates && !steps)) return [];
	const minutes = rates ? 5 : (rain.stepMinutes ?? 15);
	const start = num(rain.startUtc) ? rain.startUtc : null;
	// A rate that would be written 0 is no rain: the words never say « rain, up to 0 mm/h ».
	const series = (rates ?? (steps as number[]).map((v) => (v * 60) / minutes)).map((r) => (r < 0.05 ? 0 : r));
	const measured = measuredNow(rain, now);
	return series
		.map((r, i) => ({ r, minutes, known: start !== null, at: (start ?? now) + i * minutes * 60 }))
		.filter((b) => !b.known || b.at + b.minutes * 60 > now)
		.map((b) => {
			if (measured === null || !b.known || b.at > now) return b;
			if (!measured) return { ...b, r: 0 };
			const r = Math.max(b.r, measuredRate(rain));
			return r > 0 ? { ...b, r } : { ...b, r: 0.1, noRate: true };
		});
}

/** The strongest rate of the steps whose rate is known, mm/h; 0 without one (a step wet with no rate known has none). */
export const ratedPeak = (bars: RainBar[]) => Math.max(0, ...bars.filter((b) => !b.noRate).map((b) => b.r));

/**
 * The rain of the hour as every page says it: whether some falls (null when nobody can say) and its strongest rate in mm/h (null
 * when no rate is known). Both come from the steps still to come, the one of now as the radar measured it (`rainBars`), as the
 * bars of the home page and of the card; the API's own summary (`rain_expected_60m`, `max_mm_h`), which counts the steps already
 * past and not the radar, is read only for an answer without steps.
 */
export function rainOfHour(
	w: PointWeather | null,
	now: number
): { wet: boolean | null; peak: number | null } {
	const rain = w?.rain;
	if (!rain) return { wet: null, peak: null };
	if (!rain.rate5mMmH?.length && !rain.mmPerStep?.length) {
		return { wet: rain.expected60, peak: rain.maxMmH };
	}
	const bars = rainBars(w, now);
	const peak = ratedPeak(bars);
	return { wet: bars.length ? bars.some((b) => b.r > 0) : null, peak: peak > 0 ? peak : null };
}

/**
 * Whether the nowcast covers only the next half hour (`horizon_minutes` 30: Météo-France's radar extended by Vigie in
 * Martinique and Guadeloupe), which says nothing of the rain after it: the words say « dans la demi-heure ».
 */
export const rainHalfHour = (rain: PointWeather['rain'] | null | undefined): boolean =>
	num(rain?.horizonMinutes) && (rain?.horizonMinutes as number) < 60;

/**
 * The minutes to the first rain of the hour, 0 when it rains now, -1 for none; null without a nowcast (the card's rule). `measured`
 * (`measuredNow`): rain the radar measured now is rain now, even where the answer has no steps.
 */
export function rainFirst(bars: RainBar[], now: number, measured: boolean | null = null): number | null {
	if (measured === true) return 0;
	if (!bars.length) return null;
	const wet = bars.find((b) => b.r > 0);
	if (!wet) return -1;
	return wet.known ? Math.max(0, Math.ceil((wet.at - now) / 60)) : bars.indexOf(wet) * wet.minutes;
}

/** The smallest bar of a rain, px: a light rain still seen. */
export const RAIN_BAR_MIN = 4;

/** The height of a bar in a drawing `height` tall: the square root keeps a light rain visible next to a downpour. */
export const barHeight = (r: number, height: number, dry = 2) =>
	r > 0
		? r1(Math.max(RAIN_BAR_MIN, RAIN_BAR_MIN + Math.sqrt(Math.min(r, 4) / 4) * (height - RAIN_BAR_MIN)))
		: dry;

/**
 * The height of a step's bar; a step wet with no rate known (`noRate`) is as tall as the smallest bar of a rain and 2 px above a dry
 * step (5 px over the 3 of the widget's frise, as the card's tile), drawn as a dashed outline of 1 px in the colour of a light rain,
 * not filled (`NO_RATE_DASH`), so it is never taken for a rain measured: the card's `noRateMark`.
 */
export const stepHeight = (b: RainBar, height: number, dry = 2) =>
	b.noRate ? Math.max(RAIN_BAR_MIN, dry + 2) : barHeight(b.r, height, dry);

/** The dashes of the outline of a step wet with no rate known, in an SVG (`stroke-dasharray`). */
export const NO_RATE_DASH = '3 2';

// --- the warnings --------------------------------------------------------------------------------------------------------------------

const LEVEL_WORD = {
	fr: { RED: 'rouge', ORANGE: 'orange', YELLOW: 'jaune', GREEN: 'verte' },
	en: { RED: 'Red', ORANGE: 'Orange', YELLOW: 'Yellow', GREEN: 'Green' }
} as const;

/**
 * The words of the warning's pill, as on Android: the phenomenon and its level (`Vent jaune`, `Yellow wind`), `+n` for the
 * others; null without a level. `short`, for the compact size: the phenomenon alone, the colour of the pill tells its level.
 */
export function pillWords(lang: Lang, v: VigilanceView, short = false): string | null {
	const level = v.level;
	if (!level || !(level in LEVEL_WORD.fr)) return null;
	const other = lang !== 'fr' && lang !== 'en';
	const named = inLang(lang, LEVEL_WORD)[level as keyof typeof LEVEL_WORD.fr];
	const word = other ? inSentence(lang, named) : named;
	const first = v.labels[0];
	const base = first
		? short
			? first
			: other
				? // "Tormentas · rojo": the colour has no word to agree with.
					`${first} · ${word}`
				: inLang(lang, { fr: '{what} {level}', en: '{level} {what}' })
						.replace('{level}', word)
						.replace('{what}', lang === 'fr' ? first : first.charAt(0).toLowerCase() + first.slice(1))
		: inLang(lang, { fr: 'Vigilance {level}', en: '{level} warning' }).replace('{level}', word);
	const more = Math.max(0, v.labels.length - 1) + v.more;
	return more > 0 ? `${base} +${more}` : base;
}

/** The colour of a level, from the palette. */
export const levelColour = (P: BoardPalette, level: string | null) =>
	level === 'RED' ? P.red : level === 'ORANGE' ? P.orange : level === 'YELLOW' ? P.yellow : P.t3;

// --- the frise of the small widget -------------------------------------------------------------------------------------------------

/** The words of a rate of rain (mm/h): light under 2, moderate under 8, heavy from 8. */
export type RainStrength = 'light' | 'moderate' | 'heavy';
export const rainStrength = (r: number): RainStrength =>
	r >= RAIN_HEAVY_FROM_MM_H ? 'heavy' : r >= RAIN_MODERATE_FROM_MM_H ? 'moderate' : 'light';

/**
 * What the sentence of the rain adds after its head, as the card's rain tile: how strong the rain of the hour is (its first wet step
 * and its strongest), or after a dry hour when the next rain comes, or until when it stays dry.
 */
export type RainNote =
	| { kind: 'strength'; first: RainStrength; peak: RainStrength; after?: true }
	| { kind: 'next'; at: number }
	| { kind: 'dry'; until: number };

/**
 * The note of the rain. After a dry hour the card reads the nowcast, then AROME-PI, then the hours; the site's copy of the answer
 * keeps no AROME-PI steps, so here the nowcast then the hours (a rain of a few minutes between them may come out an hour later).
 */
export function rainNote(
	w: PointWeather | null,
	bars: RainBar[],
	now: number,
	head?: ReturnType<typeof rainHeadOf>
): RainNote | null {
	const wet = bars.filter((b) => b.r > 0);
	if (wet.length) {
		// Beside the head, the strength is that of the rain it announces: not of the drops before it, and none for a few drops.
		if (head?.key === 'towns.rainLight' || head?.key === 'towns.snowLight') return null;
		const said = head?.window?.at;
		if (said != null) wet.splice(0, wet.length, ...wet.filter((b) => b.at >= said));
		// The strengths of the steps whose rate is known. A first wet step with none (`noRate`) says no strength: « Il pleut »
		// alone, then the strengths from the first step known, after it (`after`: « Il pleut, puis forte », the card's `then_on`).
		const rated = wet.filter((b) => !b.noRate);
		if (!rated.length) return null;
		return {
			kind: 'strength',
			first: rainStrength(rated[0].r),
			peak: rainStrength(Math.max(...rated.map((b) => b.r))),
			...(wet[0].noRate ? { after: true as const } : {})
		};
	}
	const slots: { from: number; to: number; wet: boolean }[] = [];
	let end = now;
	const push = (from: number, to: number, isWet: boolean) => {
		if (to <= end) return;
		slots.push({ from: Math.max(from, end), to, wet: isWet });
		end = to;
	};
	for (const b of bars) push(b.at, b.at + b.minutes * 60, b.r > 0);
	for (const h of w?.hourly ?? []) if (num(h.t) && num(h.precipMm)) push(h.t, h.t + 3600, h.precipMm >= 0.1);
	// After a dry half hour (the radar extended by Vigie) the next rain is looked for from its end, not from the hour.
	const lastBar = bars.at(-1);
	const after = rainHalfHour(w?.rain) && lastBar?.known ? lastBar.at + lastBar.minutes * 60 : now + 3600;
	const next = slots.find((x) => x.wet && x.to > after);
	if (next) return { kind: 'next', at: Math.max(next.from, after) };
	const last = slots.at(-1);
	return last && last.to > after ? { kind: 'dry', until: last.to } : null;
}

const SNOWY = (code: number | null | undefined) =>
	num(code) && ((code >= 71 && code <= 77) || code === 85 || code === 86);

/** Whether the precipitation at an instant is snow: the weather of its hour, else the weather now (the card's rule, without AROME-PI). */
export function snowAt(w: PointWeather | null, ts: number): boolean {
	const hour = (w?.hourly ?? []).find((h) => num(h.t) && h.t <= ts && ts < h.t + 3600);
	return SNOWY(hour ? hour.weatherCode : w?.current?.code);
}

/** The words of the head of the rain of the hour, keys of the site's texts. */
export type RainHeadKey =
	| 'towns.dryHour'
	| 'towns.dryHalfHour'
	| 'towns.rainNow'
	| 'towns.snowNow'
	| 'towns.rainIn'
	| 'towns.snowIn'
	| 'towns.rainLight'
	| 'towns.snowLight';

/** A rain announced: its first step (`at`) and when it is likely to start, if it comes (epoch seconds UTC); `fromNow`: it can start at any moment. */
export interface RainWindow {
	at: number;
	from: number;
	to: number;
	fromNow: boolean;
}

/** A 5-minute step is announced as a rain on its way above this rate, mm/h: the API's own (`WET_RATE_MM_H` of `/v1/rain/soon`). */
export const RAIN_SAID_FROM_MM_H = 0.7;

/**
 * How far from the time announced the rain starts, minutes either way, by how far ahead it is announced. Measured on 120 days of
 * 2023 and 2024 against Météo-France's rain gauges and radar: when the rain comes it starts within these about three times out of
 * four. It does not come at all about one time in three.
 */
export const rainMargin = (minutes: number): number => (minutes <= 16 ? 15 : minutes <= 36 ? 20 : 30);

/** The minutes to a rain as they are said: to the nearest 5, never fewer; the steps last 5 minutes and their start is less sure still. */
export const aboutMinutes = (minutes: number): number => Math.max(5, Math.round(minutes / 5) * 5);

/** Where the window of a rain falls on a drawing of its bars `width` wide, cut at both ends; null when none of it is there. */
export function windowSpan(
	bars: RainBar[],
	window: RainWindow | null | undefined,
	width: number
): { x: number; width: number } | null {
	const last = bars.at(-1);
	if (!window || !last) return null;
	const start = bars[0].at,
		span = last.at + last.minutes * 60 - start;
	const x = clamp((window.from - start) / span, 0, 1) * width,
		end = clamp((window.to - start) / span, 0, 1) * width;
	return end > x ? { x: r1(x), width: r1(end - x) } : null;
}

/**
 * The head of the rain of the hour, as the card's rain tile: no rain in the hour (or in the half hour the nowcast covers), rain now
 * or in so many minutes (`first`, from `rainFirst`), snow rather than rain when the weather of that moment is snow (`snowAt`: « Il
 * neige », « Neige dans environ 10 min »). Null without a nowcast.
 *
 * With 5-minute steps over the hour, the rain said is the first step above `RAIN_SAID_FROM_MM_H`, with the window it is likely to
 * start in; an hour with weaker steps only says a few drops are possible, at no time (the owner, 2026-12-26). The margins were
 * measured on these steps alone: a quarter-hour forecast and the half hour of the Antilles have no window.
 */
export function rainHeadOf(
	w: PointWeather | null,
	first: number | null,
	now: number
): { key: RainHeadKey; minutes?: number; window?: RainWindow } | null {
	if (first == null) return null;
	if (first < 0) return { key: rainHalfHour(w?.rain) ? 'towns.dryHalfHour' : 'towns.dryHour' };
	if (first === 0) return { key: snowAt(w, now) ? 'towns.snowNow' : 'towns.rainNow' };
	const bars = rainBars(w, now);
	const fine = bars[0]?.minutes === 5 && bars[0].known && !rainHalfHour(w?.rain);
	const said = fine ? bars.find((b) => b.at > now && b.r > RAIN_SAID_FROM_MM_H) : undefined;
	if (fine && !said) return { key: snowAt(w, now + first * 60) ? 'towns.snowLight' : 'towns.rainLight' };
	const minutes = said ? Math.ceil((said.at - now) / 60) : first;
	const key = snowAt(w, now + minutes * 60) ? 'towns.snowIn' : 'towns.rainIn';
	if (!said) return { key, minutes: aboutMinutes(minutes) };
	const margin = rainMargin(minutes) * 60;
	// Under 5 minutes from now, the start of the window is now: a time a moment ahead would say more than is known.
	const fromNow = said.at - margin < now + 300;
	return {
		key,
		minutes: aboutMinutes(minutes),
		window: { at: said.at, from: fromNow ? now : said.at - margin, to: said.at + margin, fromNow }
	};
}

/** The gust is written after a wind when it is at least this much above it, km/h (the card's rule, every strip of hours or days). */
export const GUST_ABOVE_WIND_KMH = 5;

/** Whether a gust is written after its wind: both known, the gust 5 km/h or more above the wind. */
export const gustWritten = (
	windKmh: number | null | undefined,
	gustKmh: number | null | undefined
): boolean =>
	num(windKmh) && num(gustKmh) && (gustKmh as number) >= (windKmh as number) + GUST_ABOVE_WIND_KMH;

/** A column of the frise: an hour (its temperature and rain) or a day (its highest and lowest). */
export interface FriseColumn {
	ts: number | null;
	date: string | null;
	kind: IconKind | null;
	sun: number | null;
	day: boolean;
	high: number;
	/** The lowest of a day; null for an hour. */
	low: number | null;
	/** The rain of the hour, mm; null for a day (the frise has no room for it). */
	mm: number | null;
	/** The day's name (`Sam`); null for an hour, whose label is its time. */
	name: string | null;
	/** Its storm (`stormLevel`, `stormOfDay`): a bolt at the top of the column, 0 or absent none. */
	storm?: number;
}

/**
 * The columns of the frise after its box of the hour: the next `count` hours from the next one, or the next `count` days from
 * tomorrow. Without a box (no nowcast), from the current hour or from today. Too few: none.
 */
export function friseColumns(
	w: PointWeather | null,
	now: number,
	lang: Lang,
	forecast: 'hours' | 'days',
	count: number,
	afterBox: boolean
): FriseColumn[] {
	const skip = afterBox ? 1 : 0;
	if (forecast === 'days') {
		const days = dayColumns(w, now, lang, count + skip)
			.filter((d) => !afterBox || !d.today)
			.slice(0, count);
		return days.length < 2
			? []
			: days.map((d) => ({
					ts: null,
					date: d.date,
					kind: d.kind,
					sun: d.sun,
					day: true,
					high: d.tmax,
					low: d.tmin,
					mm: null,
					name: d.short,
					storm: d.storm
				}));
	}
	return hourSlots(w, now, 1, count + skip)
		.slice(skip)
		.map((x) => ({
			ts: x.ts,
			date: null,
			kind: x.kind,
			sun: x.sun,
			day: x.day,
			high: x.temp,
			low: null,
			mm: x.mm,
			name: null,
			storm: x.storm
		}));
}
