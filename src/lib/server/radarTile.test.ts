import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

// The site's relay of the radar tiles, against an API that lists one image of Europe and answers its tiles as the gateway with
// completeness does: `<epoch>-0` immutable (its own image), `<epoch>` a minute while the image is provisional, then a day.
const EPOCH = 1_797_690_000;
let complete: boolean;
let paths: string[];

const listOf = () => ({
	status: 'ok',
	frames: [{ epoch: EPOCH, complete, stamp: complete ? String(EPOCH) : `${EPOCH}-0` }],
	interval_minutes: 5,
	bounds: [-25, 30, 45, 72],
	min_zoom: 3,
	max_zoom: 10,
	legend: [{ min_mm_h: 0.1, color: '#a6cee3', alpha: 0.67 }]
});

beforeEach(() => {
	vi.resetModules();
	complete = false;
	paths = [];
	vi.stubGlobal(
		'fetch',
		vi.fn(async (input: string | URL) => {
			const path = new URL(String(input)).pathname;
			paths.push(path);
			if (path === '/v1/radar/europe') return Response.json(listOf());
			const pinned = path.includes(`/${EPOCH}-0/`);
			const headers = pinned
				? { 'cache-control': 'public, max-age=300, immutable', 'x-radar-complete': '0' }
				: complete
					? { 'cache-control': 'public, max-age=86400, immutable', 'x-radar-complete': '1' }
					: { 'cache-control': 'public, max-age=60', 'x-radar-complete': '0' };
			return new Response(new Uint8Array([137, 80, 78, 71]), { headers });
		})
	);
});

afterEach(() => {
	vi.unstubAllGlobals();
	vi.useRealTimers();
});

const ask = async (stamp: string) => {
	const { radarTileResponse } = await import('./radarTile');
	return radarTileResponse('europe', { epoch: stamp, z: '6', x: '33', y: '22.png' });
};

describe('radar tile relay', () => {
	it('relays the provisional image at its own address, immutable, and never says immutable for it at its epoch', async () => {
		// Before the site's modules: their caches read this clock.
		vi.useFakeTimers({ toFake: ['Date'] });
		const pinned = await ask(`${EPOCH}-0`);
		expect(pinned.headers.get('cache-control')).toBe('public, max-age=300, immutable');
		expect(paths).toContain(`/v1/radar/europe/tiles/${EPOCH}-0/6/33/22.png`);
		const bare = await ask(String(EPOCH));
		expect(bare.headers.get('cache-control')).toBe('public, max-age=60');
		// Shared 20 seconds only by the site: once OPERA's radars are in, the same address gives the complete image.
		vi.advanceTimersByTime(21_000);
		complete = true;
		const later = await ask(String(EPOCH));
		expect(later.headers.get('cache-control')).toBe('public, max-age=86400, immutable');
		expect(paths.filter((p) => p === `/v1/radar/europe/tiles/${EPOCH}/6/33/22.png`)).toHaveLength(2);
	});

	it('refuses an address that is not an image of the list', async () => {
		await expect(ask(`${EPOCH}-1`)).rejects.toMatchObject({ status: 404 });
		await expect(ask(`${EPOCH + 300}-0`)).rejects.toMatchObject({ status: 404 });
		await expect(ask(`${EPOCH}-0-0`)).rejects.toMatchObject({ status: 404 });
		// Only Europe has provisional images: not asked of the API for another area.
		const { radarTileResponse } = await import('./radarTile');
		const before = paths.length;
		await expect(
			radarTileResponse('france', { epoch: `${EPOCH}-0`, z: '6', x: '33', y: '22.png' })
		).rejects.toMatchObject({ status: 404 });
		expect(paths).toHaveLength(before);
	});

	it('asks the list again after 30 seconds while its newest image is provisional, and after 5 minutes once complete', async () => {
		vi.useFakeTimers();
		const { getRadar } = await import('./vigie');
		expect((await getRadar('europe')).value?.provisional).toBe(true);
		vi.advanceTimersByTime(31_000);
		complete = true;
		expect((await getRadar('europe')).value?.provisional).toBeUndefined();
		vi.advanceTimersByTime(46_000);
		await getRadar('europe');
		expect(paths.filter((p) => p === '/v1/radar/europe')).toHaveLength(2);
	});
});
