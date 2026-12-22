import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({
	VIGIE_API_URL: 'http://vigie-api.test',
	VIGIE_POINT_LOOKUPS_PER_DAY: '1',
	VIGIE_ME_POINT_LOOKUPS_PER_DAY: '1',
	VIGIE_TV_POINT_LOOKUPS_PER_DAY: '1',
	VIGIE_POINT_FINE_FORECAST: undefined,
	VIGIE_HIKING: undefined,
	VIGIE_TOWN_LOOKUPS_PER_DAY: '1',
	VIGIE_AURORA_LOOKUPS_PER_DAY: undefined
}));

const NOW = Date.UTC(2026, 11, 22, 9, 10) / 1000;
const HOUR = Date.UTC(2026, 11, 22, 9) / 1000;
const T = 12.42 * 3600;

/** A tide of the API, from the parameters of the request. */
function tide(params: URLSearchParams) {
	const start = params.has('start') ? Date.parse(params.get('start')!) / 1000 : HOUR;
	const end = start + Number(params.get('days')) * 86_400;
	const extremes = [];
	for (let i = Math.ceil((2 * (start - HOUR)) / T); HOUR + (i * T) / 2 <= end; i++)
		extremes.push({
			time_utc: Math.round(HOUR + (i * T) / 2),
			kind: i % 2 ? 'low' : 'high',
			height_m: i % 2 ? -2 : 2,
			range_m: 4
		});
	return {
		model: 'FES2022b',
		heights: [
			{ time_utc: start, height_m: 0 },
			{ time_utc: end, height_m: 0 }
		],
		extremes,
		coefficients_estimated: extremes
			.filter((e) => e.kind === 'high')
			.map((e) => ({ brest_high_water_utc: e.time_utc, value: 80 })),
		attribution: 'the model'
	};
}

describe('the ports of the map of the tides', () => {
	let answers: (lon: string) => boolean;
	let asked: number;
	let atOnce: number;
	let most: number;
	let getTidePorts: typeof import('./vigie').getTidePorts;

	beforeEach(async () => {
		vi.useFakeTimers({ now: NOW * 1000 });
		vi.resetModules();
		answers = () => true;
		asked = atOnce = most = 0;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string | URL) => {
				const { searchParams } = new URL(String(url));
				asked++;
				most = Math.max(most, ++atOnce);
				await Promise.resolve();
				atOnce--;
				if (!answers(searchParams.get('lon')!)) return Response.json({ detail: 'down' }, { status: 503 });
				return Response.json(tide(searchParams));
			})
		);
		({ getTidePorts } = await import('./vigie'));
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('are read once for everybody for ten minutes, a few at a time, with two weeks of coefficients', async () => {
		const { value } = await getTidePorts();
		expect(value.ports).toHaveLength(10);
		expect(value.ports[0].extremes[0].t).toBeLessThan(NOW);
		const days = new Set(value.coefficients.map((c) => Math.floor((c.t - HOUR) / 86_400)));
		for (let d = 0; d < 14; d++) expect(days, `day ${d}`).toContain(d);
		expect(value.attributions).toEqual(['the model']);
		expect(asked).toBe(23);
		expect(most).toBeLessThanOrEqual(6);
		vi.setSystemTime((NOW + 5 * 60) * 1000);
		await getTidePorts();
		expect(asked).toBe(23);
	});

	it('keep the hours read before when the API misses some, and are asked again a minute later', async () => {
		await getTidePorts();
		answers = (lon) => lon === '5.35'; // Marseille alone
		vi.setSystemTime((NOW + 11 * 60) * 1000);
		// The copy is served while the new one is read behind it.
		await getTidePorts();
		await vi.waitFor(() => expect(asked).toBe(2 * 23));
		await vi.advanceTimersByTimeAsync(0);
		const { value, fetchedAt } = await getTidePorts();
		expect(fetchedAt).toBeGreaterThanOrEqual((NOW + 11 * 60) * 1000);
		expect(value.ports).toHaveLength(10);
		expect(value.coefficients.length).toBeGreaterThan(20);
		answers = () => true;
		vi.setSystemTime((NOW + 12 * 60 + 5) * 1000);
		await getTidePorts();
		await vi.waitFor(() => expect(asked).toBe(3 * 23));
	});

	it('leave out a port never read, and are an error without any', async () => {
		answers = (lon) => lon !== '-4.5'; // Brest
		const { value } = await getTidePorts();
		expect(value.ports).toHaveLength(9);
		expect(value.ports.some((p) => p.id === 'brest')).toBe(false);
		expect(value.coefficients).toEqual([]);
	});

	it('are an error when no port answers', async () => {
		answers = () => false;
		await expect(getTidePorts()).rejects.toThrow();
	});
});
