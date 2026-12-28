// Whether a beach of the catalogue, or of the weather's list, is one the sea has a pill for. The lists do not write its name the same
// way ("les Cavaliers", "Plage des Cavaliers"), and another beach can be 200 m away: near is not enough, nor is the name.
import { distanceKm } from '../near';
import { fold } from '../places';

interface Named {
	name: string;
	lat: number;
	lon: number;
}

/** Farther apart than this, two beaches are two, whatever their names. */
const NEAR_KM = 0.5;
/** Nearer than this they are one, whatever their names. */
const ONE_KM = 0.15;
/** The words that name no beach in particular. */
const PLAIN = new Set(
	'plage plages beach playa platja praia spiaggia strand de du des d la le les l et a au aux en the of del della'.split(
		' '
	)
);
/** The words of a name that tell it from another; "Grand'" and "Grande" are one. */
const words = (name: string): string[] =>
	fold(name)
		.split(/[^\p{L}\p{N}]+/u)
		.filter((w) => w && !PLAIN.has(w))
		.map((w) => w.replace(/(?<=\w{3})(es|e|s)$/, ''));

/** Whether two names can be those of one beach: all the words of one are in the other ("Plage Sud", "Plage Sud d'Hossegor"). */
export function sameBeachName(a: string, b: string): boolean {
	const [x, y] = [words(a), words(b)];
	return x.every((w) => y.includes(w)) || y.every((w) => x.includes(w));
}

/** Whether two beaches of two lists are one. */
export function sameBeach(a: Named, b: Named): boolean {
	if (Math.abs(a.lat - b.lat) * 111 > NEAR_KM) return false;
	const km = distanceKm(a, b);
	return km <= ONE_KM || (km <= NEAR_KM && sameBeachName(a.name, b.name));
}
