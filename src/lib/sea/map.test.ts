import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { surfOverviewFromApi, type SurfSpotNow } from '../surf';
import {
	dotRadius,
	layoutSpots,
	LABEL_GAP,
	labelSize,
	pinFeatures,
	pinText,
	seaPins,
	verdictClass
} from './map';
import { rankSpots, seaOverviewFromApi } from './overview';

const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', '..', 'e2e', 'fixtures', name), 'utf-8'));

const overview = seaOverviewFromApi(fixture('activities-overview.json'))!;
const surf = surfOverviewFromApi(fixture('surf-overview.json'))!;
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
		).toBe('-1,3 m');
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
		const pins = seaPins('fr', rows, surf.spots, 'surf', 'kmh');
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
		const pins = seaPins('en', rows, surf.spots, 'kite', 'kn');
		const withWind = pins.filter((p) => p.windFrom != null);
		expect(withWind.length).toBeGreaterThan(0);
		expect(withWind[0].label).toContain('wind from ');
		expect(withWind[0].text).toMatch(/^\d+ kn$/);
		// The swell's arrow is the surf's alone.
		expect(pins.every((p) => p.swellFrom == null)).toBe(true);

		const bare = seaPins('fr', rows, null, 'kite', 'kmh');
		expect(bare.map((p) => p.verdict)).toEqual(rows.map((r) => r.activity.verdict));
		expect(bare.every((p) => p.text == null && p.tide == null && p.windFrom == null)).toBe(true);
	});

	it('adds the wind of the hour to the pins of the surf when it is asked for, and only the API’s', () => {
		const rows = rankSpots(overview.spots, 'surf', null);
		const pins = seaPins('fr', rows, surf.spots, 'surf', 'kmh', true);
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
		expect(seaPins('fr', rows, surf.spots, 'surf', 'kmh').every((p) => p.wind == null)).toBe(true);
		const kite = seaPins('fr', rankSpots(overview.spots, 'kite', null), surf.spots, 'kite', 'kmh', true);
		expect(kite.every((p) => p.wind == null)).toBe(true);
		expect(
			seaPins('fr', rows, null, 'surf', 'kmh', true).every((p) => p.wind == null && p.windFrom == null)
		).toBe(true);
	});

	it('keeps the verdict and drops the figures of the current hour while the map shows another moment', () => {
		const rows = rankSpots(overview.spots, 'surf', null);
		const now = seaPins('fr', rows, surf.spots, 'surf', 'kmh', true);
		const other = seaPins('fr', rows, surf.spots, 'surf', 'kmh', true, false);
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

	it('colours each pin and the dot under it with its verdict', () => {
		expect([
			verdictClass('good'),
			verdictClass('possible'),
			verdictClass('poor'),
			verdictClass(null)
		]).toEqual(['v-good', 'v-possible', 'v-poor', 'v-none']);
		const pins = seaPins('fr', rankSpots(overview.spots, 'boat', null), surf.spots, 'boat', 'kmh');
		const dots = pinFeatures(pins);
		expect(dots.features).toHaveLength(pins.length);
		expect(dots.features[0].properties).toEqual({
			id: pins[0].id,
			name: pins[0].name,
			v: pins[0].verdict ?? 'none'
		});
		expect(dots.features[0].geometry).toEqual({ type: 'Point', coordinates: [pins[0].lon, pins[0].lat] });
	});
});

describe('the spots kept on the map', () => {
	const pin = (id: string, rank: number) => ({
		id,
		rank,
		text: '1,2 m · 9 s',
		name: id,
		windFrom: null,
		tide: null
	});

	it('keeps the best verdict where two labels would touch, and the chosen spot whatever its verdict', () => {
		const pins = [pin('poor', 2), pin('good', 0), pin('far', 1)];
		const at = (p: { id: string }): [number, number] =>
			p.id === 'far' ? [600, 300] : [300, p.id === 'good' ? 300 : 310];
		expect(layoutSpots(pins, at, null).map((k) => k.pin.id)).toEqual(['good', 'far']);
		expect(layoutSpots(pins, at, 'poor').map((k) => k.pin.id)).toEqual(['poor', 'far']);
	});

	it('keeps labels one above the other when they do not touch, and leaves out a spot off screen', () => {
		const pins = [pin('a', 1), pin('b', 1), pin('c', 0)];
		const at = (p: { id: string }): [number, number] | null =>
			p.id === 'c' ? null : [300, p.id === 'a' ? 300 : 300 + labelSize(pins[0])[1] + LABEL_GAP + 1];
		expect(layoutSpots(pins, at, null).map((k) => k.pin.id)).toEqual(['a', 'b']);
	});

	it('puts a label on the right of its dot where the left would leave the screen', () => {
		const kept = layoutSpots(
			[pin('edge', 0), pin('middle', 0)],
			(p) => (p.id === 'edge' ? [20, 100] : [400, 100]),
			null
		);
		expect(kept.map((k) => [k.pin.id, k.side])).toEqual([
			['edge', 'right'],
			['middle', 'left']
		]);
	});

	it('makes room for the arrows of the wind and of the tide', () => {
		const [w] = labelSize({ text: '18 nœuds', name: 'x', windFrom: null, tide: null });
		expect(labelSize({ text: '18 nœuds', name: 'x', windFrom: 270, tide: 'rising' })[0]).toBe(w + 30);
		// The wind after the figures: its words and the gap of the dot that parts them.
		expect(labelSize({ text: '18 nœuds', name: 'x', wind: '6 km/h', windFrom: null, tide: null })[0]).toBe(
			w + Math.round(14 + 6 * 7.2)
		);
	});

	it('draws one dot for a zone: the dots that would touch are left out, the best verdict kept', () => {
		const pins = Array.from({ length: 30 }, (_, i) => pin(`s${i}`, i % 3));
		// Thirty spots along a coast, 3 px apart: all of them on top of each other on screen.
		const at = (p: { id: string }): [number, number] => [300 + Number(p.id.slice(1)) * 3, 400];
		const kept = layoutSpots(pins, at, null, { dotRadius: 7 });
		expect(kept.length).toBeLessThan(8);
		expect(kept[0].pin.rank).toBe(0);
		// None of the dots touches another, and none of the labels drawn touches a dot of another spot.
		for (const [i, a] of kept.entries())
			for (const b of kept.slice(i + 1)) expect(Math.abs(a.x - b.x)).toBeGreaterThan(14 + LABEL_GAP - 0.01);
		// Zoomed in, the same spots are 40 px apart: they all come back.
		const far = (p: { id: string }): [number, number] => [20 + Number(p.id.slice(1)) * 400, 400];
		expect(layoutSpots(pins.slice(0, 3), far, null, { dotRadius: 7 })).toHaveLength(3);
	});

	it('keeps a dot alone where its label would touch something kept', () => {
		const pins = [pin('good', 0), pin('next', 1)];
		// 60 px apart: the dots are clear, the label of the second would cover the first one's dot.
		const at = (p: { id: string }): [number, number] => (p.id === 'good' ? [400, 300] : [460, 300]);
		const kept = layoutSpots(pins, at, null, { dotRadius: 7 });
		expect(kept.map((k) => [k.pin.id, k.label])).toEqual([
			['good', true],
			['next', false]
		]);
	});

	it('keeps the chosen spot whatever is around it, and leaves out what touches a pill of a town', () => {
		const pins = [pin('chosen', 2), pin('good', 0), pin('under', 0), pin('clear', 1)];
		const at = (p: { id: string }): [number, number] =>
			p.id === 'clear' ? [700, 100] : p.id === 'under' ? [300, 330] : [305, 300];
		// A pill of a town where the spot `under` is.
		const kept = layoutSpots(pins, at, 'chosen', { dotRadius: 7, avoid: [[260, 300, 340, 344]] });
		expect(kept.map((k) => k.pin.id)).toEqual(['chosen', 'clear']);
	});

	it('draws the dots at the radius of the layer, at every zoom', () => {
		expect([4, 8, 12, 2, 16].map((z) => dotRadius(z))).toEqual([5, 7, 10, 5, 10]);
		expect(dotRadius(6)).toBe(6);
	});
});
