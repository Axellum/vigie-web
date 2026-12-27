import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ACCOUNT_KEY, CLOSED_KEY, isFirstVisit } from './firstVisit';

// The rule is written twice: here, and in src/app.html before the first paint. Both are run on the same visits.
const script = /<script nonce="[^"]*">([\s\S]*?)<\/script>/.exec(
	readFileSync(join(import.meta.dirname, '..', 'app.html'), 'utf-8')
)![1];

const storage = (items: Record<string, string>) => ({ getItem: (k: string) => items[k] ?? null });
const PLACE = JSON.stringify([{ lat: 48.85, lon: 2.35, radiusKm: 50, name: 'Paris', profile: null }]);

describe('who the home map greets', () => {
	afterEach(() => vi.unstubAllGlobals());
	it.each<[string, boolean, string, string, Record<string, string>, Record<string, string>]>([
		['a first visit', true, '', '', {}, {}],
		['a language in the address', true, '?lang=fr', '', {}, {}],
		['a link shared elsewhere', true, '?fbclid=abc&utm_source=x', '', {}, {}],
		['an empty list of places', true, '', '', { 'vigie-places': '[]' }, {}],
		['a list that cannot be read', true, '', '', { 'vigie-places': '{oops' }, {}],
		['a list that says null', true, '', '', { 'vigie-places': 'null' }, {}],
		['a place followed', false, '', '', { 'vigie-places': PLACE }, {}],
		['an account', false, '', '', { [ACCOUNT_KEY]: '1' }, {}],
		['the greeting closed', false, '', '', {}, { [CLOSED_KEY]: '1' }],
		['a link to a place', false, '', '#48.853,2.349', {}, {}],
		['a filter of the map', false, '?lang=fr&level=RED', '', {}, {}],
		['the tides of the sea page', false, '?marees=1', '', {}, {}],
		['the runs of a ski area', false, '?pistes=ski-tignes-val-d-isere-7747', '', {}, {}]
	])('%s: %s', (_, greeted, search, hash, local, session) => {
		const dataset: Record<string, string> = {};
		vi.stubGlobal('localStorage', storage(local));
		vi.stubGlobal('sessionStorage', storage(session));
		vi.stubGlobal('location', { pathname: '/', search, hash });
		vi.stubGlobal('document', { documentElement: { dataset } });
		new Function(script)();
		expect('homeKnown' in dataset, 'src/app.html').toBe(!greeted);
		expect(isFirstVisit({ search, hash }), '$lib/firstVisit').toBe(greeted);
	});
});
