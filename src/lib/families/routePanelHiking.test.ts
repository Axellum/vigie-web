import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import '#lib/server/dictionaries.js';
import RoutePanel from './RoutePanel.svelte';
import { RouteFamily } from './routeFamily.svelte';

const NOW = 1_797_948_000;

/** The panel of a trace on foot in the mountains, its weather unanswered, on a server that shows the hiking mode or not. */
async function panel(hiking: boolean): Promise<string> {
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
	expect(route.plan).not.toBeNull();
	return render(RoutePanel, {
		props: { lang: 'en', route, now: NOW, onshowtime: () => {}, onfit: () => {}, onclose: () => {} }
	}).body;
}

describe('the hiking mode of a route on foot (VIGIE_HIKING)', () => {
	const parts = ['route-hiking-breaks', 'route-hiking-overlays', 'route-elevation-profile'];

	it('is not in the panel of a server that does not show it, which keeps the three paces', async () => {
		const html = await panel(false);
		for (const id of parts) expect(html).not.toContain(id);
		expect(html).toContain('route-pace-slow');
	});

	it('is in the panel of a server that shows it', async () => {
		const html = await panel(true);
		for (const id of parts) expect(html).toContain(id);
	});
});
