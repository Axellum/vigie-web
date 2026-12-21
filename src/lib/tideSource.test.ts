import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { creditInLang } from './credits';
import { tideService, tideSourceText } from './tideSource';
import { tidesFromApi } from './tides';

// Real answers of the API asked with `prediction=official` (vigie-api ADR 0073; e2e/fixtures/index.json says which).
const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', `${name}.json`), 'utf-8'));
const curve = (name: string) => tidesFromApi(fixture(name));

describe('where the tide of a point comes from', () => {
	it('reads the prediction of a national service with its station, and the model where the API says model', () => {
		expect(curve('tides-bergen').prediction).toEqual({
			source: 'official',
			provider: 'kartverket_tides',
			stationId: 'BGO',
			stationName: 'Bergen'
		});
		expect(curve('tides-new-york').prediction).toEqual({
			source: 'official',
			provider: 'coops_tides',
			stationId: '8517847',
			stationName: 'Brooklyn Bridge'
		});
		// Brest: no service covers France, the API gives its model and says why.
		expect(curve('tides-brest').prediction).toEqual({
			source: 'model',
			provider: null,
			stationId: null,
			stationName: null
		});
		// An answer of an API from before the field: the model's tide.
		expect(curve('tides').prediction.source).toBe('model');
		expect(tideService(curve('tides'))).toBeNull();
		// A service the site does not know yet is named generically, never as the model.
		const unknown = fixture('tides-bergen');
		unknown.prediction.provider = 'dmi_tides';
		expect(tideService(tidesFromApi(unknown))).toBe('other');
	});

	it("names the service and its station under an official prediction, never Vigie's model", () => {
		const bergen = tideSourceText('fr', curve('tides-bergen'));
		expect(bergen.origin).toBe(
			'Prédiction officielle de Kartverket (service hydrographique de Norvège) pour ce point, à partir de son marégraphe de Bergen. ' +
				'Hauteurs par rapport au niveau moyen de la mer, pas au zéro des cartes marines.'
		);
		expect(bergen.title).toBe('Marées · prédiction officielle de Kartverket');
		expect(bergen.note).toBe('Prédiction officielle de Kartverket, pas pour la navigation.');
		expect(bergen.limits).toMatch(
			/^Pas pour la navigation\. C’est la marée astronomique que prédit le service/
		);

		const newYork = tideSourceText('fr', curve('tides-new-york'));
		expect(newYork.origin).toBe(
			'Prédiction officielle de la NOAA (CO-OPS, États-Unis) à sa station Brooklyn Bridge, à 0,6 km. ' +
				'Hauteurs par rapport au niveau moyen de la mer, pas au zéro des cartes marines.'
		);
		expect(newYork.note).toBe('Prédiction officielle de la NOAA, pas pour la navigation.');
		expect(tideSourceText('en', curve('tides-new-york')).origin).toMatch(
			/^Official prediction of NOAA \(CO-OPS, United States\) at its station Brooklyn Bridge, 0\.6 km away\./
		);

		// North of 66 N, where the model has no cell: Kartverket's tide, said as such.
		expect(tideSourceText('en', curve('tides-tromso')).origin).toMatch(
			/^Official prediction of Kartverket .* from its tide gauge at Tromsø\./
		);
		for (const name of ['tides-bergen', 'tides-new-york', 'tides-tromso'])
			for (const lang of ['fr', 'en'] as const) {
				const text = Object.values(tideSourceText(lang, curve(name))).join(' ');
				expect(text, `${name} ${lang}`).not.toMatch(
					/EOT20|Vigie avec le modèle|Computed by Vigie|calcul Vigie/
				);
			}
	});

	it('keeps the words of the model where the tide is the model’s', () => {
		const brest = tideSourceText('fr', curve('tides-brest'));
		expect(brest.origin).toBe(
			'Calculée par Vigie avec le modèle mondial EOT20, en un point à 3 km. ' +
				'Hauteurs par rapport au niveau moyen de la mer, pas au zéro des cartes marines.'
		);
		expect(brest.title).toBe('Marées · calcul Vigie (EOT20)');
		expect(brest.note).toBe('Calculée par Vigie, pas pour la navigation.');
		expect(brest.limits).toMatch(/^Pas pour la navigation\. C’est la marée de la côte ouverte/);
		expect(tideSourceText('en', curve('tides-brest')).origin).toMatch(
			/^Computed by Vigie with the global EOT20 model, at a point 3 km away\./
		);
		const fesOpen = { ...curve('tides-brest'), model: 'FES2022b' };
		expect(tideSourceText('fr', fesOpen).title).toBe('Marées · calcul Vigie (FES2022b)');
		expect(tideSourceText('fr', fesOpen).limits).toMatch(/côte ouverte/);

		const fesRefmar = { ...curve('tides-brest'), model: 'FES2022b + REFMAR' };
		expect(tideSourceText('fr', fesRefmar).title).toBe('Marées · calcul Vigie (FES2022b + REFMAR)');
		expect(tideSourceText('en', fesRefmar).title).toBe('Tides · computed by Vigie (FES2022b + REFMAR)');
		expect(tideSourceText('fr', fesRefmar).origin).toContain('marégraphe REFMAR du SHOM');
		expect(tideSourceText('fr', fesRefmar).limits).toMatch(/REFMAR/);
		expect(tideSourceText('en', fesRefmar).origin).toContain('SHOM REFMAR tide gauge');
		expect(tideSourceText('en', fesRefmar).limits).toMatch(/REFMAR/);
	});

	it('gives the credit of each service in French, as the API words it in English', () => {
		const bergen = curve('tides-bergen').attribution!;
		const newYork = curve('tides-new-york').attribution!;
		expect(creditInLang('fr', bergen)).toMatch(
			/^Source : l’Autorité cartographique de Norvège, service hydrographique \(Kartverket\)/
		);
		expect(creditInLang('fr', newYork)).toMatch(/^Source : NOAA National Ocean Service, .* domaine public\)/);
		expect(creditInLang('en', bergen)).toBe(bergen);
	});
});
