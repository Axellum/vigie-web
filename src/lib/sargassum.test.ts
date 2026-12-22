import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
	atCommune,
	bulletinDay,
	cellTouchesMartinique,
	communesNear,
	inMartinique,
	islandSentence,
	placeLine,
	ppmShown,
	sargassumFromApi,
	sargassumPins
} from './sargassum';

const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', name), 'utf-8'));
const bulletin = () => sargassumFromApi(fixture('sargassum-martinique.json'))!;
const LE_ROBERT = { lat: 14.677, lon: -60.94 };
const km = (v: number) => `${Math.round(v)} km`;

describe('sargassum gases', () => {
	it('groups the 16 sites of the bulletin by commune, with the highest site of each', () => {
		const value = bulletin();
		expect(value.status).toBe('available');
		expect(value.date).toBe('2026-11-29');
		expect(value.highestLevel).toBe(3);
		expect(value.communes).toHaveLength(7);
		expect(value.communes.reduce((n, c) => n + c.sites.length, 0)).toBe(16);
		const robert = value.communes.find((c) => c.name === 'Le Robert')!;
		expect(robert.sites).toHaveLength(6);
		expect(robert.level).toBe(3);
		expect(robert.top?.name).toBe('Four à Chaux');
		expect(robert.centre).not.toBeNull();
		expect(value.attribution).toContain('Madininair');
	});

	it('keeps the communes within the radius of a place, the nearest first, with their distance', () => {
		const near = communesNear(bulletin(), LE_ROBERT, 25);
		expect(near.map((c) => c.name)).toEqual([
			'Le Robert',
			'La Trinité',
			'Le François',
			'Le Marigot',
			'Le Vauclin',
			'Le Diamant'
		]);
		expect(near[0].km).toBeLessThan(3);
		// Without a place: every commune, the highest level and value first.
		expect(
			communesNear(bulletin(), null)
				.map((c) => c.name)
				.slice(0, 3)
		).toEqual(['Le Vauclin', 'Le Robert', 'Le François']);
	});

	it('names the communes from "medium" in a place line, the nearest with its distance', () => {
		const near = communesNear(bulletin(), LE_ROBERT, 25);
		const fr = placeLine('fr', near, 25, km);
		expect(fr.strong).toBe(true);
		expect(fr.text).toBe('Sargasses (Madininair) : gaz moyen au Robert (2 km), au François et au Vauclin');
		expect(fr.parts[1]).toBe('moyen');
		expect(placeLine('en', near, 25, km).text).toBe(
			'Sargassum (Madininair): Medium gases at Le Robert (2 km), Le François and Le Vauclin'
		);
		// Sainte-Anne alone, "low": one quiet line; no commune at all: says so.
		const south = communesNear(bulletin(), { lat: 14.43, lon: -60.85 }, 5);
		expect(placeLine('fr', south, 5, km)).toMatchObject({
			strong: false,
			text: 'Sargasses (Madininair) : gaz très faible ou faible à moins de 5 km'
		});
		expect(placeLine('fr', [], 5, km).text).toBe('Sargasses (Madininair) : aucun capteur à moins de 5 km');
	});

	it('says the island and the travellers in one sentence', () => {
		expect(islandSentence('fr', bulletin(), 'island')).toBe(
			'Gaz moyen dans 3 communes sur 7, très faible ou faible ailleurs.'
		);
		expect(islandSentence('fr', bulletin(), 'travel')).toBe(
			'Bulletin de Madininair du dimanche 29 novembre : gaz moyen dans 3 communes sur 7 (Le Vauclin, Le Robert, Le François) ; très faible ou faible ailleurs.'
		);
		expect(islandSentence('en', bulletin(), 'island')).toBe(
			'Medium gases in 3 communes out of 7, very low or low elsewhere.'
		);
	});

	it('writes the values and the words of the page', () => {
		const robert = bulletin().communes.find((c) => c.name === 'Le Robert')!;
		expect(ppmShown('fr', robert.top)).toBe('0,4');
		expect(
			ppmShown(
				'fr',
				robert.sites.find((s) => s.name === 'Sable Blanc')!
			)
		).toBe('< 0,03');
		expect(ppmShown('en', robert.top)).toBe('0.4');
		// Unknown: nothing, never a dash; the panel leaves its « ppm » out.
		expect(ppmShown('fr', null)).toBe('');
		expect(bulletinDay('fr', '2026-11-29')).toBe('dimanche 29 novembre');
		expect(atCommune('fr', 'Le Robert')).toBe('au Robert');
		expect(atCommune('fr', 'Les Anses-d’Arlet')).toBe('aux Anses-d’Arlet');
		expect(atCommune('fr', 'La Trinité')).toBe('à La Trinité');
		expect(atCommune('en', 'Le Robert')).toBe('Le Robert');
	});

	it('draws a marker per commune whose centre is known, a dot per sensor', () => {
		const pins = sargassumPins('fr', bulletin());
		expect(pins).toHaveLength(7);
		const vauclin = pins.find((p) => p.name === 'Le Vauclin')!;
		expect(vauclin).toMatchObject({ level: 3, value: '0,73', dots: [1, 3] });
		expect(vauclin.label).toBe('Le Vauclin : gaz moyen, 0,73 ppm de H2S au plus haut, 2 capteurs');
	});

	it('is asked only in Martinique and refuses a malformed answer', () => {
		expect(inMartinique(LE_ROBERT)).toBe(true);
		expect(inMartinique({ lat: 16.24, lon: -61.53 })).toBe(false); // Guadeloupe
		expect(inMartinique({ lat: 14.01, lon: -60.99 })).toBe(false); // Saint Lucia
		// Asked where the cell touches the box, decided on its node (ADR 0092 of vigie-api): the cell of 14.35, -61.0 holds places
		// in the box (14.36) and out of it (14.34), which ask the same and show it or not.
		expect(cellTouchesMartinique({ lat: 14.35, lon: -61 })).toBe(true);
		expect(inMartinique({ lat: 14.36, lon: -61 })).toBe(true);
		expect(inMartinique({ lat: 14.34, lon: -61 })).toBe(false);
		expect(cellTouchesMartinique({ lat: 14.3, lon: -61 })).toBe(false);
		expect(cellTouchesMartinique({ lat: 14.95, lon: -61 })).toBe(false);
		expect(cellTouchesMartinique({ lat: 14.9, lon: -61.3 })).toBe(true);
		expect(cellTouchesMartinique({ lat: 14.6, lon: -61.35 })).toBe(false);
		expect(cellTouchesMartinique({ lat: 14.6, lon: -60.75 })).toBe(true);
		expect(cellTouchesMartinique({ lat: 16.25, lon: -61.55 })).toBe(false); // Guadeloupe
		expect(sargassumFromApi({ status: 'outside_coverage', sites: [] })?.communes).toEqual([]);
		expect(sargassumFromApi({ status: 'nope' })).toBeNull();
		expect(sargassumFromApi(null)).toBeNull();
	});
});
