import { describe, expect, it } from 'vitest';
import { render } from 'svelte/server';
import FogLine from './components/FogLine.svelte';
import { fogNow, measuredFogFromApi } from './measuredFog';
import { pointFromApi } from './transform';

const NOW = Math.floor(Date.now() / 1000);
const fog = {
	status: 'fog',
	distance_km: 8.2,
	visibility_m: 300,
	measured_utc: NOW - 600,
	max_age_minutes: 30
};
const point = (measured_fog?: unknown) =>
	pointFromApi({ coordinates: { lat: 1, lon: 2 }, daily: [], utc_offset_s: 3600, measured_fog });
const line = (measured: unknown, lang: 'fr' | 'en' = 'fr') =>
	render(FogLine, { props: { lang, weather: point(measured) } })
		.body.replace(/<[^>]*>/g, '')
		.replace(/\s/g, ' ')
		.trim();

describe('the fog a near station measures', () => {
	it('keeps a measured fog only, and says nothing for any other answer', () => {
		expect(measuredFogFromApi(fog)).toEqual({ distanceKm: 8.2, measuredUtc: NOW - 600, maxAgeMinutes: 30 });
		for (const status of ['no_fog', 'precipitation', 'no_measure', 'unavailable', 'mystery', null])
			expect(measuredFogFromApi({ ...fog, status })).toBeNull();
		for (const field of ['distance_km', 'measured_utc', 'max_age_minutes'])
			expect(measuredFogFromApi({ ...fog, [field]: null })).toBeNull();
		for (const raw of [undefined, null, 'fog', []]) expect(point(raw).measuredFog).toBeNull();
	});

	it('drops a measure older than the API allows', () => {
		const at = fog.measured_utc;
		expect(fogNow(point(fog), at + 1800)).not.toBeNull();
		expect(fogNow(point(fog), at + 1801)).toBeNull();
		expect(fogNow(null, at)).toBeNull();
	});

	it('writes one line with the distance and the hour of the place', () => {
		const hour = new Date((fog.measured_utc + 3600) * 1000).toISOString().slice(11, 16);
		const [h, m] = hour.split(':');
		expect(line(fog)).toBe(`Brouillard mesuré à 8 km, à ${Number(h)} h${m === '00' ? '' : ` ${m}`}`);
		expect(line(fog, 'en')).toBe(`Fog measured 8 km away, at ${hour}`);
		expect(line({ ...fog, distance_km: 0.3 })).toMatch(/^Brouillard mesuré à moins de 1 km, à /);
		expect(line({ ...fog, status: 'no_fog' })).toBe('');
	});
});
