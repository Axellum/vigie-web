import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import FireDetails from './components/FireDetails.svelte';
import ForecastDetails from './components/ForecastDetails.svelte';
import HazardFacts from './components/HazardFacts.svelte';
import Time from './components/Time.svelte';
import { translator } from './i18n';
import { deviceWords } from './notifications';
import { warningTitle } from './rows';
import { bulletinDay, bulletinOfDay, levelLabel, ppmShown, sargassumPins, sargassumText } from './sargassum';
import { placeSentence, type SentenceInput } from './sentence';
import { tideSourceText } from './tideSource';
import { tidesFromApi } from './tides';
import { disagreement, travelDate } from './travel';
import type { Hazard, HazardForecast, WarningSummary } from './types';

// The dashes that components wrote themselves for an unknown value (the owner, 2026-12-20: « aucun tiret pour une valeur
// inconnue »): an unknown time, the details of a forecast and of an earthquake, a fire's facts, the official warnings, a
// route's slots and stops, the weather card's placeholders. Each unknown element is left out with its words, or said in words.
const DASH = /[–—]/;
const text = (html: string) =>
	html
		.replace(/<!--.*?-->/g, '')
		.replace(/<[^>]*>/g, ' ')
		.replace(/\s+/g, ' ')
		.trim();
const fr = translator('fr');
/** The labels of the facts (`<dt>`) a component wrote. */
const labels = (html: string) => [...html.matchAll(/<dt[^>]*>(.*?)<\/dt>/gs)].map((m) => text(m[1]));

describe('an unknown time', () => {
	it('is written as nothing, a known one as a time', () => {
		const none = render(Time, { props: { lang: 'fr', unix: null } }).body;
		expect(text(none)).toBe('');
		expect(none).not.toContain('<time');
		expect(render(Time, { props: { lang: 'fr', unix: 1_797_000_000 } }).body).toContain('<time datetime=');
	});
});

const forecast = (features: Record<string, unknown>[]): HazardForecast => ({
	hazardId: 'h',
	title: null,
	kind: null,
	source: 'NOAA',
	issued: null,
	advisory: null,
	advisoryUrl: null,
	attribution: null,
	reason: null,
	bbox: null,
	features: {
		type: 'FeatureCollection',
		features: features.map((properties) => ({ type: 'Feature', geometry: null, properties }))
	} as unknown as HazardForecast['features'],
	messages: []
});

describe('the details of a forecast and of an earthquake', () => {
	it('leave every unknown figure out, and a fact with its label', () => {
		const html = render(ForecastDetails, {
			props: {
				lang: 'fr',
				forecast: forecast([
					{ kind: 'position' },
					{ kind: 'position', tau_h: 12, wind_kt: 50 },
					{ kind: 'watch_warning' },
					{ kind: 'epicentre' },
					{ kind: 'eta' }
				])
			}
		}).body;
		const said = text(html);
		expect(said).not.toMatch(DASH);
		// A watch or a warning with neither its words nor its code is no item of a list.
		expect(said).not.toContain(fr('fc.warnings'));
		expect(labels(html)).toEqual([]);
		// The known figures as before; the wind in km/h said only when given.
		expect(said).toContain('+12 h');
		expect(said).toContain('+12 h 50 kt Le cône');
	});

	it('write the known facts of an earthquake with their labels', () => {
		const said = text(
			render(ForecastDetails, {
				props: {
					lang: 'fr',
					forecast: forecast([
						{
							kind: 'epicentre',
							magnitude: 6.1,
							magnitude_type: 'mww',
							depth_km: 10,
							origin_utc: 1_797_000_000
						}
					])
				}
			}).body
		);
		expect(said).toContain(`${fr('detail.magnitude')} M 6,1 mww`);
		expect(said).toContain(`${fr('detail.depth')} 10 km`);
		expect(said).toContain(fr('detail.time'));
		expect(said).not.toMatch(DASH);
	});
});

describe('the facts of a fire', () => {
	it('leave each unknown one out with its label, and keep the instrument', () => {
		for (const props of [{ n: 3 }, {}]) {
			const html = render(FireDetails, {
				props: { lang: 'fr', lon: 9.15, lat: 42.31, props, cellDeg: null, windowHours: null }
			}).body;
			expect(text(html), JSON.stringify(props)).not.toMatch(DASH);
			// Only the instrument stays, for a detection.
			expect(labels(html)).toEqual('n' in props ? [] : [fr('fires.satellite')]);
			if (!('n' in props)) expect(text(html)).toContain(`${fr('fires.satellite')} VIIRS`);
		}
	});

	it('write the known ones as before', () => {
		const said = text(
			render(FireDetails, {
				props: {
					lang: 'fr',
					lon: 9.15,
					lat: 42.31,
					props: { t: 1_797_000_000, frp: 12.5, c: 'h', s: 'N20', d: 'D' },
					cellDeg: null,
					windowHours: null
				}
			}).body
		);
		expect(said).toContain(fr('fires.seen'));
		expect(said).toContain('12,5 MW');
		expect(said).toContain('NOAA-20 · VIIRS');
		expect(said).not.toMatch(DASH);
	});
});

describe('a hazard', () => {
	it('leaves its unknown time out with its label', () => {
		const hazard: Hazard = {
			id: 'q',
			category: 'EARTHQUAKE',
			level: 'YELLOW',
			title: 'M 5',
			source: 'USGS',
			sources: ['USGS'],
			time: null,
			value: 5,
			unit: null,
			depthKm: null,
			tsunami: null,
			lon: 9.15,
			lat: 42.31,
			attribution: null,
			hasForecast: false
		} as Hazard;
		const html = render(HazardFacts, { props: { lang: 'fr', hazard } }).body;
		expect(labels(html)).not.toContain(fr('detail.time'));
		expect(text(html)).not.toMatch(DASH);
		const known = render(HazardFacts, { props: { lang: 'fr', hazard: { ...hazard, time: 1_797_000_000 } } });
		expect(labels(known.body)).toContain(fr('detail.time'));
	});
});

const warning = (over: Partial<WarningSummary> = {}): WarningSummary => ({
	id: 'w',
	apiId: null,
	cc: 'FR',
	source: 'meteofrance',
	level: 'YELLOW',
	levelOriginal: null,
	phenomenon: null,
	area: null,
	sent: null,
	onset: null,
	expires: null,
	ends: null,
	shape: null,
	texts: [],
	...over
});

describe('an official warning', () => {
	it('without words of its own is titled in words', () => {
		expect(warningTitle(warning(), 'fr')).toBe('Vigilance sans intitulé');
		expect(warningTitle(warning(), 'en')).toBe('Untitled warning');
		// Its own words or the site's label as before.
		expect(warningTitle(warning({ phenomenon: 'wind' }), 'fr')).not.toMatch(DASH);
	});

	it('without words of its own is said by its level alone in the sentence of a place', () => {
		const NOW = 1_797_000_000;
		const input = (w: WarningSummary): SentenceInput => ({
			lang: 'fr',
			profile: null,
			official: 'warnings',
			warnings: [w],
			hazards: [],
			weather: null,
			now: NOW,
			timeZone: 'Europe/Paris'
		});
		expect(placeSentence(input(warning()))[0]).toBe('Vigilance jaune.');
		const until = placeSentence(input(warning({ ends: NOW + 3600 })))[0];
		expect(until).toMatch(/^Vigilance jaune, jusqu/);
		expect(until).not.toMatch(DASH);
		expect(placeSentence({ ...input(warning()), lang: 'en' })[0]).toBe('Yellow warning.');
	});

	// The issuer's words and its level are its own (rule 13): the site neither rewrites a title nor assumes a level.
	it('keeps the title of its issuer as it is', () => {
		const texts = [{ language: 'fr-FR', headline: 'Vigilance orange vent violent', event: 'Vent violent' }];
		expect(warningTitle(warning({ texts, phenomenon: 'wind' }), 'fr')).toBe('Vigilance orange vent violent');
		expect(
			warningTitle(warning({ texts: [{ ...texts[0], headline: null }], phenomenon: 'wind' }), 'fr')
		).toBe('Vent violent');
	});

	it('is said at the level the data gives it, or at an unknown level, never one assumed', () => {
		const NOW = 1_797_000_000;
		const sentence = (w: WarningSummary) =>
			placeSentence({
				lang: 'fr',
				profile: null,
				official: 'warnings',
				warnings: [w],
				hazards: [],
				weather: null,
				now: NOW,
				timeZone: 'Europe/Paris'
			})[0];
		expect(sentence(warning({ level: 'ORANGE' }))).toBe('Vigilance orange.');
		expect(sentence(warning({ level: 'RED' }))).toBe('Vigilance rouge.');
		expect(sentence(warning({ level: null }))).toBe('Vigilance niveau inconnu.');
	});
});

describe('a device of the account', () => {
	it('is said alone when the day it was added is unknown, never « ajoutée le » left open', () => {
		expect(deviceWords('fr', { service: null, createdAt: null })).toBe('Appli Android');
		expect(deviceWords('fr', { service: 'Firefox', createdAt: null })).toBe('Par Firefox');
		expect(deviceWords('en', { service: null, createdAt: null })).toBe('Android app');
		// Dated, as before: the date follows.
		expect(deviceWords('fr', { service: null, createdAt: 1_797_000_000 })).toBe('Appli Android, ajoutée le');
		expect(deviceWords('fr', { service: 'Firefox', createdAt: 1_797_000_000 })).toBe(
			'Par Firefox, ajouté le'
		);
		// The page writes the date only when there is one.
		expect(readFileSync('src/routes/account/+page.svelte', 'utf8').replace(/\s+/g, ' ')).toContain(
			"{deviceWords(lang, d)}{#if d.createdAt != null}{' '}<Time {lang} unix={d.createdAt} />{/if}"
		);
	});
});

describe('the last figures of the site', () => {
	it('of the sargassum: an unknown figure, day or level written as nothing, and left out of the words', () => {
		expect(ppmShown('fr', null)).toBe('');
		expect(bulletinDay('fr', null)).toBe('');
		expect(levelLabel('fr', null)).toBe('');
		expect(sargassumText('fr', 'subtitle', { ofDay: bulletinOfDay('fr', null) })).toBe(
			'H2S (sulfure d’hydrogène), moyenne des 24 h avant midi, bulletin. Un point par capteur.'
		);
		// A known day as before.
		expect(sargassumText('fr', 'subtitle', { ofDay: bulletinOfDay('fr', '2026-11-29') })).toMatch(
			/bulletin du dim\.? 29 novembre\. /
		);
		const pins = sargassumPins('fr', {
			status: 'available',
			date: null,
			highestLevel: null,
			attribution: null,
			communes: [
				{ code: 'a', name: 'Le Robert', centre: [-60.94, 14.68], sites: [], level: null, top: null },
				{ code: 'b', name: 'Le François', centre: [-60.9, 14.62], sites: [], level: 3, top: null }
			]
		});
		expect(pins.map((p) => p.label)).toEqual([
			'Le Robert : 0 capteurs',
			'Le François : gaz moyen, 0 capteurs'
		]);
		for (const pin of pins) expect(pin.value).toBe('');
	});

	it('of the tide: the distance, the station and the model unknown are left out with their words', () => {
		const fixture = (name: string) =>
			tidesFromApi(
				JSON.parse(
					readFileSync(join(import.meta.dirname, '..', '..', 'e2e', 'fixtures', `${name}.json`), 'utf-8')
				)
			);
		for (const lang of ['fr', 'en'] as const)
			for (const name of ['tides-brest', 'tides-bergen', 'tides-new-york']) {
				const c = fixture(name);
				const bare = {
					...c,
					model: null,
					cell: null,
					prediction: { ...c.prediction, stationId: null, stationName: null }
				};
				const said = tideSourceText(lang, bare).origin;
				expect(said, `${lang} ${name}`).not.toMatch(DASH);
				expect(said, `${lang} ${name}`).not.toMatch(/ ,|\( ?\)| km\b|station\s*[.,]/);
			}
		const brest = fixture('tides-brest');
		expect(tideSourceText('fr', { ...brest, model: null, cell: null }).origin).toMatch(
			/^Calculée par Vigie avec un modèle mondial\. Hauteurs/
		);
		const newYork = fixture('tides-new-york');
		expect(tideSourceText('en', { ...newYork, cell: null }).origin).toMatch(
			/^Official prediction of NOAA \(CO-OPS, United States\) at its station Brooklyn Bridge\. Heights/
		);
	});

	it('of the travel advices: a disagreement without its gap, a date unknown', () => {
		expect(disagreement('fr', null)).toBe('Désaccord');
		expect(disagreement('en', null)).toBe('Disagreement');
		expect(disagreement('fr', 2)).toBe('Désaccord : 2 niveau(x) d’écart');
		expect(travelDate('fr', null)).toBe('');
	});
});

// The pages and components of this lot that are not drawn here (the weather card of a place, a route, the map's list, a
// country's warnings, the account, an invitation, a travel advice, the fires of a place): their source writes no dash for an
// unknown value. And the dashes still written elsewhere, file by file: the list of the next lot and of those kept on purpose,
// so that none is added without being seen.
//
// A dash is seen alone between quotes or tags, after « : », alone on its line; at the end of a text, after a space or a value
// (« prob. – », « 'Vigilances –' », « {km} – »); before the end of a block or its other branch, or in it (« {:else}–{/if} »). A
// dash between two values (« 14 h – 16 h ») is a range, not seen.
const WRITTEN =
	/['"`>]\s*[–—]\s*['"`<]|: [–—]['"`]|^\s*[–—]\s*$|[\s}][–—]\s*['"`<]|[–—]\s*\{[/:]|\{:else\}\s*[–—]/gm;
const walk = (dir: string): string[] =>
	readdirSync(dir).flatMap((f) => {
		const path = join(dir, f);
		return statSync(path).isDirectory() ? walk(path) : [path];
	});
const written = (file: string) => (readFileSync(file, 'utf8').match(WRITTEN) ?? []).length;

describe('the dashes the site writes', () => {
	it('are gone from the files of this lot', () => {
		for (const file of [
			'src/lib/components/PlaceCard.svelte',
			'src/lib/components/PointWeather.svelte',
			'src/lib/components/Time.svelte',
			'src/lib/components/ForecastDetails.svelte',
			'src/lib/components/FireDetails.svelte',
			'src/lib/components/HazardFacts.svelte',
			'src/lib/rows.ts',
			'src/lib/sentence.ts',
			'src/routes/country/[cc]/+page.svelte',
			'src/routes/join/[code]/+page.svelte',
			'src/lib/components/BeachCard.svelte',
			'src/lib/components/CloudLegend.svelte',
			'src/lib/components/FireRadar.svelte',
			'src/lib/components/HomeContextDrawer.svelte',
			'src/lib/components/HomeLayersPopover.svelte',
			'src/lib/components/PollenPanel.svelte',
			'src/lib/components/SargassumPanel.svelte',
			'src/lib/components/SkyCard.svelte',
			'src/lib/components/TideCurve.svelte',
			'src/lib/components/WeatherCharts.svelte',
			'src/lib/families/TravelCard.svelte',
			'src/lib/sargassum.ts',
			'src/lib/sea/SpotBubble.svelte',
			'src/lib/tideSource.ts',
			'src/lib/widget/components/SpotView.svelte',
			'src/routes/account/+page.svelte',
			'src/routes/mountain/+page.svelte',
			'src/routes/mountain/[id]/+page.svelte',
			'src/routes/sources/+page.server.ts',
			'src/routes/sources/+page.svelte',
			'src/routes/surf/[id]/+page.svelte',
			'src/routes/travel/+page.svelte',
			'src/routes/travel/[cc]/+page.svelte'
		])
			expect(written(file), file).toBe(0);
		// A route: the empty choice of a list (« – », none chosen) is not a value; nothing else.
		expect(
			readFileSync('src/lib/families/RoutePanel.svelte', 'utf8')
				.replace('<option value="">–</option>', '')
				.match(WRITTEN)
		).toBeNull();
	});

	it('are in none of the texts of the site, as a missing figure (« prob. – », « Raf. – »)', () => {
		for (const file of ['src/lib/i18n/fr.js', 'src/lib/i18n/en.js'])
			expect(readFileSync(file, 'utf8').match(/[–—]\s*['"`],?\s*$/gm), file).toBeNull();
	});

	it('elsewhere, are only those listed', () => {
		const found: Record<string, number> = {};
		for (const file of walk('src')) {
			if (!/\.(svelte|ts)$/.test(file) || file.endsWith('.test.ts')) continue;
			const n = written(file);
			if (n) found[file.replaceAll('\\', '/')] = n;
		}
		expect(found).toEqual({
			// Kept: not an unknown value. A separator between two texts of an avalanche bulletin; the empty choice of a route's
			// list.
			'src/lib/avalanches.ts': 1,
			'src/lib/families/RoutePanel.svelte': 1,
			// Kept: the sky's label (its code and its comment) gives « – » to the television screens, which keep their dashes
			// (below); the site's pages leave an unknown sky out.
			'src/lib/weather.ts': 2,
			// Kept: the names of the HTML entities a travel advice may carry (« &ndash; », « &mdash; »).
			'src/lib/travel.ts': 2,
			// After #427, which moves it (it would conflict): the sea's heights of a spot. (The pill of a town is done in #431.)
			'src/lib/sea/BeachBoard.svelte': 1,
			// Kept for now: the television screens (a « – » with the words of what is missing, a tile's empty figure).
			'src/lib/tv/components/AirTile.svelte': 1,
			'src/lib/tv/components/AuroraTile.svelte': 1,
			'src/lib/tv/components/BigCard.svelte': 1,
			'src/lib/tv/components/ConditionsTile.svelte': 1,
			'src/lib/tv/components/Figures.svelte': 4,
			'src/lib/tv/components/HazardsTile.svelte': 1,
			'src/lib/tv/components/OfficialTile.svelte': 2,
			'src/lib/tv/components/Screen.svelte': 3,
			'src/lib/tv/components/SharedScreen.svelte': 3,
			'src/lib/tv/components/SkyTile.svelte': 3,
			'src/lib/tv/components/SurfTile.svelte': 3,
			'src/lib/tv/components/SwellTile.svelte': 2,
			'src/lib/tv/components/TideTile.svelte': 3,
			'src/lib/tv/components/VerdictTile.svelte': 1,
			'src/lib/tv/components/WaterTile.svelte': 1,
			'src/lib/tv/components/WindTile.svelte': 3,
			'src/lib/tv/model.ts': 2,
			'src/lib/tv/shared.ts': 3,
			'src/lib/tv/text.ts': 2
		});
	});
});
