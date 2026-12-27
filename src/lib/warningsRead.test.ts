import { describe, expect, it } from 'vitest';
import { warningsFromApi } from './transform';
import type { Coverage } from './types';
import { oldCopy, unread, warningsRead, WARNINGS_SOURCE_MAX_AGE_S } from './warningsRead';

const source = (name: string, status: string, fetchedAgeS: number | null = null): Coverage => ({
	source: name,
	sourceId: null,
	country: 'FR',
	status,
	warningsInFeed: 0,
	warningsNotMatchable: 0,
	fetchedAgeS,
	note: null
});

describe('whether the warnings of a country were read', () => {
	it('is read with one general source that answered, whatever the others did', () => {
		expect(warningsRead([source('meteofrance', 'ok', 30)])).toBe(true);
		expect(warningsRead([source('meteofrance', 'unavailable'), source('meteoalarm', 'ok', 30)])).toBe(true);
		expect(warningsRead([source('meteofrance', 'ok', 30), source('vigicrues', 'unavailable')])).toBe(true);
	});

	it('is not read on the rivers or the tsunamis alone', () => {
		expect(
			warningsRead([
				source('meteofrance', 'unavailable'),
				source('vigicrues', 'ok', 30),
				source('tsunami', 'ok', 30)
			])
		).toBe(false);
		// A country with no other source: they are its warnings.
		expect(warningsRead([source('tsunami', 'ok', 30)])).toBe(true);
		expect(warningsRead([source('tsunami', 'unavailable')])).toBe(false);
	});

	it('tells an old copy of the weather service of Norway, though its floods and avalanches were just read', () => {
		const norway = (sourceId: string, status: string, ageS: number) => ({
			...source('swic', status, ageS),
			sourceId
		});
		expect(oldCopy([norway('no-met-en', 'stale', 10 * 3600), norway('no-nve-xx', 'ok', 30)])).toBe(true);
		expect(oldCopy([norway('no-met-en', 'stale', 3600), norway('no-nve-xx', 'ok', 30)])).toBe(false);
	});

	it('wants the weather service of Norway, not only the one of its floods and avalanches', () => {
		const norway = (sourceId: string, status: string) => ({ ...source('swic', status, 30), sourceId });
		expect(warningsRead([norway('no-met-en', 'unavailable'), norway('no-nve-xx', 'ok')])).toBe(false);
		expect(warningsRead([norway('no-met-en', 'ok'), norway('no-nve-xx', 'unavailable')])).toBe(true);
	});

	it('takes the old copy of a source only while it is recent, and never one of unknown age', () => {
		expect(warningsRead([source('meteofrance', 'stale', WARNINGS_SOURCE_MAX_AGE_S)])).toBe(true);
		expect(warningsRead([source('meteofrance', 'stale', WARNINGS_SOURCE_MAX_AGE_S + 1)])).toBe(false);
		expect(warningsRead([source('meteofrance', 'stale')])).toBe(false);
	});

	it('says nothing of an answer without coverage, nor of a country not read yet', () => {
		expect(warningsRead([])).toBe(true);
		expect(warningsRead(undefined)).toBe(true);
		expect(unread(undefined)).toBe(false);
		expect(unread({})).toBe(false);
	});

	it('reads the age of the copy in the answer of the API', () => {
		const answer = (age: number) => ({
			type: 'FeatureCollection',
			features: [],
			metadata: { coverage: [{ source: 'meteofrance', country: 'FR', status: 'stale', fetched_age_s: age }] }
		});
		expect(unread(warningsFromApi('FR', answer(600)))).toBe(false);
		expect(unread(warningsFromApi('FR', answer(50 * 3600)))).toBe(true);
	});
});
