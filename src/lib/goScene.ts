// The drawing of "Shall I go or not?", in the block and in large: which beach stands at a place, and the hour and the weather shown.
// Pure.
import type { DayHour } from './dayPage';
import { MOUNTAIN_FROM_H } from './goMountain';
import { BEACH_FROM_H, strongWarnings, type BeachAnswer } from './goOrNot';
import { mountainFall, type EndsHour, type MountainEnds } from './mountainEnds';
import { distanceKm, type Place } from './near';
import { BEACHES, type BeachOf } from './scene/beaches';
import { STORM, weatherOf, withFall, type SceneWeather } from './scene/light';
import { AT_BEACH_KM, type SeaShores } from './sea/shores';
import type { WarningSummary } from './types';

/** A place of the page is rounded to about 100 m, and a beach is a few hundred metres long. */
const NEAR_KM = 0.6;

/**
 * The drawn beach a place is at, by the bathing sites whose page shows it (`drawn` of the list of the beaches); at a beach beside them
 * (`beside`), what is known of that one goes first. The Android app has the same (`DrawnScenes.beachSeen`).
 */
export function beachSeenAt(
	{ drawn = [], beside = [] }: Pick<SeaShores, 'drawn' | 'beside'>,
	at: Place
): BeachOf | null {
	let best: { file: string | null; km: number } | null = null;
	for (const [points, within] of [
		[drawn, NEAR_KM],
		[beside, AT_BEACH_KM]
	] as const)
		for (const [file, lat, lon] of points) {
			const km = distanceKm(at, { lat, lon });
			if (km <= within && (!best || km < best.km)) best = { file, km };
		}
	return BEACHES.find((b) => b.file === best?.file) ?? null;
}

const HOUR = 3600;
/** The band of the day: from 8:00 to 20:00 at the place, without the hours gone by. */
export function bandOf(dayStart: number, now: number): { from: number; to: number } {
	const to = dayStart + 20 * HOUR;
	return { from: Math.min(Math.max(dayStart + 8 * HOUR, Math.floor(now / HOUR) * HOUR), to - HOUR), to };
}

/**
 * The hour that shows an answer: the first good one of a yes, now while it rains, that of the storm, of the strongest gust or of the
 * most rain of a no; the early afternoon where no hour says more than another. The Android app has the same (`GoOrNot.shownAt`).
 */
export function hourShown(
	{ answer, dayStart }: BeachAnswer,
	hours: ReadonlyMap<number, DayHour>,
	now: number,
	stormPeak: number | null = null
): number {
	const band = bandOf(dayStart, now);
	const within = (t: number) => Math.min(Math.max(t, band.from), band.to - HOUR);
	const afternoon = within(dayStart + 14 * HOUR);
	if (answer.kind === 'yes') return within(answer.from);
	if (answer.kind === 'wait') return band.from;
	if (answer.kind === 'unknown') return afternoon;
	const from = Math.max(band.from, dayStart + BEACH_FROM_H * HOUR);
	const day = Array.from({ length: (band.to - from) / HOUR }, (_, i) => from + i * HOUR).filter(
		(t) => hours.get(t)?.isDay !== false
	);
	if (answer.kind === 'no' && answer.why === 'storm') {
		// The lightning of an hour is told at its end. That of the night, of another day or gone by is not what the answer tells of.
		const peak = stormPeak === null ? null : Math.ceil(stormPeak / HOUR) * HOUR - HOUR;
		if (peak !== null && peak >= now && day.includes(peak)) return peak;
		const stormy = day.find((t) => (hours.get(t)?.code ?? 0) >= STORM);
		if (stormy !== undefined) return stormy;
	}
	const gusts = answer.kind === 'no' && answer.why === 'gusts';
	const size = (t: number) => (gusts ? hours.get(t)?.gustKmh : hours.get(t)?.mm) ?? 0;
	return day.reduce((most, t) => (size(t) > size(most) ? t : most), afternoon);
}

/** The least of a rain the answer tells of and that its hour does not have (mm in the hour). */
const FALLING_MM = 0.5;
/** The clouds of a sky nothing is known of: never a fine one beside "we don’t know". */
const COVERED = 0.95;

/** The phenomena no fine sky is drawn beside, by the codes of the API. A heat wave has its sun, and the waves have the sky of the hour. */
const DARK = new Set(['thunderstorm', 'rain', 'flood', 'snow-ice', 'wind']);
const isDark = (w: WarningSummary) => DARK.has(w.phenomenon ?? '');
/** Whether an orange or red warning of one of them is in force during the hour that starts at `t`. */
export const darkAt = (warnings: readonly WarningSummary[], t: number): boolean =>
	strongWarnings(warnings, t, t + HOUR).some(isDark);
const covered = (sky: SceneWeather): SceneWeather => ({ ...sky, cloud: Math.max(sky.cloud, COVERED) });

/**
 * The weather that shows an answer: that of its hour, which never says the contrary of the words beside it; covered at least where they
 * are those of a warning of storms, of rain, of flood, of snow or of violent wind, or where one is in force at that hour (`dark`).
 */
export function weatherShown({ answer }: BeachAnswer, hour: DayHour | null, dark = false): SceneWeather {
	const sky = weatherOf(hour);
	if (answer.kind === 'yes') return { ...sky, rain: 0, snow: 0 };
	const storm = answer.kind === 'no' && answer.why === 'storm';
	if (storm || answer.kind === 'wait' || (answer.kind === 'no' && answer.why === 'rain')) {
		const foot = { mm: Math.max(FALLING_MM, hour?.mm ?? 0), snow: false };
		const falling = sky.rain || sky.snow ? sky : withFall(sky, { foot, above: null });
		return storm ? { ...falling, storm } : falling;
	}
	if (answer.kind === 'unknown' || !sky.known) return covered(weatherOf(null));
	return dark || (answer.kind === 'warning' && isDark(answer.warning)) ? covered(sky) : sky;
}

/**
 * The weather of the hour `t` in the large landscape: at the hour the block shows (`shown`), what the block shows; at another, that of
 * the hour, covered while such a warning is in force.
 */
export function weatherPicked(
	said: BeachAnswer,
	shown: number,
	t: number,
	hour: DayHour | null,
	warnings: readonly WarningSummary[]
): SceneWeather {
	const dark = darkAt(warnings, t);
	if (t === shown) return weatherShown(said, hour, dark);
	return dark ? covered(weatherOf(hour)) : weatherOf(hour);
}

/** The hour that shows how strong the reason of a no is on a mountain; the lost hours are those of its rule (`goMountain.ts`). */
const sizeOf = (why: string, { top, foot }: EndsHour): number => {
	const most = (of: (e: EndsHour['top']) => number | null | undefined) =>
		Math.max(of(top) ?? 0, of(foot) ?? 0);
	if (why === 'storm') return most((e) => ((e.weatherCode ?? 0) >= STORM ? 1 : 0));
	if (why === 'gusts') return most((e) => e.windGustKmh);
	if (why === 'fog') return top.weatherCode === 45 || top.weatherCode === 48 ? 1 : 0;
	if (why === 'cold') return -(top.feelsLikeC ?? 0);
	return most((e) => e.precipMm);
};

/**
 * The hour and the weather that show an answer for a mountain: the first good hour of a yes, that of the most of what a no tells of,
 * noon else. The sky is that of its foot, with what falls at each end; never a fine one where nothing is known, nor under a warning of
 * storms, of rain, of snow or of violent wind. The Android app has the same (`DrawnScenes.mountainShown`).
 */
export function mountainShown(
	{ answer, dayStart }: BeachAnswer,
	ends: MountainEnds | null,
	now: number,
	warnings: readonly WarningSummary[]
): { t: number; weather: SceneWeather } {
	const from = Math.max(dayStart + MOUNTAIN_FROM_H * HOUR, Math.ceil(now / HOUR) * HOUR);
	const day = (ends?.hours ?? []).filter(
		(h) => h.t >= from && h.t < dayStart + 17 * HOUR && h.foot.isDay !== false
	);
	const noon = Math.max(from, dayStart + 12 * HOUR);
	let t = noon;
	if (answer.kind === 'yes') t = answer.from;
	else if (answer.kind === 'no' && answer.why !== 'avalanche' && day.length)
		t = day.reduce((a, b) => (sizeOf(answer.why, b) > sizeOf(answer.why, a) ? b : a)).t;
	const hour = ends?.hours.find((h) => h.t === t);
	if (answer.kind === 'unknown' || hour?.foot.weatherCode == null)
		return { t, weather: covered(weatherOf(null)) };
	const { weatherCode: code, precipMm: mm } = hour.foot;
	const fall = mountainFall('en', ends, t, code, null);
	const plain = weatherOf({ code: fall ? fall.code : code, mm, windKmh: null });
	const sky = fall ? withFall(plain, fall) : plain;
	if (answer.kind === 'no' && answer.why === 'storm') return { t, weather: covered({ ...sky, storm: true }) };
	if (answer.kind === 'no' && (answer.why === 'rain' || answer.why === 'snow'))
		return { t, weather: covered(sky) };
	if (answer.kind === 'no' && answer.why === 'fog') return { t, weather: covered({ ...sky, fog: true }) };
	return {
		t,
		weather: darkAt(warnings, t) || (answer.kind === 'warning' && isDark(answer.warning)) ? covered(sky) : sky
	};
}
