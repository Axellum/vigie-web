import { describe, expect, it } from 'vitest';
import { asLang, langFromHeader, t, type Key } from './i18n';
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

	it('writes relative times', () => {
		expect(relative('fr', 1000 - 600, 1000)).toBe('il y a 10 min');
		expect(relative('en', 1000 + 7200, 1000)).toBe('in 2 h');
		expect(relative('fr', null, 1000)).toBe('–');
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
