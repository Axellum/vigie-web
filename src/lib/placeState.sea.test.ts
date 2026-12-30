import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { loadAvalancheRegions } from './avalancheRegions';
import bordersJson from './data/borders.json';
import type { Borders, Place } from './near';
import { placeRows } from './placeRows';
import { PlaceState } from './placeState.svelte';
import { render } from 'svelte/server';
import HereBoard from './components/HereBoard.svelte';
import { hasShores, resetShores } from './sea/shores';
import { KEPT_AT } from './swRoutes';
import type { TideCurve } from './tides';

// The sea is asked in addition to a weather already read: when that reading fails, the weather stays and the sea alone is said to
// have failed; opening its row again asks again. The effects do not run here: `followWeather` is what they call.
const HERE: Place = { lat: 43.661, lon: -1.441 };
/** Another place of the same 0.05° cell. */
const BESIDE: Place = { lat: 43.655, lon: -1.445 };

/** The lake of Hossegor, 0.9 km from `HERE`, which is at no beach. */
const LAKE: Place = { lat: 43.6648, lon: -1.4313 }; // vie-privee-ok
let shores: () => Response;
let answers: (Response | Promise<Response>)[] = [];
const asked: string[] = [];
const point = (marine: unknown = null) =>
	Response.json({ utcOffsetS: 3600, current: { tempC: 12, code: 3 }, daily: [], marine });
const down = () => new Response('', { status: 502 });

beforeEach(() => {
	resetShores();
	shores = () => Response.json({ open: [[43.6639, -1.4422]], calm: [[LAKE.lat, LAKE.lon]] }); // vie-privee-ok
	answers = [];
	asked.length = 0;
	vi.stubGlobal('fetch', async (url: string) => {
		asked.push(url);
		if (url === '/data/sea-shores.json') {
			asked.pop();
			return shores();
		}
		const next = answers.shift();
		if (!next) throw new Error(`nothing expected: ${url}`);
		return next;
	});
});
afterEach(() => vi.unstubAllGlobals());

function state() {
	const input = { place: HERE, fine: false, now: 0 };
	const ps = new PlaceState(() => ({
		...input,
		radiusKm: 50,
		profile: null,
		lang: 'fr' as const,
		hazards: [],
		hazardsAttribution: null,
		served: [],
		uncovered: []
	}));
	ps.around.give(bordersJson as unknown as Borders);
	return { ps, input };
}
const row = (ps: PlaceState, id: string) =>
	placeRows(ps, null)
		.flatMap((g) => g.rows)
		.find((r) => r.id === id);

async function withWeather() {
	const made = state();
	answers = [point()];
	await made.ps.followWeather();
	expect(made.ps.w?.current?.tempC).toBe(12);
	await made.ps.askShores();
	return made;
}

describe('when the weather on show was read', () => {
	it('counts from the copy of the service worker, served without a network whatever its age', async () => {
		const { ps } = state();
		const copy = point();
		copy.headers.set(KEPT_AT, String(Date.now() - 2 * 3600_000));
		answers = [copy];
		await ps.followWeather();
		expect(Date.now() / 1000 - ps.readAt!).toBeGreaterThanOrEqual(7200);
		expect(Date.now() / 1000 - ps.readAt!).toBeLessThan(7260);
	});
});

describe('the sea at a beach', () => {
	const curve = { attribution: 'Tide: test.' } as unknown as TideCurve;
	const withSea = async () => {
		const { ps, input } = state();
		ps.marine = true;
		ps.tide.state = { key: 'k', status: 'ok', value: curve };
		answers = [point({ waveM: 1.8, wavePeriodS: 9 })];
		await ps.followWeather();
		return { ps, input };
	};

	it('waits for the list of the beaches, then shows the sea and its tide away from a sheltered one', async () => {
		const { ps } = await withSea();
		expect([ps.shore, ps.w?.marine, ps.tideShown]).toEqual(['loading', null, null]);
		expect(ps.w?.current?.tempC).toBe(12);
		await ps.askShores();
		expect(ps.shore).toBe('open');
		expect(ps.w?.marine?.waveM).toBe(1.8);
		expect(ps.tideShown).toEqual(curve);
		expect(ps.credits).toContain('Tide: test.');
	});

	it('shows neither at the marine lake of the same cell, and credits neither', async () => {
		const { ps, input } = await withSea();
		await ps.askShores();
		input.place = LAKE;
		expect([ps.shore, ps.w?.marine, ps.tideShown]).toEqual(['calm', null, null]);
		expect(ps.order).not.toContain('tide');
		expect(ps.credits).not.toContain('Tide: test.');
	});

	it('shows the tide without the waves where the list says that it holds, and credits it', async () => {
		shores = () => Response.json({ open: [], calm: [[LAKE.lat, LAKE.lon]], tide: [[LAKE.lat, LAKE.lon]] });
		const { ps, input } = await withSea();
		input.place = LAKE;
		expect(ps.tideShown).toBeNull();
		await ps.askShores();
		expect([ps.shore, ps.w?.marine, ps.tideShown]).toEqual(['calm', null, curve]);
		expect(ps.order).toContain('tide');
		expect(row(ps, 'tide')).toBeDefined();
		expect(ps.credits).toContain('Tide: test.');
	});

	it('shows neither when the list cannot be read, says so, and asks again', async () => {
		const good = shores;
		shores = down;
		const { ps } = await withSea();
		await ps.askShores();
		expect([ps.shore, ps.w?.marine, ps.tideShown]).toEqual(['failed', null, null]);
		expect(row(ps, 'sea')?.tone).toBe('failed');
		shores = good;
		await ps.askShores();
		expect(ps.shore).toBe('open');
	});

	it.each([
		['Saint-Martin', { lat: 18.0646, lon: -63.1145 }], // vie-privee-ok
		['Saint-Barthélemy', { lat: 17.9096, lon: -62.8018 }], // vie-privee-ok
		['Saint-Pierre-et-Miquelon', { lat: 46.9775, lon: -56.3414 }], // vie-privee-ok
		['Mayotte', { lat: -12.98, lon: 45.19 }]
	])('knows the sheltered beaches of %s', async (_, place) => {
		shores = () => Response.json({ open: [[43.6639, -1.4422]], calm: [[place.lat, place.lon]] }); // vie-privee-ok
		const { ps, input } = await withSea();
		input.place = place;
		expect(ps.shore).toBe('loading');
		await ps.askShores();
		expect(ps.shore).toBe('calm');
	});

	it('asks for the list when the borders cannot be read: the place may be in France', async () => {
		const { ps, input } = await withSea();
		ps.around.give(null);
		input.place = LAKE;
		await ps.loadBorders(() => Promise.reject(new Error('the file is gone')));
		expect([ps.shore, ps.tideShown]).toEqual(['loading', null]);
		await ps.askShores();
		expect(ps.shore).toBe('calm');
	});

	const board = (ps: PlaceState) => render(HereBoard, { props: { state: ps, dark: false } }).body;
	const CALM = 'cette plage est abritée';
	const FAILED = 'n’a pas pu lire si la plage';

	it('says on the home page why the sea is not there, sheltered or not known', async () => {
		const { ps, input } = await withSea();
		input.place = LAKE;
		await ps.askShores();
		expect(board(ps)).toContain(CALM);

		resetShores();
		shores = down;
		const { ps: other } = await withSea();
		await other.askShores();
		expect(board(other)).toContain(FAILED);
		expect(board(other)).toContain('Réessayer');
	});

	it.each([
		['the tide failed', 'error'],
		['the tide is asked', 'loading']
	] as const)('has no tile of the sea inland while %s', async (_, status) => {
		for (const list of [shores, down]) {
			resetShores();
			shores = list;
			const { ps, input } = state();
			input.place = LAKE; // as a beach of an inland lake: in the list, among the sheltered ones
			answers = [point()];
			await ps.followWeather();
			ps.tide.state = { key: 'k', status } as typeof ps.tide.state;
			await ps.askShores();
			expect(ps.shore).toBe(list === down ? 'failed' : 'calm');
			expect(ps.seaHeldBack).toBeNull();
			expect(board(ps)).not.toContain('Ni vagues ni marée');
			expect(board(ps)).not.toContain(CALM);
		}
	});

	it('knows each territory of France the list holds', () => {
		for (const cc of ['FR', 'GP', 'MQ', 'GF', 'RE', 'YT', 'MF', 'BL', 'PM'])
			expect(hasShores(cc), cc).toBe(true);
		for (const cc of ['ES', 'IT', 'GB', 'MC']) expect(hasShores(cc), cc).toBe(false);
	});

	it('needs no list out of France, nor where there is no sea', async () => {
		const { ps, input } = await withSea();
		input.place = { lat: 43.46, lon: -3.8 }; // Santander
		expect(ps.shore).toBe('open');
		input.place = LAKE;
		ps.tide.state = { key: 'k', status: 'none' };
		expect(ps.shore).toBe('open');
	});
});

describe('the sea asked where the weather is on show', () => {
	it('fails alone: the weather stays, is settled, and the row asks again when it is opened again', async () => {
		const { ps } = await withWeather();
		await ps.askSea();
		answers = [down()];
		const reading = ps.followWeather();
		expect(ps.seaPending).toBe(true);
		expect(ps.w?.current?.tempC).toBe(12);
		await reading;
		expect(ps.w?.current?.tempC).toBe(12);
		expect(ps.weatherSettled).toBe(true);
		expect(ps.seaFailed).toBe('error');
		expect(row(ps, 'sea')?.tone).toBe('failed');
		expect(row(ps, 'weather')?.tone).toBeUndefined();

		answers = [point({ waveM: 1.8, wavePeriodS: 9 })];
		const again = ps.askSea();
		expect(ps.seaPending).toBe(true);
		await again;
		expect(ps.seaFailed).toBeNull();
		expect(row(ps, 'sea')?.text).toBe('1,8\u00a0m · 9\u00a0s');
		expect(asked.map((u) => u.includes('marine=1'))).toEqual([false, true, true]);
		// Read: opening the row once more asks nothing.
		await ps.askSea();
		expect(asked).toHaveLength(3);
	});

	it('fails again: still the sea alone, with the reason of the last reading', async () => {
		const { ps } = await withWeather();
		await ps.askSea();
		answers = [down(), Response.json({ reason: 'budget' }, { status: 503 })];
		await ps.followWeather();
		await ps.askSea();
		expect(ps.seaFailed).toBe('budget');
		expect(ps.w?.current?.tempC).toBe(12);
	});

	it('keeps the weather of a place moved within its cell, before or after its answer', async () => {
		const { ps, input } = await withWeather();
		input.place = BESIDE;
		await ps.followWeather();
		expect(asked).toHaveLength(1);
		await ps.askSea();
		answers = [down()];
		await ps.followWeather();
		expect(ps.w?.current?.tempC).toBe(12);
		expect(ps.seaFailed).toBe('error');

		const late = state();
		answers = [point()];
		const reading = late.ps.followWeather();
		late.input.place = BESIDE;
		await reading;
		await late.ps.askSea();
		answers = [down()];
		await late.ps.followWeather();
		expect(late.ps.w?.current?.tempC).toBe(12);
	});

	it('does not keep the weather of another place', async () => {
		const { ps, input } = await withWeather();
		input.place = { lat: 48.65, lon: -2.03 };
		answers = [down()];
		await ps.followWeather();
		expect(ps.w).toBeNull();
		expect(ps.weather?.status).toBe('error');
	});
});

describe('the bulletin of the massif of the place', () => {
	const answered = async (status: string) => {
		const { ps, input } = state();
		input.place = { lat: 45.924, lon: 6.869 };
		ps.regionOutlines = await loadAvalancheRegions();
		const value = { status, cellRegions: [] };
		ps.avalanchesState = {
			key: ps.cellKey!,
			status: 'ok',
			value
		} as unknown as PlaceState['avalanchesState'];
		return ps;
	};

	it('that the service could not read is told from one that is there, and from a place outside the massifs', async () => {
		const chamonix = await answered('unavailable');
		expect(chamonix.placeRegion).toBeTruthy();
		expect(chamonix.avalancheSummary).toBeNull();
		expect(chamonix.avalancheUnavailable).toBe(true);
		expect((await answered('confirmed_none')).avalancheUnavailable).toBe(false);
		// Without the outlines the region of the place is not known: nothing is said.
		chamonix.regionOutlines = 'failed';
		expect(chamonix.placeRegion).toBeNull();
		expect(chamonix.avalancheUnavailable).toBe(false);
	});

	it('goes at its end on a page left open, with its danger, and the summary of the weather with it', async () => {
		const { ps, input } = state();
		input.place = { lat: 45.924, lon: 6.869 };
		ps.regionOutlines = await loadAvalancheRegions();
		input.now = 1_798_000_000;
		const end = input.now + 600;
		ps.weather = { key: ps.weatherKey!, status: 'error' };
		const validUntil = new Date(end * 1000).toISOString();
		const bulletin = { id: 'b', maxLevel: 3, validFrom: null, validUntil };
		ps.avalanchesState = {
			key: ps.cellKey!,
			status: 'ok',
			value: { status: 'active', maxLevel: 3, bulletins: [bulletin], cellRegions: [] }
		} as unknown as PlaceState['avalanchesState'];
		expect(ps.avalancheSummary).toMatchObject({ status: 'active', maxLevel: 3 });
		expect(ps.avalancheOver).toBe(false);
		input.now = end;
		expect(ps.avalancheSummary).toBeNull();
		expect(ps.avalancheOver).toBe(true);
		expect(ps.avalancheUnavailable).toBe(true);
	});
});
