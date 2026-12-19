import { describe, expect, it } from 'vitest';
import { cellKey, FAVORITES_NOW_TTL_MS, fromPoint, parseStore, pointUrl } from './favoritesNow';

describe('the temperature of a followed place', () => {
	it('asks for the cell of the weather grid, not the place itself', () => {
		expect(pointUrl({ lat: 45.924, lon: 6.869 })).toBe('/data/point.json?lat=45.9&lon=6.85');
		expect(cellKey({ lat: 45.924, lon: 6.869 })).toBe(cellKey({ lat: 45.91, lon: 6.86 }));
	});

	it('takes the temperature of the answer, and makes none up', () => {
		expect(fromPoint({ current: { tempC: 4.4 } }, 1).tempC).toBe(4.4);
		expect(fromPoint({ current: null }, 1).tempC).toBeNull();
		expect(fromPoint({ current: { tempC: 'x' } }, 1).tempC).toBeNull();
		expect(fromPoint(null, 1).tempC).toBeNull();
	});

	it('keeps a reading ten minutes in the tab, and drops what it cannot read', () => {
		const now = 1_000_000_000;
		const raw = JSON.stringify({
			fresh: { tempC: 3, at: now - 1000 },
			old: { tempC: 3, at: now - FAVORITES_NOW_TTL_MS - 1 },
			future: { tempC: 3, at: now + 60_000 },
			bad: 'x'
		});
		expect(Object.keys(parseStore(raw, now))).toEqual(['fresh']);
		expect(parseStore('not json', now)).toEqual({});
		expect(parseStore('[1]', now)).toEqual({});
		expect(parseStore(null, now)).toEqual({});
	});
});
