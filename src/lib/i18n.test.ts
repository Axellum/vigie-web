import { describe, expect, it } from 'vitest';
import { asLang, dictionaryUrl, langFromHeader, loadLang, t, tOr, type Key } from './i18n';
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
	'shell.sources',
	'shell.sourcesCount',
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
		expect(t('fr', 'detail.zoneWarnings', { n: 3 })).toBe('3 vigilance(s) sur cette zone');
		expect(t('en', 'time.ago', { d: '3 h' })).toBe('3 h ago');
	});

	it('provides non-empty FR and EN translations for all App-First shell keys', () => {
		for (const key of SHELL_KEYS) {
			expect(t('fr', key, { count: 2 }).trim().length).toBeGreaterThan(0);
			expect(t('en', key, { count: 2 }).trim().length).toBeGreaterThan(0);
		}
		expect(t('fr', 'shell.layersCount', { count: 3 })).toBe('3 actif(s)');
		expect(t('en', 'shell.layersCount', { count: 3 })).toBe('3 active');
		expect(t('fr', 'shell.sourcesCount', { count: 4 })).toBe('4 source(s)');
		expect(t('en', 'shell.sourcesCount', { count: 4 })).toBe('4 source(s)');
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
		expect(relative('fr', null, 1000)).toBe('–');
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
		expect(t('fr', 'lang.switch')).toBe(fr['lang.switch']);
		expect(t('en', 'lang.switch')).toBe(en['lang.switch']);
		expect(t('fr', 'lang.switch')).not.toBe(t('en', 'lang.switch'));
	});

	it('gives the raw value for a key the dictionaries do not have, in either language', () => {
		expect(tOr('en', 'lang.switch', 'raw')).toBe(en['lang.switch']);
		expect(tOr('fr', 'lang.switch', 'raw')).toBe(fr['lang.switch']);
		expect(tOr('fr', 'warning.kind.new-from-the-api', 'new-from-the-api')).toBe('new-from-the-api');
	});

	it('serves each dictionary from a file of its own', () => {
		expect(dictionaryUrl('fr')).toMatch(/\/fr\.([\w-]+\.)?js$/);
		expect(dictionaryUrl('en')).toMatch(/\/en\.([\w-]+\.)?js$/);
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
