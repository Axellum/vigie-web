// The detailed borders around one place, in place of those of the whole world (`src/lib/data/borders.json`, 216 kB in Brotli):
// the world is cut into some twenty areas (`scripts/build-border-areas.mjs`), and a page downloads the one of its place, 15 kB for
// metropolitan France and Corsica. What the site asks of the borders gets the same answer from either (borderAreas.test.ts).
//
// The file asked for says in which area the place is. It is chosen by the node of the place's cell of the weather grid
// (`snapToGrid`), never by the place: on the edge of an area, the file must not tell on which side of a line inside its cell the
// place is (ADR 0092 of vigie-api). So the server learns nothing it does not have wherever the page also sends it that node, for
// the weather. A page that does not send the node of a place (the followed places of the map) reads the whole file.
import areas from './data/border-areas.json';
import { snapToGrid, type Borders, type Place } from './near';

const FILES = import.meta.glob<{ default: unknown }>('./data/border-areas/*.json');

/** The area of a place, by the name of its file: the first that holds the node of its cell (France comes before the world's). */
export function borderArea(place: Place): string {
	const { lat, lon } = snapToGrid(place);
	const area = areas.find(([w, s, e, n]) => lon >= w && lon <= e && lat >= s && lat <= n);
	// The areas cover the world (borderAreas.test.ts): only a position out of it has none, and it is in no country of any area.
	return (area ?? areas[0]).join('_');
}

/** Reads the borders of an area (`borderArea`). */
export async function readBorderArea(area: string): Promise<Borders> {
	return (await FILES[`./data/border-areas/${area}.json`]()).default as Borders;
}
