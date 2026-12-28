import { describe, expect, it, vi } from 'vitest';
import { createRawSnippet } from 'svelte';
import { render } from 'svelte/server';

// The note of an old copy is the layout's: a page whose load gave `copy` from a copy the site could not read again says so once,
// above its own content, with when that copy was read; a fresh page says nothing, nor a screen (nothing of the site around it).
const state = vi.hoisted(() => ({
	page: {
		url: new URL('https://site.test/sources'),
		route: { id: '/sources' as string | null },
		params: {} as Record<string, string>,
		data: {} as Record<string, unknown>,
		shallow: {} as { url?: URL }
	}
}));
vi.mock('$app/state', () => state);

const { default: Layout } = await import('./+layout.svelte');

const AT = 1_797_840_000; // 2026-12-21 06:40 UTC
const children = createRawSnippet(() => ({ render: () => '<p id="child">The page</p>' }));

function shown(path: string, copy: unknown, lang: 'fr' | 'en' = 'fr') {
	// As SvelteKit gives them: the layout's own data (from its load) has no `copy`; the page's data, merged in `page.data`, has.
	const data = {
		lang,
		langs: ['fr', 'en'] as const,
		accounts: false,
		origin: 'https://site.test',
		basemap: null
	};
	const pageData = { ...data, ...(copy === undefined ? {} : { copy }) };
	Object.assign(state.page, {
		url: new URL(`https://site.test${path}`),
		route: { id: path },
		data: pageData
	});
	return render(Layout, { props: { data, children } }).body;
}

describe('the note of an old copy in the layout', () => {
	it('says it once, above the page, with when the copy was read', () => {
		const body = shown('/sources', { stale: true, at: AT });
		// Svelte adds the class of the component's styles after its own.
		expect(body.match(/class="page-copy[" ]/g)).toHaveLength(1);
		expect(body).toContain('Données de la dernière réponse réussie, du');
		expect(body).toContain(`datetime="${new Date(AT * 1000).toISOString()}"`);
		expect(body.indexOf('class="page-copy')).toBeLessThan(body.indexOf('id="child"'));
		expect(shown('/sources', { stale: true, at: AT }, 'en')).toContain(
			'Data of the last successful answer, from'
		);
	});

	it('says nothing for a fresh page, a page without a copy, or a screen', () => {
		for (const body of [
			shown('/sources', { stale: false, at: null }),
			shown('/about', undefined),
			shown('/tv', { stale: true, at: AT }),
			shown('/widget', { stale: true, at: AT })
		]) {
			expect(body).toContain('id="child"');
			expect(body).not.toContain('page-copy');
			expect(body).not.toContain('dernière réponse réussie');
		}
	});
});
