// The page of one ski area as the sketch "Montagne B": its cross-section from the foot to the top with the snow the model gives
// at both and the altitude where the bulletin's danger changes, the slopes the bulletin names, and the neighbouring areas of the
// same massif. Pure, so that the tests and the page share it; a value the API did not give is left out.
import {
	answerInForce,
	avalancheOfPlace,
	bulletinEnd,
	changesInTheDay,
	ratingBands,
	type AvalancheBulletin,
	type AvalanchesResponse
} from './avalanches';
import type { SkiAreaSummary } from './types';

const RAD = Math.PI / 180;

/** The distance in kilometres between two positions (haversine). */
export function distanceKm(a: { lat: number; lon: number }, b: { lat: number; lon: number }): number {
	const dLat = (b.lat - a.lat) * RAD;
	const dLon = (b.lon - a.lon) * RAD;
	const h = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * RAD) * Math.cos(b.lat * RAD) * Math.sin(dLon / 2) ** 2;
	return 2 * 6371 * Math.asin(Math.min(1, Math.sqrt(h)));
}

/** The radius of the neighbours of an area: the areas of one valley (those of Chamonix are within 17 km of each other). */
export const NEIGHBOUR_KM = 20;

/**
 * The area and its neighbours to compare: the areas within `km` of it whose snow the model gives at the foot or the top, in its
 * massif when it has one; the largest first (the most lifts, then the nearest), `max` in all with the area itself; then in the
 * order of their names.
 */
export function neighbourAreas(
	areas: readonly SkiAreaSummary[],
	area: SkiAreaSummary,
	max = 5,
	km = NEIGHBOUR_KM
): SkiAreaSummary[] {
	const others = areas
		.filter(
			(a) =>
				a.id !== area.id &&
				(a.footDepthCm != null || a.topDepthCm != null) &&
				(area.massifCode == null || a.massifCode === area.massifCode)
		)
		.map((a) => ({ a, d: distanceKm(area, a) }))
		.filter((x) => x.d <= km)
		.sort((x, y) => (y.a.lifts ?? 0) - (x.a.lifts ?? 0) || x.d - y.d)
		.slice(0, max - 1)
		.map((x) => x.a);
	return [area, ...others].sort((x, y) => x.name.localeCompare(y.name, 'fr'));
}

/** Read this high above the foot of an area (m), the weather is no longer that of its valley. */
export const VALLEY_GAP_M = 300;

/**
 * The altitude the weather « of the valley » of an area is really read at, to the nearest 10 m, when it is far above the foot of the area
 * (Aiguille du Midi: a grid point at 2,492 m for a foot at 1,030 m); null when it is the valley's, or when one of the two is unknown.
 */
export function aboveValley(footM: number | null, elevationM: number | null | undefined): number | null {
	if (footM == null || elevationM == null || elevationM <= footM + VALLEY_GAP_M) return null;
	return Math.round(elevationM / 10) * 10;
}

/** The danger above and below an altitude of the bulletin, when its levels change with the altitude. */
export interface DangerSplit {
	/** The altitude in metres. */
	m: number;
	below: number;
	above: number;
}

/**
 * Where the danger of a bulletin changes with the altitude: two bands that meet at an altitude in metres, each with its level.
 * Null when the bulletin gives one level, a band in words (the treeline), which no altitude can be drawn for, or a level that
 * changes during the day (the drawing would show one part of the day as the whole of it; the card of the bulletin says both).
 */
export function dangerSplit(b: AvalancheBulletin | null | undefined): DangerSplit | null {
	if (!b) return null;
	const bands = ratingBands(b);
	if (bands.length !== 2 || changesInTheDay(bands)) return null;
	const lower = bands.find((r) => r.upperM && !r.lowerM);
	const upper = bands.find((r) => r.lowerM && !r.upperM);
	if (!lower || !upper || lower.upperM !== upper.lowerM || !/^\d+$/.test(upper.lowerM!)) return null;
	return { m: Number(upper.lowerM), below: lower.level, above: upper.level };
}

/** The eight slopes of a compass, from the north clockwise, as the bulletins name them. */
export const ASPECTS = ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'] as const;

/** The slopes the bulletin's problems name, in the order of the compass. */
export function namedAspects(b: AvalancheBulletin | null | undefined): string[] {
	const named = new Set((b?.problems ?? []).flatMap((p) => p.aspects));
	return ASPECTS.filter((a) => named.has(a));
}

/** The cross-section of an area: the altitudes of the drawing and where its foot, top and danger split sit, from 0 (bottom) to 1. */
export interface Section {
	low: number;
	high: number;
	foot: number;
	top: number;
	/** The altitude where the danger changes, when it is inside the drawing. */
	split: number | null;
	/** The altitudes of the scale, every 200, 500 or 1,000 m. */
	ticks: number[];
}

/**
 * The scale of the cross-section from a little below the foot to a little above the top, wide enough to show where the danger
 * changes when it is near the area; null without both altitudes.
 */
export function section(
	area: Pick<SkiAreaSummary, 'footM' | 'topM'>,
	split: DangerSplit | null
): Section | null {
	if (area.footM == null || area.topM == null || area.topM <= area.footM) return null;
	const margin = Math.max(100, (area.topM - area.footM) * 0.08);
	let low = area.footM - margin;
	let high = area.topM + margin;
	// A split up to 600 m beyond the area is still drawn: it says the area is all below (or above) it.
	const near = split && split.m > area.footM - 600 && split.m < area.topM + 600 ? split.m : null;
	if (near != null) {
		low = Math.min(low, near - margin);
		high = Math.max(high, near + margin);
		// Room for a line of text above and below the split: at least 12 % of the drawing each side.
		high = Math.max(high, near + (high - low) * 0.12);
		low = Math.min(low, near - (high - low) * 0.12);
	}
	const span = high - low;
	const step = span > 3000 ? 1000 : span > 1200 ? 500 : 200;
	const ticks: number[] = [];
	for (let t = Math.ceil(low / step) * step; t <= high; t += step) ticks.push(t);
	return { low, high, foot: area.footM, top: area.topM, split: near, ticks };
}

/** Where an altitude sits on the section, from 0 at the bottom to 1 at the top. */
export const heightOf = (s: Section, m: number) => (m - s.low) / (s.high - s.low);

/** An area of the list: what a link to its page needs. */
export interface MountainListArea {
	id: string;
	name: string;
	lat: number;
	lon: number;
	footDepthCm: number | null;
	topDepthCm: number | null;
}

/** The areas of every massif in one list, each with the name of its massif. */
export function flatAreas(
	massifs: readonly { name: string; areas: readonly MountainListArea[] }[]
): (MountainListArea & { massif: string })[] {
	return massifs.flatMap((g) => g.areas.map((a) => ({ ...a, massif: g.name })));
}

/**
 * The areas by the snow the model gives at their top, the most first; then those whose top is not known, by the snow at their
 * foot: a depth at the foot is not a depth at the top. By name when two have as much.
 */
export function mostSnowFirst<T extends MountainListArea>(areas: readonly T[]): T[] {
	const down = (a: number | null, b: number | null) => (b ?? -1) - (a ?? -1);
	return [...areas].sort(
		(x, y) =>
			down(x.topDepthCm, y.topDepthCm) ||
			down(x.footDepthCm, y.footDepthCm) ||
			x.name.localeCompare(y.name, 'fr')
	);
}

/** What the card of the bulletin says, from the answer of the area's massif (null when the API did not answer at all). */
export type BulletinState =
	| { kind: 'active'; bulletin: AvalancheBulletin; level: number; stale: boolean }
	| { kind: 'over'; until: number }
	| { kind: 'none' }
	| { kind: 'unreadable' }
	| { kind: 'outside' };

/**
 * The state of the bulletin of an area: in force at `now` (the strongest of its bulletins, with its own level, said older than
 * usual), over (past its validity, with when it ended: its level is no longer the danger of now), none in force (off season),
 * unreadable (the service did not answer, or the API did not), or none for this area.
 */
export function bulletinState(av: AvalanchesResponse | null, failed: boolean, now: number): BulletinState {
	if (failed) return { kind: 'unreadable' };
	if (!av || av.status === 'outside_coverage') return { kind: 'outside' };
	if (av.status === 'unavailable') return { kind: 'unreadable' };
	const held = answerInForce(av, now);
	if (held.status === 'unavailable')
		return { kind: 'over', until: Math.max(...av.bulletins.map((b) => bulletinEnd(b) ?? 0)) };
	const bulletin = held.status === 'active' ? held.bulletins[0] : undefined;
	const level = bulletin?.maxLevel ?? (held.bulletins.length === 1 ? held.maxLevel : null);
	if (!bulletin || level == null) return { kind: 'none' };
	return { kind: 'active', bulletin, level, stale: av.stale };
}

/**
 * The bulletin of an area, from the answer for the cell it is in: its own massif's (`FR-BRA-<code>` of Météo-France) where the cell
 * touches several, the cell's own for the services without massifs (SLF, NVE), none when the area is in no massif of a cell that
 * holds several; 'other' when Météo-France's is the one of another massif, which is not shown.
 */
export function bulletinOfArea(
	answer: AvalanchesResponse,
	area: { massifCode: number | string | null; massifName: string | null }
): AvalanchesResponse | null | 'other' {
	const own = avalancheOfPlace(answer, area.massifCode != null ? `FR-BRA-${area.massifCode}` : null);
	return own?.coveredBy === 'meteofrance_bra' &&
		area.massifName &&
		own.regionName &&
		!sameMassif(area.massifName, own.regionName)
		? 'other'
		: own;
}

/** Two names of one massif, written alike: case, accents, hyphens and spaces left out ("Mont-Blanc", "Mont Blanc"). */
export const sameMassif = (a: string, b: string) => {
	const key = (s: string) =>
		s
			.normalize('NFD')
			.replace(/[\u0300-\u036f]/g, '')
			.replace(/[^a-z0-9]/gi, '')
			.toLowerCase();
	return key(a) === key(b);
};
