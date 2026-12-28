import { describe, expect, it } from 'vitest';
import { stripsConfig, stripsUrl, touchedHref } from './homeStrips';
import { HOME_STYLE_NAMES, HOME_STYLES, parseHomeStyle } from './homeStyle.svelte';

const HASH = '#43.665,-1.443,30';
const at = (iso: string) => String(Date.parse(iso) / 1000);

describe('the strips of the card on the home page', () => {
	it('read the weather of the cell, or of the finer node of a kept place, never the position', () => {
		expect(stripsUrl({ lat: 43.666, lon: -1.443 }, false)).toBe('/data/card.json?lat=43.65&lon=-1.45');
		expect(stripsUrl({ lat: 43.666, lon: -1.443 }, true)).toBe('/data/card.json?lat=43.67&lon=-1.44&fine=1');
	});

	it('draw the hours and the days in the same style, and nothing else of the card', () => {
		for (const style of HOME_STYLES)
			expect(stripsConfig(style, 'Capbreton', '/data/card.json?lat=43.65&lon=-1.45')).toMatchObject({
				entry_id: '/data/card.json?lat=43.65&lon=-1.45',
				pages: ['home'],
				home_blocks: ['hours', 'days'],
				hours_style: style,
				days_style: style
			});
	});

	it('open the page of what is touched: a day, an hour at the time of the place, a title', () => {
		const today = '2026-12-27';
		expect(touchedHref(HASH, '2026-12-30', today, 3600)).toBe(`/home/day?d=2026-12-30${HASH}`);
		expect(touchedHref(HASH, at('2026-12-27T14:00:00Z'), today, 3600)).toBe(
			`/home/day?d=2026-12-27&h=15${HASH}`
		);
		// Past midnight at the place, still the day before in UTC: the hour has its own day.
		expect(touchedHref(HASH, at('2026-12-27T23:00:00Z'), today, 3600)).toBe(
			`/home/day?d=2026-12-28&h=0${HASH}`
		);
		expect(touchedHref(HASH, at('2026-12-29T05:00:00Z'), today, -14_400)).toBe(
			`/home/day?d=2026-12-29&h=1${HASH}`
		);
		expect(touchedHref(HASH, null, today, 3600)).toBe(`/home/day?d=2026-12-27${HASH}`);
	});
});

describe('the style kept in the browser', () => {
	it('is one of the three of the app, or none', () => {
		expect(HOME_STYLES.map(parseHomeStyle)).toEqual(['sky', 'classic', 'clouds']);
		expect([null, '', 'Sky', 'other'].map(parseHomeStyle)).toEqual([null, null, null, null]);
		expect(HOME_STYLE_NAMES.map((n) => n.style)).toEqual([null, 'sky', 'classic', 'clouds']);
	});
});
