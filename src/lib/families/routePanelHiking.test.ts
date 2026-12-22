import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import '#lib/server/dictionaries.js';
import { applyHikingTiming } from '../route';
import RoutePanel from './RoutePanel.svelte';
import { RouteFamily } from './routeFamily.svelte';

const NOW = 1_797_948_000;

/** A trace on foot in the mountains whose weather has arrived (it knows nothing of any hour: only the window's presence matters). */
async function onFoot(hiking: boolean): Promise<RouteFamily> {
	const gpx = `<?xml version="1.0"?><gpx><trk><trkseg>
		<trkpt lat="45.980" lon="6.890"><ele>1460</ele></trkpt>
		<trkpt lat="45.982" lon="6.892"><ele>2350</ele></trkpt>
		<trkpt lat="45.990" lon="6.898"><ele>1875</ele></trkpt>
	</trkseg></trk></gpx>`;
	const route = new RouteFamily((async () => new Response(null, { status: 503 })) as typeof fetch);
	route.hiking = hiking;
	route.nowUtc = NOW;
	route.profile = 'foot';
	await route.importTraceFile({ name: 'trace.gpx', size: gpx.length, text: async () => gpx });
	await expect.poll(() => route.weatherStatus).toBe('error');
	route.weather = {
		samples: [],
		segments: [],
		warnings: [],
		attributions: [],
		disclaimer: '',
		paused: false,
		cellSeries: { points: {}, rainSoon: {}, gustHailSoon: {} }
	};
	return route;
}

async function panel(hiking: boolean): Promise<string> {
	const route = await onFoot(hiking);
	expect(route.windowResult).not.toBeNull();
	return render(RoutePanel, {
		props: { lang: 'en', route, now: NOW, onshowtime: () => {}, onfit: () => {}, onclose: () => {} }
	}).body;
}

/** The words of the three paces, in order. */
const paces = (html: string) =>
	[...html.matchAll(/data-testid="route-pace-\w+"[^>]*>(?:<!--.*?-->|\s)*(\w+)/g)].map((m) => m[1]);

describe('the hiking mode of a route on foot (VIGIE_HIKING)', () => {
	const parts = [
		'route-hiking-breaks',
		'route-hiking-overlays',
		'route-elevation-profile',
		'route-window-mode-mountain'
	];

	it('is not in the panel of a server that does not show it, which keeps the three paces and the ±30 min window', async () => {
		const html = await panel(false);
		for (const id of parts) expect(html).not.toContain(id);
		expect(html).toContain('data-testid="route-window"');
		expect(paces(html)).toEqual(['Slow', 'Normal', 'Fast']);
	});

	it('is in the panel of a server that shows it', async () => {
		const html = await panel(true);
		for (const id of parts) expect(html).toContain(id);
		expect(paces(html)).toEqual(['Relaxed', 'Classic', 'Brisk']);
	});

	it('times the fast pace as the simple walk does when it is off, and by its own rule when it is on', async () => {
		const [off, on] = [await onFoot(false), await onFoot(true)];
		const simple = Math.round(applyHikingTiming(off.plan!.points, 'fast').totalDurationS);
		off.setPace('fast');
		on.setPace('fast');
		expect(Math.round(off.plan!.nominalDurationS)).toBe(simple);
		expect(Math.round(on.plan!.nominalDurationS)).not.toBe(simple);
	});
});
