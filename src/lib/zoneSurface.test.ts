import { readFileSync } from 'node:fs';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import ZonePage from '../routes/account/zones/[id]/+page.svelte';
import { drawnZoneWords } from './zoneSurface';

// A drawn zone whose surface is unknown is said in words alone, never « 0 km² »: a figure made up (the owner's rule, « aucune
// valeur inventée »). The list of the account and the page of a zone wrote `km2 ?? 0` until then.
const text = (html: string) =>
	html
		.replace(/<!--.*?-->/g, '')
		.replace(/<[^>]*>/g, ' ')
		.replace(/\s+/g, ' ')
		.trim();

describe('the words of a drawn zone', () => {
	it('say its surface when it is known: one decimal under 10 km² in the list, whole km² on its page', () => {
		expect(drawnZoneWords('fr', 3.46, 'list')).toBe('Zone dessinée, 3,5 km²');
		expect(drawnZoneWords('en', 3.46, 'list')).toBe('Drawn zone, 3.5 km²');
		expect(drawnZoneWords('en', 1234.4, 'list')).toBe('Drawn zone, 1,234 km²');
		expect(drawnZoneWords('en', 1_000_400.6, 'page')).toBe(
			'Drawn zone of 1,000,401 km², kept with too many corners to be drawn here. Its alerts are still followed.'
		);
	});

	it('are the words alone when the surface is unknown, without a figure', () => {
		for (const km2 of [null, undefined, Number.NaN]) {
			expect(drawnZoneWords('fr', km2, 'list')).toBe('Zone dessinée');
			expect(drawnZoneWords('en', km2, 'list')).toBe('Drawn zone');
			expect(drawnZoneWords('fr', km2, 'page')).toBe(
				'Zone dessinée gardée avec trop de coins pour être tracée ici. Ses alertes restent suivies.'
			);
			expect(drawnZoneWords('en', km2, 'page')).toBe(
				'Drawn zone kept with too many corners to be drawn here. Its alerts are still followed.'
			);
		}
	});
});

describe('a drawn zone of an account', () => {
	const zone = {
		id: '00000000-0000-4000-8000-000000000001',
		name: 'Escalier',
		kind: 'polygon' as const,
		lat: null,
		lon: null,
		radiusKm: null,
		country: null,
		area: null,
		corners: null,
		minLevel: 'ORANGE' as const,
		kinds: ['VIGILANCE' as const],
		profile: null,
		createdAt: 1_797_000_000,
		box: [10, 40, 31, 61] as [number, number, number, number]
	};
	const page = (km2: number | null) =>
		text(render(ZonePage, { props: { data: { lang: 'fr', zone: { ...zone, km2 } } as never } }).body);

	it('kept with too many corners: its page writes no surface when it is unknown, and the surface when it is known', () => {
		const unknown = page(null);
		expect(unknown).toContain('Zone dessinée gardée avec trop de coins pour être tracée ici.');
		expect(unknown).not.toMatch(/\bkm²/);
		expect(unknown).not.toMatch(/\b0 km/);
		// The groups of the figure are apart by a narrow space, made a plain one by `text`.
		expect(page(1_000_400.6)).toContain('Zone dessinée de 1 000 401 km², gardée avec trop de coins');
	});

	it('in the list of the account: its words come from the same place, with no surface made up', () => {
		const source = readFileSync('src/routes/account/+page.svelte', 'utf8');
		expect(source).toContain("drawnZoneWords(lang, z.km2, 'list')");
		expect(source).not.toMatch(/km2 \?\? 0/);
	});
});
