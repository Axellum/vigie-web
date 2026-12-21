import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { staleWarnings } from '../warningsFeed';
import StaleWarnings from './StaleWarnings.svelte';

// Warnings the site served from a copy it could not read again (`stale`, up to `pageStaleMs` old) are never shown as fresh: the
// card of a place and the home map say so, country by country, with the time of their bulletin.
const AT = 1_797_800_000;
const text = (body: string) =>
	body
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/\s+/g, ' ')
		.trim();

describe('the warnings of an old copy', () => {
	it('are the countries shown whose reading is stale, in their order, with the time of their bulletin', () => {
		const states: Record<string, { status: string; stale?: boolean; data?: { generated: number | null } }> = {
			FR: { status: 'ok', stale: true, data: { generated: AT } },
			ES: { status: 'ok', stale: false, data: { generated: AT } },
			IT: { status: 'error' },
			CH: { status: 'ok', stale: true, data: { generated: null } },
			BE: { status: 'loading', stale: true }
		};
		expect(staleWarnings(['ES', 'FR', 'IT', 'CH', 'BE', 'DE'], (cc) => states[cc])).toEqual([
			{ cc: 'FR', generated: AT },
			{ cc: 'CH', generated: null }
		]);
	});

	it('say so with the country and the time, in French and in English', () => {
		const countries = [
			{ cc: 'FR', generated: AT },
			{ cc: 'CH', generated: null }
		];
		const fr = render(StaleWarnings, { props: { lang: 'fr', countries } }).body;
		const [france, swiss] = fr.split('</p>');
		expect(text(france)).toMatch(
			/^Vigilances de la dernière réponse reçue, la source ne répond pas\s: France\. Dernier bulletin /
		);
		expect(france).toContain(`datetime="${new Date(AT * 1000).toISOString()}"`);
		// No time when the API gave none: the sentence alone, never a made-up time.
		expect(text(swiss)).toMatch(/Suisse\.$/);
		expect(swiss).not.toContain('<time');
		const en = render(StaleWarnings, { props: { lang: 'en', countries: [countries[0]], tone: 'hint' } }).body;
		expect(en).toContain('class="hint stale-warnings');
		expect(text(en)).toMatch(
			/^Warnings from the last answer received, the source does not answer: France\. Latest bulletin /
		);
	});

	it('say nothing when no copy is old', () => {
		expect(text(render(StaleWarnings, { props: { lang: 'fr', countries: [] } }).body)).toBe('');
	});
});
