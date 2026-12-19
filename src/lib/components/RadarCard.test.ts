import { afterEach, describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import { RadarLayer } from '../radarLayer.svelte';
import RadarCard from './RadarCard.svelte';

const FRANCE: [number, number, number, number] = [-5.5, 41.2, 9.8, 51.3];

const radarBody = {
	status: 'ok',
	frames: [1_794_995_100, 1_794_995_400],
	intervalMinutes: 5,
	bounds: [-9.97, 37.45, 17.57, 53.67],
	minZoom: 3,
	maxZoom: 10,
	legend: [{ minMmH: 0.1, color: '#a6cee3', alpha: 0.67 }],
	attribution: 'Source: Météo-France'
};

// Older PIAF run (run_utc = lastObs - 15 min): API reports leadMinutes from run_utc (+20, +25),
// while the card must display lead times relative to lastObs (+5, +10 min).
const staleRunNowcast = {
	runUtc: 1_794_994_500,
	frames: [
		{ epoch: 1_794_995_700, leadMinutes: 20 },
		{ epoch: 1_794_996_000, leadMinutes: 25 }
	],
	intervalMinutes: 5,
	bounds: [-6, 41, 10.5, 51.5],
	minZoom: 3,
	maxZoom: 10,
	legend: [{ minMmH: 0.1, color: '#a6cee3', alpha: 0.67 }],
	attribution: 'Source: Météo-France PIAF',
	note: null
};

afterEach(() => vi.unstubAllGlobals());

describe('RadarCard', () => {
	it('displays PIAF lead minutes counted from lastObs rather than run_utc', async () => {
		vi.stubGlobal('fetch', async (address: string) => {
			if (address === '/data/radar/france/nowcast') {
				return new Response(JSON.stringify(staleRunNowcast), { status: 200 });
			}
			return new Response(JSON.stringify(radarBody), { status: 200 });
		});

		const radar = new RadarLayer();
		radar.move(FRANCE, 5);
		radar.sync();
		await vi.waitFor(() => expect(radar.hasNowcast).toBe(true));

		// First nowcast frame (index 2 = lastObs + 5 min)
		radar.choose(2);
		const { body } = render(RadarCard, { props: { lang: 'fr', radar } });
		const text = body
			.replace(/<!--[^]*?-->/g, '')
			.replace(/<[^>]+>/g, ' ')
			.replace(/\s+/g, ' ');

		expect(text).toContain('Prévision PIAF (+5 min)');
		expect(text).toContain('Prévision PIAF +10 min');
		expect(text).not.toContain('+20 min');
		expect(text).not.toContain('+25 min');
		expect(body).toContain('(+5 min)');
	});
});
