import { afterEach, describe, expect, it } from 'vitest';
import {
	asLang,
	dictionaryUrls,
	holdDictionaries,
	inLang,
	langFromHeader,
	offeredLang,
	LANGS,
	openLangs,
	OTHER_LANGS,
	phrase,
	setOpenLangs,
	t
} from './i18n';
import en from './i18n/en.js';
import { number, percent } from './format';
import { CARDINALS, decimal, LOCALE, point, point16, point8 } from './langRules';
import { openExtraLangs } from './server/extraLangs';
import { precachePlan } from './swCache';

afterEach(() => {
	setOpenLangs([]);
	holdDictionaries({}, { de: {} });
});

describe('a language translated from the English texts', () => {
	it('says its translation, and the English text without one', () => {
		holdDictionaries({}, { de: { [en['nav.skip']]: 'Zum Inhalt' } });
		expect(t('de', 'nav.skip')).toBe('Zum Inhalt');
		expect(t('de', 'nav.me')).toBe(t('en', 'nav.me'));
	});

	it('goes back to English when the English text has changed since', () => {
		holdDictionaries({}, { de: { 'Skip to the content of before': 'Zum Inhalt' } });
		expect(t('de', 'nav.skip')).toBe(en['nav.skip']);
	});

	it('prefers the translation of the place to the one of the text', () => {
		const table = { fr: { a: 'Rouge', b: 'Rouge' }, en: { a: 'Red', b: 'Red' } };
		holdDictionaries({}, { de: { Red: 'Rot', 'a ¦ Red': 'Schwer' } });
		expect(inLang('de', table)).toEqual({ a: 'Schwer', b: 'Rot' });
		expect(phrase('de', 'Red')).toBe('Rot');
		expect(phrase('en', 'Red')).toBe('Red');
	});

	it('translates the lists and the objects of a table, leaving its figures, its flags and its functions', () => {
		const half = (n: number) => n / 2;
		const table = { fr: { l: ['Un'], n: 1, half }, en: { l: ['One', 'Two'], n: 1, half } };
		holdDictionaries({}, { de: { One: 'Eins' } });
		expect(inLang('de', table)).toEqual({ l: ['Eins', 'Two'], n: 1, half });
		expect(inLang('fr', table)).toBe(table.fr);
		expect(inLang('en', table)).toBe(table.en);
		// The same object each time: a page may compare it.
		expect(inLang('de', table)).toBe(inLang('de', table));
	});

	it('agrees both forms of a word with the count', () => {
		const text = en['detail.zoneWarnings'];
		holdDictionaries({}, { de: { [text]: '{n} [Warnung|Warnungen] hier' } });
		expect(t('de', 'detail.zoneWarnings', { n: 1 })).toBe('1 Warnung hier');
		expect(t('de', 'detail.zoneWarnings', { n: 0 })).toBe('0 Warnungen hier');
		expect(t('de', 'detail.zoneWarnings', { n: '1 234' })).toBe('1 234 Warnungen hier');
	});
});

describe('the languages a reader is offered', () => {
	it('are French and English unless the server opens others', () => {
		openExtraLangs(undefined);
		expect(openLangs()).toEqual(['fr', 'en']);
		expect(asLang('de')).toBeNull();
		expect(langFromHeader('de-DE,en;q=0.5')).toBe('en');
	});

	it('are those of VIGIE_EXTRA_LANGS, the unknown ones left out', () => {
		openExtraLangs('NL, de,xx');
		expect(openLangs()).toEqual(['fr', 'en', 'de', 'nl']);
		expect(asLang('de-AT')).toBe('de');
		expect(asLang('es')).toBeNull();
	});

	it('are offered on a first visit, never imposed', () => {
		openExtraLangs('de,es,it,nl');
		// The page comes in the French or the English the browser reads, else in English.
		expect(langFromHeader('es-ES,fr;q=0.5')).toBe('fr');
		expect(langFromHeader('es-ES,es;q=0.9')).toBe('en');
		expect(langFromHeader('pl-PL')).toBe('fr');
		expect(offeredLang(['es-MX', 'en'])).toBe('es');
		expect(offeredLang(['pl', 'it'])).toBe('it');
		expect(offeredLang(['en-GB', 'de'])).toBeNull();
		expect(offeredLang([])).toBeNull();
	});
});

describe('what a language costs', () => {
	it('is English and its own file for its readers, nothing for the others', () => {
		expect(dictionaryUrls('fr')).toHaveLength(1);
		expect(dictionaryUrls('en')).toHaveLength(1);
		for (const lang of OTHER_LANGS) {
			const [english, own, ...rest] = dictionaryUrls(lang);
			expect(english).toBe(dictionaryUrls('en')[0]);
			expect(own).toMatch(new RegExp(`/${lang}\\.([\\w-]+\\.)?js`));
			expect(rest).toEqual([]);
		}
	});

	it('is never paid at the install of the service worker', () => {
		const files = LANGS.map((lang) => `/_app/immutable/assets/${lang}.D4f_-9aZ.js`);
		const { install, firstUse } = precachePlan(files, []);
		expect(install).toEqual(files.slice(0, 2));
		expect(firstUse).toEqual(files.slice(2));
	});
});

describe('the rules of a language', () => {
	it('knows every language', () => {
		for (const lang of LANGS) {
			expect(Intl.DateTimeFormat.supportedLocalesOf([LOCALE[lang]])).toEqual([LOCALE[lang]]);
			expect(new Set(CARDINALS[lang]).size).toBe(4);
		}
	});

	it('writes the compass with its own letters: « O » is east in German, west in Spanish', () => {
		expect(point('de', 'E')).toBe('O');
		expect(point('es', 'W')).toBe('O');
		expect(point('nl', 'SSE')).toBe('ZZO');
		expect(point('fr', 'WSW')).toBe('OSO');
		expect(point('de', 'Variable')).toBe('Variable');
		expect(point16('nl', 202.5)).toBe('ZZW');
		expect(point8('it', -45)).toBe('NO');
	});

	it('writes the figures and the percentages', () => {
		expect(decimal('de', '0.5')).toBe('0,5');
		expect(decimal('en', '0.5')).toBe('0.5');
		expect(number('nl', 1.5)).toBe('1,5');
		expect(percent('de', 30)).toBe('30\u00a0%');
		expect(percent('it', 30)).toBe('30%');
	});
});
