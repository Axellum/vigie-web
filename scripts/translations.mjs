// The languages translated from the English texts (src/lib/i18n/de.js, es.js, it.js, nl.js): what they lack, and what is
// broken in them. docs/translations.md says how they work.
//
// A missing translation is no error, unless `--complete de,es` names a language about to be opened: the site says the English
// text, and a pull request that adds or changes a text does not wait for four languages. What is an error, because it would show a wrong text: a {variable} lost or invented, a
// plural written badly, an empty text, a text held for its author's approval (HELD).
//
//   node scripts/translations.mjs                    how many texts each language lacks, and the errors (exit 1)
//   node scripts/translations.mjs --lang de          also the texts German lacks, one a line
//   node scripts/translations.mjs --json out.json    every text to translate, with its French and where it is
import { createHash } from 'node:crypto';
import { createRequire } from 'node:module';
import { existsSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, relative } from 'node:path';
import { pathToFileURL } from 'node:url';

const ts = createRequire(import.meta.url)('typescript');
const root = join(import.meta.dirname, '..');
export const LANGS = ['de', 'es', 'it', 'nl'];
/** Between the place of a text and the text itself, in the key of a translation for that place only. */
const PLACE = ' ¦ ';

/**
 * The texts a translation must not say before the site's owner approves its words (APPROVED has those done): the names and the levels of the official
 * warnings, whose sense must never drift, what limits a warning or a forecast, and what the site says of personal data.
 */
export const HELD = {
	keys: /rivacy|isclaimer|^(locate|settings|home)Note$|\.homeNote$|\.browserHelp$|whatKept$|^account\.(delete|data$)|^safety$|^level\.(?!(likely|possible|unlikely|very_unlikely)$)|^short\.(RED|ORANGE|YELLOW|GREEN)$|^(RED|ORANGE|YELLOW|GREEN)$|^warn(Red|Orange|Yellow)|^routeAlert\.warning\./,
	texts:
		/\{level\}|\b(does|do) not replace\b|\bnot for (navigation|safety)\b|\bpersonal data\b|\bconsent\b|\b(stays?|kept) in (your|this) browser\b|\bsent to (nobody|the site)\b|\bshown to nobody\b|\bnor a warning\b|\bnot a (current )?warning\b|\bdoes not mean there is none\b|\bthe site keeps\b|^official warning\b|\b(red|orange|yellow|green) (\w+ )?warnings?\b/i
};
/** The texts whose words the owner approved, by their English, with the digest of those words in each language. */
export const APPROVED = JSON.parse(readFileSync(join(import.meta.dirname, 'approved-texts.json'), 'utf-8'));
export const digest = (words) => createHash('sha256').update(words).digest('hex').slice(0, 8);
const isReserved = (text) => (text.key !== undefined && HELD.keys.test(text.key)) || HELD.texts.test(text.en);
/** Reserved, and not approved: one whose English changes since is held again. */
export const isHeld = (text) => isReserved(text) && !Object.hasOwn(APPROVED, text.en);

/** Tables written another way than `{ fr, en }`: where they are, and how a pair is read there. */
const TABLES = [
	{ file: 'src/lib/surf.ts', name: 'RULES_FR', pair: (v) => ({ en: v[0], fr: v[1] }) },
	{ file: 'src/lib/activities.ts', name: 'RULES_FR', pair: (v) => ({ en: v[0], fr: v[1] }) },
	{ file: 'src/lib/catnat.ts', name: 'CATEGORY_EN', pair: (v, key) => ({ en: v[0], fr: key }) },
	{ file: 'src/lib/stations.ts', name: 'WIND_MODELS_FR', pair: (v, key) => ({ en: key, fr: v[0] }) }
];
/** The files whose texts are `[French, English]` pairs. */
const PAIRS = ['src/lib/server/sources.ts'];

const nameOf = (p) =>
	p.name && (ts.isIdentifier(p.name) || ts.isStringLiteralLike(p.name) || ts.isNumericLiteral(p.name))
		? p.name.text
		: undefined;
const bare = (n) => {
	while (ts.isAsExpression(n) || ts.isSatisfiesExpression(n) || ts.isParenthesizedExpression(n))
		n = n.expression;
	return n;
};
/** A placeholder, a unit, a time zone, a language and an address are no words; the letter of a day is one ("3 d", "D+3"). */
const hasWords = (s) =>
	/^\{\w+\} d$|^D\+\d+$/.test(s) ||
	(!/^(https?:|\/|[a-z]{2}(-[A-Z]{2})?$|\w+\/\w+$)/.test(s) &&
		/\p{L}{2}/u.test(s.replace(/\{\w+\}/g, '').replace(/\b(UTC|min|km|mm|cm|km\/h)\b/g, '')));

/** The text a piece of code is, `'…'` or `'…' + '…'`; undefined when it is computed. */
function literal(node) {
	node = bare(node);
	if (ts.isStringLiteralLike(node)) return node.text;
	if (!ts.isBinaryExpression(node) || node.operatorToken.kind !== ts.SyntaxKind.PlusToken) return undefined;
	const [left, right] = [literal(node.left), literal(node.right)];
	return left === undefined || right === undefined ? undefined : left + right;
}

/** The words written in a piece of code, but those a dictionary or a table gives (`tr('…')`, `inLang(…)`). */
function wordsIn(node) {
	const words = [];
	const look = (n) => {
		if (ts.isCallExpression(n) && /^(t|tr|inLang|phrase|text)$/.test(n.expression.getText())) return;
		if (
			(ts.isStringLiteralLike(n) || ts.isTemplateHead(n) || ts.isTemplateMiddle(n) || ts.isTemplateTail(n)) &&
			hasWords(n.text)
		)
			words.push(n.text);
		ts.forEachChild(n, look);
	};
	look(node);
	return words;
}

/** The texts of one source file, and those that cannot be translated as they are written. */
export function textsOf(file, source) {
	const texts = [];
	const untranslatable = [];
	const at = (sf, node, from) => `${file}:${from + sf.getLineAndCharacterOfPosition(node.getStart(sf)).line}`;
	const add = (en, fr, key, where) => {
		if (hasWords(en)) texts.push({ en, ...(fr === undefined ? {} : { fr }), ...(key ? { key } : {}), where });
	};
	const read = (code, from) => {
		const sf = ts.createSourceFile('texts.ts', code, ts.ScriptTarget.Latest, true);
		/** The two sides of a table, read together. */
		const sides = (en, fr, key) => {
			en = bare(en);
			fr = fr && bare(fr);
			const where = at(sf, en, from);
			const text = literal(en);
			if (text !== undefined) return add(text, fr && literal(fr), key, where);
			if (ts.isObjectLiteralExpression(en)) {
				const french = new Map(
					fr && ts.isObjectLiteralExpression(fr) ? fr.properties.map((p) => [nameOf(p), p.initializer]) : []
				);
				for (const p of en.properties)
					if (ts.isPropertyAssignment(p)) sides(p.initializer, french.get(nameOf(p)), nameOf(p));
				return;
			}
			if (ts.isArrayLiteralExpression(en)) {
				en.elements.forEach((e, i) =>
					sides(e, fr && ts.isArrayLiteralExpression(fr) ? fr.elements[i] : undefined)
				);
				return;
			}
			if (wordsIn(en).length) untranslatable.push({ en: en.getText(sf).slice(0, 120), where });
		};
		const visit = (n) => {
			if (ts.isObjectLiteralExpression(n)) {
				const side = (k) => n.properties.find((p) => ts.isPropertyAssignment(p) && nameOf(p) === k);
				// (a table with every language, the names of the languages, is not a table of texts)
				if (side('fr') && side('en') && !side('de'))
					return sides(side('en').initializer, side('fr').initializer);
			}
			// `lang === 'fr' ? 'Pluie' : 'Rain'`, `if (lang !== 'fr') return \`…\``: English no translation can reach.
			const test = ts.isConditionalExpression(n)
				? n.condition
				: ts.isIfStatement(n)
					? n.expression
					: undefined;
			const onFrench = test && /\b(?:lang|language) ([!=])== 'fr'/.exec(test.getText(sf));
			if (onFrench) {
				const [then, other] = ts.isIfStatement(n)
					? [n.thenStatement, n.elseStatement]
					: [n.whenTrue, n.whenFalse];
				const english = onFrench[1] === '=' ? other : then;
				if (english && wordsIn(english).length)
					untranslatable.push({ en: english.getText(sf).slice(0, 120), where: at(sf, english, from) });
			}
			if (
				ts.isCallExpression(n) &&
				ts.isIdentifier(n.expression) &&
				n.expression.text === 'phrase' &&
				n.arguments[1] &&
				ts.isStringLiteralLike(n.arguments[1])
			)
				add(n.arguments[1].text, undefined, undefined, at(sf, n, from));
			if (PAIRS.includes(file) && ts.isArrayLiteralExpression(n)) {
				const [fr, en] = n.elements;
				if (n.elements.length === 2 && ts.isStringLiteralLike(fr) && ts.isStringLiteralLike(en))
					add(en.text, fr.text, undefined, at(sf, n, from));
			}
			if (ts.isVariableDeclaration(n) && n.initializer && ts.isIdentifier(n.name)) {
				const table = TABLES.find((t) => t.file === file && t.name === n.name.text);
				const object = bare(n.initializer);
				if (table && ts.isObjectLiteralExpression(object))
					for (const p of object.properties) {
						const value = bare(p.initializer);
						const words = ts.isArrayLiteralExpression(value)
							? value.elements.map((e) => e.text)
							: [value.text];
						const { en, fr } = table.pair(words, nameOf(p));
						add(en, fr, undefined, at(sf, p, from));
					}
			}
			ts.forEachChild(n, visit);
		};
		visit(sf);
	};
	if (!file.endsWith('.svelte')) read(source, 1);
	else {
		const lineAt = (index) => source.slice(0, index).split('\n').length;
		const markup = source.replace(/<(script|style)[^>]*>([\s\S]*?)<\/\1>/g, (whole, tag, code, index) => {
			if (tag === 'script') read(code, lineAt(index + whole.indexOf(code)));
			return whole.replace(/[^\n]/g, ' ');
		});
		// In the markup, only the calls: `inLang(…)` and `phrase(…)`, up to the parenthesis that closes them.
		for (const call of markup.matchAll(/\b(?:inLang|phrase)\(/g)) {
			let depth = 0;
			let end = call.index + call[0].length - 1;
			do {
				if (markup[end] === '(') depth++;
				if (markup[end] === ')') depth--;
				end++;
			} while (depth && end < markup.length);
			read(markup.slice(call.index, end), lineAt(call.index));
		}
		// A page written whole in each language: its legal words are held (HELD), the readers of the others have the English page.
		for (const block of markup.matchAll(/\{#if lang === 'fr'\}/g))
			untranslatable.push({ en: block[0].slice(0, 120), where: `${file}:${lineAt(block.index)}` });
	}
	return { texts, untranslatable };
}

/** Every text of the site written in French and English: its dictionary, then the tables of its code. */
export async function siteTexts(dir = root) {
	const load = async (lang) =>
		(await import(pathToFileURL(join(dir, `src/lib/i18n/${lang}.js`)).href)).default;
	const [fr, en] = await Promise.all([load('fr'), load('en')]);
	const texts = Object.entries(en)
		.filter(([, text]) => hasWords(text))
		.map(([key, text]) => ({ en: text, fr: fr[key], key, where: 'src/lib/i18n/en.js' }));
	const untranslatable = [];
	const files = readdirSync(join(dir, 'src'), { recursive: true, withFileTypes: true })
		.filter((f) => f.isFile() && /\.(ts|svelte)$/.test(f.name) && !/\.test\.ts$/.test(f.name))
		.map((f) => join(f.parentPath, f.name))
		.sort();
	for (const path of files) {
		const found = textsOf(relative(dir, path).replaceAll('\\', '/'), readFileSync(path, 'utf-8'));
		texts.push(...found.texts);
		untranslatable.push(...found.untranslatable);
	}
	return { texts, untranslatable };
}

/** The spaces a text starts and ends with: it is joined to others by them (" and "). */
const edges = (s) => `${/^\s*/.exec(s)[0]}|${/\s*$/.exec(s)[0]}`;
const variables = (text) => [...new Set(text.match(/\{\w+\}/g) ?? [])].sort().join(' ');

/** What is wrong in the translations of a language: one sentence a fault. */
export function faults(translations, texts, lang) {
	const held = new Set(texts.filter(isHeld).map((t) => t.en));
	const found = [];
	for (const [key, said] of Object.entries(translations)) {
		const cut = key.indexOf(PLACE);
		const place = cut < 0 ? undefined : key.slice(0, cut);
		const english = cut < 0 ? key : key.slice(cut + PLACE.length);
		const fault = (what) => found.push(`${JSON.stringify(key)}: ${what}`);
		if (typeof said !== 'string' || !said.trim()) {
			fault('empty');
			continue;
		}
		if (variables(english) !== variables(said))
			fault(`its variables are "${variables(said)}", the English text has "${variables(english)}"`);
		if (edges(english) !== edges(said)) fault('the spaces at its ends are not those of the English text');
		if (/[[\]]/.test(said.replace(/\[[^[\]|]*\|[^[\]|]*\]/g, '')) && !/[[\]]/.test(english))
			fault('a plural is written [one|many]');
		if (/\[[^\]]*\|/.test(said) && !/\{(n|count)\}/.test(english) && !/\([sx]\)/.test(english))
			fault('a plural without a count ({n} or {count}) in the English text');
		if (place === undefined ? held.has(english) : isHeld({ en: english, key: place }))
			fault('held: its words wait for approval (docs/translations.md)');
		const approved = lang && Object.hasOwn(APPROVED, english) && APPROVED[english][lang];
		if (
			approved &&
			(place === undefined || isReserved({ en: english, key: place })) &&
			approved !== digest(said)
		)
			fault(`not the words approved (docs/translations.md): their digest is ${digest(said)}`);
	}
	return found;
}

/** The texts a language lacks (the held ones are not asked for), and its translations no text of the site uses any more. */
export function coverage(translations, texts) {
	const asked = texts.filter((t) => !isHeld(t));
	const has = (t) =>
		(t.key !== undefined && `${t.key}${PLACE}${t.en}` in translations) || t.en in translations;
	const known = new Set(
		texts.flatMap((t) => [t.en, ...(t.key === undefined ? [] : [`${t.key}${PLACE}${t.en}`])])
	);
	return {
		total: new Set(asked.map((t) => t.en)).size,
		missing: [...new Map(asked.filter((t) => !has(t)).map((t) => [t.en, t])).values()],
		unused: Object.keys(translations).filter((k) => !known.has(k))
	};
}

/** The English texts said in several ways in French: one translation may not suit all their places. */
export function ambiguous(texts) {
	const ways = new Map();
	for (const t of texts) if (t.fr !== undefined) ways.set(t.en, (ways.get(t.en) ?? new Set()).add(t.fr));
	return [...ways].filter(([, french]) => french.size > 1).map(([en, french]) => ({ en, fr: [...french] }));
}

async function main(args) {
	const option = (name) => (args.includes(name) ? args[args.indexOf(name) + 1] : undefined);
	const { texts, untranslatable } = await siteTexts();
	const out = option('--json');
	if (out) {
		const held = texts.filter(isHeld);
		const open = texts.filter((t) => !isHeld(t));
		writeFileSync(
			out,
			JSON.stringify({ texts: open, held, untranslatable, ambiguous: ambiguous(open) }, null, 1)
		);
	}
	const shown = option('--lang');
	// The languages about to be opened: one of them that lacks a text is an error (docs/translations.md, "Opening a language").
	const opening = args.includes('--complete') ? (option('--complete') ?? '').split(',') : [];
	for (const lang of opening) if (!LANGS.includes(lang)) throw new Error(`--complete: no language ${lang}`);
	let wrong = 0;
	for (const lang of LANGS) {
		const path = join(root, `src/lib/i18n/${lang}.js`);
		if (!existsSync(path)) continue;
		const translations = (await import(pathToFileURL(path).href)).default;
		const { total, missing, unused } = coverage(translations, texts);
		const bad = faults(translations, texts, lang);
		if (opening.includes(lang))
			for (const t of missing) bad.push(`${t.where}  no words for ${JSON.stringify(t.en)}`);
		wrong += bad.length;
		console.log(
			`${lang}: ${total - missing.length} of ${total} texts, ${missing.length} said in English, ${unused.length} unused`
		);
		for (const fault of bad) console.error(`  ERROR ${fault}`);
		if (shown === lang) {
			for (const t of missing) console.log(`  ${t.where}  ${JSON.stringify(t.en)}`);
			for (const key of unused) console.log(`  unused  ${JSON.stringify(key)}`);
		}
	}
	console.log(
		`${new Set(texts.filter(isHeld).map((t) => t.en)).size} texts held for approval, in English in these languages`
	);
	if (untranslatable.length) {
		console.log(`${untranslatable.length} texts built in the code, which no translation can reach:`);
		for (const t of untranslatable) console.log(`  ${t.where}  ${t.en.replaceAll(/\s+/g, ' ')}`);
	}
	if (wrong) process.exitCode = 1;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href)
	await main(process.argv.slice(2));
