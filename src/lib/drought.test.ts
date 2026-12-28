import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import bordersJson from './data/borders.json';
import type { Borders } from './near';
import {
	CELL_PART_NEAR_KM,
	DROUGHT_COUNTRIES,
	droughtAvailabilityOf,
	droughtOfPlace,
	nearDroughtTerritory,
	nodeAtSea,
	droughtFromApi,
	droughtInBubble,
	droughtLevelLabel,
	droughtSeverityTone,
	droughtStatusFromApi,
	droughtSummary,
	droughtText,
	droughtWaterBreakdown,
	isCoveredDroughtCountry,
	waterTypeLabel,
	waterTypeList,
	type DroughtAvailability
} from './drought';

const fixture = (name: string) =>
	JSON.parse(readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', name), 'utf-8'));

describe('the bubble of a town, which has no borders', () => {
	const cellPart = { lat: 46.18, lon: 6.1, country: 'FR' };

	it('says a drought not known, but not that of the French part of a cell across the border', () => {
		expect(droughtInBubble({ status: 'unavailable', cellPart: null })).toBe(true);
		expect(droughtInBubble({ status: 'unavailable', cellPart })).toBe(false);
		expect(droughtInBubble({ status: 'available', cellPart })).toBe(true);
		expect(droughtInBubble(null)).toBe(false);
	});
});

describe('VigiEau drought restrictions', () => {
	const raw = fixture('drought-fr.json');

	it('covers only metropolitan France and DROM territories', () => {
		for (const cc of DROUGHT_COUNTRIES) {
			expect(isCoveredDroughtCountry(cc)).toBe(true);
		}
		expect(isCoveredDroughtCountry('fr')).toBe(true);
		expect(isCoveredDroughtCountry('US')).toBe(false);
		expect(isCoveredDroughtCountry('GB')).toBe(false);
		expect(isCoveredDroughtCountry(null)).toBe(false);
	});

	it('parses detailed VigiEau response with ambiguous water types, decrees, and Etalab attribution', () => {
		const parsed = droughtFromApi(raw)!;
		expect(parsed).not.toBeNull();
		expect(parsed.status).toBe('available');
		expect(parsed.maxLevel).toBe('alerte_renforcee');
		expect(parsed.restrictionsInForce).toBe(true);
		expect(parsed.ambiguousWaterTypes).toContain('SUP');
		expect(parsed.zones.length).toBeGreaterThan(0);
		expect(parsed.attribution).toContain('Licence Ouverte 2.0');
	});

	it('parses compact point.drought status and maps severity tones accurately', () => {
		const compact = droughtStatusFromApi({
			status: 'available',
			max_level: 'crise',
			restrictions_in_force: true,
			department: '31',
			zones: [
				{
					id: 1,
					name: 'Garonne amont',
					water_type: 'SUP',
					level: 'crise',
					influenced_resource: true
				}
			],
			availability: { SUP: { status: 'ok' } },
			attribution: raw.attribution
		})!;
		expect(compact.status).toBe('available');
		expect(compact.maxLevel).toBe('crise');
		expect(compact.zones[0].influencedResource).toBe(true);
		expect(droughtSeverityTone('vigilance')).toBe('YELLOW');
		expect(droughtSeverityTone('alerte')).toBe('ORANGE');
		expect(droughtSeverityTone('alerte_renforcee')).toBe('ORANGE');
		expect(droughtSeverityTone('crise')).toBe('RED');
		expect(droughtSeverityTone(null)).toBeNull();
	});

	it('handles outside_coverage and ambiguous_commune cleanly', () => {
		expect(droughtFromApi({ status: 'outside_coverage', zones: [] })?.status).toBe('outside_coverage');
		expect(
			droughtFromApi({
				status: 'ambiguous_commune',
				ambiguous_water_types: ['AEP'],
				zones: []
			})?.ambiguousWaterTypes
		).toEqual(['AEP']);
		expect(droughtFromApi(null)).toBeNull();
		expect(droughtStatusFromApi(null)).toBeNull();
	});

	it('provides clear FR and EN labels for every drought level and water type', () => {
		for (const level of ['vigilance', 'alerte', 'alerte_renforcee', 'crise'] as const) {
			expect(droughtLevelLabel('fr', level)).toBeTruthy();
			expect(droughtLevelLabel('en', level)).toBeTruthy();
		}
		for (const wt of ['AEP', 'SUP', 'SOU'] as const) {
			expect(waterTypeLabel('fr', wt)).toContain(wt);
			expect(waterTypeLabel('en', wt)).toContain(wt);
		}
		expect(droughtText('fr', 'ambiguousNote', { types: 'Eau superficielle (SUP)' })).toContain('VigiEau');
		expect(droughtText('en', 'ambiguousNote', { types: 'Surface water (SUP)' })).toContain('VigiEau');
	});
});

/** An `availability` entry as the API gives it. */
const entry = (status: string, as_of: string | null = null) => ({
	status,
	as_of,
	source_revision: null,
	official_url: null,
	freshness: null,
	pending_since: null
});

describe('VigiEau drought restrictions told water type by water type', () => {
	// Toulouse, 18/12/2026 (e2e/fixtures/drought-toulouse.json): drinking and surface water confirmed free of restriction,
	// groundwater unknown since August, so the API's overall status is `unavailable`.
	const toulouse = fixture('drought-toulouse.json');
	// Fort-de-France, the same day: the same answer, but VigiEau gives no date at all for groundwater.
	const fortDeFrance = {
		status: 'unavailable',
		max_level: null,
		restrictions_in_force: null,
		department: null,
		zones: [],
		availability: {
			AEP: entry('confirmed_none', '2026-12-18T13:45:28Z'),
			SUP: entry('confirmed_none', '2026-12-18T13:45:28Z'),
			SOU: entry('unavailable', null)
		},
		as_of: '2026-12-18T13:45:28Z',
		attribution: toulouse.attribution
	};

	it('sorts the types of Toulouse: two without restriction, groundwater unavailable', () => {
		const detail = droughtFromApi(toulouse)!;
		expect(detail.status).toBe('unavailable');
		expect(detail.availability.SOU).toMatchObject({ status: 'unavailable', asOf: '2026-08-20T09:43:35Z' });
		expect(droughtWaterBreakdown(detail.availability)).toEqual({
			zoned: [],
			none: ['AEP', 'SUP'],
			unavailable: ['SOU'],
			partial: true
		});
	});

	it('says type by type what VigiEau says in Toulouse, in French and in English, from the point or the detail', () => {
		const detail = droughtFromApi(toulouse)!;
		const point = droughtStatusFromApi(toulouse)!;
		for (const availability of [detail.availability, point.availability]) {
			expect(droughtSummary('fr', 'unavailable', null, availability)).toEqual({
				text: 'Sécheresse (VigiEau) : aucune restriction pour eau potable, eaux superficielles ; indisponible pour eaux souterraines',
				muted: true
			});
			expect(droughtSummary('en', 'unavailable', null, availability)).toEqual({
				text: 'Drought (VigiEau): no restriction for drinking water, surface water; unavailable for groundwater',
				muted: true
			});
		}
		expect(waterTypeList('fr', ['AEP', 'SUP'], 'panel')).toBe(
			'eau potable, eaux superficielles (rivières, plans d’eau)'
		);
		expect(droughtText('fr', 'unavailableForType', { types: waterTypeList('fr', ['SOU'], 'panel') })).toBe(
			'Indisponible pour : eaux souterraines (nappes). Pour ce type d’eau, l’absence affichée ne garantit pas l’absence de restriction.'
		);
		expect(droughtText('en', 'noneForTypes', { types: waterTypeList('en', ['AEP', 'SUP'], 'panel') })).toBe(
			'No restriction in force for: drinking water, surface water (rivers, lakes).'
		);
	});

	it('tells Fort-de-France the same way, though VigiEau gives no date for groundwater', () => {
		const point = droughtStatusFromApi(fortDeFrance)!;
		expect(point.availability.SOU).toMatchObject({ status: 'unavailable', asOf: null });
		expect(droughtWaterBreakdown(point.availability)).toMatchObject({
			none: ['AEP', 'SUP'],
			unavailable: ['SOU']
		});
		expect(droughtSummary('fr', point.status, point.maxLevel, point.availability)?.text).toBe(
			'Sécheresse (VigiEau) : aucune restriction pour eau potable, eaux superficielles ; indisponible pour eaux souterraines'
		);
	});

	it('keeps the line of before when VigiEau can tell for no type', () => {
		const all = { AEP: entry('unavailable'), SUP: entry('unavailable'), SOU: entry('unavailable') };
		const point = droughtStatusFromApi({ ...fortDeFrance, availability: all })!;
		expect(droughtWaterBreakdown(point.availability)).toEqual({
			zoned: [],
			none: [],
			unavailable: ['AEP', 'SUP', 'SOU'],
			partial: false
		});
		for (const availability of [point.availability, {}]) {
			expect(droughtSummary('fr', 'unavailable', null, availability)).toEqual({
				text: 'Sécheresse (VigiEau) : inconnue',
				muted: true
			});
			expect(droughtSummary('en', 'unavailable', null, availability)?.text).toBe(
				droughtText('en', 'summaryUnavailable')
			);
		}
	});

	it('names the unavailable type next to the level when another type is under restrictions', () => {
		const point = droughtStatusFromApi({
			status: 'available',
			max_level: 'alerte',
			restrictions_in_force: true,
			department: '31',
			zones: [{ id: 7, name: 'Garonne aval', water_type: 'AEP', level: 'alerte' }],
			availability: {
				AEP: entry('available', '2026-12-18T13:45:28Z'),
				SUP: entry('confirmed_none', '2026-12-18T13:45:28Z'),
				SOU: entry('unavailable', '2026-08-20T09:43:35Z')
			},
			attribution: toulouse.attribution
		})!;
		expect(droughtWaterBreakdown(point.availability)).toEqual({
			zoned: ['AEP'],
			none: ['SUP'],
			unavailable: ['SOU'],
			partial: true
		});
		expect(droughtSummary('fr', point.status, point.maxLevel, point.availability)).toEqual({
			text: 'Sécheresse (VigiEau) : Alerte ; indisponible pour eaux souterraines',
			muted: false
		});
		expect(droughtSummary('en', point.status, point.maxLevel, point.availability)?.text).toBe(
			'Drought (VigiEau): Alert; unavailable for groundwater'
		);
		expect(droughtSummary('fr', point.status, 'vigilance', point.availability)?.text).toBe(
			'Sécheresse (VigiEau) : vigilance (pas de restriction obligatoire) ; indisponible pour eaux souterraines'
		);
	});

	it('leaves the lines of a fully known answer as they were', () => {
		const parsed = (availability: Record<string, unknown>) =>
			droughtStatusFromApi({ status: 'available', availability, attribution: toulouse.attribution })!
				.availability;
		const known = parsed({
			AEP: entry('available'),
			SUP: entry('confirmed_none'),
			SOU: entry('confirmed_none')
		});
		expect(droughtSummary('fr', 'available', 'crise', known)?.text).toBe('Sécheresse (VigiEau) : Crise');
		const none = parsed({
			AEP: entry('confirmed_none'),
			SUP: entry('confirmed_none'),
			SOU: entry('confirmed_none')
		});
		expect(droughtSummary('fr', 'confirmed_none', null, none)).toEqual({
			text: droughtText('fr', 'summaryNone'),
			muted: true
		});
		expect(droughtSummary('fr', 'available', null, known)).toBeNull();
	});

	it('never says a type VigiEau could not read is free of restrictions, whatever the other types say', () => {
		const statuses = [null, 'available', 'confirmed_none', 'unavailable'] as const;
		for (const aep of statuses)
			for (const sup of statuses)
				for (const sou of statuses) {
					const availability: Record<string, DroughtAvailability> = {};
					for (const [wt, st] of [
						['AEP', aep],
						['SUP', sup],
						['SOU', sou]
					] as const)
						if (st)
							availability[wt] = {
								status: st,
								asOf: null,
								sourceRevision: null,
								officialUrl: null,
								freshness: null,
								pendingSince: null
							};
					const anyUnavailable = Object.values(availability).some((a) => a.status === 'unavailable');
					const global =
						anyUnavailable && !Object.values(availability).some((a) => a.status === 'available')
							? 'unavailable'
							: 'confirmed_none';
					for (const lang of ['fr', 'en'] as const) {
						const line = droughtSummary(lang, global, null, availability)?.text ?? '';
						if (!anyUnavailable) continue;
						expect(line, JSON.stringify(availability)).not.toBe(droughtText(lang, 'summaryNone'));
						expect(line, JSON.stringify(availability)).toMatch(
							lang === 'fr' ? /indisponible|inconnue/ : /unavailable|not known/
						);
						const b = droughtWaterBreakdown(availability);
						expect(b.none.some((wt) => b.unavailable.includes(wt))).toBe(false);
					}
				}
	});

	it('takes the availability of the detail when it lists types, else that of the point', () => {
		const point = droughtStatusFromApi(toulouse)!;
		const emptyDetail = droughtFromApi({ ...toulouse, availability: {} })!;
		expect(droughtAvailabilityOf(emptyDetail, point)).toBe(point.availability);
		const detail = droughtFromApi(toulouse)!;
		expect(droughtAvailabilityOf(detail, null)).toBe(detail.availability);
		expect(droughtAvailabilityOf(null, null)).toEqual({});
	});
});

// Halluin (50.783, 3.125, Nord): the node of its cell (50.80, 3.10) is in Belgium for the borders, so VigiEau was never asked and the
// drought was missing. With `cell` the API reads it on the French part of the cell (ADR 0092 of vigie-api). The answer
// (e2e/fixtures/drought-halluin-cell.json) is the one the public API gave on 2026-12-18 at 21:20 UTC for the town itself, which
// VigiEau read at 50.78, 3.12: the node of the French part the API reads for the cell.
describe('the drought read on the French part of a cell', () => {
	const borders = bordersJson as unknown as Borders;
	const value = droughtFromApi(fixture('drought-halluin-cell.json'))!;

	it('says where in the cell VigiEau was read', () => {
		expect(value.status).toBe('available');
		expect(value.maxLevel).toBe('vigilance');
		expect(value.department).toBe('59');
		expect(value.cellPart).toEqual({ lat: 50.78, lon: 3.12, country: 'FR' });
		expect(droughtFromApi(fixture('drought-fr.json'))!.cellPart).toBeNull();
		const point = droughtStatusFromApi({
			status: 'available',
			max_level: 'vigilance',
			cell_part: { lat: 50.78, lon: 3.12, country: 'FR' }
		});
		expect(point!.cellPart).toEqual({ lat: 50.78, lon: 3.12, country: 'FR' });
		expect(droughtStatusFromApi({ status: 'available', max_level: 'vigilance' })!.cellPart).toBeNull();
	});

	it('tells a cell whose node is at sea from one whose node is past a border', () => {
		expect(nodeAtSea(borders, { lat: 48.7, lon: -2.05 })).toBe(true); // off Saint-Malo
		expect(nodeAtSea(borders, { lat: 50.8, lon: 3.15 })).toBe(false); // Belgium, by Halluin
		expect(nodeAtSea(borders, { lat: 48.85, lon: 2.35 })).toBe(false);
	});

	it('is shown only for a place within 2 km of France', () => {
		expect(CELL_PART_NEAR_KM).toBe(2);
		const halluin = { lat: 50.783, lon: 3.125 };
		const divonne = { lat: 46.358, lon: 6.136 };
		const kortrijk = { lat: 50.828, lon: 3.265 };
		const brussels = { lat: 50.847, lon: 4.352 };
		expect(nearDroughtTerritory(borders, halluin)).toBe(true);
		expect(nearDroughtTerritory(borders, divonne)).toBe(true);
		expect(nearDroughtTerritory(borders, { lat: 48.857, lon: 2.352 })).toBe(true);
		expect(nearDroughtTerritory(borders, kortrijk)).toBe(false);
		expect(nearDroughtTerritory(borders, brussels)).toBe(false);
		expect(droughtOfPlace(value, true)).toBe(value);
		expect(droughtOfPlace(value, false)).toBeNull();
		// Until the borders are loaded nothing read elsewhere than at the place is shown.
		expect(droughtOfPlace(value, undefined)).toBeNull();
		// An answer read at the node itself is the place's, as always.
		const paris = droughtFromApi(fixture('drought-fr.json'))!;
		expect(droughtOfPlace(paris, false)).toBe(paris);
		expect(droughtOfPlace(null, true)).toBeNull();
	});

	// The rule is the same; the borders are the IGN's along France's land borders. Distances to France from the IGN departments.
	it('measures the 2 km from the IGN borders', () => {
		// In France, by the border.
		expect(nearDroughtTerritory(borders, { lat: 43.776, lon: 7.503 })).toBe(true); // Menton
		expect(nearDroughtTerritory(borders, { lat: 46.265, lon: 6.84 })).toBe(true); // Châtel
		// Within 2 km of France: Menen (0.7 km, across the Lys from Halluin), Veyrier (0.3 km).
		expect(nearDroughtTerritory(borders, { lat: 50.797, lon: 3.123 })).toBe(true);
		expect(nearDroughtTerritory(borders, { lat: 46.167, lon: 6.1844 })).toBe(true);
		// Further: Bolvir (3.4 km) and Etxalar (3.1 km) in Spain, Ploegsteert (2.3 km) in Belgium.
		expect(nearDroughtTerritory(borders, { lat: 42.418, lon: 1.88 })).toBe(false);
		expect(nearDroughtTerritory(borders, { lat: 43.234, lon: -1.637 })).toBe(false);
		expect(nearDroughtTerritory(borders, { lat: 50.727, lon: 2.88 })).toBe(false);
	});

	it('tells in its line that it was read on the French part of the cell', () => {
		const args = [value.status, value.maxLevel, value.availability] as const;
		expect(droughtSummary('fr', ...args, { cellPart: true })!.text).toBe(
			'Sécheresse (VigiEau), lue sur la partie française de la maille : vigilance (pas de restriction obligatoire)'
		);
		expect(droughtSummary('fr', ...args, { cellPart: true, atSea: true })!.text).toBe(
			'Sécheresse (VigiEau), lue sur la partie terrestre de la maille : vigilance (pas de restriction obligatoire)'
		);
		expect(droughtSummary('en', ...args, { cellPart: true })!.text).toBe(
			'Drought (VigiEau), read on the French part of the 5 km cell: watch (no mandatory restriction)'
		);
		expect(droughtSummary('fr', ...args)!.text).toBe(
			'Sécheresse (VigiEau) : vigilance (pas de restriction obligatoire)'
		);
	});
});
