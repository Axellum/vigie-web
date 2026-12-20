import { describe, expect, it } from 'vitest';
import { pointFromApi } from '../transform';

// An hour of 2026-12-19 at Chamonix (UTC+1), on the hour.
const H0 = 1797688800;
const answer = (over: Record<string, unknown>) =>
	pointFromApi({
		coordinates: { lat: 45.92, lon: 6.87 },
		server_utc: H0,
		utc_offset_s: 3600,
		daily: [],
		...over
	});

describe('the stormy hours of an answer', () => {
	it('take the level of AROME over the hours it covers, and the codes 95 to 99 as likely past them', () => {
		const p = answer({
			storms: {
				hours: [
					{ to_utc: H0 + 3600, lightning_per_100km2: 0.2, level: 'possible' },
					{ to_utc: H0 + 2 * 3600, lightning_per_100km2: 0, level: 'none' },
					{ to_utc: H0 + 3 * 3600, lightning_per_100km2: 6, level: 'strong' }
				]
			},
			// Code 95 at the second hour, which AROME covers without lightning: no storm there. Code 96 at the fifth, past AROME.
			code_hourly: { start_utc: H0, interval_minutes: 60, code: [3, 95, 3, 61, 96, 2] }
		});
		expect(p.stormHours).toEqual([
			{ t: H0, level: 1 },
			{ t: H0 + 2 * 3600, level: 3 },
			{ t: H0 + 4 * 3600, level: 2 }
		]);
	});

	it('read the codes of the hours where the answer has no `code_hourly`', () => {
		const p = answer({
			hourly: [
				{ time_utc: H0, temp_c: 10, weather_code: 99 },
				{ time_utc: H0 + 3600, temp_c: 10, weather_code: 3 }
			]
		});
		expect(p.stormHours).toEqual([{ t: H0, level: 2 }]);
	});

	it('take the codes 95 to 99 alone: not 94, not 100', () => {
		const p = answer({ code_hourly: { start_utc: H0, interval_minutes: 60, code: [94, 95, 99, 100] } });
		expect(p.stormHours).toEqual([
			{ t: H0 + 3600, level: 2 },
			{ t: H0 + 2 * 3600, level: 2 }
		]);
	});

	it('read the code of an hour AROME gives without a number of lightning: it does not cover it', () => {
		const p = answer({
			storms: { hours: [{ to_utc: H0 + 3600, lightning_per_100km2: null, level: 'none' }] },
			code_hourly: { start_utc: H0, interval_minutes: 60, code: [95] }
		});
		expect(p.stormHours).toEqual([{ t: H0, level: 2 }]);
	});

	it('are none without lightning nor a code of storm: never a bolt the sources do not give', () => {
		expect(answer({}).stormHours).toEqual([]);
		expect(
			answer({
				storms: { hours: [{ to_utc: H0 + 3600, lightning_per_100km2: 0, level: 'none' }] },
				code_hourly: { start_utc: H0, interval_minutes: 60, code: [95] }
			}).stormHours
		).toEqual([]);
	});
});
