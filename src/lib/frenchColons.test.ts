import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';
import { describe, expect, it } from 'vitest';

// French puts a no-break space before « : » and « ; » (`t()` does it for the dictionary, `frenchSpaces` in i18n.ts). A text
// written in the markup of a page or a component, out of the dictionary, writes it itself (`&nbsp;`): an ordinary space there
// lets the sign go alone to the next line. English puts no space before them, so a space before « : » or « ; » in the markup is
// French. A sign glued to an expression (`{tr('x')}: …`) follows a text of either language: it is `{colon(lang)}`, which
// writes it as that language does. The {…} expressions, <script>, <style> and comments are code, not text: they are left out.

const SRC = join(process.cwd(), 'src');

/**
 * The markup of a .svelte file: <script>, <style> and comments blanked out, the {…} expressions turned into a mark (\u0001)
 * that is not white space, every character kept where it was.
 */
function markupOf(source: string): string {
	const blank = (s: string) => s.replace(/[^\n]/g, ' ');
	const text = source
		.replace(/<script[^>]*>[\s\S]*?<\/script>/g, blank)
		.replace(/<style[^>]*>[\s\S]*?<\/style>/g, blank)
		.replace(/<!--[\s\S]*?-->/g, blank);
	let out = '';
	let depth = 0;
	for (const c of text) {
		if (c === '{') {
			depth++;
			out += '\u0001';
		} else if (c === '}' && depth > 0) {
			depth--;
			out += '\u0001';
		} else out += depth > 0 && c !== '\n' ? '\u0001' : c;
	}
	return out;
}

/**
 * The lines of a .svelte file where « : » or « ; » ends a word of the markup after ordinary white space (the end of a line
 * included: the sign at the start of the next line is as far from its word), or is glued to an expression. A no-break space,
 * written or `&nbsp;`, is not white space here.
 */
function breakingColons(source: string): { line: number; text: string }[] {
	const markup = markupOf(source);
	const lines = source.split('\n');
	return [...markup.matchAll(/(?:\S[ \t\r\n]+|\u0001)[:;](?=[ \t\r\n]|$|<)/g)].map((m) => {
		const line = markup.slice(0, m.index + m[0].length).split('\n').length;
		return { line, text: lines[line - 1].trim() };
	});
}

const files = (dir: string): string[] =>
	readdirSync(dir).flatMap((name) => {
		const path = join(dir, name);
		return statSync(path).isDirectory() ? files(path) : name.endsWith('.svelte') ? [path] : [];
	});

describe('the « : » and « ; » written in the markup', () => {
	it('are found in text, not in code', () => {
		const source = [
			'<script>const a = b ? c : d;</script>',
			'<p>Contact : <a href="x">x</a></p>',
			"<p>{ok ? tr('a') : tr('b')}</p>",
			'<p>Éditeur&nbsp;: Vigie&nbsp;; le reste</p>',
			"<p>Dans l'ordre :</p>",
			'<style>.a { color: red; }</style>',
			'<!-- Note : rien -->',
			'<p>Source ; suite</p>',
			'<p>Ses blocs',
			'	: une carte</p>',
			'<p>Déjà\u00a0: insécable</p>',
			"<p>{tr('now')}: {value}</p>",
			"<p>{tr('now')}{colon(lang)} {value}</p>",
			'<p>Contact: in English</p>',
			'<p>{h}:{m}</p>'
		].join('\n');
		expect(breakingColons(source).map((l) => l.line)).toEqual([2, 5, 8, 10, 12]);
	});

	it('have their no-break space, or go through colon(), in every page and component', () => {
		const found = files(SRC).flatMap((file) =>
			breakingColons(readFileSync(file, 'utf8')).map(
				(l) => `${relative(SRC, file).replace(/\\/g, '/')}:${l.line}: ${l.text}`
			)
		);
		expect(found).toEqual([]);
	});
});
