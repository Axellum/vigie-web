// The site's own texts, in French and English: one dictionary a language, src/lib/i18n/fr.js and en.js. Official warning
// texts are never here: they are shown as the issuer wrote them.
//
// The server holds every dictionary from its start (src/lib/server/dictionaries.ts): a page, a television screen or a
// notification may be in any language. A browser gets only what its page needs: the page preloads it with its own code
// (`%vigie.dictionary%` in src/app.html, filled by src/hooks.server.ts) and starts once it is ready (loadLang, in
// src/routes/+layout.ts); another one comes only if the visit changes language without leaving the page (the settings of
// an account).
//
// French and English are written with the code. The other languages (docs/translations.md) are translated from the English
// text, which is their key, as in gettext: src/lib/i18n/de.js says `'Light rain': 'Leichter Regen'`. A text that has no
// translation yet, or whose English changed since, is said in English: a pull request that adds or changes a text never
// waits for them. `npm run translations` lists what is missing.
import type fr from './i18n/fr.js';
// The address of each dictionary as a file of the build, the same for the server (which preloads it) and the browser
// (which imports it): a plain module, kept as written, whose name changes with its content.
import frUrl from './i18n/fr.js?url';
import enUrl from './i18n/en.js?url';
// Never written into the code, however small: the page asks for it by its address.
import deUrl from './i18n/de.js?url&no-inline';
import esUrl from './i18n/es.js?url&no-inline';
import itUrl from './i18n/it.js?url&no-inline';
import nlUrl from './i18n/nl.js?url&no-inline';

/** The languages every text is written in, with the code. */
export type BaseLang = 'fr' | 'en';
/** The languages translated from the English texts. */
export type OtherLang = 'de' | 'es' | 'it' | 'nl';
export type Lang = BaseLang | OtherLang;
export const OTHER_LANGS: readonly OtherLang[] = ['de', 'es', 'it', 'nl'];
/** Every language the code knows; a reader is offered the open ones (`openLangs`). */
export const LANGS: readonly Lang[] = ['fr', 'en', ...OTHER_LANGS];
/** The name of a language, in that language. */
export const LANG_NAMES: Record<Lang, string> = {
	fr: 'Français',
	en: 'English',
	de: 'Deutsch',
	es: 'Español',
	it: 'Italiano',
	nl: 'Nederlands'
};

/** Whether a language is translated from the English texts. */
export const isTranslated = (lang: Lang): lang is OtherLang => !isBase(lang);

const isBase = (lang: Lang): lang is BaseLang => lang === 'fr' || lang === 'en';

let open: readonly Lang[] = ['fr', 'en'];
/** The languages offered here: French and English, and those the server opens (`VIGIE_EXTRA_LANGS`). */
export const openLangs = (): readonly Lang[] => open;
/** Opens languages beside French and English, by their codes; a code the site does not know is left out. */
export function setOpenLangs(codes: readonly string[]): void {
	open = LANGS.filter((lang) => isBase(lang) || codes.includes(lang));
}

/** The open language a tag names (« en-GB » is English), or null. */
export function asLang(value: string | null | undefined): Lang | null {
	const v = (value ?? '').trim().toLowerCase().split(/[-_;]/)[0];
	return open.find((lang) => lang === v) ?? null;
}

/**
 * The language of a first visit from an Accept-Language header: the first of French and English in it. A translated language is
 * never imposed: the page offers it (`offeredLang`). A browser that reads neither has English when it reads an open one, else
 * French.
 */
export function langFromHeader(header: string | null): BaseLang {
	const read = (header ?? '').split(',').map(asLang);
	return read.find((lang) => lang === 'fr' || lang === 'en') ?? (read.some(Boolean) ? 'en' : 'fr');
}

/** The open translated language a browser reads before any other open one, or null: the one to offer on a first visit. */
export function offeredLang(languages: readonly string[]): OtherLang | null {
	const first = languages.map(asLang).find(Boolean);
	return first && !isBase(first) ? first : null;
}

export type Key = keyof typeof fr;
type Dictionary = Record<Key, string>;
/** The translations of a language: an English text, or `<key> ¦ <English text>` for one place only → its words. */
export type Translations = Readonly<Record<string, string>>;

const URLS: Record<Lang, string> = { fr: frUrl, en: enUrl, de: deUrl, es: esUrl, it: itUrl, nl: nlUrl };
const DICTS: Partial<Record<BaseLang, Dictionary>> = {};
const TRANSLATIONS: Partial<Record<OtherLang, Translations>> = {};

/** Holds dictionaries at once: the server's, from its start (src/lib/server/dictionaries.ts). */
export function holdDictionaries(
	dictionaries: Partial<Record<BaseLang, Dictionary>>,
	translations: Partial<Record<OtherLang, Translations>> = {}
): void {
	Object.assign(DICTS, dictionaries);
	for (const lang of OTHER_LANGS) if (translations[lang]) holdTranslations(lang, translations[lang]);
}

function holdTranslations(lang: OtherLang, translations: Translations): void {
	TRANSLATIONS[lang] = translations;
	tables[lang] = new WeakMap();
}

/** Where what a page in a language needs is served, for the page to preload it with its code: its dictionary, after the
 *  English one for a language translated from it. */
export function dictionaryUrls(lang: Lang): string[] {
	return isBase(lang) ? [URLS[lang]] : [URLS.en, URLS[lang]];
}

const loading = new Map<Lang, Promise<void>>();

/**
 * Makes the dictionary of a language ready: at once where it is (the server has them all), else by importing it once in the
 * browser (the page preloaded it). Fails as an import does; the next call tries again.
 */
export function loadLang(lang: Lang): Promise<void> {
	if (isBase(lang)) return loadOne(lang);
	return Promise.all([loadOne('en'), loadOne(lang)]).then(() => undefined);
}

function loadOne(lang: Lang): Promise<void> {
	if (isBase(lang) ? DICTS[lang] : TRANSLATIONS[lang]) return Promise.resolve();
	if (typeof document === 'undefined')
		return Promise.reject(new Error(`No ${lang} dictionary: the server holds them all from its start`));
	let load = loading.get(lang);
	if (!load) {
		// Made absolute against the page: `import()` would read a relative address against this module.
		const url = new URL(URLS[lang], document.baseURI).href;
		load = import(/* @vite-ignore */ url).then(
			(module: { default: Dictionary }) => {
				if (isBase(lang)) DICTS[lang] = module.default;
				else holdTranslations(lang, module.default);
			},
			(e: unknown) => {
				loading.delete(lang);
				throw e;
			}
		);
		loading.set(lang, load);
	}
	return load;
}

/** The words of an English text in a translated language, for its place (`key`) first; undefined without a translation. */
function translated(lang: OtherLang, english: string, key?: string): string | undefined {
	const words = TRANSLATIONS[lang];
	return (key !== undefined ? words?.[`${key} ¦ ${english}`] : undefined) ?? words?.[english];
}

/** An English text of the code or of the API in the reader's language when it has a translation, else as it is (French is
 *  the caller's: this knows the translated languages only). */
export function phrase(lang: Lang, english: string, key?: string): string {
	return isBase(lang) ? english : (translated(lang, english, key) ?? english);
}

/** The tables of texts already translated, by their English side: each is done once a language. */
const tables: Partial<Record<OtherLang, WeakMap<object, unknown>>> = {};

/**
 * The side of a table of texts for a language: `inLang(lang, TEXT)` is `TEXT.fr`, `TEXT.en`, or the English side with every
 * text that has a translation replaced by it. A table is a text, a list or an object of texts, `{ fr, en }`. Texts with
 * figures or names in them are written with `{placeholders}`, filled after: a text already filled cannot be looked up.
 */
export function inLang<F, E>(lang: Lang, table: { readonly fr: F; readonly en: E }): F | E {
	return isBase(lang) ? table[lang] : (translateDeep(lang, table.en) as E);
}

function translateDeep(lang: OtherLang, value: unknown, key?: string): unknown {
	if (typeof value === 'string') return translated(lang, value, key) ?? value;
	if (!value || typeof value !== 'object') return value;
	const kept = tables[lang]?.get(value);
	if (kept) return kept;
	const done = Array.isArray(value)
		? value.map((item) => translateDeep(lang, item))
		: Object.fromEntries(Object.entries(value).map(([k, item]) => [k, translateDeep(lang, item, k)]));
	tables[lang]?.set(value, done);
	return done;
}

/**
 * French typography: the space before « : ; ! ? % » and the spaces inside « » never break the line (« 30 % » is never cut
 * after its number). Only a space before a mark that ends a word, so that « ajouter ?theme=night » is left as it is.
 */
const FRENCH_SPACE = / (?=[:;!?%»](?:$|[\s.,;:!?)»'’"\]}]))|(?<=«) /g;
const frenchTexts = new Map<string, string>();

/** A French text of the dictionary with its no-break spaces, done once per text (the dictionary is the bound of the map). */
export function frenchSpaces(text: string): string {
	let done = frenchTexts.get(text);
	if (done === undefined) {
		done = text.replace(FRENCH_SPACE, '\u00a0');
		frenchTexts.set(text, done);
	}
	return done;
}

/** A count as a text gives it (`n` or `count`, a number or one already written, « 1 234 »); null when it has none. */
function countOf(params: Record<string, string | number>): number | null {
	const count = params.n ?? params.count;
	const n =
		typeof count === 'string' && /^\d[\d\s,.]*$/.test(count) ? Number(count.replace(/\D/g, '')) : count;
	return typeof n === 'number' ? n : null;
}

/** « {n} vigilance(s) », « {gap} niveau(x) » agreed with the count: « 1 vigilance », « 3 vigilances » (0 is singular in French, plural in
 *  the other languages). A translation writes both words, `{n} [Warnung|Warnungen]`. Without a count, the text as it is (its
 *  plural for a translation). */
export function agreed(lang: Lang, text: string, n: number | null | undefined): string {
	const one = n != null && (lang === 'fr' ? n < 2 : n === 1);
	const said = isBase(lang) ? text : text.replace(/\[([^[\]|]*)\|([^[\]|]*)\]/g, one ? '$1' : '$2');
	if (n == null || !/\([sx]\)/.test(said)) return said;
	return said.replace(/\(([sx])\)/g, one ? '' : '$1');
}

export function t(lang: Lang, key: Key, params: Record<string, string | number> = {}): string {
	return fill(textOf(lang, key), params);
}

/** The text of a key: a language without one has the English text, English the French one; the key itself only if no
 *  dictionary is ready, which loadLang prevents. */
function textOf(lang: Lang, key: Key): { text: string; lang: Lang } {
	if (lang !== 'fr') {
		const english = DICTS.en?.[key];
		if (english !== undefined) return { text: phrase(lang, english, key), lang };
	}
	return { text: DICTS.fr?.[key] ?? key, lang: 'fr' };
}

function fill(
	{ text, lang: written }: { text: string; lang: Lang },
	params: Record<string, string | number>
): string {
	// French text gets its no-break spaces before its parameters go in: a parameter (a place's name, an issuer's words) is
	// never changed.
	const typeset = written === 'fr' ? frenchSpaces(text) : text;
	const said = agreed(written, typeset, countOf(params));
	return said.replace(/\{(\w+)\}/g, (_, name: string) => String(params[name] ?? `{${name}}`));
}

/** « : » after a label written in the markup (`{label}{colon(lang)} {value}`), as its language writes it (`sep.colon`). */
export function colon(lang: Lang): string {
	return t(lang, 'sep.colon');
}

/** Translator for one language, for components: `const tr = translator(lang)`. */
export function translator(lang: Lang) {
	return (key: Key, params?: Record<string, string | number>) => t(lang, key, params);
}

/** A label for a key that may not be in the dictionaries (a new category from the API): the raw value. */
export function tOr(lang: Lang, key: string, fallback: string): string {
	// Both dictionaries have the same keys (en.js is checked against fr.js): the one that is ready tells.
	const dictionary = DICTS[lang === 'fr' ? 'fr' : 'en'] ?? DICTS.fr;
	return dictionary && key in dictionary ? t(lang, key as Key) : fallback;
}

/** The country's name in the reader's language (from the browser's or Node's own data). */
export function countryName(lang: Lang, cc: string): string {
	try {
		return new Intl.DisplayNames([lang], { type: 'region' }).of(cc.toUpperCase()) ?? cc.toUpperCase();
	} catch {
		return cc.toUpperCase();
	}
}
