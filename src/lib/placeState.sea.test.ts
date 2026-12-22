import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { loadAvalancheRegions } from './avalancheRegions';
import bordersJson from './data/borders.json';
import type { Borders, Place } from './near';
import { placeRows } from './placeRows';
import { PlaceState } from './placeState.svelte';

// The sea is asked in addition to a weather already read: when that reading fails, the weather stays and the sea alone is said to
// have failed; opening its row again asks again. The effects do not run here: `followWeather` is what they call.
const HERE: Place = { lat: 43.661, lon: -1.441 };
/** Another place of the same 0.05° cell. */
const BESIDE: Place = { lat: 43.655, lon: -1.445 };

let answers: (Response | Promise<Response>)[] = [];
const asked: string[] = [];
const point = (marine: unknown = null) =>
	Response.json({ utcOffsetS: 3600, current: { tempC: 12, code: 3 }, daily: [], marine });
const down = () => new Response('', { status: 502 });

beforeEach(() => {
	answers = [];
	asked.length = 0;
	vi.stubGlobal('fetch', async (url: string) => {
		asked.push(url);
		const next = answers.shift();
		if (!next) throw new Error(`nothing expected: ${url}`);
		return next;
	});
});
afterEach(() => vi.unstubAllGlobals());

function state() {
	const input = { place: HERE, fine: false };
	const ps = new PlaceState(() => ({
		...input,
		radiusKm: 50,
		profile: null,
		lang: 'fr' as const,
		now: 0,
		hazards: [],
		hazardsAttribution: null,
		served: [],
		uncovered: []
	}));
	ps.borders = bordersJson as unknown as Borders;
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
	return made;
}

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
		expect(row(ps, 'sea')?.text).toBe('1,8 m · 9 s');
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
});
