import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import type { Page } from '@playwright/test';

// OpenFreeMap's tiles of the zooms a test comes close at, served from e2e/fixtures/basemap/ instead of the network. On the morning
// of 9 December 2026 the tests that come close (zoom 10 and more) failed for over an hour, with the same code that passed the
// evening before, while those that stay on the views of the world and of France passed: the map never settled ('idle') and the
// towns it names, read from its tiles, never came. A test that needs the names of the places close up gets them from these
// recordings; a tile that was not recorded is an empty one, so the map settles all the same. The views below zoom 9 still come
// from OpenFreeMap (a tile of them weighs up to 300 KB).
//
// To record the tiles of a new view: VIGIE_E2E_RECORD_BASEMAP=1 with CI set, then commit the new files of e2e/fixtures/basemap/.
// The tiles: © OpenMapTiles, © OpenStreetMap contributors (ODbL), served by OpenFreeMap.
//
// The IGN's tiles (the relief of France, on by default from zoom 6; the details of the BD TOPO, from zoom 15) are not fetched
// either: on the morning of 12 December 2026 a few of its shading tiles never came back, and the map never settled. They are
// answered with empty tiles, not with the 404 the IGN gives over the sea: after a tile in 404 MapLibre (6.14) draws nothing more,
// so a map whose last tiles are 404s never says 'idle' either. e2e/ign.spec.ts tests the IGN's layers themselves.
const TILE = /^https:\/\/tiles\.openfreemap\.org\/(?:backup_)?planet\/[^/]+\/(\d+)\/(\d+)\/(\d+)\.pbf$/;
const IGN_TILE = 'https://data.geopf.fr/tms/**';
/** A transparent image of one pixel: an empty raster tile. */
const CLEAR_PNG = Buffer.from(
	'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAAC0lEQVR42mNgAAIAAAUAAen63NgAAAAASUVORK5CYII=',
	'base64'
);
/** From this zoom on, the tiles come from the recordings. */
export const RECORDED_FROM_ZOOM = 9;
const FOLDER = join(import.meta.dirname, 'fixtures', 'basemap');
const RECORD = Boolean(process.env.VIGIE_E2E_RECORD_BASEMAP);

/**
 * Serves the base map's close tiles from the recordings, and the IGN's tiles as empty ones. The site's service worker would fetch
 * them itself, out of the page's routes: a spec that calls this blocks it (`test.use({ serviceWorkers: 'block' })`).
 */
export async function recordedBasemap(page: Page): Promise<void> {
	await page.route(IGN_TILE, (route) =>
		route.request().url().endsWith('.pbf')
			? route.fulfill({ status: 200, contentType: 'application/x-protobuf', body: Buffer.alloc(0) })
			: route.fulfill({ status: 200, contentType: 'image/png', body: CLEAR_PNG })
	);
	await page.route(TILE, async (route) => {
		const [, z, x, y] = TILE.exec(route.request().url())!;
		if (Number(z) < RECORDED_FROM_ZOOM) return route.fallback();
		const file = join(FOLDER, z, x, `${y}.pbf`);
		if (existsSync(file)) {
			return route.fulfill({ status: 200, contentType: 'application/x-protobuf', body: readFileSync(file) });
		}
		if (RECORD) {
			const tile = await route.fetch();
			if (tile.ok()) {
				mkdirSync(dirname(file), { recursive: true });
				writeFileSync(file, await tile.body());
			}
			return route.fulfill({ response: tile });
		}
		return route.fulfill({ status: 200, contentType: 'application/x-protobuf', body: Buffer.alloc(0) });
	});
}
