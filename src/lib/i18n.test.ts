import { describe, expect, it } from 'vitest';
import { asLang, dictionaryUrls, langFromHeader, loadLang, t, tOr, type Key } from './i18n';
import fr from './i18n/fr.js';
import en from './i18n/en.js';
import { relative } from './format';
import { byLevelThenTime, maxLevel } from './levels';

const SHELL_KEYS: Key[] = [
	'shell.brandReset',
	'shell.layers',
	'shell.layersCount',
	'shell.modes',
	'shell.pureMap',
	'shell.exitPureMap',
	'shell.gpsHere',
	'shell.gpsLocating',
	'shell.followed',
	'shell.followedEmpty',
	'shell.followedManage',
	'shell.followedSignIn',
	'shell.selection',
	'shell.viewportAlerts',
	'shell.viewportEmpty',
	'shell.viewportWorldHint',
	'shell.filters',
	'shell.views',
	'shell.menu',
	'shell.menuLabel',
	'shell.language',
	'shell.theme',
	'shell.close',
	'shell.allSources',
	'shell.disclaimerShort',
	'shell.installApp',
	'shell.installTitle',
	'shell.installDesc',
	'shell.installPrompt',
	'shell.installDesktop',
	'shell.installAndroid',
	'shell.installIos',
	'shell.installNativeHint',
	'shell.drawerPeek',
	'shell.drawerToggle',
	'shell.drawerShow',
	'shell.drawerHide',
	'shell.timelineShow',
	'shell.timelineHide',
	'shell.shortcuts.title',
	'shell.shortcuts.search',
	'shell.shortcuts.pureMap',
	'shell.shortcuts.close',
	'shell.shortcuts.playPause',
	'shell.shortcuts.stepTime'
];

const TIMELINE_14D_KEYS: Key[] = [
	'ruler.shortcut.d3',
	'ruler.shortcut.d7',
	'ruler.shortcut.d14',
	'ruler.zone.extended',
	'ruler.zoneShort.extended',
	'ruler.src.extended',
	'ruler.outOfRange',
	'route.beyondForecast'
];

const LOT3_KEYS: Key[] = [
	'calques.beachesCatalog',
	'calques.seaSpots',
	'calques.skiAreas',
	'calques.mountainGroup',
	'beaches.zoomIn',
	'beaches.offSeason',
	'beaches.surveillanceUnknown',
	'beaches.waterSea',
	'beaches.waterInland',
	'beaches.nearestSpot',
	'ski.zoomIn',
	'ski.altitudeRange',
	'ski.lifts',
	'ski.snowline',
	'ski.snowFoot',
	'ski.snowTop',
	'ski.freshSnow24',
	'ski.freshSnow48',
	'ski.outsideCoverage',
	'ski.unavailable',
	'ski.summitWeather',
	'ski.summitLoading',
	'ski.summitFailed',
	'ski.openNear',
	'ski.disclaimer'
];

describe('i18n', () => {
	it('reads the language from the Accept-Language header', () => {
		expect(langFromHeader('en-GB,en;q=0.9,fr;q=0.8')).toBe('en');
		expect(langFromHeader('de-DE,fr;q=0.5')).toBe('fr');
		expect(langFromHeader(null)).toBe('fr');
		expect(asLang('EN')).toBe('en');
		expect(asLang('es')).toBeNull();
	});

	it('fills parameters', () => {
		expect(t('fr', 'detail.zoneWarnings', { n: 3 })).toBe('3 vigilances sur cette zone');
		expect(t('en', 'time.ago', { d: '3 h' })).toBe('3 h ago');
	});

	it('agrees a word with its count, written as a number or already in words', () => {
		expect(t('fr', 'detail.zoneWarnings', { n: 1 })).toBe('1 vigilance sur cette zone');
		expect(t('fr', 'detail.zoneWarnings', { n: 0 })).toBe('0 vigilance sur cette zone');
		expect(t('en', 'detail.zoneWarnings', { n: 0 })).toBe('0 warnings on this area');
		expect(t('en', 'ski.lifts', { count: 1 })).toBe('1 lift');
		expect(t('fr', 'country.inFeed', { n: '1\u202f234' })).toBe('1\u202f234 vigilances en cours');
		expect(t('fr', 'country.inFeed', { n: '1' })).toBe('1 vigilance en cours');
	});

	it('provides non-empty FR and EN translations for all App-First shell keys', () => {
		for (const key of SHELL_KEYS) {
			expect(t('fr', key, { count: 2 }).trim().length).toBeGreaterThan(0);
			expect(t('en', key, { count: 2 }).trim().length).toBeGreaterThan(0);
		}
		expect(t('fr', 'shell.layersCount', { count: 3 })).toBe('3 actifs');
		expect(t('en', 'shell.layersCount', { count: 3 })).toBe('3 active');
	});

	it('provides non-empty FR and EN translations for all 14-day timeline keys', () => {
		for (const key of TIMELINE_14D_KEYS) {
			expect(t('fr', key).trim().length).toBeGreaterThan(0);
			expect(t('en', key).trim().length).toBeGreaterThan(0);
		}
	});

	it('provides non-empty FR and EN translations for all Lot 3 beaches & ski keys', () => {
		const params = {
			name: 'Lacanau',
			km: 4,
			foot: 1450,
			top: 3230,
			count: 42,
			m: 1800,
			cm: 25
		};
		for (const key of LOT3_KEYS) {
			const frText = t('fr', key, params).trim();
			const enText = t('en', key, params).trim();
			expect(frText.length).toBeGreaterThan(0);
			expect(enText.length).toBeGreaterThan(0);
			expect(frText).not.toContain('{');
			expect(enText).not.toContain('{');
		}
	});

	it('writes relative times', () => {
		expect(relative('fr', 1000 - 600, 1000)).toBe('il y a 10 min');
		expect(relative('en', 1000 + 7200, 1000)).toBe('in 2 h');
		// « aucun tiret pour une valeur inconnue »: nothing, its caller leaves its element out.
		expect(relative('fr', null, 1000)).toBe('');
	});
});

describe('one dictionary a language', () => {
	it('has the same keys in both languages, each with a text', () => {
		expect(Object.keys(en).sort()).toEqual(Object.keys(fr).sort());
		for (const dictionary of [fr, en])
			for (const text of Object.values(dictionary)) expect(text.trim()).not.toBe('');
	});

	it('translates from both dictionaries on the server, without loading anything', async () => {
		await expect(loadLang('en')).resolves.toBeUndefined();
		await expect(loadLang('fr')).resolves.toBeUndefined();
		expect(t('fr', 'nav.skip')).toBe(fr['nav.skip']);
		expect(t('en', 'nav.skip')).toBe(en['nav.skip']);
		expect(t('fr', 'nav.skip')).not.toBe(t('en', 'nav.skip'));
	});

	it('gives the raw value for a key the dictionaries do not have, in either language', () => {
		expect(tOr('en', 'nav.skip', 'raw')).toBe(en['nav.skip']);
		expect(tOr('fr', 'nav.skip', 'raw')).toBe(fr['nav.skip']);
		expect(tOr('fr', 'warning.kind.new-from-the-api', 'new-from-the-api')).toBe('new-from-the-api');
	});

	it('serves each dictionary from a file of its own', () => {
		expect(dictionaryUrls('fr')).toHaveLength(1);
		expect(dictionaryUrls('fr')[0]).toMatch(/\/fr\.([\w-]+\.)?js$/);
		expect(dictionaryUrls('en')).toHaveLength(1);
		expect(dictionaryUrls('en')[0]).toMatch(/\/en\.([\w-]+\.)?js$/);
	});
});

describe('levels', () => {
	it('sorts by level, then by time, unknown levels last', () => {
		const items = [
			{ level: null, time: 9 },
			{ level: 'YELLOW' as const, time: 1 },
			{ level: 'RED' as const, time: 1 },
			{ level: 'YELLOW' as const, time: 5 }
		];
		expect(items.sort(byLevelThenTime).map((i) => `${i.level}:${i.time}`)).toEqual([
			'RED:1',
			'YELLOW:5',
			'YELLOW:1',
			'null:9'
		]);
		expect(maxLevel(['YELLOW', null, 'ORANGE'])).toBe('ORANGE');
		expect(maxLevel([null])).toBeNull();
	});
});

describe('what a kept place reads at about 1 km', () => {
	// With the forecast at the point (`forecast_grid` 0.01 of the API, on since 2026-12-20), the hourly rain and the gusts are the
	// point's too (measured that day at Clermont: the hourly rain differed from the 5 km cell 19 hours of 48, the gusts 45); only
	// the chance of rain, the UV and the days after the fourth stay the cell's. Read as "the rain stays at 5 km" before.
	const p = { lat: '45,92 N', lon: '6,87 E', time: '14:17' };

	it('names the hourly rain and the gusts among what is read at the point, and leaves only the chance of rain at 5 km', () => {
		for (const key of ['near.weatherFineAll', 'near.weatherFineAllQuarter'] as const) {
			expect(t('fr', key, p)).toMatch(/heure par heure la pluie, la température, le vent et les rafales/);
			expect(t('fr', key, p)).toMatch(
				/Seuls la probabilité de pluie, l'UV et les jours après le quatrième restent sur une maille d'environ 5 km\.$/
			);
			expect(t('en', key, p)).toMatch(/hour by hour the rain, the temperature, the wind and the gusts/);
			expect(t('en', key, p)).toMatch(
				/Only the chance of rain, the UV and the days after the fourth stay on a cell of about 5 km\.$/
			);
		}
		// The rain of the hour (the next 60 minutes) is named as the point's only where it comes in steps of 5 minutes there.
		expect(t('fr', 'near.weatherFineAll', p)).toMatch(
			/^Lus au point 45,92 N, 6,87 E \(environ 1 km\) à 14:17\u00a0: la pluie de l'heure, et /
		);
		expect(t('fr', 'near.weatherFineAllQuarter', p)).not.toMatch(/pluie de l'heure/);
		expect(t('fr', 'start.rainFineAll', p)).toMatch(
			/Pluie heure par heure, température, vent et rafales lus au même point .*; de la pluie, seule la probabilité reste sur une maille d'environ 5 km\.$/
		);
		expect(t('en', 'start.rainFineAll', p)).toMatch(
			/Hourly rain, temperature, wind and gusts read at the same point .*; of the rain, only the chance stays on a cell of about 5 km\.$/
		);
	});

	it('says the hourly rain stays on the 5 km cell while the forecast at the point is off', () => {
		for (const key of ['near.weatherFine', 'near.weatherFineQuarter'] as const) {
			expect(t('fr', key, p)).toMatch(
				/pluie heure par heure, température, vent et jours\u00a0: maille d'environ 5 km pour l'instant\.$/
			);
			expect(t('en', key, p)).toMatch(
				/hourly rain, temperature, wind and days: cell of about 5 km for now\.$/
			);
		}
		expect(t('fr', 'start.rainFine', p)).toMatch(
			/Pluie heure par heure, température et vent\u00a0: maille d'environ 5 km pour l'instant\.$/
		);
		expect(t('en', 'start.rainFine', p)).toMatch(
			/Hourly rain, temperature and wind: cell of about 5 km for now\.$/
		);
	});

	it('never gives an hour of its own: the only time is the one the point was read at', () => {
		for (const lang of ['fr', 'en'] as const)
			for (const key of [
				'near.weatherFine',
				'near.weatherFineQuarter',
				'near.weatherFineAll',
				'near.weatherFineAllQuarter',
				'start.rainFine',
				'start.rainFineAll'
			] as const)
				expect(t(lang, key, p).match(/\d{1,2}[:h]\d{2}/g)).toEqual(['14:17']);
	});
});
