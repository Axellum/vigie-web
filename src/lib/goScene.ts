// The large landscape of "Shall I go or not?": which drawn beach stands at a place, and the hours of its band. Pure.
import { distanceKm } from './near';
import { BEACHES, type BeachOf } from './scene/beaches';

/** Where each drawn beach is seen from (its file in `scene/coasts/`). */
const SEEN_FROM: Record<string, readonly [number, number]> = {
	hossegor: [43.66204, -1.44358], // vie-privee-ok
	biarritz: [43.48476, -1.55859], // vie-privee-ok
	pilat: [44.59979, -1.21059], // vie-privee-ok
	etretat: [49.70882, 0.20279], // vie-privee-ok
	stguirec: [48.8328, -3.48595], // vie-privee-ok
	sables: [46.49458, -1.78394], // vie-privee-ok
	envau: [43.20252, 5.49777], // vie-privee-ok
	palombaggia: [41.56013, 9.33013], // vie-privee-ok
	saintmalo: [48.6518, -2.0196], // vie-privee-ok
	deauville: [49.36153, 0.0657], // vie-privee-ok
	wissant: [50.89724, 1.67286], // vie-privee-ok
	conche: [46.24296, -1.54786], // vie-privee-ok
	luz: [43.39354, -1.66008], // vie-privee-ok
	collioure: [42.52403, 3.08509], // vie-privee-ok
	cassis: [43.21323, 5.53708], // vie-privee-ok
	nice: [43.69485, 7.26554] // vie-privee-ok
};
/** A place of the page is rounded to about 100 m, and a beach is a few hundred metres long. */
const NEAR_KM = 0.6;

export function beachSeenAt(at: { lat: number; lon: number }): BeachOf | null {
	const near = BEACHES.flatMap((beach) => {
		const seen = SEEN_FROM[beach.file];
		const km = seen ? distanceKm(at, { lat: seen[0], lon: seen[1] }) : Infinity;
		return km <= NEAR_KM ? [{ beach, km }] : [];
	});
	return near.sort((a, b) => a.km - b.km)[0]?.beach ?? null;
}

const HOUR = 3600;
/** The band of the day: from 8:00 to 20:00 at the place, without the hours gone by. */
export function bandOf(dayStart: number, now: number): { from: number; to: number } {
	const to = dayStart + 20 * HOUR;
	return { from: Math.min(Math.max(dayStart + 8 * HOUR, Math.floor(now / HOUR) * HOUR), to - HOUR), to };
}
