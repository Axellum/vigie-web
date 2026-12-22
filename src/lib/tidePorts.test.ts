import { describe, expect, it } from 'vitest';
import type { TideExtreme } from './tides';
import {
	atPort,
	coefficientAt,
	dayCoefficient,
	instantOfDay,
	journey,
	journeyTime,
	portNow,
	portsInView,
	TIDE_PORTS,
	tideForce,
	weatherGapFromApi,
	type PortTide
} from './tidePorts';
import { tideSentence, tideWhy } from './tideText';

const T0 = 1_800_000_000;
const H = 3600;
/** High and low waters every 6.2 hours, the first high at `first`. */
function tide(id: string, first: number, range: number): PortTide {
	const extremes = Array.from({ length: 12 }, (_, i) => ({
		t: Math.round(first + i * 6.2 * H),
		kind: i % 2 ? 'low' : 'high',
		h: i % 2 ? -range / 2 : range / 2,
		range
	})) as TideExtreme[];
	return { id, extremes };
}

describe('the ports of the map of the tides', () => {
	it('stands on the grid the site asks the tide on: the label and the curve are of the same point', () => {
		for (const p of TIDE_PORTS)
			for (const v of [p.lat, p.lon]) expect(Math.abs(v * 20 - Math.round(v * 20)), p.id).toBeLessThan(1e-9);
		expect(new Set(TIDE_PORTS.map((p) => p.rank)).size).toBe(TIDE_PORTS.length);
	});

	it('says how full the tide is between two waters, and nothing outside them', () => {
		const { extremes } = tide('brest', T0, 6);
		const low = portNow(extremes, T0 + 6.2 * H - 60)!;
		expect(low).toMatchObject({ rising: false, slack: 'low', range: 6 });
		const half = portNow(extremes, T0 + 3.1 * H)!;
		expect(half.full).toBeCloseTo(0.5, 6);
		expect(half.slack).toBeNull();
		expect(half.nextHigh?.t).toBe(extremes[2].t);
		expect(portNow(extremes, T0 - 1)).toBeNull();
		expect(portNow(extremes, extremes[11].t)).toBeNull();
		// A water missing from the list: nothing is made up between two high ones.
		expect(portNow([extremes[0], extremes[2]], T0 + H)).toBeNull();
	});

	it('follows one high water from port to port', () => {
		const ports = [tide('brest', T0, 6), tide('le-havre', T0 + 5 * H, 7), tide('dunkerque', T0 + 7 * H, 5)];
		const stops = journey(ports, T0 + H);
		expect(stops.map((s) => [s.id, (s.t - T0) / H])).toEqual([
			['brest', 0],
			['le-havre', 5],
			['dunkerque', 7]
		]);
		expect(journeyTime(stops)).toMatchObject({ s: 7 * H });
		// Without its last port, the time of the whole way is not said.
		expect(journeyTime(journey(ports.slice(0, 2), T0))).toBeNull();
		expect(journey([], T0)).toEqual([]);
	});

	it('gives the coefficient of a day and of an instant, none when the list has none', () => {
		const list = [
			{ t: T0, value: 80 },
			{ t: T0 + 12.4 * H, value: 84 },
			{ t: T0 + 24.8 * H, value: 88 }
		];
		expect(dayCoefficient(list, T0 - H, T0 + 23 * H)).toBe(84);
		expect(dayCoefficient(list, T0 + 40 * H, T0 + 64 * H)).toBeNull();
		expect(coefficientAt(list, T0 + 11 * H)).toBe(84);
		expect(coefficientAt(list, T0 + 80 * H)).toBeNull();
		expect([120, 95, 94, 70, 69, 50, 49].map(tideForce)).toEqual([
			'great',
			'great',
			'strong',
			'strong',
			'modest',
			'modest',
			'small'
		]);
	});

	it('reads what a gauge measures above the computed tide, only when the API applied it', () => {
		const correction = {
			applied: true,
			station: { name: 'Saint-Malo' },
			anomaly_m: 0.254,
			measured_utc: T0,
			attribution: 'REFMAR'
		};
		expect(weatherGapFromApi({ correction })).toEqual({
			station: 'Saint-Malo',
			cm: 25,
			measured: T0,
			attribution: 'REFMAR'
		});
		expect(weatherGapFromApi({ correction: { ...correction, applied: false } })).toBeNull();
		expect(weatherGapFromApi({ correction: { ...correction, anomaly_m: null } })).toBeNull();
		expect(weatherGapFromApi({})).toBeNull();
	});

	it('is asked for only where a port is in view', () => {
		expect(portsInView([-10, 42, 10, 52])).toHaveLength(TIDE_PORTS.length);
		expect(portsInView([-80, 30, -60, 45])).toEqual([]);
		expect(portsInView(null)).toEqual([]);
	});
});

describe('the sentence of the map of the tides', () => {
	const ports = [
		tide('brest', T0, 6),
		tide('le-havre', T0 + 5.9 * H, 7),
		tide('dunkerque', T0 + 6 * H, 5),
		tide('marseille', T0, 0.2)
	];
	// Le Havre and Dunkirk have a low water before their first high one.
	for (const p of ports.slice(1, 3))
		p.extremes.unshift({ t: p.extremes[0].t - 6.2 * H, kind: 'low', h: -3, range: 6 } as TideExtreme);

	it('says where the sea is high and low, in the order of the ports that matter', () => {
		expect(tideSentence('fr', 'now', T0 + 60, ports)).toBe(
			'La mer est *haute* à Brest, et au même moment *basse* à Dunkerque et au Havre.'
		);
		expect(tideSentence('en', 'now', T0 + 60, [ports[0]])).toBe('The sea is *high* at Brest.');
		expect(tideSentence('fr', 'now', T0 + 3.1 * H, [ports[0]])).toBe('La mer *descend* à Brest.');
		// Marseille has hardly any tide: it is neither high nor low.
		expect(tideSentence('fr', 'now', T0 + 60, [ports[3]])).toContain('dans le bleu');
	});

	it('says how long the wave travels and how far the water rises', () => {
		expect(tideSentence('fr', 'when', T0, ports)).toContain(
			'6\u00a0h\u00a000 pour aller de Brest à Dunkerque'
		);
		expect(tideSentence('fr', 'range', T0 + 60, ports)).toBe(
			'L’eau monte de *6,5\u00a0m* au Havre, et de *0,2\u00a0m* à Marseille, sous la même Lune.'
		);
		expect(tideSentence('en', 'when', T0, [])).toContain('each line shows');
		expect(tideSentence('en', 'range', T0, [])).toContain('more than ten metres');
		expect(atPort('fr', 'Le Havre')).toBe('au Havre');
		expect(atPort('en', 'Le Havre')).toBe('at Le Havre');
	});

	it('explains the strength by the Moon and the Sun, with the delay of the coasts of France only', () => {
		const full = Date.parse('2026-12-24T01:30:00Z') / 1000;
		expect(tideWhy('fr', full, true)).toContain('dans le même axe');
		const after = full + 2.6 * 86_400;
		expect(tideWhy('fr', after, true)).toContain('il y a deux jours');
		expect(tideWhy('fr', after, false)).not.toContain('il y a deux jours');
	});
});

describe('the instant a day of the two weeks takes the map to', () => {
	const H = 3600;
	const midnight = Date.UTC(2026, 11, 25, 23) / 1000; // 26 December in Paris
	// Past + 48 h the ruler of time stops every six hours of UTC.
	const ruler = Array.from({ length: 40 }, (_, i) => ({ t: Date.UTC(2026, 11, 23) / 1000 + i * 6 * H }));

	it('stays in that day, at any hour of the reader', () => {
		for (let quarter = 0; quarter < 96; quarter++) {
			const at = instantOfDay(ruler, midnight, midnight + 24 * H, midnight + quarter * 900)!;
			expect(at).toBeGreaterThanOrEqual(midnight);
			expect(at).toBeLessThan(midnight + 24 * H);
			expect(Math.abs(at - (midnight + quarter * 900))).toBeLessThanOrEqual(5 * H);
		}
	});

	it('is none for a day the ruler, or the map, does not reach', () => {
		expect(instantOfDay(ruler, midnight, midnight + H / 2, midnight)).toBeNull();
		expect(instantOfDay([], midnight, midnight + 24 * H, midnight)).toBeNull();
	});
});
