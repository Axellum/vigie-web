import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import StaleCopy from './StaleCopy.svelte';

// The page of a country, an area, a warning or an alert made from a copy the site could not read again says so, with when that
// copy was read: the time inside the sentence, not after a full stop (« …réussie, du . 21 déc. » before).
const AT = 1_797_800_000;
const text = (body: string) =>
	body
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, '')
		.replace(/\s+/g, ' ')
		.trim();

describe('a page from an old copy', () => {
	it('says when the copy was read, in French (Paris time until the browser says its own) and in English', () => {
		const fr = render(StaleCopy, { props: { lang: 'fr', stale: true, at: AT } }).body;
		expect(fr).toContain('class="note stale-copy"');
		expect(fr).toContain(`datetime="${new Date(AT * 1000).toISOString()}"`);
		expect(text(fr)).toMatch(/^Données de la dernière réponse réussie, du \S.+\S\.$/);
		expect(text(fr)).toMatch(/du dimanche 20 décembre, 21 h 53\.$/);
		const en = render(StaleCopy, { props: { lang: 'en', stale: true, at: AT } }).body;
		expect(text(en)).toMatch(/^Data of the last successful answer, from \S.+\S\.$/);
	});

	it('says nothing for a fresh page, nor without the time of its copy', () => {
		expect(text(render(StaleCopy, { props: { lang: 'fr', stale: false, at: AT } }).body)).toBe('');
		expect(text(render(StaleCopy, { props: { lang: 'fr', stale: true, at: null } }).body)).toBe('');
	});
});
