// The countries of the home map at world scale (A3): each country in the colour of its highest official warning in force,
// a veil where the API reads a source and nothing is in force, hatched where it reads none (or its source did not answer).
// From the world's events the page already has (`/v1/events`): no request more than the borders, read once.
import type { FeatureCollection } from 'geojson';
import type { WorldEvents } from './events';
import { rank } from './levels';
import type { Level } from './types';

/** What a country shows: its highest level, `quiet` (a source read, nothing in force) or `none` (no source, or no answer). */
export type TintState = 'RED' | 'ORANGE' | 'YELLOW' | 'quiet' | 'none';

/** The borders at world scale (`scripts/build-world-borders.mjs`): polygons of [lon, lat] rings, by country code. */
export type WorldBorders = Record<string, number[][][][]>;

const TINTED: Level[] = ['RED', 'ORANGE', 'YELLOW'];

/** The highest level of the official warnings in force in each country, among the levels the page shows. */
export function countryLevels(
	world: WorldEvents | null,
	shown: (level: Level) => boolean
): Map<string, Level> {
	const out = new Map<string, Level>();
	for (const e of world?.events ?? []) {
		if (e.kind !== 'warnings' || !e.country || !e.level || !TINTED.includes(e.level) || !shown(e.level))
			continue;
		const before = out.get(e.country);
		if (!before || rank(e.level) > rank(before)) out.set(e.country, e.level);
	}
	return out;
}

/** The state of every country with a border. Without the list of served countries (the API could not tell), the countries
 *  without a warning are left out rather than all called "no source". */
export function tintStates(
	codes: string[],
	levels: Map<string, Level>,
	served: string[],
	missing: (string | null)[]
): Map<string, TintState> {
	const servedSet = new Set(served);
	const missingSet = new Set(missing.filter((c): c is string => c !== null));
	const out = new Map<string, TintState>();
	for (const cc of codes) {
		const level = levels.get(cc);
		if (level) out.set(cc, level as TintState);
		else if (!served.length) continue;
		else if (servedSet.has(cc) && !missingSet.has(cc)) out.set(cc, 'quiet');
		else out.set(cc, 'none');
	}
	return out;
}

/** The features the map draws: one per country, `key` its code, `state` what it shows, `rank` its level's order (on top). */
export function tintFeatures(borders: WorldBorders, states: Map<string, TintState>): FeatureCollection {
	return {
		type: 'FeatureCollection',
		features: [...states]
			.filter(([cc]) => borders[cc]?.length)
			.map(([cc, state]) => ({
				type: 'Feature',
				properties: { key: cc, state, rank: TINTED.includes(state as Level) ? rank(state as Level) : -1 },
				geometry: { type: 'MultiPolygon', coordinates: borders[cc] }
			}))
	};
}
