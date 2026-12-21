import { describe, expect, it, vi } from 'vitest';

// « Ma page » shows the cards of its places from `placeContext`, as /near and /home do (src/lib/server/pagesCopy.test.ts loads
// those from the recorded answers): it must give the layout the same `copy`, so that an old copy of the hazards is said there
// too. The page needs an account: its database is replaced here by what the load reads of it.
const COPY = { stale: true, at: 1_797_840_000 };
vi.mock('#lib/server/placeContext.js', () => ({
	placeContext: async () => ({
		hazards: [],
		hazardsAttribution: null,
		hazardsDisclaimer: null,
		served: [],
		uncovered: [],
		apiDown: false,
		now: 1_797_841_000,
		copy: COPY
	})
}));
vi.mock('#lib/server/db.js', async (importOriginal) => ({
	...(await importOriginal<object>()),
	accountsEnabled: () => true,
	db: async () => ({})
}));
vi.mock('#lib/server/accounts.js', async (importOriginal) => ({
	...(await importOriginal<object>()),
	sessionUser: async () => ({ id: 'u1', name: 'Test' })
}));
vi.mock('#lib/server/pages.js', async (importOriginal) => ({
	...(await importOriginal<object>()),
	ensureFirstPage: async () => ({ id: 'p1', title: 'Ma page', blocks: [] })
}));
vi.mock('#lib/server/savedPlaces.js', async (importOriginal) => ({
	...(await importOriginal<object>()),
	listPlaces: async () => []
}));
vi.mock('#lib/server/userPrefs.js', async (importOriginal) => ({
	...(await importOriginal<object>()),
	readPrefs: async () => ({})
}));
vi.mock('#lib/server/pageLinks.js', async (importOriginal) => ({
	...(await importOriginal<object>()),
	listLinks: async () => []
}));

describe('/me', () => {
	it('gives the layout the copy of placeContext, kept private', async () => {
		const { load } = await import('./+page.server');
		let headers: Record<string, string> = {};
		const data = (await load({
			cookies: { get: () => 'session' },
			url: new URL('https://site.test/me'),
			setHeaders: (h: Record<string, string>) => (headers = { ...headers, ...h }),
			locals: { lang: 'fr' }
		} as never)) as Record<string, unknown>;
		expect(data.copy).toEqual(COPY);
		expect(headers['cache-control']).toBe('private, no-store');
	});
});
