import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { localizedTextField } from './basemap';
import { coverageCount, creditInLang, creditLines, creditText, pointCredits, sourceName } from './credits';
import { CREDITS_FR } from './creditsFr';
import { pointFromApi, warningsFromApi } from './transform';

const fixture = (name: string): unknown =>
	JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', `${name}.json`), 'utf-8'));

/**
 * The credits of Vigie's own words that the site still shows as the API gives them (see the test), by their key in the API's
 * table: 40 of 94 when it was recorded (vigie-api 0055a94, 2026-12-20). Some are already written in French or in the provider's
 * language (atmo_pollen, madininair_sargassum, nve_avalanche).
 */
const NOT_YET_IN_FRENCH: string[] = [
	'asnr_nuclear_notices',
	'atmo_pollen',
	'coops_sea_level',
	'dmi_sea_level',
	'dmi_stations',
	'dwd_stations',
	'ecmwf_ens',
	'era5',
	'eumetnet_opera_radar',
	'fmi_sea_level',
	'fmi_stations',
	'georisques',
	'geosphere_tawes',
	'geosphere_warnings',
	'hubeau_hydrometry',
	'hubeau_piezometry',
	'iers_eop',
	'ign_rge_alti',
	'jtwc',
	'kartverket_sea_level',
	'knmi_stations',
	'madininair_sargassum',
	'meteofrance_cloud_field',
	'meteofrance_lightning',
	'meteofrance_nivo',
	'meteofrance_rain_field',
	'meteofrance_rain_nowcast',
	'meteofrance_sim',
	'meteofrance_snow_model',
	'meteofrance_wind_field',
	'meteoswiss_smn',
	'nve_avalanche',
	'osm_beaches_ski',
	'smhi_warnings',
	'travel_gb',
	'warnings_dhmz',
	'warnings_fmi',
	'warnings_met_eireann',
	'warnings_met_norway',
	'warnings_nve'
];

describe('credits', () => {
	it('gives one line per credit, without empty or repeated ones', () => {
		expect(creditLines(['A | B', null, 'B', undefined, ' C ', ''])).toEqual(['A', 'B', 'C']);
	});

	it("says in French the credits whose words are Vigie's own, and leaves the prescribed ones as they are", () => {
		const vigicrues =
			"Source: Vigicrues, Service central d'hydrométéorologie et d'appui à la prévision des inondations (SCHAPI), https://www.vigicrues.gouv.fr. Licence Ouverte 2.0";
		expect(creditInLang('fr', vigicrues)).toMatch(/^Source : Vigicrues, Service central d’hydrométéorologie/);
		expect(creditInLang('en', vigicrues)).toBe(vigicrues);
		// Open-Meteo prescribes its credit: in its own words in French too.
		const openMeteo = 'Weather data by Open-Meteo.com (https://open-meteo.com/)';
		expect(creditInLang('fr', openMeteo)).toBe(openMeteo);
		// A credit the table does not know is shown as it is.
		expect(creditInLang('fr', 'Source: someone new')).toBe('Source: someone new');
	});

	it("has a French text for every credit of the API whose words are Vigie's own, the known gaps aside", () => {
		// The API's table of credits, recorded from vigie-api (scripts/record-api-credits.mjs): a credit of its own words ("ours")
		// the site shows in English to a French reader is a gap. The list below is the gaps of the recording, to be filled; it
		// may only get shorter: a credit that gets its French text must leave it, and no other may join it.
		const table = fixture('api-credits') as { key: string; wording: string; text: string }[];
		const ours = table.filter((c) => c.wording === 'ours');
		expect(ours.length).toBeGreaterThan(80);
		const untranslated = ours.filter((c) => creditInLang('fr', c.text) === c.text).map((c) => c.key);
		expect(untranslated).toEqual(NOT_YET_IN_FRENCH);
		expect(untranslated).not.toContain('towns_list');
	});

	it('says in French the words the API adds to a credit', () => {
		const vigilance =
			'Source: Météo-France, Vigilance météorologique (https://vigilance.meteofrance.fr). Licence Ouverte 2.0';
		expect(creditInLang('fr', `${vigilance}. Last update: 2026-11-28T15:00:07Z`)).toBe(
			'Source : Météo-France, Vigilance météorologique (https://vigilance.meteofrance.fr). Licence Ouverte 2.0. ' +
				'Dernière mise à jour : 28/11/2026 16:00'
		);
		expect(creditText('fr', `${vigilance} | Issued by METEO-FRANCE`)).toMatch(
			/^Source : Météo-France.* \| Émis par METEO-FRANCE$/
		);
		expect(creditInLang('fr', 'Last update of the flow: 29/11/2026 04:00')).toBe(
			'Dernière mise à jour des débits : 29/11/2026 04:00'
		);
		expect(creditInLang('en', 'Issued by METEO-FRANCE')).toBe('Issued by METEO-FRANCE');
		// A date added to a credit the table does not know: the whole line as it is.
		expect(creditInLang('fr', 'Source: someone new. Last update: 2026-11-28T15:00:07Z')).toBe(
			'Source: someone new. Last update: 2026-11-28T15:00:07Z'
		);
	});

	it('keeps every link and licence of a credit in its French text', () => {
		const kept = (text: string) => [
			...(text.match(/https?:\/\/[^\s),;]+/g) ?? []),
			...(text.match(/CC BY(-SA)? 4\.0|CC0 1\.0|ODbL 1\.0|Licence Ouverte( 2\.0)?/g) ?? [])
		];
		for (const [en, fr] of Object.entries(CREDITS_FR)) expect(kept(fr), en).toEqual(kept(en));
	});

	it('keeps every credit of the weather of a point, and the disclaimer of the fires', () => {
		const raw = fixture('point') as Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any
		const droughtRaw = fixture('drought-fr') as Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any
		const lines = creditLines(
			pointCredits(
				pointFromApi({
					...raw,
					disclaimer: 'Point global disclaimer',
					drought: {
						status: 'available',
						max_level: droughtRaw.max_level,
						restrictions_in_force: droughtRaw.restrictions_in_force,
						department: droughtRaw.department,
						zones: droughtRaw.zones,
						availability: droughtRaw.availability,
						as_of: droughtRaw.as_of,
						attribution: droughtRaw.attribution
					}
				})
			)
		);
		expect(lines).toContain('Weather data by Open-Meteo.com (https://open-meteo.com/)');
		expect(lines).toContain(raw.fires_nearby.attribution);
		expect(lines).toContain(raw.probabilities.attribution);
		expect(lines).toContain(raw.fires_nearby.disclaimer);
		expect(lines).toContain(raw.space_weather.attribution);
		expect(lines).toContain(droughtRaw.attribution);
		expect(lines).toContain('Point global disclaimer');
		// Open-Meteo credits every block: it is said once.
		expect(lines.filter((l) => l.includes('Open-Meteo')).length).toBe(1);
	});
});

describe('coverage', () => {
	it('names the sources in the reader’s words, an unknown one by its id', () => {
		expect(sourceName('fr', 'eccc')).toBe('Environnement et Changement climatique Canada');
		expect(sourceName('en', 'eccc')).toBe('Environment and Climate Change Canada');
		expect(sourceName('fr', 'vigicrues')).toBe('Vigicrues');
		expect(sourceName('fr', 'new_source')).toBe('new_source');
	});

	it('says how many warnings a source lists, and how many cannot be drawn, never the API’s note', () => {
		const fr = warningsFromApi('FR', fixture('warnings-FR')).data.coverage;
		const vigicrues = fr.find((c) => c.source === 'vigicrues')!;
		expect(coverageCount('fr', vigicrues)).toBe(`${vigicrues.warningsInFeed} vigilance(s) en cours`);
		const us = warningsFromApi('US', fixture('warnings-US')).data.coverage[0];
		expect(us.warningsNotMatchable).toBeGreaterThan(0);
		expect(coverageCount('en', us)).toBe(
			`${us.warningsInFeed} warning(s) in force, of which ${us.warningsNotMatchable} with no known outline: in the list, not on the map`
		);
		// A source that did not answer has no count to give.
		const ca = warningsFromApi('CA', fixture('warnings-CA')).data.coverage[0];
		expect(ca.status).toBe('unavailable');
		expect(coverageCount('fr', ca)).toBeNull();
		for (const c of [vigicrues, us, ca])
			expect(coverageCount('fr', c) ?? '').not.toMatch(/river_radius_km|[A-Z]{3,} codes/);
	});
});

describe('base map', () => {
	// The text of a label in OpenFreeMap's styles (positron and dark, read on 28/10/2026).
	const field = [
		'case',
		['has', 'name:nonlatin'],
		['concat', ['get', 'name:latin'], '\n', ['get', 'name:nonlatin']],
		['coalesce', ['get', 'name_en'], ['get', 'name']]
	];

	it('names places in French where the tiles have the name, and as before elsewhere', () => {
		expect(localizedTextField(field, 'fr')).toEqual(['coalesce', ['get', 'name:fr'], field]);
		expect(localizedTextField(field, 'en')).toBeNull();
		// A road number or a label with no name is left alone.
		expect(localizedTextField(['to-string', ['get', 'ref']], 'fr')).toBeNull();
		expect(localizedTextField(undefined, 'fr')).toBeNull();
	});
});
