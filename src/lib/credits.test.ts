import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { localizedTextField } from './basemap';
import {
	coverageCount,
	creditInLang,
	creditLines,
	creditsBeside,
	creditText,
	pointCredits,
	sourceName
} from './credits';
import { CREDITS_FR } from './creditsFr';
import API_CREDITS from './server/apiCredits.json' with { type: 'json' };
import { pointFromApi, warningsFromApi } from './transform';

const fixture = (name: string): unknown =>
	JSON.parse(readFileSync(join(process.cwd(), 'e2e', 'fixtures', `${name}.json`), 'utf-8'));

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

	it('says in French a credit whose year the answer gives, and keeps that year', () => {
		const dated = API_CREDITS.filter((c) => c.wording.startsWith('ours') && c.text.includes('[Year]'));
		expect(dated.map((c) => c.key)).toContain('eumetsat_cloud_mask');
		for (const { text } of dated) {
			const line = text.replace('[Year]', '2026');
			expect(creditInLang('fr', line)).toBe(CREDITS_FR[text].replace('[Year]', '2026'));
			expect(creditInLang('en', line)).toBe(line);
		}
	});

	it('keeps beside the data only the credits asked for there, and the hour of the data', () => {
		const alarm = 'Source: EUMETNET – MeteoAlarm (https://meteoalarm.org/en/live/), warnings';
		const delays = 'Time delays between this website and the www.meteoalarm.org website are possible.';
		const swell =
			'Generated using E.U. Copernicus Marine Service Information; https://doi.org/10.48670/moi-00017';
		const slf = 'Source: WSL Institute for Snow and Avalanche Research SLF (https://www.slf.ch). CC BY 4.0';
		const flow = 'Last update of the flow: 2026-10-20T13:57:55+00:00';
		expect(creditsBeside(['Source: NOAA | ' + swell, slf, flow, 'Issued by NWS Tucson AZ'])).toEqual([
			swell,
			slf,
			flow
		]);
		// One European country: MeteoAlarm asks for the name of its service.
		expect(creditsBeside([alarm, 'Issued by Met Éireann', delays])).toEqual([
			alarm,
			'Issued by Met Éireann',
			delays
		]);
	});

	it("has a French text for every credit of the API whose words are Vigie's own, and for no other", () => {
		// The API's table of credits, recorded from vigie-api (scripts/record-api-credits.mjs). A credit in Vigie's own words ("ours")
		// shown in English to a French reader is a gap. The words a provider prescribes or names ("provider", "suggested") stay as
		// they are, and so does a sentence a licence prescribes inside one of ours (quoted in the French text). A French text whose
		// English the API no longer gives is never shown: the API changed that credit, and its French text must follow.
		// The credits the API puts on the warnings of the services of the WMO registry are recorded too ("wmo:<service>"), and the
		// template of the credit of a service it has no record of ("wmo:*"): said in French by a rule, its issuer as the registry
		// gives it. Every other credit has its own French text, so that the rule never stands in for a missing one.
		const table = API_CREDITS;
		const ours = table.filter((c) => c.wording.startsWith('ours'));
		expect(ours.length).toBeGreaterThan(120);
		expect(ours.filter((c) => c.key.startsWith('wmo:')).length).toBeGreaterThan(30);
		const template = ours.find((c) => c.key === 'wmo:*');
		expect(creditInLang('fr', template!.text)).toBe(
			'Source : {issuer}. Conditions de réutilisation non vérifiées'
		);
		expect(ours.filter((c) => c !== template && !CREDITS_FR[c.text]).map((c) => c.key)).toEqual([]);
		const ourTexts = new Set(ours.map((c) => c.text));
		expect(Object.keys(CREDITS_FR).filter((english) => !ourTexts.has(english))).toEqual([]);
	});

	it('keeps the name of a service of the WMO registry as it calls itself, and says the rest in French', () => {
		expect(
			creditInLang(
				'fr',
				'Source: Office National de la Météorologie (ONM), Algeria, licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)'
			)
		).toBe(
			'Source : Office National de la Météorologie (ONM), Algérie, sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)'
		);
		// AEMET's sentence is its own: quoted as it is.
		expect(
			creditInLang(
				'fr',
				'Source: AEMET (Agencia Estatal de Meteorología), Spain. Información elaborada por la Agencia Estatal de Meteorología. © AEMET'
			)
		).toContain('« Información elaborada por la Agencia Estatal de Meteorología. © AEMET »');
		// A service the API has no record of: its name and country as the registry gives them.
		expect(creditInLang('fr', 'Source: Zed Weather (Zedland). Reuse terms not verified')).toBe(
			'Source : Zed Weather (Zedland). Conditions de réutilisation non vérifiées'
		);
		expect(creditInLang('en', 'Source: Zed Weather (Zedland). Reuse terms not verified')).toBe(
			'Source: Zed Weather (Zedland). Reuse terms not verified'
		);
	});

	it('says in French the words the API adds to a credit', () => {
		const vigilance =
			'Source: Météo-France, Vigilance météorologique (https://vigilance.meteofrance.fr). Licence Ouverte 2.0';
		expect(creditInLang('fr', `${vigilance}. Last update: 2026-11-28T15:00:07Z`)).toBe(
			'Source : Météo-France, Vigilance météorologique (https://vigilance.meteofrance.fr). Licence Ouverte 2.0. ' +
				'Dernière mise à jour : 28/11/2026 à 16\u00a0h, heure de Paris'
		);
		expect(creditText('fr', `${vigilance} | Issued by METEO-FRANCE`)).toMatch(
			/^Source : Météo-France.* \| Émis par METEO-FRANCE$/
		);
		expect(creditInLang('fr', 'Last update of the flow: 29/11/2026 04:00')).toBe(
			'Dernière mise à jour des débits : 29/11/2026 04:00'
		);
		// The time of the river flood warnings, as the API gives it (UTC, with or without its « Z »).
		for (const time of ['2026-12-22T09:05:12.000Z', '2026-12-22T09:05:12']) {
			const flow = `Last update of the flow: ${time}`;
			expect(creditInLang('fr', flow)).toBe(
				'Dernière mise à jour des débits : 22/12/2026 à 10\u00a0h\u00a005, heure de Paris'
			);
			expect(creditInLang('en', flow)).toBe('Last update of the flow: 22/12/2026, 10:05 Paris time');
		}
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
		expect(sourceName('fr', 'meteofrance')).toBe('Météo-France');
		// A name already written for a reader stays as it is.
		expect(sourceName('fr', 'Météo-France (AROME, ARPEGE)')).toBe('Météo-France (AROME, ARPEGE)');
		expect(sourceName('fr', 'new_source')).toBe('new_source');
	});

	it('says how many warnings a source lists, and how many cannot be drawn, never the API’s note', () => {
		const fr = warningsFromApi('FR', fixture('warnings-FR')).data.coverage;
		const vigicrues = fr.find((c) => c.source === 'vigicrues')!;
		expect(coverageCount('fr', vigicrues)).toBe(`${vigicrues.warningsInFeed} vigilances en cours`);
		const us = warningsFromApi('US', fixture('warnings-US')).data.coverage[0];
		expect(us.warningsNotMatchable).toBeGreaterThan(0);
		expect(coverageCount('en', us)).toBe(
			`${us.warningsInFeed} warnings in force, of which ${us.warningsNotMatchable} with no known outline: in the list, not on the map`
		);
		// A source that did not answer has no count to give.
		const ca = warningsFromApi('CA', fixture('warnings-CA')).data.coverage[0];
		expect(ca.status).toBe('unavailable');
		expect(coverageCount('fr', ca)).toBeNull();
		// Nor has one whose last answer is too old, or that the page read hours ago: « 0 vigilance en cours » would be a guess.
		const quiet = { ...vigicrues, warningsInFeed: 0 };
		expect(coverageCount('fr', quiet)).toBe('0 vigilance en cours');
		expect(coverageCount('fr', quiet, 4 * 3600)).toBeNull();
		expect(coverageCount('fr', { ...quiet, status: 'stale', fetchedAgeS: 600 })).toBe('0 vigilance en cours');
		expect(coverageCount('fr', { ...quiet, status: 'stale', fetchedAgeS: 4 * 3600 })).toBeNull();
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
