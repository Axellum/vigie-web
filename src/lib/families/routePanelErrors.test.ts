import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import '#lib/server/dictionaries.js';
import type { RouteProfile } from '../route';
import RoutePanel from './RoutePanel.svelte';
import { RouteFamily } from './routeFamily.svelte';

function errorBox(planError: string, profile: RouteProfile): string {
	const route = new RouteFamily((async () => new Response(null, { status: 503 })) as typeof fetch);
	route.profile = profile;
	route.planError = planError;
	const html = render(RoutePanel, {
		props: { lang: 'en', route, now: 1_797_948_000, onshowtime: () => {}, onfit: () => {}, onclose: () => {} }
	}).body;
	return html.match(/<div class="error-box[^"]*"[\s\S]*?<\/div>/)?.[0] ?? '';
}

describe('the words of a route that could not be planned', () => {
	it('says an area is not covered, never to try again later', () => {
		const box = errorBox('routing_unavailable', 'car');
		expect(box).toContain('Route not covered');
		expect(box).not.toContain('right now');
		expect(box).not.toContain('<button');
	});

	it('offers to import a trace by bike, not covered or without an engine', () => {
		expect(errorBox('routing_unavailable', 'bike')).toContain('<button');
		expect(errorBox('bike_routing_unavailable', 'bike')).toContain('<button');
	});

	it('keeps the words of a passing fault for an engine that fails', () => {
		expect(errorBox('upstream', 'car')).toContain('right now');
	});
});
