import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import type { Lang } from '#lib/i18n.js';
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

/** The panel's sentence after a save the server answers with `status` and `body`, on a trace that could be saved. */
async function saveSentence(lang: Lang, status: number, body: object | null): Promise<string | null> {
	const gpx = `<?xml version="1.0"?><gpx><trk><trkseg>
		<trkpt lat="48.8566" lon="2.3522"><ele>35</ele></trkpt>
		<trkpt lat="48.8750" lon="2.4100"><ele>65</ele></trkpt>
	</trkseg></trk></gpx>`;
	const route = new RouteFamily((async (url: RequestInfo | URL) =>
		String(url) === '/me/routes'
			? new Response(body && JSON.stringify(body), { status })
			: new Response(null, { status: 503 })) as typeof fetch);
	await route.importTraceFile({ name: 'loop.gpx', size: gpx.length, text: async () => gpx });
	const alert = () => {
		const html = render(RoutePanel, {
			props: {
				lang,
				route,
				accounts: true,
				signedIn: true,
				now: 1_797_948_000,
				onshowtime: () => {},
				onfit: () => {},
				onclose: () => {}
			}
		}).body;
		expect(html).toContain('data-testid="route-save-btn"');
		return (
			html.match(/<p class="error[^>]*role="alert"[^>]*data-testid="route-save-error"[\s\S]*?<\/p>/)?.[0] ??
			null
		);
	};
	expect(alert()).toBeNull();
	await route.saveCurrentRoute('Loop');
	return (
		alert()
			?.replace(/<!--.*?-->/g, '')
			.replace(/\s+/g, ' ') ?? null
	);
}

describe('the words of a route that could not be saved', () => {
	const cases: [string, number, object | null, string, string][] = [
		['full', 400, { error: 'full' }, 'nombre maximal de trajets', 'maximum number of routes'],
		[
			'invalid',
			400,
			{ error: 'invalid' },
			'ne peut pas être enregistré tel quel',
			'cannot be saved as it is'
		],
		[
			'HTTP 429',
			429,
			null,
			'Trop de demandes pour le moment. Réessayez plus tard.',
			'Too many requests for now. Try again later.'
		],
		[
			'slow',
			400,
			{ error: 'slow' },
			'Trop de demandes pour le moment. Réessayez plus tard.',
			'Too many requests for now. Try again later.'
		],
		['signed out', 401, { error: 'unauthorized' }, 'Votre session a expiré', 'Your session has expired'],
		['a fault', 500, { message: 'Internal Error' }, 'n’a pas pu être enregistré', 'could not be saved'],
		['a code it does not know', 400, { error: 'other' }, 'n’a pas pu être enregistré', 'could not be saved']
	];
	it.each(cases)('says why beside the button, in both languages: %s', async (_, status, body, fr, en) => {
		expect(await saveSentence('fr', status, body)).toContain(fr);
		expect(await saveSentence('en', status, body)).toContain(en);
	});

	it('links to the sign-in only when the session has expired', async () => {
		expect(await saveSentence('en', 401, null)).toContain('href="/login"');
		expect(await saveSentence('en', 400, { error: 'full' })).not.toContain('<a');
	});

	it('says nothing of a route that is saved', async () => {
		expect(await saveSentence('en', 201, { routes: [] })).toBeNull();
	});
});
