import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { droughtFromApi } from '../drought';
import DroughtPanel from './DroughtPanel.svelte';

// The recorded answer of `GET /v1/drought` for Corte (Haute-Corse), as the end-to-end tests replay it.
const recorded = JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', 'drought-fr.json'), 'utf-8'));

/** The panel's text for the recorded answer, with the first zone's decree ending at `validUntil` (left out when undefined). */
function panelText(lang: 'fr' | 'en', validUntil?: string | null): string {
	const raw = structuredClone(recorded);
	if (validUntil === undefined) delete raw.zones[0].decree.valid_until;
	else raw.zones[0].decree.valid_until = validUntil;
	const detail = droughtFromApi(raw);
	const { body } = render(DroughtPanel, { props: { lang, detail } });
	return body
		.replace(/<!--[^]*?-->/g, '')
		.replace(/<[^>]+>/g, ' ')
		.replace(/\s+/g, ' ');
}

describe('DroughtPanel, the end of a decree', () => {
	it('writes the day the API gives as a date, never as the timestamp it came in', () => {
		// As the recorded answer has it.
		const fr = panelText('fr', '2026-11-30T00:00:00.000Z');
		expect(fr).toContain('Valable jusqu’au 30 nov. 2026');
		expect(fr).not.toContain('T00:00');
		expect(fr).not.toContain('.000Z');
		const en = panelText('en', '2026-11-30T00:00:00.000Z');
		expect(en).toContain('Valid until 30 Nov 2026');
		expect(en).not.toContain('T00:00');
		expect(en).not.toContain('.000Z');
	});

	it('keeps the calendar day the API gives', () => {
		// The value the API gave for a decree of Isère on 18 December 2026.
		expect(panelText('fr', '2027-01-31T00:00:00.000Z')).toContain('Valable jusqu’au 31 janv. 2027');
		expect(panelText('en', '2027-01-31T00:00:00.000Z')).toContain('Valid until 31 Jan 2027');
	});

	it('shows no end at all when the API gives none or one it cannot read', () => {
		for (const lang of ['fr', 'en'] as const) {
			for (const validUntil of [undefined, null, '', 'soon']) {
				const text = panelText(lang, validUntil);
				expect(text).not.toMatch(/Valable jusqu|Valid until/);
				expect(text).not.toContain('soon');
				// The rest of the decree is still there.
				expect(text).toMatch(/Arrêté préfectoral \(PDF\)|Prefectural decree \(PDF\)/);
			}
		}
	});
});
