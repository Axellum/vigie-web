// The lightning of the last hour on the map (`GET /v1/lightning/recent`, ADR 0137 of vigie-api): what the answer says, and what the
// map may show of it as it gets older. An answer that is not known, or that has become too old, is never "no lightning".
import type { FeatureCollection } from 'geojson';
import { boxesOverlap, pointInBox, type Box } from './geo';

/** The newest image is this old at most for "ok", in seconds; the limits are those of the API. */
export const LIGHTNING_LATE_S = 600;
/** Older than this, nothing is drawn: the map does not know. */
export const LIGHTNING_UNKNOWN_S = 1200;
/** The steps of the dots, in minutes: under 10 yellow, under 20 orange, then two greys up to an hour. */
export const LIGHTNING_STEPS = [10, 20, 40, 60] as const;

/** Longitude, latitude, age in minutes when the API made the answer, radius in km. */
export type Flash = [number, number, number, number];

export interface Lightning {
	/** How old the newest image was when the API made the answer (s); null when it knows of none. */
	delayS: number | null;
	imageUtc: number | null;
	/** Null: not known. Empty: the image was read and shows none. */
	flashes: Flash[] | null;
	/** How far back the flashes go, in minutes. */
	windowMin: number;
	/** The box that is read: outside it nothing is known. */
	area: Box;
	attribution: string;
	/** How old the answer was when the site sent it (s). */
	heldS: number;
}

const num = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v);

/** The API's answer, or null when it is not one. `now`: the clock of the site's server (epoch s). */
export function lightningFromApi(raw: unknown): (Omit<Lightning, 'heldS'> & { serverUtc: number }) | null {
	if (typeof raw !== 'object' || raw === null) return null;
	const o = raw as Record<string, unknown>;
	const area = (o.area ?? {}) as Record<string, unknown>;
	if (!num(area.west) || !num(area.south) || !num(area.east) || !num(area.north)) return null;
	if (!num(o.server_utc) || typeof o.attribution !== 'string' || !o.attribution) return null;
	const known = o.status === 'ok' || o.status === 'late';
	if (!known && o.status !== 'unknown') return null;
	const delayS = num(o.delay_s) ? o.delay_s : null;
	const imageUtc = num(o.image_utc) ? o.image_utc : null;
	// Flashes without the time of their image cannot be dated for the reader: not known.
	const listed = known && delayS !== null && imageUtc !== null && Array.isArray(o.flashes) ? o.flashes : null;
	const flashes = listed?.filter(
		(f): f is Flash => Array.isArray(f) && f.length >= 4 && f.slice(0, 4).every(num)
	);
	// A list whose every flash is unreadable is an answer that changed, not a calm sky.
	const garbled = listed !== null && listed.length > 0 && flashes?.length === 0;
	return {
		delayS,
		imageUtc,
		flashes: garbled || !flashes ? null : flashes,
		windowMin: num(o.window_s) ? Math.round(o.window_s / 60) : 60,
		area: [area.west, area.south, area.east, area.north],
		attribution: o.attribution,
		serverUtc: o.server_utc
	};
}

export type LightningState = 'ok' | 'late' | 'unknown';

/** What the answer is worth `elapsedS` seconds after it was sent. */
export function lightningState(
	l: Lightning,
	elapsedS: number
): { state: LightningState; delayS: number | null } {
	if (l.delayS === null) return { state: 'unknown', delayS: null };
	const delayS = l.delayS + l.heldS + elapsedS;
	if (l.flashes === null || delayS > LIGHTNING_UNKNOWN_S) return { state: 'unknown', delayS };
	return { state: delayS > LIGHTNING_LATE_S ? 'late' : 'ok', delayS };
}

/** The flashes with the age they have now, those past the window left out. */
export function flashesNow(l: Lightning, elapsedS: number): Flash[] {
	const more = (l.heldS + elapsedS) / 60;
	return (l.flashes ?? []).flatMap(([lon, lat, age, km]): Flash[] => {
		const now = age + more;
		return now < l.windowMin ? [[lon, lat, now, km]] : [];
	});
}

export type LightningCover = 'all' | 'part' | 'none';

/** How much of the view is in the box that is read. */
export function lightningCover(area: Box, view: Box | null): LightningCover {
	if (!view || !boxesOverlap(view, area)) return 'none';
	const inside = view[0] >= area[0] && view[1] >= area[1] && view[2] <= area[2] && view[3] <= area[3];
	return inside ? 'all' : 'part';
}

export const flashesInView = (flashes: readonly Flash[], view: Box | null): number =>
	view ? flashes.filter(([lon, lat]) => pointInBox(view, lon, lat)).length : 0;

/** The dots for the map, with their age in whole minutes. */
export function flashFeatures(flashes: readonly Flash[]): FeatureCollection {
	return {
		type: 'FeatureCollection',
		features: flashes.map(([lon, lat, age]) => ({
			type: 'Feature',
			properties: { a: Math.floor(age) },
			geometry: { type: 'Point', coordinates: [lon, lat] }
		}))
	};
}
