import { describe, expect, it } from 'vitest';
import { render } from 'svelte/server';
import FogLine from './components/FogLine.svelte';
import { fogNow, measuredFogFromApi } from './measuredFog';
import type { Place } from './near';
import { pointFromApi } from './transform';

const NOW = Math.floor(Date.now() / 1000);
// A station 8 km north of the place, whose clock is 4 hours ahead (neither UTC nor the clock of who runs the tests).
const PLACE = { lat: 1, lon: 2 };
const OFFSET_S = 14_400;
const fog = {
	status: 'fog',
	station_lat: 1.072,
	station_lon: 2,
	distance_km: 5.1, // from the node of the grid that was asked: never written
	visibility_m: 300,
	measured_utc: NOW - 600,
	max_age_minutes: 30
};
const point = (measured_fog?: unknown) =>
	pointFromApi({ coordinates: { lat: 1, lon: 2 }, daily: [], utc_offset_s: OFFSET_S, measured_fog });
const line = (measured: unknown, lang: 'fr' | 'en' = 'fr', place: Place | null = PLACE) =>
	render(FogLine, { props: { lang, weather: point(measured), place } })
		.body.replace(/<[^>]*>/g, '')
		.replace(/\s/g, ' ')
		.trim();

describe('the fog a near station measures', () => {
	it('keeps a measured fog only, and says nothing for any other answer', () => {
		expect(measuredFogFromApi(fog)).toEqual({
			station: { lat: 1.072, lon: 2 },
			measuredUtc: NOW - 600,
			maxAgeMinutes: 30
		});
		for (const status of ['no_fog', 'precipitation', 'no_measure', 'unavailable', 'mystery', null])
			expect(measuredFogFromApi({ ...fog, status })).toBeNull();
		for (const field of ['station_lat', 'station_lon', 'measured_utc', 'max_age_minutes'])
			expect(measuredFogFromApi({ ...fog, [field]: null })).toBeNull();
		for (const raw of [undefined, null, 'fog', []]) expect(point(raw).measuredFog).toBeNull();
	});

	it('drops a measure older than the API allows, or dated far ahead of the clock', () => {
		const at = fog.measured_utc;
		expect(fogNow(point(fog), at + 1800)).not.toBeNull();
		expect(fogNow(point(fog), at + 1801)).toBeNull();
		expect(fogNow(point(fog), at - 300)).not.toBeNull();
		expect(fogNow(point(fog), at - 301)).toBeNull();
		expect(fogNow(null, at)).toBeNull();
	});

	it('writes one line with the distance from the place itself and the hour there', () => {
		const hour = new Date((fog.measured_utc + OFFSET_S) * 1000).toISOString().slice(11, 16);
		const [h, m] = hour.split(':');
		expect(line(fog)).toBe(`Brouillard mesuré à 8 km, à ${Number(h)} h${m === '00' ? '' : ` ${m}`}`);
		expect(line(fog, 'en')).toBe(`Fog measured 8 km away, at ${hour}`);
		expect(line(fog, 'fr', { lat: 1.07, lon: 2 })).toMatch(/^Brouillard mesuré à moins de 1 km, à /);
		expect(line({ ...fog, status: 'no_fog' })).toBe('');
		expect(line(fog, 'fr', null)).toBe('');
	});
});
