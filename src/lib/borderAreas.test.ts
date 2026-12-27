import { describe, expect, it } from 'vitest';
import { borderArea, readBorderArea } from './borderAreas';
import areas from './data/border-areas.json';
import bordersJson from './data/borders.json';
import { nearDroughtTerritory, nodeAtSea } from './drought';
import { cellCountries, countryAt, snapToGrid, type Borders, type Place } from './near';

// A page reads the borders of one area of the world in place of all of them (borderAreas.ts): whatever it asks of them, the answer
// must be the whole file's. Asked here where the two could differ: along the borders and the coasts, and on the edges of the areas.
const world = bordersJson as unknown as Borders;
const read = new Map(
	await Promise.all(
		areas.map((a) => a.join('_')).map(async (area) => [area, await readBorderArea(area)] as const)
	)
);

/** Everything the site asks of the borders for a place. */
const answers = (borders: Borders, place: Place) => {
	const node = snapToGrid(place);
	return JSON.stringify([
		countryAt(borders, place),
		cellCountries(borders, node),
		nearDroughtTerritory(borders, place),
		nodeAtSea(borders, node)
	]);
};
const differ = (places: Place[]) =>
	places
		.filter((p) => answers(read.get(borderArea(p))!, p) !== answers(world, p))
		.map((p) => `${p.lat},${p.lon}`);

/** A draw that is the same at each run. */
function draw(seed: number) {
	let s = seed;
	return () => ((s = (s * 48271) % 2147483647) - 1) / 2147483646;
}
const inWorld = (p: Place) => Math.abs(p.lat) <= 90 && Math.abs(p.lon) <= 180;

describe('the borders of an area', () => {
	it.each([
		['Paris', 48.857, 2.352, 'FR'],
		['Halluin, its node in Belgium', 50.783, 3.125, 'FR'],
		['Menton', 43.776, 7.503, 'FR'],
		['Ajaccio', 41.927, 8.737, 'FR'],
		['Bonifacio, by Sardinia', 41.387, 9.159, 'FR'],
		['Ouessant', 48.457, -5.096, 'FR'],
		['Pointe-à-Pitre', 16.241, -61.533, 'GP'],
		['Fort-de-France', 14.604, -61.067, 'MQ'],
		['Saint-Laurent-du-Maroni', 5.503, -54.029, 'GF'],
		['Saint-Denis de La Réunion', -20.879, 55.448, 'RE'],
		['Mamoudzou', -12.78, 45.228, 'YT'],
		['Nouméa', -22.271, 166.442, 'NC'],
		['Papeete', -17.535, -149.57, 'PF'],
		['Saint-Pierre', 46.779, -56.177, 'PM'],
		['the middle of the South Pacific', -40, -120, null]
	])('names the country of %s, as the whole file does', (_, lat, lon, cc) => {
		expect(countryAt(read.get(borderArea({ lat, lon }))!, { lat, lon })).toBe(cc);
		expect(differ([{ lat, lon }])).toEqual([]);
	});

	it('gives the answers of the whole file along the borders and the coasts', { timeout: 60_000 }, () => {
		const next = draw(20261227);
		const points = Object.values(world).flat(3) as unknown as [number, number][];
		const places = Array.from({ length: 1500 }, () => {
			const [lon, lat] = points[Math.floor(next() * points.length)];
			// From a few metres to about 50 km.
			const far = 10 ** (-4 + 3.7 * next());
			return { lat: lat + (next() * 2 - 1) * far, lon: lon + (next() * 2 - 1) * far };
		}).filter(inWorld);
		expect(places.length).toBeGreaterThan(1400);
		expect(differ(places)).toEqual([]);
	});

	it('gives the answers of the whole file on the edges of the areas', { timeout: 60_000 }, () => {
		const next = draw(92);
		const places = Array.from({ length: 1500 }, (_, i) => {
			const [w, s, e, n] = areas[i % areas.length];
			const off = () => (next() * 2 - 1) * 0.05;
			const [t, side] = [next(), Math.floor(next() * 4)];
			return side < 2
				? { lat: s + t * (n - s), lon: (side ? e : w) + off() }
				: { lat: (side === 2 ? s : n) + off(), lon: w + t * (e - w) };
		}).filter(inWorld);
		expect(places.length).toBeGreaterThan(1000);
		expect(differ(places)).toEqual([]);
	});

	it('covers every position, and answers "no country" to what is not one', () => {
		for (let lat = -90; lat <= 90; lat += 2.5)
			for (let lon = -180; lon <= 180; lon += 2.5)
				expect(
					areas.some(([w, s, e, n]) => lon >= w && lon <= e && lat >= s && lat <= n),
					`${lat},${lon}`
				).toBe(true);
		for (const place of [
			{ lat: NaN, lon: NaN },
			{ lat: 45, lon: 700 }
		])
			expect(differ([place])).toEqual([]);
	});

	it('is chosen by the node of the cell: the file asked for is the same for every place of it', () => {
		// The west edge of France's area, -6: the cell of the node -6 goes from -6.025 to -5.975.
		const names = [-6.024, -6.001, -5.999, -5.976].map((lon) => borderArea({ lat: 45, lon }));
		expect(new Set(names)).toEqual(new Set(['-6_41_10_52']));
	});
});
