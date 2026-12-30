// What falls at the top of a ski area and at its foot, hour by hour, and what the drawing of its mountain makes of it. The weather of
// the page is read at one altitude (that of the model: 1,470 m at La Clusaz, 3,135 m at La Grave), which says nothing of the snow line:
// both ends are read for the mountains really drawn (`getMountainEnds`). The rules are those of the Android app
// (`MountainSection.falling`, `NearbyBoard.isoOf`, `DrawnScenes.mountainWeather`), checked by both against `e2e/fixtures/mountain-falls.json`.
import { translator, type Lang } from './i18n';
import { SNOW, WET } from './rainAhead';
import { FALLS, snowAbove, STORM, type SnowAbove } from './scene/light';
import type { HourlyWeatherPoint } from './types';
import { skyLabel } from './weather';

/** An end of the area in an hour. */
export type EndHour = Pick<HourlyWeatherPoint, 'tempC' | 'weatherCode' | 'precipMm'> &
	/** What « Shall I go or not? » looks at too (`goMountain.ts`); the gusts are those over the ground of the model at both ends. */
	Partial<Pick<HourlyWeatherPoint, 'windGustKmh' | 'feelsLikeC' | 'isDay'>>;
export interface EndsHour {
	/** Its start (epoch seconds). */
	t: number;
	top: EndHour;
	foot: EndHour;
	/** The model's isotherm of 0 °C, the same at both ends. */
	isoM: number | null;
}
export interface MountainEnds {
	/** The altitudes of the area. */
	footM: number;
	topM: number;
	/** Those the weather was read at: the API works to 50 m. */
	readFootM: number;
	readTopM: number;
	hours: EndsHour[];
	/** When the API gave this weather (epoch seconds, its clock); null when it did not say. */
	readAt?: number | null;
}

/** A village drawn no higher than this above the foot of its area is at that foot (m): the weather there is read to 50 m. */
const AT_FOOT_M = 50;
/** The drizzle and the rain that freeze where they fall. */
export const FREEZING = new Set([56, 57, 66, 67]);
const OVERCAST = 3;

/** What the radar measured of the rain of now on the place, when it was last read: whether it falls, and how much (mm/h). */
export interface RadarNow {
	wet: boolean;
	mmH: number;
}
/** What falls at an end in an hour: how much (mm), as snow or as rain; `freezing`: its code, for rain that freezes. */
interface Fallen {
	mm: number;
	snow: boolean;
	freezing: number | null;
}
export interface MountainFall {
	/** What falls on the village drawn; null, nothing. */
	foot: Fallen | null;
	/** The snow that falls on the summits and not on that village; null where the same falls on both, or no snow up there. */
	above: SnowAbove | null;
	/** The code of the words and of the icon of the hour (`codeAtFoot`). */
	code: number | null;
	/** Its words, with what they say of the heights, from those of that code. */
	said: (sky: string) => string;
}

const freezes = (code: number | null): boolean => FREEZING.has(code ?? -1);
/**
 * Whether what falls is snow: at 1 °C or below, or up to 3 °C where the code of the model says so; null, nothing tells. But rain that
 * freezes is rain, whatever the cold: called snow, its ice would be hidden.
 */
export function snows({ tempC, weatherCode }: EndHour): boolean | null {
	if (freezes(weatherCode)) return false;
	if (tempC != null) return tempC <= 1 || (SNOW.has(weatherCode ?? -1) && tempC <= 3);
	return weatherCode != null ? SNOW.has(weatherCode) : null;
}
/**
 * What falls at an end, `mm` in the hour. Null: nothing; but never under a code of rain that freezes, however little of it there is.
 * Undefined: it is not known, no amount being given, or nothing saying of what.
 */
function fallenAt(end: EndHour, mm: number | null): Fallen | null | undefined {
	if (mm == null) return undefined;
	if (mm < WET && !freezes(end.weatherCode)) return null;
	const snow = snows(end);
	return snow == null ? undefined : { mm, snow, freezing: freezes(end.weatherCode) ? end.weatherCode : null };
}

/**
 * The altitude snow turns to rain at: the isotherm of the model where it cuts the slope and the temperatures of the ends do not
 * contradict it, else where the straight line between those crosses 0 °C, else half way up (so in an inversion, colder at the foot).
 */
function turnsAtM({ footM, topM, readFootM, readTopM }: Omit<MountainEnds, 'hours'>, h: EndsHour): number {
	const half = (footM + topM) / 2,
		{ isoM } = h,
		top = h.top.tempC,
		foot = h.foot.tempC;
	if (isoM == null || (top != null && foot != null && foot < 0 && top > 0)) return half;
	const wrong = (t: number | null, m: number) => t != null && ((t < 0 && isoM > m) || (t > 0 && isoM < m));
	let at = isoM;
	if (wrong(top, readTopM) || wrong(foot, readFootM)) {
		if (
			top == null ||
			foot == null ||
			(top < 0 && foot < 0) ||
			(top > 0 && foot > 0) ||
			readTopM <= readFootM
		)
			return half;
		at = readFootM + ((readTopM - readFootM) * foot) / (foot - top);
	}
	return at > footM && at < topM ? at : half;
}

/**
 * The code the words and the icon of an hour are taken from: its own, unless it says of what falls on the village another thing than
 * is known, being that of an altitude higher than the village. A storm stays said, and so does rain that freezes there.
 */
function codeAtFoot(code: number | null, foot: Fallen | null): number | null {
	if (code != null && code >= STORM) return code;
	if (foot?.freezing != null) return foot.freezing;
	if (!foot) return falls(code) ? OVERCAST : code;
	return falls(code) && SNOW.has(code!) === foot.snow ? code : foot.snow ? 73 : 63;
}
const falls = (code: number | null): boolean => code != null && code >= FALLS;

/**
 * What falls on the mountain in the hour that starts at `t`, whose weather code is `code` at the altitude the page reads; null where
 * nothing does at either end, or where it is not known at one of them: the drawing and its words are then those of that code. So
 * they are where that code alone is of freezing rain, which is never to be hidden.
 *
 * `radar`: what it measured, for the hour under way, null when it was not read. Whether something falls is then its to say, for both
 * ends, whose temperatures only tell snow from rain: rain it sees falls even where the forecast has nothing. Where it sees none,
 * nothing does, unless both codes of now still have some: the API takes back the model's rain, and leaves the snow, the drizzle and
 * the ice a radar misses.
 *
 * `villageM`: where the village drawn stands. High above the foot (Avoriaz, at 1,800 m over 966 m), it has the snow of the summits
 * where snow turns to rain lower than it, and the relief no limit; the words, which are of the foot, stay.
 */
export function mountainFall(
	lang: Lang,
	ends: MountainEnds | null,
	t: number,
	code: number | null,
	villageM: number | null,
	radar: RadarNow | null = null
): MountainFall | null {
	const h = ends?.hours.find((x) => x.t === t);
	if (!ends || !h || (freezes(code) && !freezes(h.foot.weatherCode))) return null;
	const dry = radar?.wet === false && !(falls(code) && falls(h.foot.weatherCode));
	const [top, foot] = [h.top, h.foot].map((end) => {
		const mm = end.precipMm;
		return fallenAt(end, dry ? 0 : radar?.wet && (mm ?? 0) < WET ? Math.max(0.5, radar.mmH) : mm);
	});
	if (top === undefined || foot === undefined || (!top && !foot)) return null;
	const tr = translator(lang),
		there = codeAtFoot(code, foot),
		above = top?.snow && !foot?.snow ? snowAbove(top.mm, turnsAtM(ends, h)) : null,
		inSnow = above && villageM != null && villageM > above.fromM && villageM > ends.footM + AT_FOOT_M;
	const said = (sky: string) => {
		if (above)
			return foot && foot.freezing == null && (there ?? 0) < STORM
				? tr('mountain.scene.snowUpRainBase')
				: tr('mountain.scene.snowUp', { sky });
		if (top?.freezing != null && foot?.freezing == null) {
			const what = skyLabel(lang, top.freezing);
			return tr('mountain.scene.freezingUp', { sky, what: what[0].toLowerCase() + what.slice(1) });
		}
		return foot ? sky : tr('mountain.scene.rainUp', { sky });
	};
	return { foot: inSnow ? top! : foot, above: inSnow ? null : above, code: there, said };
}
