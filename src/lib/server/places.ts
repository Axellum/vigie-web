// The places that can be searched by name, read once from data/places.tsv.gz (GeoNames, CC BY 4.0;
// scripts/build-places.mjs) on the first search, then kept in memory (about 236,000 places).
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { gunzipSync } from 'node:zlib';
import { VIGIE_PLACES_FILE } from '$app/env/private';
import { countryName } from '#lib/i18n.js';
import { distanceKm } from '#lib/near.js';
import {
	nearestPlace,
	parsePlaceLine,
	placesOfCell,
	searchPlaces,
	type PlaceEntry,
	type PlaceMatch
} from '#lib/places.js';

let entries: PlaceEntry[] | null = null;
let unavailable = false;

function load(): PlaceEntry[] | null {
	if (entries || unavailable) return entries;
	try {
		const file = resolve(VIGIE_PLACES_FILE || 'data/places.tsv.gz');

		entries = gunzipSync(readFileSync(file))
			.toString('utf-8')
			.split('\n')
			.map(parsePlaceLine)
			.filter((e): e is PlaceEntry => e !== null);
	} catch (error) {
		console.error(`Place search is off: ${(error as Error).message}`);
		unavailable = true;
	}
	return entries;
}

const names = new Map<string, string[]>();
function countryNames(cc: string): string[] {
	let list = names.get(cc);
	if (!list) {
		list = [countryName('fr', cc), countryName('en', cc)];
		names.set(cc, list);
	}
	return list;
}

/** The places matching a query, those of France first when asked (`searchPlaces`); null when the places file could not be read. */
export function findPlaces(query: string, franceFirst = false): PlaceMatch[] | null {
	const list = load();
	return list ? searchPlaces(list, query.slice(0, 80), countryNames, undefined, franceFirst) : null;
}

/** The place that names a point, in a list of one (none when no place is near); null when the places file could not be read. */
export function placesAt(lat: number, lon: number): PlaceMatch[] | null {
	const list = load();
	if (!list) return null;
	const place = nearestPlace(list, lat, lon);
	return place ? [place] : [];
}

/** The places within some kilometres of a point; none when the places file could not be read. */
export function placesWithin(at: { lat: number; lon: number }, km: number): PlaceMatch[] {
	return (load() ?? []).filter((p) => Math.abs(p.lat - at.lat) < km / 110 && distanceKm(at, p) <= km);
}

/** The places that may name a point of the cell of the weather grid around a node; null when the places file could not be read. */
export function placesInCell(lat: number, lon: number): PlaceMatch[] | null {
	const list = load();
	return list && placesOfCell(list, lat, lon);
}
