import { render } from 'svelte/server';
import { describe, expect, it, vi } from 'vitest';
import type { BaseLang, Lang } from '#lib/i18n.js';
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

/** A route from an imported trace, which could be saved; `save` answers the save, and the weather is out of reach. */
async function tracedRoute(save: () => Response): Promise<RouteFamily> {
	const gpx = `<?xml version="1.0"?><gpx><trk><trkseg>
		<trkpt lat="48.8566" lon="2.3522"><ele>35</ele></trkpt>
		<trkpt lat="48.8750" lon="2.4100"><ele>65</ele></trkpt>
	</trkseg></trk></gpx>`;
	const route = new RouteFamily((async (url: RequestInfo | URL) =>
		String(url) === '/me/routes' ? save() : new Response(null, { status: 503 })) as typeof fetch);
	await route.importTraceFile({ name: 'loop.gpx', size: gpx.length, text: async () => gpx });
	return route;
}

/** The panel of somebody signed in. */
function signedInPanel(lang: Lang, route: RouteFamily): string {
	return render(RoutePanel, {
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
}

/** The panel's sentence after a save the server answers with `status` and `body`, on a trace that could be saved. */
async function saveSentence(lang: Lang, status: number, body: object | null): Promise<string | null> {
	const route = await tracedRoute(() => new Response(body && JSON.stringify(body), { status }));
	const alert = () => {
		const html = signedInPanel(lang, route);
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

/** Whether the form says `words` and whether its button can be clicked. */
function saveFormSays(words: Record<BaseLang, string>, lang: Lang, route: RouteFamily) {
	const html = signedInPanel(lang, route);
	const button = html.match(/<button[^>]*data-testid="route-save-btn"[^>]*>/)?.[0];
	expect(button).toBeDefined();
	return { says: html.includes(words[lang as BaseLang]), disabled: /\sdisabled/.test(button!) };
}

describe('a route shown with too few stops left to be saved', () => {
	const words = { fr: 'choisissez son départ et son arrivée', en: 'choose its start and its destination' };
	const saveForm = (lang: Lang, route: RouteFamily) => saveFormSays(words, lang, route);

	it.each([
		['start', 0],
		['destination', 2]
	])('says so beside a button that cannot be clicked, until the %s is filled again', async (_, removed) => {
		const save = vi.fn(() => Response.json({ routes: [] }, { status: 201 }));
		const route = await tracedRoute(save);
		// An empty stop between the two ends: they are still there, the route can be saved.
		route.addStop();
		for (const lang of ['fr', 'en'] as const) {
			expect(saveForm(lang, route)).toEqual({ says: false, disabled: false });
		}

		const stop = route.waypoints[removed];
		route.removeStop(removed);
		for (const lang of ['fr', 'en'] as const) {
			expect(saveForm(lang, route)).toEqual({ says: true, disabled: true });
		}
		await route.saveCurrentRoute('Loop');
		expect(save).not.toHaveBeenCalled();

		route.setWaypoint(route.waypoints.indexOf(null), stop);
		for (const lang of ['fr', 'en'] as const) {
			expect(saveForm(lang, route)).toEqual({ says: false, disabled: false });
		}
		await route.saveCurrentRoute('Loop');
		expect(save).toHaveBeenCalledOnce();
	});
});

describe('a route whose stops changed since its path was made', () => {
	const computed = { fr: 'Pour l’enregistrer, recalculez-le', en: 'To save it, compute it again' };
	const traced = {
		fr: 'Pour enregistrer cette trace, importez-la',
		en: 'To save this trace, import it again'
	};
	const saveForm = (lang: Lang, route: RouteFamily) => saveFormSays(traced, lang, route);

	it('says to import a trace again beside a button that cannot be clicked, until the stops are back', async () => {
		const save = vi.fn(() => Response.json({ routes: [] }, { status: 201 }));
		const route = await tracedRoute(save);
		for (const lang of ['fr', 'en'] as const) {
			expect(saveForm(lang, route)).toEqual({ says: false, disabled: false });
		}
		route.swapEndpoints();
		for (const lang of ['fr', 'en'] as const) {
			expect(saveForm(lang, route)).toEqual({ says: true, disabled: true });
		}
		expect(signedInPanel('en', route)).toContain('aria-describedby="route-save-outdated"');
		expect(saveFormSays(computed, 'en', route).says).toBe(false);
		await route.saveCurrentRoute('Loop');
		expect(save).not.toHaveBeenCalled();

		route.swapEndpoints();
		for (const lang of ['fr', 'en'] as const) {
			expect(saveForm(lang, route)).toEqual({ says: false, disabled: false });
		}
		await route.saveCurrentRoute('Loop');
		expect(save).toHaveBeenCalledOnce();
	});

	it('says to compute again a route that is not an imported trace', async () => {
		const route = await tracedRoute(() => Response.json({ routes: [] }, { status: 201 }));
		route.plan = { ...route.plan!, engine: 'ign' };
		for (const lang of ['fr', 'en'] as const) {
			expect(saveFormSays(computed, lang, route)).toEqual({ says: false, disabled: false });
		}
		route.addStop();
		route.swapEndpoints();
		for (const lang of ['fr', 'en'] as const) {
			expect(saveFormSays(computed, lang, route)).toEqual({ says: true, disabled: true });
			expect(saveForm(lang, route).says).toBe(false);
		}
	});

	it('says nothing while it is being computed, the button still greyed', async () => {
		const route = await tracedRoute(() => Response.json({ routes: [] }, { status: 201 }));
		route.swapEndpoints();
		const computing = route.computeRoute();
		for (const lang of ['fr', 'en'] as const) {
			expect(saveForm(lang, route)).toEqual({ says: false, disabled: true });
		}
		await computing;
	});
});

describe('a saved walk opened again', () => {
	const words = {
		fr: 'Les durées affichées sont celles de l’enregistrement',
		en: 'The times shown are those the route was saved with'
	};
	const byDefault = { fr: '«\u00a0Normale\u00a0» par défaut', en: '“Normal” by default' };
	const recompute = {
		fr: 'Pour l’enregistrer à nouveau, recalculez-le',
		en: 'To save it again, compute it again'
	};
	/** What both sentences say of a walk that came from a trace: computed again, it would lose it. */
	const traced = {
		fr: /s’il vient d’une trace, importez-la plutôt à nouveau/g,
		en: /if it came from a trace, import the trace again instead/g
	};
	const checkedPaces = (html: string) =>
		[...html.matchAll(/<button[^>]*data-testid="route-pace-(slow|normal|fast)"[^>]*>/g)]
			.filter((m) => m[0].includes('aria-checked="true"'))
			.map((m) => m[1]);

	it('shows no pace as chosen and says why, then asks to compute it again once one is', () => {
		const route = new RouteFamily((async () => new Response(null, { status: 503 })) as typeof fetch);
		route.loadSavedRoute({
			id: 'a',
			name: 'Trail',
			profile: 'foot',
			waypoints: [
				{ lat: 45.98, lon: 6.89, label: 'Start' },
				{ lat: 46.05, lon: 6.98, label: 'End' }
			],
			distanceM: 10_400,
			nominalDurationS: 23_090,
			samples: [],
			geomCoords: [
				[6.89, 45.98],
				[6.98, 46.05]
			],
			isPrivate: true,
			schedules: [],
			createdAt: 1_797_948_000,
			updatedAt: 1_797_948_000
		});
		route.inputsExpanded = true;
		for (const lang of ['fr', 'en'] as const) {
			const html = signedInPanel(lang, route);
			expect(checkedPaces(html)).toEqual([]);
			expect(html).toContain(words[lang]);
			expect(html).toContain(byDefault[lang]);
			expect(html.match(traced[lang])).toHaveLength(1);
			expect(saveFormSays(recompute, lang, route)).toEqual({ says: false, disabled: false });
		}
		route.setPace('normal');
		for (const lang of ['fr', 'en'] as const) {
			const html = signedInPanel(lang, route);
			expect(checkedPaces(html)).toEqual(['normal']);
			expect(html).toContain(words[lang]);
			expect(html.match(traced[lang])).toHaveLength(2);
			expect(saveFormSays(recompute, lang, route)).toEqual({ says: true, disabled: true });
		}
	});
});
