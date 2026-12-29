// From an hour and its weather to the light of a scene: where the sun and the moon stand, how much day, night and grey there is,
// and the colours that follow. Pure.
import { moonSun } from '../moonSun';
import { dayOfSun, dateAt, type DayHour } from '../dayPage';
import { SNOW } from '../rainAhead';
import { clamp, lerp, mix, smooth } from './paint';

const RAD = Math.PI / 180;

export interface Position {
	/** Degrees from the north, clockwise. */
	azimuth: number;
	/** Degrees above the horizon. */
	height: number;
}

const daysSince2000 = (t: number) => t / 86_400 - 10_957.5;
/** The longitude of the sun along the ecliptic, degrees (the almanac's short formula: about 0.01°). */
function sunLongitude(t: number): number {
	const d = daysSince2000(t);
	const g = (357.529 + 0.98560028 * d) * RAD;
	return 280.459 + 0.98564736 * d + 1.915 * Math.sin(g) + 0.02 * Math.sin(2 * g);
}
/** Where a point of the sky, by its longitude along the ecliptic and its distance from it, stands above a place. */
function above(lat: number, lon: number, t: number, longitude: number, latitude = 0): Position {
	const d = daysSince2000(t),
		L = longitude * RAD,
		B = latitude * RAD,
		tilt = (23.439 - 0.00000036 * d) * RAD,
		phi = lat * RAD;
	const ra = Math.atan2(Math.cos(tilt) * Math.sin(L) - Math.sin(tilt) * Math.tan(B), Math.cos(L)),
		dec = Math.asin(Math.cos(tilt) * Math.sin(B) + Math.sin(tilt) * Math.cos(B) * Math.sin(L));
	const H = (((18.697374558 + 24.06570982441908 * d) % 24) * 15 + lon) * RAD - ra;
	const height = Math.asin(Math.sin(phi) * Math.sin(dec) + Math.cos(phi) * Math.cos(dec) * Math.cos(H));
	const azimuth = Math.atan2(-Math.sin(H), Math.tan(dec) * Math.cos(phi) - Math.sin(phi) * Math.cos(H));
	return { azimuth: (azimuth / RAD + 360) % 360, height: height / RAD };
}
export const sunAt = (lat: number, lon: number, t: number): Position => above(lat, lon, t, sunLongitude(t));
/** The radius of the Earth, km. */
const EARTH_KM = 6378;
/** The moon as the place sees it, and its phase: 0 new, 0.5 full, 1 new again. */
export function moonAt(lat: number, lon: number, t: number): Position & { phase: number } {
	const { elongation, moonKm, moonLatitude } = moonSun(t);
	const p = above(lat, lon, t, sunLongitude(t) + elongation, moonLatitude);
	// It is near: seen from the ground and not from the centre of the Earth, it stands up to 1° lower.
	const lower = Math.asin(EARTH_KM / moonKm) * Math.cos(p.height * RAD);
	return { azimuth: p.azimuth, height: p.height - lower / RAD, phase: elongation / 360 };
}

/**
 * Snow that falls higher up and does not reach the place, where it rains or nothing falls: `mm` in the hour, down to the altitude
 * `fromM`. `share`: 1, less of it on the way from an hour to another that has none.
 */
export interface SnowAbove {
	mm: number;
	fromM: number;
	share: number;
}

/** The weather of a scene. `known` false: the forecast says nothing of the sky of that hour, and the page says so in words. */
export interface SceneWeather {
	known: boolean;
	/** The share of the sky under cloud, 0 to 1. */
	cloud: number;
	/** mm in the hour; 0 for none. */
	rain: number;
	snow: number;
	storm: boolean;
	fog: boolean;
	windKmh: number;
	/** The sky and the light are those of the place: this snow changes neither. */
	snowAbove?: SnowAbove;
}

/** Drawn when the hour is not served: a plain sky, which the words beside it take back. */
const UNKNOWN: SceneWeather = {
	known: false,
	cloud: 0.35,
	rain: 0,
	snow: 0,
	storm: false,
	fog: false,
	windKmh: 5
};
/** From this WMO code on, something falls: drizzle, rain, snow, a storm. */
export const FALLS = 51;
export const STORM = 95;
/** The clouds something falls from, and the least of it drawn (mm in the hour). */
const COVERED = 0.95;
const LEAST_RAIN = 0.3;
const LEAST_SNOW = 0.5;

/** The weather to draw for an hour, from the code its icon is drawn from, so that the scene and the icon say the same sky. */
export function weatherOf(hour: Pick<DayHour, 'code' | 'mm' | 'windKmh'> | null): SceneWeather {
	const code = hour?.code;
	if (!hour || code == null) return UNKNOWN;
	const falls = code >= FALLS,
		snows = SNOW.has(code);
	return {
		known: true,
		cloud: falls || code >= 45 ? COVERED : [0.05, 0.2, 0.5, 0.92][Math.min(3, Math.max(0, code))],
		rain: falls && !snows ? Math.max(LEAST_RAIN, hour.mm ?? 1) : 0,
		snow: snows ? Math.max(LEAST_SNOW, hour.mm ?? 1) : 0,
		storm: code >= STORM,
		fog: code === 45 || code === 48,
		windKmh: hour.windKmh ?? UNKNOWN.windKmh
	};
}

/** Snow higher up, `mm` in the hour, drawn as that of a place: never less than the least of it. */
export const snowAbove = (mm: number, fromM: number): SnowAbove => ({
	mm: Math.max(LEAST_SNOW, mm),
	fromM,
	share: 1
});
/**
 * A sky under which what is known to fall at the place goes before what its code says (`foot`; null, nothing falls there), with the
 * snow of the heights alone.
 */
export const withFall = (
	sky: SceneWeather,
	{ foot, above }: { foot: { mm: number; snow: boolean } | null; above: SnowAbove | null }
): SceneWeather => ({
	...sky,
	...(foot && { known: true, cloud: COVERED }),
	rain: foot && !foot.snow ? Math.max(LEAST_RAIN, foot.mm) : 0,
	snow: foot?.snow ? Math.max(LEAST_SNOW, foot.mm) : 0,
	...(above && { snowAbove: above })
});

export interface Light {
	/** 1 in full day, 1 in full night; neither at dusk, when `gold` is. */
	day: number;
	night: number;
	gold: number;
	/** 1 under a covered sky. */
	grey: number;
}

/** What an hour gives a scene to draw. */
export interface Moment {
	t: number;
	weather: SceneWeather;
	light: Light;
	sun: Position;
	moon: Position & { phase: number };
}

const greyOf = (w: SceneWeather) =>
	Math.max(smooth(0.45, 0.95, w.cloud), w.rain > 0 ? 0.88 : 0, w.snow > 0 ? 0.8 : 0, w.storm ? 1 : 0);

/** The light of an instant at a place, by its real sunrise and sunset. */
export function momentOf(
	place: { lat: number; lon: number },
	t: number,
	offsetS: number,
	weather: SceneWeather
): Moment {
	const { rise, set } = dayOfSun(place.lat, place.lon, dateAt(t, offsetS), offsetS);
	const sun = sunAt(place.lat, place.lon, t);
	// The height of the day as a share: 1 at noon, 0 at sunrise and sunset, -1 in the middle of the night.
	let e = sun.height > -0.833 ? 1 : -1;
	if (rise != null && set != null) {
		const night = 86_400 - (set - rise);
		e =
			t < rise
				? -Math.sin(Math.PI * clamp((rise - t) / night))
				: t > set
					? -Math.sin(Math.PI * clamp((t - set) / night))
					: Math.sin((Math.PI * (t - rise)) / (set - rise));
	}
	const day = smooth(0.2, 0.72, e),
		night = smooth(-0.02, -0.2, e);
	return {
		t,
		weather,
		light: { day, night, gold: (1 - day) * (1 - night), grey: greyOf(weather) },
		sun,
		moon: moonAt(place.lat, place.lon, t)
	};
}

/** The snow of the heights on the way from an hour to another: it moves up or down the mountain, or it comes or goes where it is. */
function aboveBetween(a: SnowAbove | undefined, b: SnowAbove | undefined, f: number): SnowAbove | undefined {
	if (a && b) return { mm: lerp(a.mm, b.mm, f), fromM: lerp(a.fromM, b.fromM, f), share: 1 };
	return a ? { ...a, share: 1 - f } : b && { ...b, share: f };
}

/** A moment on the way from one to another, while the hour changes. */
export function between(place: { lat: number; lon: number }, a: Moment, b: Moment, f: number): Moment {
	if (f <= 0) return a;
	if (f >= 1) return b;
	const t = lerp(a.t, b.t, f);
	const part = (k: 'cloud' | 'rain' | 'snow' | 'windKmh') => lerp(a.weather[k], b.weather[k], f);
	const lit = (k: keyof Light) => lerp(a.light[k], b.light[k], f);
	return {
		t,
		weather: {
			...(f < 0.5 ? a : b).weather,
			cloud: part('cloud'),
			rain: part('rain'),
			snow: part('snow'),
			windKmh: part('windKmh'),
			snowAbove: aboveBetween(a.weather.snowAbove, b.weather.snowAbove, f)
		},
		light: { day: lit('day'), night: lit('night'), gold: lit('gold'), grey: lit('grey') },
		sun: sunAt(place.lat, place.lon, t),
		moon: moonAt(place.lat, place.lon, t)
	};
}

type Mood = 'day' | 'dusk' | 'night' | 'grey' | 'snow' | 'storm';
export type Palette<K extends string> = Record<Mood, Record<K, string>>;

/** The colours of a moment: from night to dusk to day, then the grey of the rain, the snow or a storm over them. */
export function coloursAt<K extends string>(palette: Palette<K>, m: Moment): Record<K, string> {
	const { day, night, gold, grey } = m.light;
	const covered = m.weather.storm ? palette.storm : m.weather.snow > 0 ? palette.snow : palette.grey;
	const out = {} as Record<K, string>;
	for (const k of Object.keys(palette.day) as K[]) {
		const clear = mix(mix(palette.day[k], palette.dusk[k], 1 - day), palette.night[k], night);
		const dull =
			night > 0
				? mix(covered[k], palette.night[k], night * 0.86)
				: mix(covered[k], palette.dusk[k], gold * 0.25);
		out[k] = mix(clear, dull, grey);
	}
	return out;
}
/** Between the colours of two moments. */
export function mixColours<K extends string>(
	a: Record<K, string>,
	b: Record<K, string>,
	f: number
): Record<K, string> {
	if (f <= 0) return a;
	if (f >= 1) return b;
	const out = {} as Record<K, string>;
	for (const k of Object.keys(a) as K[]) out[k] = mix(a[k], b[k], f);
	return out;
}

/** The sky and what stands in it. */
export const SKY: Palette<'top' | 'middle' | 'horizon' | 'sun' | 'glow' | 'cloud' | 'window'> = {
	day: {
		top: '#3f86c4',
		middle: '#8fc3e0',
		horizon: '#f3ead2',
		sun: '#fffbe6',
		glow: '#fff2c4',
		cloud: '#ffffff',
		window: '#ffe1a0'
	},
	dusk: {
		top: '#3b3f7d',
		middle: '#c9708a',
		horizon: '#ffc48a',
		sun: '#fff0c0',
		glow: '#ffb066',
		cloud: '#ffd0a8',
		window: '#ffd98a'
	},
	night: {
		top: '#070d24',
		middle: '#15264d',
		horizon: '#3a5680',
		sun: '#f3f0dc',
		glow: '#93b2dd',
		cloud: '#4a6592',
		window: '#ffcf7a'
	},
	grey: {
		top: '#56697b',
		middle: '#8a9ca8',
		horizon: '#c3ccce',
		sun: '#eef0ea',
		glow: '#dfe4e2',
		cloud: '#74858f',
		window: '#ffd48a'
	},
	snow: {
		top: '#8496a8',
		middle: '#b3c0ca',
		horizon: '#e6e9ea',
		sun: '#ffffff',
		glow: '#ffffff',
		cloud: '#a3b0bb',
		window: '#ffd48a'
	},
	storm: {
		top: '#22283d',
		middle: '#454b66',
		horizon: '#8f8a94',
		sun: '#d8d8d8',
		glow: '#b0a8b0',
		cloud: '#2c3148',
		window: '#ffd48a'
	}
};

/**
 * The mountain: four tones of snow from the full light to the shade (`snow1` to `snow4`), two of rock, of forest and of meadow,
 * the blue of the distance, the mist of the valley, and the dark of the foreground. So few plain tones make a poster of it.
 */
export type MountainColour =
	| 'snow1'
	| 'snow2'
	| 'snow3'
	| 'snow4'
	| 'rock1'
	| 'rock2'
	| 'forest1'
	| 'forest2'
	| 'meadow1'
	| 'meadow2'
	| 'far'
	| 'mist'
	| 'dark';
export const MOUNTAIN: Palette<MountainColour> = {
	day: {
		snow1: '#fffdf6',
		snow2: '#e3eef8',
		snow3: '#aecbe8',
		snow4: '#7ea6d0',
		rock1: '#cdb9a6',
		rock2: '#5f7a99',
		forest1: '#5c9283',
		forest2: '#285a63',
		meadow1: '#a8c583',
		meadow2: '#5f957c',
		far: '#b4d3ea',
		mist: '#e9f3f7',
		dark: '#1f4a55'
	},
	dusk: {
		snow1: '#ffd9ae',
		snow2: '#f7a898',
		snow3: '#a884b4',
		snow4: '#74609f',
		rock1: '#d97f6c',
		rock2: '#5b4585',
		forest1: '#8c567d',
		forest2: '#372a5c',
		meadow1: '#cf8d78',
		meadow2: '#6b4d80',
		far: '#cf8fa6',
		mist: '#f6b7a0',
		dark: '#2a1f45'
	},
	night: {
		snow1: '#a9c6ea',
		snow2: '#6d92c8',
		snow3: '#3d61a0',
		snow4: '#274580',
		rock1: '#41598c',
		rock2: '#1b2f5c',
		forest1: '#1d3a5e',
		forest2: '#0c1c38',
		meadow1: '#34547f',
		meadow2: '#1a3157',
		far: '#2f5389',
		mist: '#527ab0',
		dark: '#050a1a'
	},
	grey: {
		snow1: '#f2f5f7',
		snow2: '#dbe3ea',
		snow3: '#b3c2d0',
		snow4: '#8fa3b6',
		rock1: '#8f98a2',
		rock2: '#5e6d7d',
		forest1: '#587079',
		forest2: '#2f4650',
		meadow1: '#8fa294',
		meadow2: '#637c78',
		far: '#b9c5ce',
		mist: '#d5dde2',
		dark: '#24343f'
	},
	snow: {
		snow1: '#fafbfc',
		snow2: '#e8eef3',
		snow3: '#c8d4df',
		snow4: '#a9bac9',
		rock1: '#a3adb7',
		rock2: '#7c8b9a',
		forest1: '#738892',
		forest2: '#475e69',
		meadow1: '#b8c6c4',
		meadow2: '#93a7a8',
		far: '#d3dce3',
		mist: '#e8edf0',
		dark: '#33454f'
	},
	storm: {
		snow1: '#c9cede',
		snow2: '#9aa1bb',
		snow3: '#6b7493',
		snow4: '#4b5474',
		rock1: '#666a82',
		rock2: '#363c55',
		forest1: '#3c475c',
		forest2: '#1b2334',
		meadow1: '#5f6b74',
		meadow2: '#3b4656',
		far: '#6b708a',
		mist: '#888aa0',
		dark: '#10131f'
	}
};

/** A beach: the land far off and close to, the mist between them, the sea on the horizon side and under the eye, the sand. */
export const COAST: Palette<'far' | 'near' | 'mist' | 'sea' | 'seaDeep' | 'sand'> = {
	day: {
		far: '#9cbfd2',
		near: '#1f4a55',
		mist: '#dfeae6',
		sea: '#4f9bb8',
		seaDeep: '#1d5f7d',
		sand: '#d9c59a'
	},
	dusk: {
		far: '#b9788f',
		near: '#2a1f45',
		mist: '#f5a987',
		sea: '#b0708c',
		seaDeep: '#3c3366',
		sand: '#8b5f6e'
	},
	night: {
		far: '#2e4a74',
		near: '#050a1a',
		mist: '#41628f',
		sea: '#1c365f',
		seaDeep: '#081430',
		sand: '#141f3d'
	},
	grey: {
		far: '#92a4ae',
		near: '#24343f',
		mist: '#b9c5c9',
		sea: '#6d8590',
		seaDeep: '#30454f',
		sand: '#6d7274'
	},
	snow: {
		far: '#b2bfc9',
		near: '#33454f',
		mist: '#dde4e8',
		sea: '#8397a3',
		seaDeep: '#415663',
		sand: '#8f969a'
	},
	storm: {
		far: '#5b6078',
		near: '#10131f',
		mist: '#74748a',
		sea: '#4b566c',
		seaDeep: '#171c2e',
		sand: '#34364a'
	}
};
export type CoastColours = Record<keyof (typeof COAST)['day'], string>;
export type SkyColours = Record<keyof (typeof SKY)['day'], string>;
export type MountainColours = Record<MountainColour, string>;
