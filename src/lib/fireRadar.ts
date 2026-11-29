// The fires seen by satellite around a place, drawn as a radar: each detection of the last 24 hours within the radius,
// placed by its distance and bearing, coloured by its age, sized by its power. The detections come from the tiles of the
// map's finest level (`$lib/fires`, `/data/fires/dots/<x>_<y>.json`), already cached by the site for every visitor.
import type { Feature } from 'geojson';
import { fireLevelById, tilesInView } from './fires';
import { distanceKm } from './near';

export interface RadarFire {
	/** East of the place, in km. */
	dx: number;
	/** North of the place, in km. */
	dy: number;
	km: number;
	/** Time of the detection (UTC seconds). */
	t: number;
	/** Fire radiative power in MW; null when the API did not give it. */
	frp: number | null;
	/** Satellite code of FIRMS (N20, N21, N…); null when not given. */
	sat: string | null;
}

const KM_PER_DEG_LAT = 110.57;
const kmPerDegLon = (lat: number) => 111.32 * Math.cos((lat * Math.PI) / 180);

/** The tiles of detections that cover a circle of `km` around the place. */
export function dotTilesAround(lat: number, lon: number, km: number): [number, number][] {
	const level = fireLevelById('dots');
	if (!level) return [];
	const dLat = km / KM_PER_DEG_LAT;
	const dLon = km / Math.max(1, kmPerDegLon(lat));
	return tilesInView(level, [lon - dLon, lat - dLat, lon + dLon, lat + dLat]) ?? [];
}

/** The detections of the tiles within `km` of the place, nearest first. */
export function firesAround(features: readonly Feature[], lat: number, lon: number, km: number): RadarFire[] {
	const out: RadarFire[] = [];
	for (const f of features) {
		if (f.geometry?.type !== 'Point') continue;
		const [flon, flat] = f.geometry.coordinates;
		const p = f.properties ?? {};
		if (typeof p.t !== 'number') continue;
		const d = distanceKm({ lat, lon }, { lat: flat, lon: flon });
		if (d > km) continue;
		let dLon = flon - lon;
		if (dLon > 180) dLon -= 360;
		if (dLon < -180) dLon += 360;
		out.push({
			dx: dLon * kmPerDegLon(lat),
			dy: (flat - lat) * KM_PER_DEG_LAT,
			km: d,
			t: p.t,
			frp: typeof p.frp === 'number' ? p.frp : null,
			sat: typeof p.s === 'string' ? p.s : null
		});
	}
	return out.sort((a, b) => a.km - b.km);
}

export type FireAge = 'lt6' | 'lt12' | 'lt24';

/** The age band of a detection: under 6 hours, 6 to 12, older. */
export function fireAge(t: number, now: number): FireAge {
	const hours = (now - t) / 3600;
	return hours < 6 ? 'lt6' : hours < 12 ? 'lt12' : 'lt24';
}

/** Radius of a dot on the radar for a power in MW: grows with the square root, between 3 and 9 px. */
export function dotRadius(frp: number | null): number {
	if (frp == null || !(frp > 0)) return 3;
	return Math.max(3, Math.min(9, Math.sqrt(frp) * 0.9));
}

/** The figures of the radar: count, nearest, strongest, latest pass (time and satellite). Null without detection. */
export function radarSummary(fires: readonly RadarFire[]): {
	count: number;
	nearestKm: number;
	maxFrp: number | null;
	latest: { t: number; sat: string | null };
} | null {
	if (!fires.length) return null;
	let maxFrp: number | null = null;
	let latest = fires[0];
	for (const f of fires) {
		if (f.frp != null && (maxFrp == null || f.frp > maxFrp)) maxFrp = f.frp;
		if (f.t > latest.t) latest = f;
	}
	return {
		count: fires.length,
		nearestKm: Math.min(...fires.map((f) => f.km)),
		maxFrp,
		latest: { t: latest.t, sat: latest.sat }
	};
}

/** The name of a satellite of FIRMS, as NASA writes it; the code itself when it is not one of the three. */
export function satelliteName(code: string | null): string | null {
	if (code == null) return null;
	return ({ N20: 'NOAA-20', N21: 'NOAA-21', N: 'Suomi NPP' } as Record<string, string>)[code] ?? code;
}
