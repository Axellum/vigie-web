// Tests of scripts/translations.mjs, and of the translations themselves: node --test scripts/ (no network, no browser).
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { readdirSync } from 'node:fs';
import { join } from 'node:path';
import { test } from 'node:test';
import { APPROVED, LANGS, ambiguous, coverage, faults, isHeld, siteTexts, textsOf } from './translations.mjs';

const i18n = join(import.meta.dirname, '../src/lib/i18n');
const site = await siteTexts();

for (const lang of LANGS)
	test(`the ${lang} translations hold nothing broken (a missing one is no fault)`, async () => {
		const { default: translations } = await import(`../src/lib/i18n/${lang}.js`);
		assert.deepEqual(faults(translations, site.texts, lang), []);
	});

test('every translated language is checked', () => {
	const files = readdirSync(i18n).map((f) => f.replace(/\.js$/, ''));
	assert.deepEqual(files.sort(), ['en', 'fr', ...LANGS].sort());
});

test('the texts of the dictionary and of the tables are found, with their place', () => {
	const has = (en) => site.texts.find((t) => t.en === en);
	assert.equal(has('Skip to content')?.key, 'nav.skip');
	assert.ok(site.texts.length > 3000);
	assert.ok(site.texts.some((t) => t.where.startsWith('src/lib/sea/text.ts')));
	assert.ok(site.texts.some((t) => t.where.startsWith('src/lib/server/sources.ts')));
});

test('a component is read in its script and in its markup', () => {
	const { texts, untranslatable } = textsOf(
		'src/A.svelte',
		`<script lang="ts">
	const TEXT = { fr: { a: 'Pluie', b: ['Un', 'Deux'] }, en: { a: 'Rain', b: ['One', 'Two'] } };
	const far = (n: number) => (lang === 'fr' ? \`à \${n} km d'ici\` : \`\${n} km from here\`);
</script>
<p title="x">{inLang(lang, { fr: 'Vent (moyen)', en: 'Wind (mean)' })}</p>
{phrase(lang, 'at {name}')}`
	);
	assert.deepEqual(texts, [
		{ en: 'Rain', fr: 'Pluie', key: 'a', where: 'src/A.svelte:2' },
		{ en: 'One', fr: 'Un', where: 'src/A.svelte:2' },
		{ en: 'Two', fr: 'Deux', where: 'src/A.svelte:2' },
		{ en: 'Wind (mean)', fr: 'Vent (moyen)', where: 'src/A.svelte:5' },
		{ en: 'at {name}', where: 'src/A.svelte:6' }
	]);
	assert.equal(untranslatable.length, 1);
	assert.equal(untranslatable[0].where, 'src/A.svelte:3');
});

test('a lost or invented variable, a bad plural and an empty text are faults', () => {
	const texts = [{ en: '{n} day(s)' }, { en: 'Rain' }, { en: 'at {name}' }];
	assert.deepEqual(
		faults({ '{n} day(s)': '{n} [Tag|Tage]', Rain: 'Regen', 'at {name}': 'in {name}' }, texts),
		[]
	);
	assert.match(faults({ 'at {name}': 'in Name' }, texts)[0], /variables/);
	assert.match(faults({ Rain: '{x} Regen' }, texts)[0], /variables/);
	assert.match(faults({ '{n} day(s)': '{n} [Tage]' }, texts)[0], /plural/);
	assert.match(faults({ Rain: '[Regen|Regen]' }, texts)[0], /without a count/);
	assert.match(faults({ Rain: ' ' }, texts)[0], /empty/);
	assert.match(faults({ ' and ': ' und' }, texts)[0], /spaces/);
});

test('a held text is refused, but not the same word at another place', () => {
	const texts = [
		{ en: 'Violet', key: 'level.RED' },
		{ en: 'Violet', key: 'ski.pistes.difficulty.intermediate' }
	];
	assert.ok(isHeld(texts[0]));
	assert.ok(!isHeld(texts[1]));
	assert.match(faults({ Violet: 'Violett' }, texts)[0], /held/);
	assert.match(faults({ 'level.RED ¦ Violet': 'Violett' }, texts)[0], /held/);
	assert.deepEqual(faults({ 'ski.pistes.difficulty.intermediate ¦ Violet': 'Violett' }, texts), []);
});

test('an approved text is held again when its English changes, and its words cannot change without a word', () => {
	const [en, words] = Object.entries(APPROVED).find(([text]) => /\{level\} warning: /.test(text));
	assert.ok(!isHeld({ en }));
	assert.ok(isHeld({ en: `${en} Now.` }));
	assert.match(words.de, /^[0-9a-f]{8}$/);
	assert.match(faults({ [en]: en }, [{ en }], 'de')[0], /not the words approved/);
	assert.match(faults({ Red: 'Grün' }, [{ en: 'Red', key: 'level.RED' }], 'de')[0], /not the words approved/);
	assert.deepEqual(faults({ 'ski.pistes.difficulty.intermediate ¦ Red': 'Rote' }, [{ en: 'Red' }], 'de'), []);
});

test('what a language lacks is listed, without the held texts, with what it no longer needs', () => {
	const texts = [
		{ en: 'Rain', fr: 'Pluie' },
		{ en: 'Wind', fr: 'Vent', key: 'w.wind' },
		{ en: 'Privacy, in new words', key: 'nav.privacy' },
		{ en: 'Rain', fr: 'Averse' }
	];
	const { total, missing, unused } = coverage({ 'w.wind ¦ Wind': 'Wind', Sun: 'Sonne' }, texts);
	assert.equal(total, 2);
	assert.deepEqual(
		missing.map((t) => t.en),
		['Rain']
	);
	assert.deepEqual(unused, ['Sun']);
	assert.deepEqual(ambiguous(texts), [{ en: 'Rain', fr: ['Pluie', 'Averse'] }]);
});

test('a language about to be opened lacks nothing, or the check of --complete fails', () => {
	const said = (...args) =>
		spawnSync(process.execPath, [join(import.meta.dirname, 'translations.mjs'), ...args], {
			encoding: 'utf-8'
		});
	const { stdout, stderr, status } = said('--complete', 'de');
	const lacks = Number(/^de: .* texts, (\d+) said in English/m.exec(stdout)[1]);
	assert.equal(stderr.split('\n').filter((line) => line.includes('no words for')).length, lacks);
	assert.equal(status === 0, lacks === 0);
	assert.notEqual(said('--complete', 'xx').status, 0);
	assert.notEqual(said('--complete').status, 0);
});
