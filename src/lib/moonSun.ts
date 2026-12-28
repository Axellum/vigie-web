// The Moon and the Sun as the tides feel them: the angle between them seen from the Earth and the Moon's distance. The main terms
// of Jean Meeus's "Astronomical Algorithms" (chapters 25 and 47), worked out here so that the page asks nobody: within a few
// minutes of the published times of the phases and about 20 km of the published distances (`moonSun.test.ts`), plenty for a
// drawing. Not an ephemeris.

export interface MoonSun {
	/** The Moon's lead over the Sun along the ecliptic, degrees from 0 to 360: 0 new moon, 90 first quarter, 180 full, 270 last. */
	elongation: number;
	/** From the centre of the Earth to that of the Moon, km. */
	moonKm: number;
	/** How far the Moon stands from the ecliptic, degrees, north of it when positive: 5 at most. */
	moonLatitude: number;
}

/** The mean distance of the Moon, km. */
export const MOON_MEAN_KM = 384_400;
/** The pull of the Sun on the tide, as a share of the Moon's at its mean distance. */
export const SUN_SHARE = 0.46;

const RAD = Math.PI / 180;
const turn = (deg: number) => ((deg % 360) + 360) % 360;

/** Multiples of the Moon's elongation, the Sun's anomaly, the Moon's anomaly and its latitude argument; then the sine terms of its
 *  longitude (1e-6 degree) and the cosine terms of its distance (1e-3 km). */
const TERMS: readonly [number, number, number, number, number, number][] = [
	[0, 0, 1, 0, 6288774, -20905355],
	[2, 0, -1, 0, 1274027, -3699111],
	[2, 0, 0, 0, 658314, -2955968],
	[0, 0, 2, 0, 213618, -569925],
	[0, 1, 0, 0, -185116, 48888],
	[0, 0, 0, 2, -114332, -3149],
	[2, 0, -2, 0, 58793, 246158],
	[2, -1, -1, 0, 57066, -152138],
	[2, 0, 1, 0, 53322, -170733],
	[2, -1, 0, 0, 45758, -204586],
	[0, 1, -1, 0, -40923, -129620],
	[1, 0, 0, 0, -34720, 108743],
	[0, 1, 1, 0, -30383, 104755],
	[2, 0, 0, -2, 15327, 10321],
	[0, 0, 1, 2, -12528, 0],
	[0, 0, 1, -2, 10980, 79661],
	[4, 0, -1, 0, 10675, -34782],
	[0, 0, 3, 0, 10034, -23210],
	[4, 0, -2, 0, 8548, -21636],
	[2, 1, -1, 0, -7888, 24208],
	[2, 1, 0, 0, -6766, 30824],
	[1, 0, -1, 0, -5163, -8379],
	[1, 1, 0, 0, 4987, -16675],
	[2, -1, 1, 0, 4036, -12831],
	[2, 0, 2, 0, 3994, -10445],
	[4, 0, 0, 0, 3861, -11650],
	[2, 0, -3, 0, 3665, 14403]
];
/** The same multiples, then the sine terms of its latitude (1e-6 degree). */
const LATITUDE: readonly [number, number, number, number, number][] = [
	[0, 0, 0, 1, 5128122],
	[0, 0, 1, 1, 280602],
	[0, 0, 1, -1, 277693],
	[2, 0, 0, -1, 173237],
	[2, 0, -1, 1, 55413],
	[2, 0, -1, -1, 46271],
	[2, 0, 0, 1, 32573],
	[0, 0, 2, 1, 17198]
];

/** At an instant (UTC epoch seconds). */
export function moonSun(t: number): MoonSun {
	// Julian centuries since 2000, in the uniform time of the ephemerides (69 s ahead of UTC in the 2020s).
	const T = ((t + 69) / 86_400 + 2_440_587.5 - 2_451_545) / 36_525;
	const D = 297.8501921 + 445267.1114034 * T;
	const M = 357.5291092 + 35999.0502909 * T;
	const m = 134.9633964 + 477198.8675055 * T;
	const F = 93.272095 + 483202.0175233 * T;
	let lon = 0;
	let km = 0;
	for (const [d, sunM, moonM, f, l, r] of TERMS) {
		const x = (d * D + sunM * M + moonM * m + f * F) * RAD;
		lon += l * Math.sin(x);
		km += r * Math.cos(x);
	}
	let latitude = 0;
	for (const [d, sunM, moonM, f, b] of LATITUDE)
		latitude += b * Math.sin((d * D + sunM * M + moonM * m + f * F) * RAD);
	const moon = 218.3164477 + 481267.88123421 * T + lon / 1e6;
	const sun =
		280.46646 +
		36000.76983 * T +
		1.914602 * Math.sin(M * RAD) +
		0.019993 * Math.sin(2 * M * RAD) +
		0.000289 * Math.sin(3 * M * RAD);
	return {
		elongation: turn(moon - sun),
		moonKm: 385_000.56 + km / 1000,
		moonLatitude: latitude / 1e6
	};
}

export type MoonPhase =
	| 'new'
	| 'waxingCrescent'
	| 'firstQuarter'
	| 'waxingGibbous'
	| 'full'
	| 'waningGibbous'
	| 'lastQuarter'
	| 'waningCrescent';

/** The name of a phase: the four main ones for about a day around their instant. */
export function moonPhase(elongation: number): MoonPhase {
	const e = turn(elongation);
	const near = (at: number) => Math.min(Math.abs(e - at), 360 - Math.abs(e - at)) <= 7;
	if (near(0)) return 'new';
	if (near(90)) return 'firstQuarter';
	if (near(180)) return 'full';
	if (near(270)) return 'lastQuarter';
	return e < 90 ? 'waxingCrescent' : e < 180 ? 'waxingGibbous' : e < 270 ? 'waningGibbous' : 'waningCrescent';
}

/** The lit part of the Moon's disc as an SVG path in a circle of radius `r` around 0,0, as seen from the northern hemisphere. */
export function moonPath(elongation: number, r: number): string {
	const e = turn(elongation);
	const k = Math.cos(e * RAD);
	const waxing = e < 180;
	const rx = Math.abs(k) * r;
	const back = (waxing ? k > 0 : k < 0) ? 0 : 1;
	return `M0 ${-r}A${r} ${r} 0 0 ${waxing ? 1 : 0} 0 ${r}A${rx.toFixed(2)} ${r} 0 0 ${back} 0 ${-r}Z`;
}

/** How the Moon and the Sun pull together: 1 in line (spring tides), 0 at right angles (neap tides). */
export function inLine(elongation: number): number {
	return Math.abs(Math.cos(elongation * RAD));
}
