import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { rainFieldFromApi } from './rainField';
import { RainFieldLayer } from './rainFieldLayer.svelte';

// The recorded answer of the API (e2e/fixtures/rain-field.json): leads of +1, +2, +3, +6, +12 and +24 h from 22/11 13:00 UTC.
const field = rainFieldFromApi(
	JSON.parse(readFileSync(join(import.meta.dirname, '../../e2e/fixtures/rain-field.json'), 'utf-8'))
);
const at = (day: number, h: number) => Date.UTC(2026, 10, day, h) / 1000;

describe('the forecast rain on the ruler of time', () => {
	const layer = () => {
		const l = new RainFieldLayer();
		l.on = true;
		l.field = field;
		l.move([-30, 30, 40, 70], 3);
		return l;
	};

	it('offers the instant of each lead', () => {
		expect(layer().times).toEqual([at(22, 14), at(22, 15), at(22, 16), at(22, 19), at(23, 1), at(23, 13)]);
	});

	it('shows the lead of the instant the ruler gives, and nothing for an instant it has no image of', () => {
		const l = layer();
		l.follow(at(22, 19));
		expect(l.leadHours).toBe(6);
		expect(l.active?.frame.leadHours).toBe(6);
		expect(l.onMap('credit')?.length).toBeGreaterThan(0);
		l.follow(null);
		expect(l.none).toBe(true);
		expect(l.active).toBeNull();
		expect(l.onMap('credit')).toBeNull();
		l.follow(at(22, 20));
		expect(l.none).toBe(true);
		l.follow(at(22, 14));
		expect(l.none).toBe(false);
		expect(l.leadHours).toBe(1);
	});
});
