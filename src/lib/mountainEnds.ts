// What falls at the top of a ski area and at its foot, hour by hour, and what the drawing of its mountain makes of it. The weather of
// the page is read at one altitude (that of the model: 1,470 m at La Clusaz, 3,135 m at La Grave), which says nothing of the snow line:
// both ends are read for the mountains really drawn (`getMountainEnds`). The rules are those of the Android app
// (`MountainSection.falling`, `NearbyBoard.isoOf`, `DrawnScenes.snowAbove`), checked by both against `e2e/fixtures/mountain-falls.json`.
import { translator, type Lang } from './i18n';
import { SNOW, WET } from './rainAhead';
import { FALLS, snowAbove, STORM, type SnowAbove } from './scene/light';
import type { HourlyWeatherPoint } from './types';

/** An end of the area in an hour. */
export type EndHour = Pick<HourlyWeatherPoint, 'tempC' | 'weatherCode' | 'precipMm'>;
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
}

const FREEZING = new Set([56, 57, 66, 67]);
const OVERCAST = 3;

/** What falls at an end in an hour: how much (mm), as snow or as rain. */
interface Fallen {
	mm: number;
	snow: boolean;
}
export interface MountainFall {
	/** What falls on the village; null, nothing. */
	foot: Fallen | null;
	/** The snow that falls on the summits and not on the village; null where the same falls on both, or no snow up there. */
	above: SnowAbove | null;
	/** The code of the words and of the icon of the hour (`codeAtFoot`). */
	code: number | null;
	/** Its words, with what they say of the heights, from those of that code. */
	said: (sky: string) => string;
}

/** Whether what falls is snow: at 1 °C or below, or up to 3 °C where the code of the model says so; null, nothing tells. */
const snows = ({ tempC, weatherCode }: EndHour): boolean | null =>
	tempC != null
		? tempC <= 1 || (SNOW.has(weatherCode ?? -1) && tempC <= 3)
		: weatherCode != null
			? SNOW.has(weatherCode)
			: null;
/** Undefined: something falls and nothing says what. */
function fallenAt(end: EndHour): Fallen | null | undefined {
	if (end.precipMm == null || end.precipMm < WET) return null;
	const snow = snows(end);
	return snow == null ? undefined : { mm: end.precipMm, snow };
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
 * is known, being that of an altitude higher than the village. A storm stays said.
 */
function codeAtFoot(code: number | null, foot: Fallen | null): number | null {
	if (code != null && code >= STORM) return code;
	const falls = code != null && code >= FALLS;
	if (!foot) return falls ? OVERCAST : code;
	return falls && SNOW.has(code) === foot.snow ? code : foot.snow ? 73 : 63;
}

/**
 * What falls on the mountain in the hour that starts at `t`, whose weather code is `code` at the altitude the page reads; null where
 * nothing does at either end, or it is not known. Null too under freezing rain: by its temperature it would be drawn, and said, as
 * snow.
 */
export function mountainFall(
	lang: Lang,
	ends: MountainEnds | null,
	t: number,
	code: number | null
): MountainFall | null {
	const h = ends?.hours.find((x) => x.t === t);
	if (!ends || !h || [code, h.top.weatherCode, h.foot.weatherCode].some((c) => FREEZING.has(c ?? -1)))
		return null;
	const top = fallenAt(h.top),
		foot = fallenAt(h.foot);
	if (top === undefined || foot === undefined || (!top && !foot)) return null;
	const tr = translator(lang),
		there = codeAtFoot(code, foot),
		above = top?.snow && !foot?.snow ? snowAbove(top.mm, turnsAtM(ends, h)) : null;
	return {
		foot,
		above,
		code: there,
		said: (sky) =>
			above && foot && (there ?? 0) < STORM
				? tr('mountain.scene.snowUpRainBase')
				: above
					? tr('mountain.scene.snowUp', { sky })
					: foot
						? sky
						: tr('mountain.scene.rainUp', { sky })
	};
}
