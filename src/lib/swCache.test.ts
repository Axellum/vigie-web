import { describe, expect, it } from 'vitest';
import {
	builtOnFirstUse,
	type BuiltChunk,
	fromKeptCopy,
	INSTALLED_ON_DEMAND,
	isDataImage,
	MAX_IMAGES,
	precachePlan,
	TRIM_IMAGES_EVERY,
	trimCache,
	trimDue,
	unmatchedRules
} from './swCache';

/**
 * A cache as the Cache API keeps one: its entries in the order they were put, a put again going last (a Map keeps its keys in
 * the order they were set). Each entry keeps the Request made at its put. Making one per entry at each listing instead was 97%
 * of the time of the test of a page left open: 1.6 million Requests, 2 s on a desktop machine, 5.19 s in CI on 2026-12-18
 * against the 5 s a test has.
 */
class FakeCache {
	private readonly kept = new Map<string, Request>();
	get entries(): string[] {
		return [...this.kept.keys()];
	}
	get size(): number {
		return this.kept.size;
	}
	async put(url: string) {
		this.kept.delete(url);
		this.kept.set(url, new Request(url));
	}
	async keys() {
		return [...this.kept.values()];
	}
	async delete(request: Request) {
		return this.kept.delete(request.url);
	}
}

const tile = (n: number) => `https://vigie.test/data/radar/${n}/6/33/22.png`;

describe('the images of the service worker', () => {
	it('are the images of the data only', () => {
		expect(isDataImage('/data/radar/1/6/33/22.png', 'image/png')).toBe(true);
		expect(isDataImage('/data/hazards.json', 'application/json')).toBe(false);
		expect(isDataImage('/icon-192.png', 'image/png')).toBe(false);
		expect(isDataImage('/data/radar/1/6/33/22.png', null)).toBe(false);
	});

	it('keep the last ones put, the oldest going first', async () => {
		const cache = new FakeCache();
		for (let n = 0; n < 5; n++) await cache.put(tile(n));
		await cache.put(tile(0));
		expect(await trimCache(cache, 3)).toBe(2);
		expect(cache.entries).toEqual([tile(3), tile(4), tile(0)]);
		expect(await trimCache(cache, 3)).toBe(0);
	});

	it('stay bounded however long a page stays open', async () => {
		const cache = new FakeCache();
		let most = 0;
		for (let n = 0; n < MAX_IMAGES * 3; n++) {
			await cache.put(tile(n));
			await trimCache(cache, MAX_IMAGES);
			most = Math.max(most, cache.size);
		}
		expect(most).toBe(MAX_IMAGES);
		expect(cache.entries).toHaveLength(MAX_IMAGES);
		expect(cache.entries.at(-1)).toBe(tile(MAX_IMAGES * 3 - 1));
		// The ones kept are the last put, in the order they were put: the oldest went first.
		expect(cache.entries).toEqual(Array.from({ length: MAX_IMAGES }, (_, i) => tile(MAX_IMAGES * 2 + i)));
	});

	it('are trimmed after the first put of a life of the worker, then once every 32 puts, each cache apart', () => {
		const counts = new Map<string, number>();
		const trimmedAt = (name: string, puts: number, every: number) =>
			Array.from({ length: puts }, (_, i) => i + 1).filter(() => trimDue(counts, name, every));
		expect(trimmedAt('images', 70, TRIM_IMAGES_EVERY)).toEqual([1, 33, 65]);
		// Another cache has its own count; one trimmed at every put (the other caches of the worker) trims at every put.
		expect(trimmedAt('data', 3, 1)).toEqual([1, 2, 3]);
		// The worker stopped and started again: its counts are gone, and its first put trims again.
		counts.clear();
		expect(trimmedAt('images', 2, TRIM_IMAGES_EVERY)).toEqual([1]);
	});

	it('stay bounded during a radar burst, with a listing of the cache every 32 puts only', async () => {
		const cache = new FakeCache();
		let listings = 0;
		const keys = cache.keys.bind(cache);
		cache.keys = async () => {
			listings++;
			return keys();
		};
		const counts = new Map<string, number>();
		let most = 0;
		const puts = MAX_IMAGES * 2;
		for (let n = 0; n < puts; n++) {
			await cache.put(tile(n)); // as keep() in src/service-worker/index.ts
			if (trimDue(counts, 'images', TRIM_IMAGES_EVERY)) await trimCache(cache, MAX_IMAGES);
			most = Math.max(most, cache.size);
		}
		expect(listings).toBe(Math.ceil(puts / TRIM_IMAGES_EVERY));
		expect(most).toBeLessThan(MAX_IMAGES + TRIM_IMAGES_EVERY);
		// The oldest still go first.
		expect(cache.entries.at(-1)).toBe(tile(puts - 1));
		expect(cache.entries).not.toContain(tile(0));
	});

	it('stay bounded across many short lives of the worker (fewer than 32 puts each)', async () => {
		const cache = new FakeCache();
		const max = 50;
		let most = 0;
		for (let life = 0; life < 12; life++) {
			const counts = new Map<string, number>(); // the worker's memory, new at each start
			for (let n = 0; n < 20; n++) {
				await cache.put(tile(life * 100 + n));
				if (trimDue(counts, 'images', TRIM_IMAGES_EVERY)) await trimCache(cache, max);
				most = Math.max(most, cache.size);
			}
		}
		// 240 puts: without a trim at the first put of each life, none of them would have trimmed.
		expect(most).toBeLessThan(max + 20);
	});
});

describe('the files of the site kept by the service worker', () => {
	const assets = ['/ha-card/vigie-card.js', '/_app/immutable/entry/start.js', '/icon-192.png'];
	const at = (path: string) => new URL(path, 'https://vigie.example');

	it('are answered from the copy kept when asked for by their bare path', () => {
		expect(fromKeptCopy(at('/ha-card/vigie-card.js'), assets)).toBe(true);
		expect(fromKeptCopy(at('/_app/immutable/entry/start.js'), assets)).toBe(true);
	});

	it('come from the network when asked for in a given version: the copy kept may be the previous one', () => {
		expect(fromKeptCopy(at('/ha-card/vigie-card.js?v=71e4b9108bad'), assets)).toBe(false);
	});

	it('are only the files of the site', () => {
		expect(fromKeptCopy(at('/widget'), assets)).toBe(false);
		expect(fromKeptCopy(at('/data/card.json'), assets)).toBe(false);
	});
});

// The manifest of a client build, cut down from the real one (2026-12-18): the app and two pages, a font in its WOFF2 and its
// WOFF, and what the pages import on demand.
const KIT = '.svelte-kit/generated/build/client-optimized';
const MANIFEST: Record<string, BuiltChunk> = {
	[`${KIT}/app.js`]: {
		file: '_app/immutable/entry/app.XnR3TI20.js',
		src: `${KIT}/app.js`,
		isEntry: true,
		imports: ['_shared.js']
	},
	[`${KIT}/nodes/0.js`]: {
		file: '_app/immutable/nodes/0.wvkebxGk.js',
		src: `${KIT}/nodes/0.js`,
		isEntry: true,
		imports: ['_shared.js'],
		css: ['_app/immutable/assets/0.DkvxjAGD.css'],
		assets: [
			'_app/immutable/assets/ibm-plex-sans-latin-400-normal.CDDApCn2.woff2',
			'_app/immutable/assets/ibm-plex-sans-latin-400-normal.CYLoc0-x.woff'
		]
	},
	[`${KIT}/nodes/3.js`]: {
		file: '_app/immutable/nodes/3.AbMj1jRX.js',
		src: `${KIT}/nodes/3.js`,
		isEntry: true,
		imports: ['_shared.js', '_place.js']
	},
	'_shared.js': { file: '_app/immutable/chunks/shared.js' },
	'_place.js': { file: '_app/immutable/chunks/place.js', css: ['_app/immutable/assets/place.css'] },
	'.svelte-kit/generated/build/shared/error-template.js': {
		file: '_app/immutable/chunks/Bjy-W4x2.js',
		src: '.svelte-kit/generated/build/shared/error-template.js'
	},
	'node_modules/@sveltejs/kit/src/runtime/client/client-entry.js': {
		file: '_app/immutable/chunks/DW8-Z2x1.js',
		src: 'node_modules/@sveltejs/kit/src/runtime/client/client-entry.js'
	},
	'node_modules/maplibre-gl/dist/maplibre-gl.mjs': {
		file: '_app/immutable/chunks/DgtS1yPh.js',
		src: 'node_modules/maplibre-gl/dist/maplibre-gl.mjs'
	},
	'node_modules/maplibre-gl/dist/maplibre-gl.css': {
		file: '_app/immutable/assets/maplibre-gl.DBE96hFo.css',
		src: 'node_modules/maplibre-gl/dist/maplibre-gl.css'
	},
	'src/lib/data/world-borders.json': {
		file: '_app/immutable/chunks/CAFVx_yy.js',
		src: 'src/lib/data/world-borders.json'
	},
	'src/lib/data/borders.json': {
		file: '_app/immutable/chunks/DTAeVFMZ.js',
		src: 'src/lib/data/borders.json'
	},
	// A card of a place split from its page later, imported when it opens, with its own style and a part of its own.
	'src/lib/components/PlaceCard.svelte': {
		file: '_app/immutable/chunks/PlaceCard.js',
		src: 'src/lib/components/PlaceCard.svelte',
		imports: ['_shared.js', '_placeCardPart.js'],
		css: ['_app/immutable/assets/PlaceCard.css']
	},
	'_placeCardPart.js': { file: '_app/immutable/chunks/placeCardPart.js' }
};
const BORDERS = '/_app/immutable/chunks/DTAeVFMZ.js';
const files = (manifest: Record<string, BuiltChunk>) => [
	...new Set(
		Object.values(manifest).flatMap((c) =>
			[c.file, ...(c.css ?? []), ...(c.assets ?? [])].map((f) => `/${f}`)
		)
	),
	'/ha-card/vigie-card.js',
	'/icon-192.png'
];

describe('the files the service worker downloads at its install', () => {
	const built = builtOnFirstUse(MANIFEST);
	const { install, firstUse } = precachePlan(files(MANIFEST), built);

	it('leave out the card of the widgets, the WOFF fonts and the detailed borders: kept at their first use', () => {
		expect(install).not.toContain('/ha-card/vigie-card.js');
		expect(install.filter((p) => p.endsWith('.woff'))).toEqual([]);
		expect(install).not.toContain(BORDERS);
		expect(firstUse).toEqual(
			expect.arrayContaining([
				'/ha-card/vigie-card.js',
				'/_app/immutable/assets/ibm-plex-sans-latin-400-normal.CYLoc0-x.woff',
				BORDERS
			])
		);
	});

	it('keep what the pages need from their start, the WOFF2 fonts, the map and the borders of the world', () => {
		for (const path of [
			'/_app/immutable/entry/app.XnR3TI20.js',
			'/_app/immutable/nodes/0.wvkebxGk.js',
			'/_app/immutable/nodes/3.AbMj1jRX.js',
			'/_app/immutable/chunks/place.js',
			'/_app/immutable/assets/place.css',
			'/_app/immutable/assets/ibm-plex-sans-latin-400-normal.CDDApCn2.woff2',
			'/_app/immutable/chunks/DgtS1yPh.js',
			'/_app/immutable/assets/maplibre-gl.DBE96hFo.css',
			'/_app/immutable/chunks/CAFVx_yy.js',
			'/_app/immutable/chunks/Bjy-W4x2.js',
			'/_app/immutable/chunks/DW8-Z2x1.js',
			'/icon-192.png'
		])
			expect(install, path).toContain(path);
	});

	it('leave out, without a change here, what a page imports on demand later: kept when first shown', () => {
		expect(firstUse).toEqual(
			expect.arrayContaining([
				'/_app/immutable/chunks/PlaceCard.js',
				'/_app/immutable/assets/PlaceCard.css',
				'/_app/immutable/chunks/placeCardPart.js'
			])
		);
		// What the page needs anyway stays at install, even when the part on demand imports it too.
		expect(install).toContain('/_app/immutable/chunks/shared.js');
	});

	it('are each in one list only', () => {
		expect(install.filter((p) => firstUse.includes(p))).toEqual([]);
		expect([...install, ...firstUse].sort()).toEqual([...new Set(files(MANIFEST))].sort());
	});

	it('name each module kept at install although imported on demand, so that a renamed one is seen', () => {
		expect(unmatchedRules(MANIFEST)).toEqual([]);
		const { 'node_modules/maplibre-gl/dist/maplibre-gl.mjs': _, ...withoutMap } = MANIFEST;
		const { 'node_modules/maplibre-gl/dist/maplibre-gl.css': __, ...withoutMapAtAll } = withoutMap;
		expect(unmatchedRules(withoutMapAtAll)).toEqual([INSTALLED_ON_DEMAND[0]]);
	});
});
