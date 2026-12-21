import { afterEach, describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';

// The page the error page reads, set by each test as SvelteKit would.
const state = vi.hoisted(() => ({
	page: {
		status: 404,
		error: { message: 'Not Found' } as { message: string } | null,
		route: { id: null as string | null },
		params: {} as Record<string, string>,
		data: { lang: 'fr', accounts: true } as Record<string, unknown>
	}
}));
vi.mock('$app/state', () => state);

const { default: ErrorPage } = await import('./+error.svelte');

function shown(status: number, message: string, routeId: string | null, data: Record<string, unknown>) {
	Object.assign(state.page, { status, error: { message }, route: { id: routeId }, params: {}, data });
	return render(ErrorPage);
}

afterEach(() => {
	state.page.params = {};
});

describe('+error.svelte', () => {
	it('shows a page not found in French, title included, without the English message', () => {
		const { head, body } = shown(404, 'Not Found', null, { lang: 'fr', accounts: true });
		expect(head).toContain('<title>Page introuvable · Vigie</title>');
		expect(body).toContain('<h1>Page introuvable</h1>');
		expect(body).not.toContain('Not Found');
	});

	it('says accounts are closed in the reader’s language, never the server’s English sentence', () => {
		const message = 'Accounts are not open on this server';
		const fr = shown(404, message, '/me', { lang: 'fr', accounts: false });
		expect(fr.body).toContain('Les comptes ne sont pas ouverts sur ce serveur.');
		expect(fr.body).not.toContain(message);
		const en = shown(404, message, '/me', { lang: 'en', accounts: false });
		expect(en.head).toContain('<title>Page not found · Vigie</title>');
		expect(en.body).toContain('Accounts are not open on this server.');
	});

	it('never shows what the server gave to error(), whatever the status', () => {
		// A message that would tell something of the server: it must stay in the logs.
		const secret = 'connect ECONNREFUSED 10.0.0.7:5432 at /srv/vigie';
		for (const status of [400, 404, 410, 429, 500, 502, 503]) {
			const { head, body } = shown(status, secret, '/warning/[cc]/[id]', { lang: 'fr', accounts: true });
			expect(body + head).not.toContain('ECONNREFUSED');
			expect(head).toMatch(/<title>[^<]+ · Vigie<\/title>/);
		}
	});

	it('keeps the link of an ended warning to its country, named in the reader’s language', () => {
		Object.assign(state.page, {
			status: 410,
			error: { message: 'This warning is not in force any more, or never was' },
			route: { id: '/warning/[cc]/[id]' },
			params: { cc: 'de', id: 'x' },
			data: { lang: 'fr', accounts: true }
		});
		const { body } = render(ErrorPage);
		expect(body).toContain("<h1>Cette alerte n'est plus en cours</h1>");
		expect(body).toContain('href="/country/de"');
		expect(body).toContain('Allemagne');
		expect(body).not.toContain('not in force');
	});
});
