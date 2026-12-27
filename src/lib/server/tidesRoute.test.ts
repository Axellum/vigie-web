import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({ VIGIE_API_URL: 'http://vigie-api.test' }));

// The route is real, and so is the reading of the API; the list of the spots, the place and the tide are replaced.
const SPOT = { id: 'spot-a', name: 'A', lat: 48.62, lon: -2.03, facing: 300 };
let tides: string[];

describe('/data/tides.json', () => {
	beforeEach(() => {
		vi.resetModules();
		tides = [];
		vi.doMock('./vigie', async (original) => ({
			...(await original<typeof import('./vigie')>()),
			getSurfSpots: async () => ({ value: { spots: [SPOT] }, stale: false }),
			getSeaPlace: async (id: string) =>
				id === 'bathing-a' ? { value: { place: { id, lat: 48.64, lon: -2.01 } }, stale: false } : null
		}));
		vi.stubGlobal(
			'fetch',
			vi.fn(async (input: string | URL) => {
				const url = new URL(String(input));
				tides.push(`${url.pathname} ${url.searchParams.get('lat')} ${url.searchParams.get('lon')}`);
				return new Response('{}', { status: 404, headers: { 'content-type': 'application/json' } });
			})
		);
	});
	afterEach(() => {
		vi.doUnmock('./vigie');
		vi.unstubAllGlobals();
	});

	async function get(query: string) {
		const { GET } = await import('../../routes/data/tides.json/+server');
		return GET({ url: new URL(`https://site.test/data/tides.json${query}`) } as Parameters<typeof GET>[0]);
	}

	it('asks for a spot and a place of the catalogue where they are', async () => {
		await get('?spot=spot-a');
		await get('?place=bathing-a');
		expect(tides).toEqual(['/v1/tides 48.62 -2.03', '/v1/tides 48.64 -2.01']);
	});

	it('rounds a position given, whoever gives it', async () => {
		await get('?lat=48.62&lon=-2.03');
		expect(tides).toEqual(['/v1/tides 48.6 -2.05']);
	});

	it('is the only one to read the hours of a tide at a rounded position: a page asks for a place it lists where it is', () => {
		const sources = import.meta.glob('../../routes/**/*.ts', {
			query: '?raw',
			import: 'default',
			eager: true
		});
		const rounded = Object.entries(sources).filter(([, text]) => /\bgetTides\(/.test(text as string));
		expect(rounded.map(([file]) => file).sort()).toEqual([
			'../../routes/data/tides.json/+server.ts',
			// The coefficient alone, worked out at one port for the whole coast.
			'../../routes/sea/communes/[id]/+page.server.ts'
		]);
	});

	it('asks nothing for a spot or a place it does not know, nor without either', async () => {
		await expect(get('?spot=nope')).rejects.toMatchObject({ status: 404 });
		await expect(get('?place=nope')).rejects.toMatchObject({ status: 404 });
		await expect(get('')).rejects.toMatchObject({ status: 400 });
		expect(tides).toEqual([]);
	});
});
