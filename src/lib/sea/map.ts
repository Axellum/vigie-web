// The pins of the sea map: for each spot that can be judged for the activity chosen, its verdict and the few figures that activity
// is judged on — the swell for the surf, the wind for the kite and the boat, the tide for shore fishing — with the way the tide goes,
// on every pin, and the wind of the hour on the others too when the visitor asks for it (« Vent sur les plages »). The verdicts are the API's (`/v1/activities/overview`), the figures of the current hour too (`/v1/surf/overview`,
// joined by the spot's id); a figure the API did not give is left out, never guessed. Nothing here is for safety.
import type { FeatureCollection } from 'geojson';
import { activityText, type ActivityId, type Verdict } from '../activities';
import { number } from '../format';
import type { Lang } from '../i18n';
import { plainColonOf } from '../langRules';
import { compass, surfText, type SurfSpotNow } from '../surf';
import type { WindUnit } from './choice';
import { VERDICT_RANK, type SeaRow } from './overview';
import { seaText } from './text';
import { KMH_PER_KN, windText } from './units';

export interface SeaPin {
	id: string;
	name: string;
	lat: number;
	lon: number;
	verdict: Verdict | null;
	/** 0 good, 1 possible, 2 poor, 3 no verdict: where pins would touch, the best is kept. */
	rank: number;
	/** Surveillance flag colour when officially published in season; null otherwise (grey flag). */
	flag?: 'green' | 'yellow' | 'red' | 'purple' | null;
	/** The figures of the current hour for the activity, in a few characters: `1,2 m · 9 s`, `18 nœuds`, `tiers bas`. */
	text: string | null;
	/** The wind of the hour after the figures, on the pins of the surf and shore fishing when it is asked for (`18 km/h`). */
	wind: string | null;
	/** Where the wind comes from (degrees from north), drawn as an arrow wherever the pin shows the wind. */
	windFrom: number | null;
	/** Where the swell comes from (degrees from north), drawn as a filled arrow before the figures of the surf. */
	swellFrom: number | null;
	/** The tide now, on every pin of a spot the tide model reaches. */
	tide: 'rising' | 'falling' | null;
	/** What a screen reader says of the pin: the name, the verdict as a word, the figures. */
	label: string;
}

/** The colour class of a verdict, on the pin's border and edge and on the dot under it (`--sev-green`, yellow, red). */
export const verdictClass = (v: Verdict | null): string => `v-${v ?? 'none'}`;

const rankOf = (v: Verdict | null): number => (v == null ? 3 : VERDICT_RANK[v]);

/** A wind the API gave in km/h, in the unit chosen (`windText` takes knots: the conversion is exact). */
const windOf = (lang: Lang, kmh: number, unit: WindUnit): string => windText(lang, kmh / KMH_PER_KN, unit);

/** The figures a pin shows for an activity, from the current hour of the spot; null when the API gave none of them. */
export function pinText(
	lang: Lang,
	activity: ActivityId,
	now: SurfSpotNow['now'],
	unit: WindUnit
): string | null {
	if (!now) return null;
	if (activity === 'surf') {
		const { height, period } = now.swell;
		if (height == null) return null;
		return period == null
			? `${number(lang, height, 1)} m`
			: `${number(lang, height, 1)} m · ${number(lang, period, 0)} s`;
	}
	if (activity === 'kite' || activity === 'boat') {
		return now.wind.speed == null ? null : windOf(lang, now.wind.speed, unit);
	}
	// Shore fishing: the third of the tide range the water is in, else its height.
	if (!now.tide) return null;
	if (now.tide.stage) return surfText(lang, `stage.${now.tide.stage}`);
	return `${now.tide.height >= 0 ? '+' : ''}${number(lang, now.tide.height, 1)} m`;
}

/** The activities whose figures are the wind: their pins always show where it comes from. */
export const windIsTheFigure = (activity: ActivityId): boolean => activity === 'kite' || activity === 'boat';

/**
 * One pin per spot that can be judged for the activity (the rows of `rankSpots`, in their order), with the figures of its
 * current hour when the surf overview has the spot. Without that overview the pins keep their verdict and nothing else.
 * `beachWind` adds the wind of the hour, and where it comes from, to the pins of the surf and of shore fishing. Without `hour`
 * (the map shows another moment than now), the pins keep their verdict and none of the figures of the current hour.
 */
export function seaPins(
	lang: Lang,
	rows: SeaRow[],
	surf: SurfSpotNow[] | null,
	activity: ActivityId,
	unit: WindUnit,
	beachWind = false,
	hour = true
): SeaPin[] {
	const byId = new Map((surf ?? []).map((s) => [s.id, s]));
	const verdictWord = (v: Verdict | null) =>
		v ? activityText(lang, `verdict.${v}`) : activityText(lang, 'unknown');
	const showWind = windIsTheFigure(activity) || beachWind;
	return rows.map(({ spot, activity: a }) => {
		const now = hour ? (byId.get(spot.id)?.now ?? null) : null;
		const text = pinText(lang, activity, now, unit);
		const wind =
			beachWind && !windIsTheFigure(activity) && now?.wind.speed != null
				? windOf(lang, now.wind.speed, unit)
				: null;
		const windFrom = showWind && now ? now.wind.from : null;
		const swellFrom = activity === 'surf' && text != null && now ? now.swell.from : null;
		const tide = now?.tide?.trend ?? null;
		const said = [
			`${spot.name}${plainColonOf(lang)} ${verdictWord(a.verdict).toLowerCase()}`,
			text,
			swellFrom != null ? seaText(lang, 'pin.swellFrom', { dir: compass(lang, swellFrom) }) : null,
			wind,
			windFrom != null ? seaText(lang, 'pin.windFrom', { dir: compass(lang, windFrom) }) : null,
			tide ? seaText(lang, `pin.tide.${tide}`) : null
		].filter(Boolean);
		return {
			id: spot.id,
			name: spot.name,
			lat: spot.lat,
			lon: spot.lon,
			verdict: a.verdict,
			rank: rankOf(a.verdict),
			text,
			wind,
			windFrom,
			swellFrom,
			tide,
			label: said.join(', ')
		};
	});
}

/** The dots under the pins, one per spot, in the colour of its verdict (MapView's `spots`; `v` beside the surf map's `q`). */
export function pinFeatures(pins: SeaPin[]): FeatureCollection {
	return {
		type: 'FeatureCollection',
		features: pins.map((p) => ({
			type: 'Feature',
			geometry: { type: 'Point', coordinates: [p.lon, p.lat] },
			properties: { id: p.id, name: p.name, v: p.verdict ?? 'none' }
		}))
	};
}

/** What `labelSize` and `layoutSpots` read of a pin (the wind after the figures may be absent). */
type LabelOf = Pick<SeaPin, 'text' | 'name' | 'windFrom' | 'tide'> & {
	wind?: string | null;
	swellFrom?: number | null;
};

/** The room a label takes on screen, in pixels: a guess from its figures, since a label is laid out before it is drawn. */
export function labelSize(pin: LabelOf): [number, number] {
	const words = pin.text ?? pin.name;
	return [
		Math.round(
			44 +
				(pin.swellFrom != null ? 16 : 0) +
				Math.min(words.length, 22) * 7.2 +
				(pin.wind ? 14 + pin.wind.length * 7.2 : 0) +
				(pin.windFrom != null ? 16 : 0) +
				(pin.tide ? 14 : 0)
		),
		26
	];
}

/** The gap kept between two labels and between a label and its dot, in pixels. */
export const LABEL_GAP = 4;
export const LABEL_OFFSET = 9;

/** A box on screen, in pixels: left, top, right, bottom. */
export type SpotBox = [number, number, number, number];

/** The radius of a spot's dot at a zoom, pixels: the paint of MapView's `spot-dot` layer (5 at zoom 4, 7 at 8, 10 at 12). */
export function dotRadius(zoom: number): number {
	const stops: [number, number][] = [
		[4, 5],
		[8, 7],
		[12, 10]
	];
	if (zoom <= stops[0][0]) return stops[0][1];
	for (let i = 1; i < stops.length; i++) {
		const [z1, r1] = stops[i];
		if (zoom <= z1) {
			const [z0, r0] = stops[i - 1];
			return r0 + ((r1 - r0) * (zoom - z0)) / (z1 - z0);
		}
	}
	return stops[stops.length - 1][1];
}

const touches = (box: SpotBox, others: SpotBox[]) =>
	others.some(
		(b) =>
			box[0] < b[2] + LABEL_GAP &&
			b[0] < box[2] + LABEL_GAP &&
			box[1] < b[3] + LABEL_GAP &&
			b[1] < box[3] + LABEL_GAP
	);

export interface SpotPlace<T> {
	pin: T;
	x: number;
	y: number;
	/** The label sits on the left of its dot, or on its right where the left would leave the screen. */
	side: 'left' | 'right';
	/** Whether the label is drawn: where it would touch what is kept, the dot is drawn alone. */
	label: boolean;
	/** What the spot takes on screen: its dot, and its label when it is drawn. */
	boxes: SpotBox[];
}

/**
 * The spots drawn, as the towns are: one dot for a zone, never two that touch, nor a dot or a label that touches one already
 * kept, nor a box in `avoid`. The chosen spot comes first and is always kept, then the best verdict;
 * the spots left out come back as the map is zoomed. A kept spot has its label unless the label would touch something kept (its
 * dot stays alone). `at` gives the dot's position on screen (null: off screen).
 */
export function layoutSpots<T extends LabelOf & Pick<SeaPin, 'id' | 'rank'>>(
	pins: T[],
	at: (pin: T) => [number, number] | null,
	chosen: string | null,
	opts: { dotRadius?: number; avoid?: SpotBox[] } = {}
): SpotPlace<T>[] {
	const r = opts.dotRadius ?? 6;
	const order = [...pins].sort(
		(a, b) => Number(b.id === chosen) - Number(a.id === chosen) || a.rank - b.rank || (a.id < b.id ? -1 : 1)
	);
	const boxes: SpotBox[] = [...(opts.avoid ?? [])];
	const kept: SpotPlace<T>[] = [];
	for (const pin of order) {
		const xy = at(pin);
		if (!xy) continue;
		const [x, y] = xy;
		const dot: SpotBox = [x - r, y - r, x + r, y + r];
		if (pin.id !== chosen && touches(dot, boxes)) continue;
		const [w, h] = labelSize(pin);
		const side = x - LABEL_OFFSET - w < 0 ? 'right' : 'left';
		const box: SpotBox =
			side === 'left'
				? [x - LABEL_OFFSET - w, y - h / 2, x + 6, y + h / 2]
				: [x - 6, y - h / 2, x + LABEL_OFFSET + w, y + h / 2];
		const label = pin.id === chosen || !touches(box, boxes);
		const mine = label ? [dot, box] : [dot];
		boxes.push(...mine);
		kept.push({ pin, x, y, side, label, boxes: mine });
	}
	return kept;
}
