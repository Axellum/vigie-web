// The land of a beach as it is seen from its sand: silhouettes worked out beforehand from the relief, the roofs and the trees, one
// file per beach (`coasts/`, `coasts/NOTICE.md`), from the horizon to the feet. Here they become a picture: what is far goes pale in
// the mist, what is near keeps its colours. Heights and widths in the points of the scene (400 high). Pure but for its canvas.
import type { CoastColours, Light, SceneWeather, SkyColours } from './light';
import {
	TAU,
	across,
	alpha,
	chance,
	clamp,
	disc,
	ellipse,
	fall,
	glow,
	lerp,
	mix,
	noise,
	polygon,
	range,
	seeded,
	smooth,
	turnFrom,
	type Ink
} from './paint';

/** Where the sea meets the sky, in points. */
export const HORIZON = 218;
export const PX_PER_DEG = 7.6;
/** How much the ground under the horizon is stretched: a beach is flat, and its foreground must read. */
const BELOW = 1.5;
/** Degrees in a radian: an angle from a height over a distance. */
const DEG = 57.3;

/** What a stretch of a silhouette is, as the land cover names it. */
const KIND = {
	ground: 0,
	building: 1,
	bare: 2,
	sand: 3,
	water: 4,
	conifer: 5,
	leafy: 6,
	shrub: 7,
	grass: 8,
	green: 9,
	rock: 10
};
/**
 * A silhouette: its first column; its top and its base for each column (`unit` in a degree, above the horizon); its stretches, each
 * with its first column, its kind and its height (m); where its rock starts under the grass, if it has some; its distance (m), every
 * 16 columns.
 */
type Outline = readonly [
	number,
	readonly number[],
	readonly number[],
	readonly (readonly [number, number, number])[],
	readonly (number | null)[] | null,
	readonly number[]
];
/** What a file of `coasts/` holds. */
export interface Coast {
	lat: number;
	lon: number;
	/** Shut in by cliffs: no open horizon, and its rock comes down to the water. */
	cove: boolean;
	/** Dune grass in the foreground. */
	dune: boolean;
	/** The height of the eye above the sea (m). */
	eyeM: number;
	/** Where the middle of the drawing looks (degrees from the north). */
	azimuth: number;
	/** How much the heights are stretched, close to and far away: the eye makes more of a far mountain than a photo does. */
	stretch: readonly [number, number];
	/** The mean colour of its sand; of its rock and its water where it is worth telling. */
	sand?: string;
	rock?: string;
	water?: string;
	/** The azimuth of the first column, and the degrees from one to the next. */
	first: number;
	step: number;
	unit: number;
	/** For each column, the height of the edge of the land in front, and whether it is water that stands there. */
	edge: readonly number[];
	wet: string;
	/** Metres east and north of the point of the beach, where the eye stands. */
	origin: readonly [number, number];
	/** The lighthouses: azimuth, distance (m), altitude of the light (m; -1000 when it is not known). */
	lights: readonly (readonly [number, number, number])[];
	/** From the nearest to the farthest: from and to which distance (m), and the silhouettes between them. */
	bands: readonly (readonly [number, number, readonly Outline[]])[];
}

/** The picture of a beach at a width: where a direction and an angle fall, and the line of its shore. */
export interface Look {
	W: number;
	azimuth: number;
	x(azimuth: number): number;
	azimuthAt(x: number): number;
	/** The height in the drawing of an angle above the horizon (degrees), stretched. */
	y(angle: number, stretch: number): number;
	stretch(metres: number): number;
	/** The edge of the land in front, and a softer line the waves follow. */
	shore(x: number): number;
	swell(x: number): number;
	wet(x: number): boolean;
}

/** Columns of the shore, one every 4 points, a little past both sides. */
const SHORE_STEP = 4;
const SHORE_X = -10;
export function lookAt(c: Coast, W: number): Look {
	const { azimuth } = c;
	const x = (a: number) => W / 2 + turnFrom(azimuth, a) * PX_PER_DEG,
		azimuthAt = (at: number) => azimuth + (at - W / 2) / PX_PER_DEG,
		y = (angle: number, stretch: number) => HORIZON - angle * PX_PER_DEG * (angle < 0 ? BELOW : stretch),
		stretch = (metres: number) =>
			metres < 2000 ? c.stretch[0] : lerp(c.stretch[0], c.stretch[1], clamp(Math.log10(metres / 2000) / 0.9));
	const edge = range(Math.ceil(W / SHORE_STEP) + 6).map((i) => {
		const column = clamp(
			Math.round((azimuthAt(SHORE_X + i * SHORE_STEP) - c.first) / c.step),
			0,
			c.edge.length - 1
		);
		return { y: y(c.edge[column] / c.unit, c.stretch[0]), wet: c.wet[column] === '1' };
	});
	const softened = (reach: number) =>
		edge.map((_, i) => {
			let sum = 0,
				weight = 0;
			for (let k = -reach; k <= reach; k++) {
				const e = edge[i + k];
				if (!e) continue;
				const share = 1 - Math.abs(k) / (reach + 1);
				sum += e.y * share;
				weight += share;
			}
			return sum / weight;
		});
	const near = softened(4),
		wide = softened(16);
	const along = (line: number[]) => (at: number) => {
		const u = clamp((at - SHORE_X) / SHORE_STEP, 0, line.length - 1.001),
			i = Math.floor(u);
		return lerp(line[i], line[i + 1], u - i);
	};
	return {
		W,
		azimuth,
		x,
		azimuthAt,
		y,
		stretch,
		shore: along(near),
		swell: along(wide),
		wet: (at) => edge[clamp(Math.round((at - SHORE_X) / SHORE_STEP), 0, edge.length - 1)].wet
	};
}

/** The colours of a beach at a moment: those of the light, with its own sand and its own water. */
export interface Tones extends CoastColours {
	horizon: string;
	middle: string;
	/** The light of the sun or of the moon on the water. */
	light: string;
	window: string;
	/** The sand far off, before the light of its own beach is put in it. */
	beach: string;
	/** The colour of its water, how much of it the near sea takes, and the waves. */
	own: string | null;
	ownShare: number;
}
export function tonesOf(c: Coast, sky: SkyColours, coast: CoastColours, light: Light): Tones {
	const clear = light.day * (1 - light.grey);
	return {
		...coast,
		sea: c.water ? mix(coast.sea, c.water, 0.6 * clear) : coast.sea,
		horizon: sky.horizon,
		middle: sky.middle,
		light: sky.glow,
		window: sky.window,
		beach: c.sand ? mix(coast.sand, c.sand, 0.45 * (1 - light.night) * (1 - 0.6 * light.grey)) : coast.sand,
		own: c.water ?? null,
		ownShare: clear
	};
}
/** How much the lamps are lit. */
export const litOf = (l: Light) => Math.max(l.night, l.gold * 0.75, l.grey * 0.6);
/** 1 at one's feet, 0 on the horizon. */
export const closeness = (metres: number) => clamp(1 - Math.log10(metres / 60) / 3.1) ** 1.3;

/** What a landmark needs to be drawn at its place. */
export interface Spot {
	x: number;
	/** Points in a metre: across, then up. */
	perM: number;
	perMUp: number;
	/** The height in the drawing of an altitude (m). */
	y(altitudeM: number): number;
	/** A colour of its own seen through the air there and in the light of the moment. */
	tint(colour: string, share?: number): string;
	/** What stands there without a colour of its own. */
	tone: string;
	T: Tones;
	lit: number;
	/** The top of the land that stands at its distance, where it stands; undefined when there is none. */
	crest?(): number | undefined;
}
/** A landmark drawn by hand: at a direction and a distance, or at metres east and north of the beach. */
export interface Landmark {
	at: { azimuth: number; metres: number } | { east: number; north: number } | { light: number };
	/** In front of what stands farther than this (m), when it is not its own distance. */
	before?: number;
	/** Gone in this weather, at night: a sail. */
	away?(h: LandHour): boolean;
	draw(g: Ink, spot: Spot): void;
}
/** A town whose houses are told apart, each with its roof: the colours of its walls and of its roofs, how high these stand. */
export interface Town {
	walls: readonly string[];
	roofs: readonly string[];
	/** Metres from the eaves to the ridge. */
	roofM: number;
	chimneys?: boolean;
}
export interface LandStyle {
	town?: Town;
	/** The gravel or the stones of its foreground. */
	ground?: string;
	/** No house is drawn close by: the landmarks have them. */
	bareNearby?: boolean;
	landmarks?: readonly Landmark[];
	/** Lighthouses not to draw: a landmark draws them itself, or stands in front of their light. */
	ownLights?: readonly number[];
}

export interface LandHour {
	light: Light;
	weather: SceneWeather;
	/** 1 to 12: nobody opens a parasol in December. */
	month: number;
	T: Tones;
}

/** The colour of each kind, and how much of it shows over the plain tone of its distance. */
const coloursOf = (c: Coast, T: Tones): ([string, number] | null)[] => [
	null,
	['#fbf1df', 0.82],
	['#d9d2c4', 0.3],
	[T.beach, 0.9],
	null,
	['#2f6b4a', 0.22],
	['#4d8a4a', 0.26],
	['#8a9a4a', 0.28],
	['#8fb060', 0.3],
	['#a2a783', 0.34],
	[c.rock ?? '#cbbfa8', 0.8]
];

/** How far one sees (m): the fog, the snow, the rain and a low sky take the far mountains away. */
function sightOf(w: SceneWeather): number {
	if (w.fog) return 1500;
	if (w.snow > 0) return 3500;
	if (w.rain > 0) return lerp(16_000, 5000, clamp(w.rain / 6));
	return w.cloud > 0.7 ? 60_000 : 1e9;
}

/** The top of the land that stands at a distance, in a direction: its height in the drawing; undefined when there is none. */
export function crestAt(c: Coast, look: Look, azimuth: number, metres: number): number | undefined {
	const column = Math.round((look.azimuthAt(look.x(azimuth)) - c.first) / c.step);
	let top: number | undefined;
	for (const [fromM, toM, outlines] of c.bands) {
		if (metres < fromM || metres >= toM) continue;
		for (const [first, tops] of outlines) {
			const at = tops[column - first];
			if (at !== undefined) top = Math.min(top ?? Infinity, look.y(at / c.unit, look.stretch(fromM)));
		}
	}
	return top;
}

/** The land, from the farthest to the nearest, with its landmarks between them. */
export function drawLand(g: Ink, c: Coast, look: Look, style: LandStyle, h: LandHour) {
	const { W, x: xOf, y: yOf, stretch: stretchAt } = look,
		{ T, light } = h,
		{ night, grey } = light,
		dayShare = 1 - night,
		lit = litOf(light),
		kinds = coloursOf(c, T);
	const sight = sightOf(h.weather);
	const seen = (metres: number) => 1 - smooth(sight * 0.6, sight * 1.6, metres);
	const toneAt = (near: number) => mix(T.far, T.near, near);
	const tint = (kind: number, near: number) => {
		const own = kinds[kind],
			tone = toneAt(near);
		// The sand has the light of the moment already: a dune is as pale at night as the beach at its foot.
		const shows = kind === KIND.sand ? 1 : (0.22 + 0.78 * dayShare) * (1 - 0.35 * grey);
		const colour = own ? mix(tone, own[0], own[1] * shows) : tone;
		return kind === KIND.conifer ? mix(colour, T.near, 0.12) : colour;
	};

	const waiting = (style.landmarks ?? [])
		.filter((mark) => !mark.away?.(h))
		.map((mark) => {
			const { at } = mark;
			if ('light' in at) return { mark, azimuth: c.lights[at.light][0], metres: c.lights[at.light][1] };
			if ('azimuth' in at) return { mark, azimuth: at.azimuth, metres: at.metres };
			const east = at.east - c.origin[0],
				north = at.north - c.origin[1];
			return { mark, azimuth: (Math.atan2(east, north) * 360) / TAU, metres: Math.hypot(east, north) };
		});
	/** The landmarks that stand farther than `metres`: they go under what comes next. */
	const place = (metres: number) => {
		for (let i = 0; i < waiting.length; i++) {
			const { mark, azimuth, metres: own } = waiting[i];
			if ((mark.before ?? own) < metres) continue;
			waiting.splice(i--, 1);
			const v = stretchAt(own),
				near = closeness(own),
				perM = (PX_PER_DEG * DEG) / own;
			g.save();
			g.globalAlpha = seen(own);
			mark.draw(g, {
				x: xOf(azimuth),
				perM,
				perMUp: perM * v,
				y: (altitudeM) => yOf(((altitudeM - c.eyeM) / own) * DEG, v),
				tint: (colour, share = 0.5) =>
					mix(toneAt(near), colour, share * (0.25 + 0.75 * dayShare) * (1 - 0.35 * grey)),
				tone: toneAt(near),
				T,
				lit,
				crest: () => crestAt(c, look, azimuth, own)
			});
			g.restore();
		}
	};

	/** The ground of the foreground: the sea never shows through on the side of the land. */
	let grounded = false;
	const groundUnder = () => {
		grounded = true;
		const xs = range(Math.ceil(W / 4) + 4).map((i) => i * 4 - 8);
		const foot = xs.map((x) => {
			if (look.wet(x)) return look.shore(x) - 2;
			const column = Math.round((look.azimuthAt(x) - c.first) / c.step);
			let y = 0;
			for (const [fromM, , outlines] of c.bands)
				for (const [first, top, base] of outlines) {
					const b = base[column - first];
					if (b !== undefined)
						y = Math.max(y, yOf(Math.min(b, top[column - first]) / c.unit, stretchAt(fromM)));
				}
			return clamp(y - 2, HORIZON + (c.cove ? 14 : 2.5), Math.max(HORIZON + 14, look.shore(x) - 1));
		});
		g.fillStyle = c.cove
			? mix(toneAt(0.9), c.rock ?? '#cbbfa8', 0.8 * (0.22 + 0.78 * dayShare))
			: mix(T.beach, T.horizon, 0.32);
		g.beginPath();
		g.moveTo(-8, 405);
		xs.forEach((x, i) => {
			const around = foot.slice(Math.max(0, i - 5), i + 6),
				mean = around.reduce((a, b) => a + b, 0) / around.length;
			g.lineTo(x, Math.max(mean, look.wet(x) ? look.shore(x) - 8 : 0));
		});
		g.lineTo(W + 12, 405);
		g.fill();
	};

	for (const [fromM, toM, outlines] of [...c.bands].reverse()) {
		place(toM);
		if (fromM < 170 && !grounded) groundUnder();
		for (const outline of outlines) drawOutline(outline, fromM);
	}
	if (!grounded) groundUnder();
	place(0);

	function drawOutline([first, top, base, stretches, rock, metres]: Outline, fromM: number) {
		const v = stretchAt(fromM),
			n = top.length,
			x0 = xOf(c.first + first * c.step),
			dx = PX_PER_DEG * c.step;
		if (x0 > W + 4 || x0 + n * dx < -4) return;
		const middleM = metres[metres.length >> 1],
			near = closeness(middleM),
			share = seen(middleM);
		if (share <= 0) return;
		const x = (i: number) => x0 + i * dx,
			yTop = (i: number) => yOf(top[clamp(i, 0, n - 1)] / c.unit, v),
			yBase = (i: number) => Math.max(yTop(i), yOf(base[clamp(i, 0, n - 1)] / c.unit, v)) + 0.6;
		const metresAt = (i: number) => {
			const u = clamp(i / 16, 0, metres.length - 1),
				k = Math.floor(u);
			return lerp(metres[k], metres[Math.min(k + 1, metres.length - 1)], u - k);
		};
		const nearAt = (i: number) => closeness(metresAt(i));
		/** Points in a metre up, at the middle of the outline. */
		const perM = ((PX_PER_DEG * DEG) / middleM) * v;
		const mostlyRock = c.cove ? middleM < 2500 : !!rock && rock.filter((r) => r != null).length > n * 0.3;
		const stops = (kind: number, i: number, j: number) => {
			const parts = clamp(Math.round((j - i) / 16), 1, 24);
			return across(
				g,
				x(i),
				x(j),
				range(parts + 1).map((k) => [k / parts, tint(kind, nearAt(lerp(i, j, k / parts)))])
			);
		};
		/** A stretch between two lines, its foot in the mist. */
		const shape = (
			i: number,
			j: number,
			high: (m: number) => number,
			low: (m: number) => number,
			kind: number,
			mist: number
		) => {
			let y0 = 999,
				y1 = 0;
			g.beginPath();
			for (let m = i; m <= j; m++) {
				const y = high(m);
				y0 = Math.min(y0, y);
				g[m === i ? 'moveTo' : 'lineTo'](x(m), y);
			}
			for (let m = j; m >= i; m--) {
				const y = low(m);
				y1 = Math.max(y1, y);
				g.lineTo(x(m), y);
			}
			g.closePath();
			g.fillStyle = stops(kind, i, j);
			g.fill();
			g.fillStyle = fall(g, y0, Math.max(y1, y0 + 12), [
				[0, alpha(T.mist, 0)],
				[1, alpha(T.mist, mist)]
			]);
			g.fill();
		};
		/** Trees and grass: a cap over the ground, which fades down and thins out at both ends. */
		const cap = (i: number, j: number, deep: number, colour: string) => {
			const taper = Math.max(2, (deep * 0.7) / dx),
				end = (m: number) => Math.sqrt(clamp(Math.min(m - i, j - m) / taper + 0.04));
			const depthAt = (m: number) =>
				deep * (!c.cove && ((i === 0 && m < taper) || (j === n && j - m < taper)) ? 1 : end(m));
			let y0 = 999,
				y1 = 0;
			g.beginPath();
			for (let m = i; m <= j; m++) {
				const y = yTop(m);
				y0 = Math.min(y0, y);
				y1 = Math.max(y1, y);
				g[m === i ? 'moveTo' : 'lineTo'](x(m), y);
			}
			for (let m = j; m >= i; m--) g.lineTo(x(m), Math.min(yBase(m), yTop(m) + depthAt(m) * 1.15));
			g.closePath();
			const foot = y1 + deep * 1.15;
			g.fillStyle = fall(g, y0, foot, [
				[0, colour],
				[(y1 - y0 + deep * 0.45) / (foot - y0), colour],
				[1, alpha(colour, 0)]
			]);
			g.fill();
		};
		const endOf = (k: number) => (k + 1 < stretches.length ? stretches[k + 1][0] : n);

		g.save();
		g.globalAlpha = share;
		const mist = 0.55 * (1 - near) ** 1.2 + 0.05,
			only = stretches[0][1];
		const uniform =
			!rock &&
			(only === KIND.bare || only === KIND.sand || only === KIND.grass) &&
			stretches.every(([, kind]) => kind === only);
		shape(
			0,
			n,
			yTop,
			yBase,
			uniform ? only : mostlyRock ? KIND.rock : middleM < 2500 ? KIND.green : KIND.ground,
			mist
		);

		/** Where the walls of the houses of a stretch meet the ground. */
		const walls = new Map<number, (m: number) => number>();
		stretches.forEach(([i, kind, heightM], k) => {
			const j = endOf(k);
			if (uniform || fromM >= 16_000 || kind === KIND.ground || kind === KIND.water) return;
			if ((kind === KIND.bare || kind === KIND.sand || kind === KIND.grass) && heightM > 3) return;
			if (style.bareNearby && kind === KIND.building && fromM < 300) return;
			const deep =
				(kind === KIND.conifer || kind === KIND.leafy ? 1 : kind === KIND.shrub ? 0.4 : 0) *
				clamp(heightM, 4, 24) *
				perM;
			if (deep) cap(i, j, deep, tint(kind, nearAt((i + j) / 2)));
			else if (kind === KIND.building) {
				const mean = (m: number) => {
					let sum = 0,
						count = 0;
					for (let u = Math.max(i, m - 26); u <= Math.min(j - 1, m + 26); u++, count++) sum += yTop(u);
					return sum / count;
				};
				const foot = (m: number) =>
					clamp(
						mean(m) + Math.max(heightM, 5) * 1.05 * ((PX_PER_DEG * DEG * v) / metresAt(m)),
						yTop(m) + 1.5,
						yBase(m)
					);
				walls.set(i, foot);
				if (style.town && perM > 0.12) drawRoofs(style.town, i, j, yBase);
				else shape(i, j, yTop, foot, KIND.building, mist * 0.35);
			} else shape(i, j, yTop, yBase, kind, mist);
		});

		if (rock) drawCliffs(rock);
		stretches.forEach(([i, kind, heightM], k) => {
			const j = endOf(k);
			if ((kind === KIND.conifer || kind === KIND.leafy) && perM > 0.22) {
				// Crowns along the top.
				const r = clamp(perM * clamp(heightM, 3, 16) * (kind === KIND.conifer ? 0.24 : 0.3), 1.1, 15),
					R = seeded(i * 13 + fromM);
				g.fillStyle = tint(kind, nearAt((i + j) / 2));
				for (let at = x(i); at < x(j); at += r * (0.9 + R() * 0.9))
					ellipse(
						g,
						at,
						yTop(Math.round((at - x0) / dx)) + r * 0.35,
						r * (0.8 + 0.5 * R()),
						r * (0.6 + 0.4 * R())
					);
			}
			// The houses of a town have their windows with their walls.
			if (
				kind === KIND.building &&
				!(style.bareNearby && fromM < 300) &&
				perM > 0.3 &&
				!style.town &&
				(j - i) * dx > 2
			)
				drawWindows(i, j, walls.get(i) ?? yBase);
		});
		if (fromM < 3000) drawFoot();
		g.restore();

		function drawCliffs(line: readonly (number | null)[]) {
			for (let i = 0; i < n; i++) {
				if (line[i] == null) continue;
				let j = i;
				while (j < n && line[j] != null) j++;
				if (j - i > 1) {
					const from = i,
						to = j,
						yRock = (m: number) => Math.max(yTop(m) + 0.8, yOf(line[clamp(m, from, to - 1)]! / c.unit, v));
					shape(from, to - 1, yRock, yBase, KIND.rock, mist * 0.8);
					// A few strata.
					g.strokeStyle = alpha(tint(KIND.ground, near), 0.3);
					g.lineWidth = 0.6;
					[0.3, 0.55, 0.78].forEach((share, k) => {
						g.beginPath();
						for (let m = from; m < to; m += 3)
							g[m === from ? 'moveTo' : 'lineTo'](
								x(m),
								lerp(yRock(m), yBase(m), share + 0.05 * noise(x(m) / 14, k))
							);
						g.stroke();
					});
				}
				i = j;
			}
		}
		/** The stretch cut into houses: a wall of its own for each, and a roof inside the outline of the relief. */
		function drawRoofs(town: Town, i: number, j: number, foot: (m: number) => number) {
			const R = seeded(i * 11 + fromM),
				flat = (PX_PER_DEG * DEG) / middleM,
				wide = clamp(flat * 13, 5, 30),
				rise = clamp(town.roofM * perM, 1.6, 15),
				shown = (0.22 + 0.78 * dayShare) * (1 - 0.35 * grey),
				own = (colour: string, share: number) => mix(toneAt(near), colour, share * shown);
			const pick = (from: readonly string[]) =>
				from[Math.min(from.length - 1, Math.floor(R() * from.length))];
			for (let at = x(i); at < x(j) - 2;) {
				const end = Math.min(x(j), at + wide * (0.65 + 0.8 * R())),
					column = clamp(Math.round(((at + end) / 2 - x0) / dx), i, j),
					top = yTop(column),
					low = Math.max(foot(column), top + rise + 2);
				g.fillStyle = own(pick(town.walls), 0.8 * (1 - 0.6 * (1 - near) ** 2));
				g.fillRect(at, top + rise, end - at + 0.3, low - top - rise);
				const high = clamp(perM * 3, 4.6, 9);
				for (let wy = top + rise + 2; wy + high * 0.55 < low - 1; wy += high)
					for (let wx = at + 1.8; wx + 2 < end - 1; wx += 4.6) {
						const on = lit > 0.15 && R() < 0.34 * lit + 0.05;
						g.fillStyle = on ? T.window : alpha(T.near, 0.34 * near + 0.14);
						g.fillRect(wx, wy, 2, high * 0.55);
					}
				const roof = own(pick(town.roofs), 0.85 * (1 - 0.6 * (1 - near) ** 2)),
					slope = Math.min(rise * 0.7, (end - at) / 2.4);
				polygon(
					g,
					[
						[at - 0.5, top + rise + 0.4],
						[at + slope, top],
						[end - slope, top],
						[end + 0.5, top + rise + 0.4]
					],
					roof
				);
				if (town.chimneys && end - at > 5) {
					g.fillStyle = roof;
					g.fillRect(at + slope, top - rise * 0.45, 1.6, rise * 0.55);
					g.fillRect(end - slope - 1.6, top - rise * 0.45, 1.6, rise * 0.55);
				}
				at = end;
			}
		}
		function drawWindows(i: number, j: number, foot: (m: number) => number) {
			const wide = Math.max(3.1, 4.2 * perM),
				high = Math.max(3.3, 3.1 * perM),
				R = seeded(i * 7 + fromM);
			for (let at = x(i) + 1.4; at < x(j) - 1.6; at += wide)
				for (let floor = 0; floor < 6; floor++) {
					const column = Math.floor((at - x0) / dx),
						y = yTop(column) + 2.2 + floor * high,
						chanceOf = R();
					if (y > foot(column) - 2.2) break;
					if (lit > 0.15 && chanceOf < 0.34 * lit + 0.05) {
						g.fillStyle = alpha(T.window, (0.5 + 0.5 * R()) * clamp(lit * 1.2));
						g.fillRect(at, y, Math.min(1.9, wide * 0.45), Math.min(2.2, high * 0.5));
					} else if (lit < 0.6 && perM > 0.5) {
						g.fillStyle = alpha(T.near, 0.3 * (1 - lit));
						g.fillRect(at, y, Math.min(1.7, wide * 0.4), Math.min(2, high * 0.5));
					}
				}
		}
		/** Where the land meets the water: a short reflection and a thread of foam. */
		function drawFoot() {
			const inWater = (m: number) => {
				const b = base[clamp(m, 0, n - 1)] / c.unit;
				return (
					b < -0.05 &&
					Math.abs(b + (c.eyeM / metres[clamp(m >> 4, 0, metres.length - 1)]) * DEG) < 2.2 &&
					yBase(m) > HORIZON + 0.5
				);
			};
			const kind = mostlyRock ? KIND.rock : KIND.green;
			for (let i = 0; i < n; i++) {
				if (!inWater(i)) continue;
				let j = i;
				while (j < n && inWater(j)) j++;
				if (j - i > 6) {
					const deep = (m: number) =>
						clamp((yBase(m) - yTop(m)) * 0.35, 1, 26) * Math.sqrt(clamp(Math.min(m - i + 1, j - m) / 10));
					g.beginPath();
					for (let m = i; m <= j; m++) g[m === i ? 'moveTo' : 'lineTo'](x(m), yBase(m) - 0.5);
					for (let m = j; m >= i; m--) g.lineTo(x(m), yBase(m) + deep(m));
					g.closePath();
					const y0 = Math.min(yBase(i), yBase((i + j) >> 1), yBase(j - 1));
					g.fillStyle = fall(g, y0, y0 + 25, [
						[0, alpha(tint(kind, near), 0.42)],
						[1, alpha(tint(kind, near), 0)]
					]);
					g.fill();
					g.strokeStyle = alpha(mix(T.horizon, '#ffffff', 0.6), 0.5);
					g.lineWidth = 0.5 + near * 0.7;
					g.beginPath();
					for (let m = i; m < j; m += 2)
						g[m === i ? 'moveTo' : 'lineTo'](x(m), yBase(m) + 0.3 * noise(m / 5, 4));
					g.stroke();
				}
				i = j;
			}
		}
	}
}

/** A lighthouse where it stands: its foot and its top, or null when the land hides it or the weather does. */
export interface Tower {
	x: number;
	foot: number;
	top: number;
	metres: number;
	/** Its place in the turn of its light, so that two of them never flash together. */
	turn: number;
}
export function towersOf(c: Coast, look: Look, style: LandStyle): Tower[] {
	return c.lights.flatMap(([azimuth, metres, lightM], i): Tower[] => {
		const x = look.x(azimuth);
		if (x < -20 || x > look.W + 20 || style.ownLights?.includes(i)) return [];
		const column = Math.round((azimuth - c.first) / c.step),
			v = look.stretch(metres);
		let foot = 0,
			hidden = 0;
		for (const [fromM, toM, outlines] of c.bands)
			for (const [first, top] of outlines) {
				const at = top[column - first];
				if (at === undefined) continue;
				const y = look.y(at / c.unit, look.stretch(fromM));
				if (toM < metres * 0.8 && y < HORIZON - 4) hidden ||= y;
				if (metres >= fromM * 0.85 && metres < toM * 1.1) foot = foot ? Math.min(foot, y) : y;
			}
		foot ||= HORIZON;
		const perM = (PX_PER_DEG * DEG * v) / metres;
		// The light by its altitude, the roundness of the Earth taken off; else a tower of 22 m.
		const lamp = lightM > 0 ? look.y(((lightM - c.eyeM - metres ** 2 / 1.465e7) / metres) * DEG, v) : null;
		const height = clamp(lamp == null ? 22 * perM : Math.max(foot - lamp, 9 * perM), 6, 70),
			top = foot - height;
		return hidden && hidden < top ? [] : [{ x, foot, top, metres, turn: i * 0.37 }];
	});
}
/** How far a lighthouse is seen (m). */
const lightSeen = (w: SceneWeather) => (w.fog ? 2500 : w.rain > 0 || w.snow > 0 ? 9000 : 35_000);
export function drawTowers(g: Ink, towers: readonly Tower[], h: LandHour) {
	const { T, light } = h;
	for (const { x, foot, top, metres } of towers) {
		if (metres > Math.min(7000, lightSeen(h.weather))) continue;
		const near = closeness(metres),
			height = foot - top,
			half = clamp(height * 0.13, 1, 5);
		polygon(
			g,
			[
				[x - half * 1.25, foot + 2],
				[x - half * 0.8, top + height * 0.16],
				[x + half * 0.8, top + height * 0.16],
				[x + half * 1.25, foot + 2]
			],
			mix(mix(T.far, T.near, near), '#ffffff', 0.62 * (1 - light.night * 0.8))
		);
		g.fillStyle = mix(T.far, T.near, clamp(near + 0.25));
		g.fillRect(x - half * 1.1, top + height * 0.12, half * 2.2, Math.max(0.8, height * 0.045));
		g.fillRect(x - half * 0.55, top, half * 1.1, height * 0.13);
	}
}
/** Their light at night, which comes and goes. `flash`: 0 to 1 for a place in the turn. */
export function drawLamps(g: Ink, towers: readonly Tower[], h: LandHour, flash: (turn: number) => number) {
	if (h.light.night <= 0.4) return;
	for (const { x, top, metres, turn } of towers) {
		if (metres > lightSeen(h.weather)) continue;
		const now = flash(turn);
		glow(g, x, top + 1, 9 + 34 * now, h.T.window, 0.35 + 0.6 * now);
		disc(g, x, top + 1, 1.1, '#fff6d8');
	}
}

/** Someone of 1.75 m on the sand, at the size the distance gives: what the waves are measured by. */
export function drawWalker(g: Ink, look: Look, c: Coast, T: Tones, o: { at?: number; board?: boolean }) {
	const { W } = look;
	let x = o.at ? W * o.at : 0;
	if (!x) {
		// Where the dry sand is the deepest, the right of the drawing first.
		let deepest = -1;
		for (const share of [0.72, 0.62, 0.5, 0.8, 0.38, 0.28, 0.88]) {
			const deep = 388 - look.shore(W * share);
			if (deep > 13 && deep > deepest + 20) {
				deepest = deep;
				x = W * share;
			}
		}
		if (!x) return;
	}
	const y = clamp(look.shore(x) + 17, 300, 392),
		size = (((y - HORIZON) / c.eyeM) * 1.75) / 29,
		dark = mix(T.near, T.sand, 0.04);
	g.save();
	g.translate(x, y);
	g.scale(size, size);
	g.strokeStyle = dark;
	g.lineCap = 'round';
	g.lineWidth = 3;
	g.beginPath();
	g.moveTo(0, -11);
	g.lineTo(-3.4, 0);
	g.moveTo(0, -11);
	g.lineTo(4, -0.5);
	g.stroke();
	g.lineWidth = 4.8;
	g.beginPath();
	g.moveTo(0, -12);
	g.lineTo(0.8, -20);
	g.stroke();
	disc(g, 1.4, -26.5, 2.9, dark);
	if (o.board) {
		g.save();
		g.translate(2, -15.5);
		g.rotate(-0.1);
		g.fillStyle = mix(dark, '#ffffff', 0.25);
		ellipse(g, 0, 0, 15.5, 2.6);
		g.restore();
	}
	g.fillStyle = alpha(dark, 0.25);
	ellipse(g, -1, 1.5, 11, 1.6);
	g.restore();
}

/** Gulls over the sea by day. */
export function drawGulls(g: Ink, W: number, colour: string, wave: (turns: number, phase: number) => number) {
	g.strokeStyle = alpha(colour, 0.5);
	g.lineWidth = 1.1;
	g.beginPath();
	for (let i = 0; i < 4; i++) {
		const x = W * 0.5 + i * 17 + 16 * wave(1, i * 0.07),
			y = 96 + (i % 2) * 11 + 5 * wave(1, 0.25 + i * 0.1),
			beat = 2.6 + 2.2 * wave(6, i * 0.21);
		g.moveTo(x - 6, y - beat);
		g.quadraticCurveTo(x - 2.5, y - beat * 0.7, x, y);
		g.quadraticCurveTo(x + 2.5, y - beat * 0.7, x + 6, y - beat);
	}
	g.stroke();
}
/** Dune grass, bent by the wind. */
export function drawGrass(
	g: Ink,
	o: {
		from: number;
		to: number;
		foot: (x: number) => number;
		blades: number;
		height: number;
		colour: string;
		seed: number;
		gust: number;
	},
	wave: (turns: number, phase: number) => number
) {
	const bend = 4 + 16 * o.gust;
	g.strokeStyle = o.colour;
	g.lineCap = 'round';
	for (let i = 0; i < o.blades; i++) {
		const u = chance(i, 90 + o.seed),
			x = lerp(o.from, o.to, u),
			length = o.height * (0.45 + 0.75 * chance(i, 91 + o.seed)),
			lean = -bend * 0.8 + (chance(i, 92) - 0.5) * 16 + bend * 0.55 * wave(2, u * 1.6 + chance(i, 93) * 0.15),
			y = o.foot(x);
		g.lineWidth = 0.7 + chance(i, 94) * 1.3;
		g.beginPath();
		g.moveTo(x, y);
		g.quadraticCurveTo(x, y - length * 0.6, x + lean, y - length);
		g.stroke();
	}
}
