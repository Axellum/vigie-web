import { beforeEach, describe, expect, it, vi } from 'vitest';

// Every setting unset but the budget of requests: two a minute, so that the third one is refused.
vi.mock('$app/env/private', () => {
	const env: Record<string, string | undefined> = { VIGIE_RATE_LIMIT_PER_MINUTE: '2' };
	return new Proxy(
		{},
		{ get: (_, key) => (typeof key === 'string' ? env[key] : undefined), has: () => true }
	);
});

function event(ip: string, headers: Record<string, string>, query = '', cookie?: string) {
	return {
		url: new URL(`https://vigie.example/near${query}`),
		request: new Request(`https://vigie.example/near${query}`, { headers }),
		route: { id: '/near' },
		locals: {} as App.Locals,
		cookies: { get: () => cookie, set: () => {} },
		getClientAddress: () => ip
	};
}

/** The answer to the third request of one address in a minute. */
async function refused(
	ip: string,
	headers: Record<string, string>,
	query = '',
	cookie?: string
): Promise<Response> {
	const { handle } = await import('./hooks.server');
	const resolve = async () => new Response('ok');
	await handle({ event: event(ip, headers, query, cookie) as never, resolve });
	await handle({ event: event(ip, headers, query, cookie) as never, resolve });
	return handle({ event: event(ip, headers, query, cookie) as never, resolve });
}

beforeEach(() => vi.resetModules());

describe('the answer of a visitor who asks too much', () => {
	it('is in French by default, and says so in its headers', async () => {
		const answer = await refused('198.51.100.21', { 'accept-language': 'fr-FR,fr;q=0.9' });
		expect(answer.status).toBe(429);
		expect(answer.headers.get('retry-after')).toBe('60');
		expect(answer.headers.get('content-language')).toBe('fr');
		expect(await answer.text()).toBe('Trop de demandes en peu de temps. Réessayez dans quelques minutes.');
	});

	it('is in English for a browser in English, by the cookie or by ?lang=', async () => {
		const english = 'Too many requests in a short time. Try again in a few minutes.';
		expect(await (await refused('198.51.100.22', { 'accept-language': 'en-GB,en' })).text()).toBe(english);
		expect(await (await refused('198.51.100.23', { 'accept-language': 'fr' }, '', 'en')).text()).toBe(
			english
		);
		expect(await (await refused('198.51.100.24', { 'accept-language': 'fr' }, '?lang=en')).text()).toBe(
			english
		);
	});
});
