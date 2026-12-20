// Tests of scripts/ci-scope.mjs: node --test scripts/ (no network, no browser).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { needsEndToEnd, outsideEndToEnd } from './ci-scope.mjs';

test('the Android app and the documentation are outside the end-to-end tests', () => {
	for (const path of [
		'android/app/src/main/res/values/strings.xml',
		'android/build.gradle.kts',
		'docs/configuration.md',
		'docs/images/map.png',
		'changelog.d/some-change.fixed.md',
		'README.md',
		'AGENTS.md',
		'deploy/vps/README.md'
	])
		assert.equal(outsideEndToEnd(path), true, path);
});

test('the site, its tests, its build and the CI are inside them', () => {
	for (const path of [
		'src/routes/+page.svelte',
		'src/lib/i18n.ts',
		'static/manifest.webmanifest',
		'e2e/site.spec.ts',
		'e2e/fixtures/grid-nodes.json',
		'playwright.config.ts',
		'package.json',
		'package-lock.json',
		'.github/workflows/ci.yml',
		'scripts/ci-scope.mjs',
		'deploy/vps/Caddyfile',
		// A Markdown file where the site or its tests could read or serve it.
		'src/lib/notes.md',
		'static/notes.md',
		'e2e/fixtures/README.md',
		// A folder whose name only starts like one outside.
		'androidish/file.ts',
		'docs.ts'
	])
		assert.equal(outsideEndToEnd(path), false, path);
});

test('the end-to-end tests are skipped only when every change is outside them', () => {
	assert.equal(needsEndToEnd(['android/app/build.gradle.kts', 'changelog.d/x.fixed.md']), false);
	assert.equal(needsEndToEnd(['docs/tv.md', 'README.md']), false);
	assert.equal(needsEndToEnd(['android/app/build.gradle.kts', 'src/lib/i18n.ts']), true);
	assert.equal(needsEndToEnd(['README.md', '.github/workflows/ci.yml']), true);
});

test('an empty or unknown list of changes runs them', () => {
	assert.equal(needsEndToEnd([]), true);
	assert.equal(needsEndToEnd(null), true);
	assert.equal(needsEndToEnd(undefined), true);
});
