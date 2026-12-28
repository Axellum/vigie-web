import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { creditLines } from './credits';
import { TideLayer } from './tideLayer.svelte';
import { TIDE_DOTS_FROM_ZOOM, tideLevel, tideTilesInView } from './tides';
import type { Box } from './geo';

const MODEL = 'Tides: the model.';
const GAUGES = 'Harmonic constants of the gauges: REFMAR.';
const BRITTANY: Box = [-6, 47, 0, 50];

const flush = async () => {
	for (let i = 0; i < 5; i++) await new Promise((resolve) => setTimeout(resolve, 0));
};

describe('the credits of the tide now along the coasts', () => {
	/** The credit of each tile answered, in the order they are asked. */
	let credits: (string | null)[];
	beforeEach(() => {
		let asked = 0;
		vi.stubGlobal(
			'fetch',
			vi.fn(async () => {
				const attribution = credits[Math.min(asked++, credits.length - 1)];
				return new Response(
					JSON.stringify({ features: { type: 'FeatureCollection', features: [] }, attribution })
				);
			})
		);
	});
	afterEach(() => vi.unstubAllGlobals());

	async function seen(): Promise<TideLayer> {
		const layer = new TideLayer();
		layer.on = true;
		layer.move(BRITTANY, TIDE_DOTS_FROM_ZOOM);
		layer.sync();
		await flush();
		return layer;
	}

	it('names the sources of every tile in view, not those of the first one only', async () => {
		expect(tideTilesInView(tideLevel(TIDE_DOTS_FROM_ZOOM), BRITTANY)!.length).toBeGreaterThan(1);
		credits = [MODEL, `${MODEL} | ${GAUGES}`];
		expect(creditLines([(await seen()).attribution])).toEqual([MODEL, GAUGES]);
	});

	it('says a credit once, and none when no tile has one', async () => {
		credits = [MODEL];
		expect((await seen()).attribution).toBe(MODEL);
		credits = [null];
		expect((await seen()).attribution).toBeNull();
	});
});
