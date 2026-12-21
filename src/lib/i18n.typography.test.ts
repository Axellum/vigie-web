import { describe, expect, it } from 'vitest';
import { colon, t, type Key } from './i18n';
import fr from './i18n/fr.js';
import en from './i18n/en.js';

// French typography, put by t(): the space before « : ; ! ? % » and the spaces inside « » never break the line.
const BREAKING = / [%:;!?»](?=$|[\s.,;:!?)»'’"\]}])|« /g;
const count = (texts: string[]) => texts.reduce((n, text) => n + (text.match(BREAKING)?.length ?? 0), 0);
const keys = Object.keys(fr) as Key[];

describe('French typography', () => {
	it('leaves no breaking space before « % : ; ! ? » nor inside « » in any French text', () => {
		const written = Object.values(fr) as string[];
		const rendered = keys.map((key) => t('fr', key));
		// The dictionary is written with ordinary spaces (hundreds of them); none is left once t() has read it.
		expect(count(written)).toBeGreaterThan(200);
		expect(count(rendered)).toBe(0);
		expect(rendered.filter((text) => / %/.test(text))).toEqual([]);
	});

	it('puts a no-break space, only where a mark ends a word', () => {
		expect(t('fr', 'towns.col.chance', { pct: 30 })).toBe('risque 30\u00a0%');
		expect(t('fr', 'card.climate')).toBe('Est-ce normal\u00a0?');
		// A query in a sentence is no punctuation: « ajouter ?theme=night » keeps its space.
		expect(t('fr', 'links.options')).toContain(' ?theme=night');
	});

	it('never changes a parameter: a name or an issuer’s words go in as they are', () => {
		expect(t('fr', 'places.removeAsk', { name: 'Gare : quai 2 ; « Nord »' })).toContain(
			'Gare : quai 2 ; « Nord »'
		);
	});

	it('writes the « : » of a label in the markup as each language does', () => {
		expect(colon('fr')).toBe('\u00a0:');
		expect(colon('en')).toBe(':');
	});

	it('leaves English as it is written', () => {
		for (const key of keys) expect(t('en', key)).toBe((en as Record<string, string>)[key]);
		expect(t('en', 'towns.col.chance', { pct: 30 })).toBe('chance 30%');
	});
});
