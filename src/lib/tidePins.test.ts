import { describe, expect, it } from 'vitest';
import { pinLabel, pinText, placePins } from './tidePins';
import { TIDE_PORTS, type PortNow } from './tidePorts';
import { tideClock, tideHour, tideLasting } from './tideText';

const T = 1_800_000_000;
const now = (over: Partial<PortNow> = {}): PortNow => ({
	next: { t: T, kind: 'high', h: 3 } as PortNow['next'],
	rising: true,
	full: 0.4,
	range: 6.25,
	nextHigh: { t: T, kind: 'high', h: 3 } as PortNow['next'],
	slack: null,
	...over
});

describe('the label of a port', () => {
	it('says what the view asks', () => {
		const time = tideClock('fr', T);
		expect(pinText('fr', 'now', now())).toBe(`↑ haute à ${time}`);
		expect(pinText('fr', 'now', now({ rising: false }))).toBe(`↓ basse à ${time}`);
		expect(pinText('fr', 'now', now({ slack: 'high' }))).toBe('haute, étale');
		expect(pinText('fr', 'when', now())).toBe(`haute à ${time}`);
		expect(pinText('fr', 'range', now())).toMatch(/^6,[23]\sm$/);
	});

	it('gives no hour where there is hardly any tide, and nothing at all outside the list', () => {
		expect(pinText('en', 'now', now({ range: 0.2 }))).toBe('hardly any tide');
		expect(pinText('en', 'when', now({ range: 0.2 }))).toBe('hardly any tide');
		expect(pinText('en', 'when', now({ nextHigh: null }))).toBeNull();
		expect(pinText('en', 'now', null)).toBeNull();
	});

	it('is read in full words', () => {
		expect(pinLabel('fr', 'Brest', 'now', now())).toBe(
			`Brest : marée montante, haute à ${tideClock('fr', T)}. Voir sa courbe`
		);
		expect(pinLabel('en', 'Brest', 'now', null)).toBe('Brest. Open its curve');
	});

	it('writes the times as people say them', () => {
		expect(tideLasting('fr', 8 * 3600 + 6 * 60)).toBe('8\u00a0h\u00a006');
		expect(tideLasting('en', 8 * 3600 + 6 * 60)).toBe('8\u00a0h\u00a006\u00a0min');
		expect(tideHour('en', T)).toMatch(/^\d{2}:\d{2}$/);
	});
});

describe('the places of the labels', () => {
	const port = (id: string) => TIDE_PORTS.find((p) => p.id === id)!;
	it('keeps the first ports, on the side they have room for, and the others as a point', () => {
		const places = placePins(
			[
				{ port: port('le-havre'), x: 100, y: 100, w: 120 },
				{ port: port('brest'), x: 250, y: 100, w: 120 },
				{ port: port('biarritz'), x: 385, y: 300, w: 120 }
			],
			400,
			400
		);
		expect(places.map((p) => [p.port.id, p.side])).toEqual([
			['brest', 'l'],
			// No room on its right, the edge of the map.
			['biarritz', 'l'],
			// Its two sides are under the label of Brest.
			['le-havre', null]
		]);
	});

	it('covers the point of no other port', () => {
		const places = placePins(
			[
				{ port: port('brest'), x: 200, y: 104, w: 120 },
				{ port: port('le-havre'), x: 190, y: 100, w: 120 }
			],
			400,
			400
		);
		expect(places.map((p) => p.side)).toEqual([null, null]);
	});

	it('leaves out a port that is not in view', () => {
		expect(placePins([{ port: port('brest'), x: -5, y: 100, w: 120 }], 400, 400)).toEqual([]);
	});
});
