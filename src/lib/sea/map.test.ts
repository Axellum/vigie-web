import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { surfOverviewFromApi, type SurfSpotNow } from '../surf';
import { pinText, seaPins, verdictClass } from './map';
import SeaSpotCard from './SeaSpotCard.svelte';
import { seaText } from './text';
import { rankSpots, seaOverviewFromApi } from './overview';

const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', name), 'utf-8'));

const overview = seaOverviewFromApi(fixture('activities-overview.json'))!;
const surf = surfOverviewFromApi(fixture('surf-overview.json'))!;
const NOW = surf.generated;
const hour = (now: Partial<NonNullable<SurfSpotNow['now']>>): SurfSpotNow['now'] => ({
	t: 0,
	daylight: true,
	swell: { height: null, period: null, from: null },
	wind: { speed: null, gust: null, from: null, relative: null },
	tide: null,
	rating: null,
	...now
});

describe('the figures of a pin', () => {
	it('gives the swell for the surf, the wind for the kite and the boat, the tide for shore fishing', () => {
		const now = hour({
			swell: { height: 1.24, period: 9.4, from: 290 },
			wind: { speed: 33.3, gust: 40, from: 270, relative: 'onshore' },
			tide: { height: -1.3, trend: 'rising', stage: 'low' }
		});
		expect(pinText('fr', 'surf', now, 'kmh')).toBe('1,2 m · 9 s');
		expect(pinText('en', 'surf', now, 'kmh')).toBe('1.2 m · 9 s');
		expect(pinText('fr', 'kite', now, 'kmh')).toBe('33 km/h');
		// 33.3 km/h is 18 knots: the conversion is the exact one of `units.ts`.
		expect(pinText('fr', 'boat', now, 'kn')).toBe('18 nœuds');
		expect(pinText('fr', 'shore_fishing', now, 'kmh')).toBe('tiers bas');
		expect(
			pinText('fr', 'shore_fishing', hour({ tide: { height: -1.3, trend: 'rising', stage: null } }), 'kmh')
		).toBe('−1,3 m');
	});

	it('leaves out what the API did not give, and never makes it up', () => {
		expect(pinText('fr', 'surf', null, 'kmh')).toBeNull();
		expect(pinText('fr', 'surf', hour({}), 'kmh')).toBeNull();
		expect(pinText('fr', 'surf', hour({ swell: { height: 0.8, period: null, from: null } }), 'kmh')).toBe(
			'0,8 m'
		);
		expect(pinText('fr', 'kite', hour({}), 'kmh')).toBeNull();
		expect(pinText('fr', 'shore_fishing', hour({}), 'kmh')).toBeNull();
	});
});

describe('the pins of the sea map', () => {
	it('has one pin per spot that can be judged, in the order of the list, with the verdict and the figures of the API', () => {
		const rows = rankSpots(overview.spots, 'surf', null);
		const pins = seaPins('fr', rows, surf.spots, 'surf', 'kmh', NOW);
		expect(pins.map((p) => p.id)).toEqual(rows.map((r) => r.spot.id));
		for (const [i, pin] of pins.entries()) {
			expect(pin.verdict).toBe(rows[i].activity.verdict);
			expect(pin.rank).toBe(
				pin.verdict === 'good' ? 0 : pin.verdict === 'possible' ? 1 : pin.verdict === 'poor' ? 2 : 3
			);
			const now = surf.spots.find((s) => s.id === pin.id)?.now ?? null;
			expect(pin.text).toBe(pinText('fr', 'surf', now, 'kmh'));
			expect(pin.tide).toBe(now?.tide?.trend ?? null);
			// The surf pins say no wind direction: their figures are the swell's, with where it comes from.
			expect(pin.windFrom).toBeNull();
			expect(pin.swellFrom).toBe(pin.text != null ? (now?.swell.from ?? null) : null);
			expect(pin.label.startsWith(`${pin.name} : `)).toBe(true);
		}
		// The recording has the tide of every spot: each pin says which way it goes, in words for a screen reader.
		expect(pins.every((p) => p.tide)).toBe(true);
		expect(
			pins.some((p) => p.label.includes('marée montante') || p.label.includes('marée descendante'))
		).toBe(true);
		expect(pins.some((p) => p.swellFrom != null && p.label.includes(', houle de '))).toBe(true);
	});

	it('draws the wind direction on the pins of the kite, and keeps the verdict when the surf overview is missing', () => {
		const rows = rankSpots(overview.spots, 'kite', null);
		const pins = seaPins('en', rows, surf.spots, 'kite', 'kn', NOW);
		const withWind = pins.filter((p) => p.windFrom != null);
		expect(withWind.length).toBeGreaterThan(0);
		expect(withWind[0].label).toContain('wind from ');
		expect(withWind[0].text).toMatch(/^\d+ kn$/);
		// The swell's arrow is the surf's alone.
		expect(pins.every((p) => p.swellFrom == null)).toBe(true);

		const bare = seaPins('fr', rows, null, 'kite', 'kmh', NOW);
		expect(bare.map((p) => p.verdict)).toEqual(rows.map((r) => r.activity.verdict));
		expect(bare.every((p) => p.text == null && p.tide == null && p.windFrom == null)).toBe(true);
	});

	it('adds the wind of the hour to the pins of the surf when it is asked for, and only the API’s', () => {
		const rows = rankSpots(overview.spots, 'surf', null);
		const pins = seaPins('fr', rows, surf.spots, 'surf', 'kmh', NOW, true);
		for (const pin of pins) {
			const now = surf.spots.find((s) => s.id === pin.id)?.now ?? null;
			// The figures stay the swell's; the wind follows them, in the unit chosen, with where it comes from.
			expect(pin.text).toBe(pinText('fr', 'surf', now, 'kmh'));
			expect(pin.wind).toBe(now?.wind.speed != null ? pinText('fr', 'kite', now, 'kmh') : null);
			expect(pin.windFrom).toBe(now ? now.wind.from : null);
			if (pin.wind) expect(pin.label).toContain(`, ${pin.wind}, vent de `);
		}
		expect(pins.some((p) => p.wind != null)).toBe(true);
		// Without the choice, the same pins as before; on the kite the wind is already the figure: not said twice.
		expect(seaPins('fr', rows, surf.spots, 'surf', 'kmh', NOW).every((p) => p.wind == null)).toBe(true);
		const kite = seaPins('fr', rankSpots(overview.spots, 'kite', null), surf.spots, 'kite', 'kmh', NOW, true);
		expect(kite.every((p) => p.wind == null)).toBe(true);
		expect(
			seaPins('fr', rows, null, 'surf', 'kmh', NOW, true).every((p) => p.wind == null && p.windFrom == null)
		).toBe(true);
	});

	it('keeps the verdict and drops the figures of the current hour while the map shows another moment', () => {
		const rows = rankSpots(overview.spots, 'surf', null);
		const now = seaPins('fr', rows, surf.spots, 'surf', 'kmh', NOW, true);
		const other = seaPins('fr', rows, surf.spots, 'surf', 'kmh', NOW, true, false);
		expect(now.some((p) => p.text != null)).toBe(true);
		expect(other.map((p) => p.verdict)).toEqual(now.map((p) => p.verdict));
		for (const pin of other) {
			expect([pin.text, pin.wind, pin.windFrom, pin.swellFrom, pin.tide]).toEqual([
				null,
				null,
				null,
				null,
				null
			]);
			expect(pin.label).not.toContain(',');
		}
	});

	it('colours each verdict', () => {
		expect([
			verdictClass('good'),
			verdictClass('possible'),
			verdictClass('poor'),
			verdictClass(null)
		]).toEqual(['v-good', 'v-possible', 'v-poor', 'v-none']);
	});
});

describe('the way of the tide on a pin', () => {
	const START = 1798527600; // 2026-12-29, 8:00 in Paris
	const HIGH = START + 19 * 60; // high water at 8:19
	const at = (now: number, turns: number | null = HIGH) => {
		const rows = rankSpots(overview.spots, 'surf', null).slice(0, 1);
		// As the API writes it.
		const raw = fixture('surf-overview.json');
		const tide = { height_m: 1.6, trend: 'rising', stage: 'high', turns_utc: turns };
		const spots = raw.spots.map((s: { id: string }) =>
			s.id === rows[0].spot.id ? { ...s, now: { time_utc: START, tide } } : s
		);
		return seaPins('fr', rows, surfOverviewFromApi({ ...raw, spots })!.spots, 'surf', 'kmh', now)[0];
	};

	it('turns at the high water of the hour, not at the next hour', () => {
		expect(at(HIGH - 60).tide).toBe('rising');
		expect(at(HIGH).tide).toBe('falling');
		expect(at(START + 62 * 60).tide).toBe('falling');
		expect(at(START + 62 * 60).label).toContain(seaText('fr', 'pin.tide.falling'));
	});

	it('keeps the way of the hour with an API that does not say the turn, and says nothing hours after it', () => {
		expect(at(START + 62 * 60, null).tide).toBe('rising');
		expect(at(HIGH + 4 * 3600).tide).toBeNull();
	});
});

describe('the tide on the card of a spot', () => {
	it('is that of now, not of the start of the hour', () => {
		const [row] = rankSpots(overview.spots, 'surf', null);
		const tide = { height: 1.6, trend: 'rising' as const, stage: null, turns: 10_000 };
		const words = (at: number) =>
			render(SeaSpotCard, {
				props: { lang: 'fr', row, now: hour({ tide }), activity: 'surf', unit: 'kmh', from: NOW, at }
			}).body;
		const [up, down] = [seaText('fr', 'pin.tide.rising'), seaText('fr', 'pin.tide.falling')];
		expect(words(9_999)).toContain(up);
		expect(words(9_999)).not.toContain(down);
		expect(words(10_000)).toContain(down);
		expect(words(10_000)).not.toContain(up);
	});
});
