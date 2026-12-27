// The site's own texts, in French and English: one dictionary a language, src/lib/i18n/fr.js and en.js. Official warning
// texts are never here: they are shown as the issuer wrote them.
//
// The server holds both dictionaries from its start (src/lib/server/dictionaries.ts): a page, a television screen or a
// notification may be in either language. A browser gets only the one of its page: the page preloads it with its own code
// (`%vigie.dictionary%` in src/app.html, filled by src/hooks.server.ts) and starts once it is ready (loadLang, in
// src/routes/+layout.ts); the other one comes only if the visit changes language without leaving the page (the settings of
// an account).
import type fr from './i18n/fr.js';
// The address of each dictionary as a file of the build, the same for the server (which preloads it) and the browser
// (which imports it): a plain module, kept as written, whose name changes with its content.
import frUrl from './i18n/fr.js?url';
import enUrl from './i18n/en.js?url';

export type Lang = 'fr' | 'en';
export const LANGS: Lang[] = ['fr', 'en'];

export function asLang(value: string | null | undefined): Lang | null {
	const v = (value ?? '').toLowerCase().slice(0, 2);
	return v === 'fr' || v === 'en' ? v : null;
}

/** The first supported language of an Accept-Language header, French by default. */
export function langFromHeader(header: string | null): Lang {
	for (const part of (header ?? '').split(',')) {
		const lang = asLang(part.trim());
		if (lang) return lang;
	}
	return 'fr';
}

export type Key = keyof typeof fr;
type Dictionary = Record<Key, string>;

const URLS: Record<Lang, string> = { fr: frUrl, en: enUrl };
const DICTS: Partial<Record<Lang, Dictionary>> = {};

/** Holds dictionaries at once: the server's two, from its start (src/lib/server/dictionaries.ts). */
export function holdDictionaries(dictionaries: Partial<Record<Lang, Dictionary>>): void {
	Object.assign(DICTS, dictionaries);
}

/** Where the dictionary of a language is served, for the page to preload it with its code. */
export function dictionaryUrl(lang: Lang): string {
	return URLS[lang];
}

const loading = new Map<Lang, Promise<void>>();

/**
 * Makes the dictionary of a language ready: at once where it is (the server has both), else by importing it once in the
 * browser (the page preloaded it). Fails as an import does; the next call tries again.
 */
export function loadLang(lang: Lang): Promise<void> {
	if (DICTS[lang]) return Promise.resolve();
	if (typeof document === 'undefined')
		return Promise.reject(new Error(`No ${lang} dictionary: the server holds both from its start`));
	let load = loading.get(lang);
	if (!load) {
		// Made absolute against the page: `import()` would read a relative address against this module.
		const url = new URL(URLS[lang], document.baseURI).href;
		load = import(/* @vite-ignore */ url).then(
			(module: { default: Dictionary }) => {
				DICTS[lang] = module.default;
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
 *  English). Without a count, the text as it is. */
export function agreed(lang: Lang, text: string, n: number | null | undefined): string {
	if (n == null || !/\([sx]\)/.test(text)) return text;
	const one = lang === 'fr' ? n < 2 : n === 1;
	return text.replace(/\(([sx])\)/g, one ? '' : '$1');
}

export function t(lang: Lang, key: Key, params: Record<string, string | number> = {}): string {
	// The French text where a language has none; the key itself only if no dictionary is ready, which loadLang prevents.
	const own = DICTS[lang]?.[key];
	const text = own ?? DICTS.fr?.[key] ?? key;
	// French text gets its no-break spaces before its parameters go in: a parameter (a place's name, an issuer's words) is
	// never changed.
	const typeset = lang === 'fr' || own === undefined ? frenchSpaces(text) : text;
	const said = agreed(own === undefined ? 'fr' : lang, typeset, countOf(params));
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
	const dictionary = DICTS[lang] ?? DICTS.fr;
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
