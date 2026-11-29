import { afterEach, describe, expect, it, vi } from 'vitest';
import { heldTile, loadTile, protocolTiles, tileAddresses } from './basemapTiles';

const OFM = 'https://tiles.openfreemap.org/planet/20261122_124456_pt/{z}/{x}/{y}.pbf';
const TEMPLATE = protocolTiles('/data/basemap/20261122/dark', OFM);
const tile = (z: number, x: number, y: number) =>
	TEMPLATE.replace(/{z}/g, String(z)).replace(/{x}/g, String(x)).replace(/{y}/g, String(y));

describe('heldTile', () => {
	it('holds the whole world up to zoom 5', () => {
		expect(heldTile(0, 0, 0)).toBe(true);
		expect(heldTile(5, 31, 0)).toBe(true); // the Pacific, the Arctic
	});
	it('holds France and its overseas departments up to zoom 8, nothing else', () => {
		expect(heldTile(8, 129, 88)).toBe(true); // Paris
		expect(heldTile(7, 42, 58)).toBe(true); // Martinique
		expect(heldTile(6, 54, 24)).toBe(false); // Japan
		expect(heldTile(9, 259, 176)).toBe(false); // Paris, closer
	});
});

describe('tileAddresses', () => {
	it('reads the tile, Vigie’s copy and OpenFreeMap’s address from the address MapLibre fills in', () => {
		expect(tileAddresses(tile(8, 129, 88))).toEqual({
			z: 8,
			x: 129,
			y: 88,
			local: '/data/basemap/20261122/dark/8/129/88.pbf',
			then: 'https://tiles.openfreemap.org/planet/20261122_124456_pt/8/129/88.pbf'
		});
	});
	it('has no copy of a tile Vigie does not hold', () => {
		expect(tileAddresses(tile(10, 518, 352)).local).toBeNull();
	});
	it('refuses another address', () => {
		expect(() => tileAddresses('https://example.org/1/2/3')).toThrow();
	});
});

describe('loadTile', () => {
	const asked: string[] = [];
	const answer = (status: number, body = 'tile') =>
		new Response(status === 204 ? null : body, { status, headers: { 'cache-control': 'max-age=60' } });
	afterEach(() => {
		asked.length = 0;
		vi.unstubAllGlobals();
	});
	const stub = (answers: Record<string, number>) =>
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				asked.push(url);
				const host = url.startsWith('/data/basemap/') ? 'local' : 'ofm';
				return answer(answers[host] ?? 200, host);
			})
		);
	const text = async (url: string) =>
		new TextDecoder().decode((await loadTile({ url }, new AbortController())).data);

	it('reads Vigie’s copy of a tile it holds, and only that', async () => {
		stub({});
		expect(await text(tile(5, 16, 11))).toBe('local');
		expect(asked).toEqual(['/data/basemap/20261122/dark/5/16/11.pbf']);
	});
	it('asks OpenFreeMap for a tile Vigie does not hold', async () => {
		stub({});
		expect(await text(tile(12, 2074, 1409))).toBe('ofm');
		expect(asked).toEqual(['https://tiles.openfreemap.org/planet/20261122_124456_pt/12/2074/1409.pbf']);
	});
	it('asks OpenFreeMap when Vigie’s copy cannot be read', async () => {
		stub({ local: 404 });
		expect(await text(tile(5, 16, 11))).toBe('ofm');
		expect(asked).toHaveLength(2);
	});
	it('gives an empty tile where OpenFreeMap has none, and fails when it fails', async () => {
		stub({ ofm: 204 });
		expect(await text(tile(12, 0, 0))).toBe('');
		stub({ ofm: 500 });
		await expect(text(tile(12, 0, 0))).rejects.toThrow(/500/);
	});
});
