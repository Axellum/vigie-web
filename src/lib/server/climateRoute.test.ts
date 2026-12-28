import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { climateAltitude, climateDay, type ClimateResponse } from '../climate';
import { pointFromApi } from '../transform';

// The altitude of the forecast, from the answer of `/v1/point` to the request of the normals. Without it the page of Saint-Denis
// (La Réunion) set 30 °C by the sea against a station at 1,069 m: « Record de chaleur du mois battu ».
const recorded = JSON.parse(readFileSync('e2e/fixtures/climate-corte.json', 'utf-8'));
const point = JSON.parse(readFileSync('e2e/fixtures/point.json', 'utf-8'));
const said = (forecast_elevation_m?: number | null) =>
	climateAltitude(pointFromApi({ ...point, forecast_elevation_m }));

let asked: URL[];
let near: boolean | null;
let get: (query: string) => Promise<Response>;

describe('/data/climate.json', () => {
	beforeAll(async () => {
		vi.useFakeTimers({ now: 1_798_300_000_000, toFake: ['Date'] });
		const { GET } = await import('../../routes/data/climate.json/+server');
		get = async (query) =>
			GET({ url: new URL(`http://site.test/data/climate.json${query}`) } as Parameters<typeof GET>[0]);
	});
	afterAll(() => {
		vi.useRealTimers();
	});
	beforeEach(() => {
		asked = [];
		near = null;
		vi.stubGlobal(
			'fetch',
			vi.fn(async (url: string) => {
				asked.push(new URL(url));
				return new Response(
					JSON.stringify({ ...recorded, station: { ...recorded.station, altitude_near: near } })
				);
			})
		);
	});
	afterEach(() => {
		vi.unstubAllGlobals();
	});
	const day = (value: ClimateResponse) => climateDay(value as Parameters<typeof climateDay>[0], 45, 20);

	it('asks the station near the altitude the forecast says, each altitude having its own answer', async () => {
		near = true;
		const low = await (await get(`?lat=42.3&lon=9.15&month=12${said(63)}`)).json();
		expect(asked[0].searchParams.get('elevation')).toBe('50');
		expect(day(low)?.record).toBe('heat');
		near = false;
		const high = await (await get(`?lat=42.3&lon=9.15&month=12${said(1069)}`)).json();
		expect(asked[1].searchParams.get('elevation')).toBe('1050');
		expect(day(high)).toBeNull();
		await get(`?lat=42.3&lon=9.15&month=12${said(63)}`);
		expect(asked).toHaveLength(2);
	});

	it('compares nothing when the API does not know the altitude, and as before with an API that does not say it', async () => {
		const unknown = await (await get(`?lat=42.3&lon=9.15&month=11${said(null)}`)).json();
		expect(asked[0].searchParams.has('elevation')).toBe(false);
		expect(unknown.normals).not.toBeNull();
		expect(day(unknown)).toBeNull();
		expect(said(undefined)).toBe('');
		const before = await (await get('?lat=42.3&lon=9.15&month=11')).json();
		expect(day(before)?.record).toBe('heat');
	});

	it.each(['', 'high', '9001', '12.5'])('refuses the altitude « %s »', async (value) => {
		await expect(get(`?lat=42.3&lon=9.15&month=12&elevation=${value}`)).rejects.toMatchObject({
			status: 400
		});
	});
});
