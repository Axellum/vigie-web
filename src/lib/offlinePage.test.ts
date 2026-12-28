import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import de from './i18n/de.js';
import en from './i18n/en.js';
import fr from './i18n/fr.js';
import { COLOURS, offlineHtml, offlineResponse, type OfflinePage } from './offlinePage';
import { OFFLINE_KEYS, pickOfflineWords } from './offlineWords';

const words = pickOfflineWords({ fr, en }, { de });
const page = (over: Partial<OfflinePage> = {}): OfflinePage => ({
	lang: 'fr',
	words: words.fr,
	views: [],
	back: false,
	online: false,
	assets: [],
	...over
});

describe('the words of the page without a network', () => {
	it('come from the dictionaries, in English where a translation is missing', () => {
		expect(words.fr.title).toBe('Pas de réseau');
		expect(words.en.title).toBe('No network');
		for (const lang of ['fr', 'en', 'de'] as const)
			for (const name of Object.keys(OFFLINE_KEYS)) expect(words[lang][name as 'title'], name).toBeTruthy();
		const one = pickOfflineWords({ en }, { de: { 'No network': 'Kein Netz', 'nav.sea ¦ Sea': 'Meer' } });
		expect([one.de.title, one.de.sea, one.de.detail]).toEqual(['Kein Netz', 'Meer', en['offline.detail']]);
	});
});

describe('the page without a network', () => {
	it('links the kept views only, and has no dock without one', () => {
		const html = offlineHtml(page({ views: ['home', 'map'] }), 'n');
		expect([...html.matchAll(/<a href="([^"]+)"/g)].map((m) => m[1])).toEqual(['/home', '/']);
		expect(html.match(/<span aria-disabled="true">/g)).toHaveLength(3);
		expect(offlineHtml(page(), 'n')).not.toContain('<nav');
	});

	it('offers the page before only when it is kept', () => {
		expect(offlineHtml(page(), 'n')).toContain(` hidden>${words.fr.back}`);
		expect(offlineHtml(page({ back: true }), 'n')).toContain(`type="button">${words.fr.back}`);
	});

	it('does not say there is no network when the device has one', () => {
		const html = offlineHtml(page({ online: true }), 'n');
		expect(html).toContain('Vigie ne répond pas');
		expect(html).not.toContain('Pas de réseau');
	});

	it('is a failure that is not kept, and runs its own scripts only', async () => {
		const answer = offlineResponse(page({ lang: 'en', words: words.en }));
		expect(answer.status).toBe(503);
		expect(answer.headers.get('cache-control')).toBe('no-store');
		expect(answer.headers.get('content-language')).toBe('en');
		const nonce = /'nonce-(\w+)'/.exec(answer.headers.get('content-security-policy') ?? '')?.[1];
		const html = await answer.text();
		expect(nonce).toBeTruthy();
		expect(html.match(/<script nonce="(\w+)">/g)).toEqual(Array(2).fill(`<script nonce="${nonce}">`));
		expect(html).toContain('<html lang="en">');
	});

	it('has the colours of the site', () => {
		const css = readFileSync(new URL('../app.css', import.meta.url), 'utf-8');
		const light = css.slice(css.indexOf(':root {'), css.indexOf('@media (prefers-color-scheme: dark)'));
		const from = css.indexOf(":root:not([data-theme='light']) {");
		const dark = css.slice(from, css.indexOf('\n\t}', from));
		for (const [name, value] of Object.entries(COLOURS.light))
			expect(light).toContain(`--${name}: ${value};`);
		for (const [name, value] of Object.entries(COLOURS.dark)) expect(dark).toContain(`--${name}: ${value};`);
	});
});
