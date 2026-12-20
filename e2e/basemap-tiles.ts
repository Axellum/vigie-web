import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, extname, join } from 'node:path';
import type { BrowserContext, Page, Route } from '@playwright/test';

// The base map of every test, served from e2e/fixtures/basemap/ instead of the network (rule 7 of AGENTS.md): e2e/test.ts puts
// these routes on the context of each test. On the morning of 9 December 2026 the tests that come close (zoom 10 and more) failed
// for over an hour, with the same code that passed the evening before: the map never settled ('idle') and the towns it names,
// read from its tiles, never came. On 20 December a shading tile of the IGN that answered 404 failed a test that counts the errors
// of its page (e2e/radar.spec.ts:347), on one run in a few.
//
// The IGN's tiles (the relief of France, on by default from zoom 6; the details of the BD TOPO, from zoom 15) are answered with
// empty tiles, never fetched: on the morning of 12 December 2026 a few of its shading tiles never came back, and the map never
// settled. Not with the 404 the IGN gives over the sea either: after a tile in 404 MapLibre (6.14) draws nothing more, so a map
// whose last tiles are 404s never says 'idle'. e2e/ign.spec.ts tests the IGN's layers themselves.
//
// OpenFreeMap's tiles from zoom 9 and its sprites come from the recordings; a tile of zoom 9 or more that was not recorded is an
// empty one, so the map settles all the same. Its tiles below zoom 9 and its glyphs still come from OpenFreeMap, the one host the
// browsers of the tests reach (playwright.config.ts): the pills of the towns over France and the world are the places those tiles
// name, and what the tests ask of them weighed 90 MB on 20 December 2026 (tiles of up to 1.8 MB; 52 MB for the names alone), the
// glyphs 4 MB more. The style of the base map is read by the site's server (src/lib/server/basemap.ts), out of the browser.
//
// To record what a new view asks: VIGIE_E2E_RECORD_BASEMAP=1 with CI set, then commit the new files of e2e/fixtures/basemap/.
// The tiles and sprites: © OpenMapTiles, © OpenStreetMap contributors (ODbL), served by OpenFreeMap.
const OPENFREEMAP = 'https://tiles.openfreemap.org';
const TILE = /^\/(?:backup_)?planet\/[^/]+\/(\d+)\/(\d+)\/(\d+)\.pbf$/;
const IGN_TILE = 'https://data.geopf.fr/tms/**';
/** A transparent image of one pixel: an empty raster tile. */
const CLEAR_PNG = Buffer.from(
	'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVR42mNgAAIAAAUAAen63NgAAAAASUVORK5CYII=',
	'base64'
);
const FOLDER = join(import.meta.dirname, 'fixtures', 'basemap');
const RECORD = Boolean(process.env.VIGIE_E2E_RECORD_BASEMAP);
const TYPES: Record<string, string> = {
	'.pbf': 'application/x-protobuf',
	'.json': 'application/json',
	'.png': 'image/png',
	'.webp': 'image/webp',
	'.jpg': 'image/jpeg'
};

/** From this zoom on, OpenFreeMap's tiles come from the recordings. */
export const RECORDED_FROM_ZOOM = 9;

/** Where a file of OpenFreeMap is recorded: the tiles of a planet by zoom, column and row (whatever its date), the rest by path. */
function recordingOf(pathname: string): string {
	const tile = TILE.exec(pathname);
	if (tile) return join(FOLDER, tile[1], tile[2], `${tile[3]}.pbf`);
	return join(FOLDER, 'openfreemap', ...decodeURIComponent(pathname).split('/').filter(Boolean));
}

/** The files of OpenFreeMap the tests still read from it: its tiles below RECORDED_FROM_ZOOM and its glyphs. */
function online(pathname: string): boolean {
	const tile = TILE.exec(pathname);
	return tile ? Number(tile[1]) < RECORDED_FROM_ZOOM : pathname.startsWith('/fonts/');
}

/** An empty answer of the kind asked: a tile with nothing in it, an image of nothing, or no content. */
function nothing(route: Route, pathname: string): Promise<void> {
	const type = TYPES[extname(pathname)];
	if (type === 'application/x-protobuf')
		return route.fulfill({ status: 200, contentType: type, body: Buffer.alloc(0) });
	if (type?.startsWith('image/'))
		return route.fulfill({ status: 200, contentType: 'image/png', body: CLEAR_PNG });
	return route.fulfill({ status: 204 });
}

/**
 * Serves the base map from the recordings, and the IGN's tiles as empty ones, to the pages of `target`. The site's service
 * worker would fetch them itself, out of the routes: a spec that counts these requests blocks it
 * (`test.use({ serviceWorkers: 'block' })`).
 */
export async function offlineBasemap(target: BrowserContext | Page): Promise<void> {
	await target.route(IGN_TILE, (route) => nothing(route, new URL(route.request().url()).pathname));
	await target.route(`${OPENFREEMAP}/**`, async (route) => {
		const { pathname } = new URL(route.request().url());
		if (online(pathname)) return route.fallback();
		const file = recordingOf(pathname);
		if (existsSync(file)) {
			return route.fulfill({
				status: 200,
				contentType: TYPES[extname(file)] ?? 'application/octet-stream',
				body: readFileSync(file)
			});
		}
		if (RECORD) {
			const answer = await route.fetch();
			if (answer.ok()) {
				mkdirSync(dirname(file), { recursive: true });
				writeFileSync(file, await answer.body());
			}
			return route.fulfill({ response: answer });
		}
		return nothing(route, pathname);
	});
}
