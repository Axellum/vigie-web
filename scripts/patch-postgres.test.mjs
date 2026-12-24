// Tests of scripts/patch-postgres.mjs: node --test scripts/ (no network). They need the installed packages.
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { cpSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { EDITS, patchPostgres } from './patch-postgres.mjs';

const INSTALLED = join(import.meta.dirname, '..', 'node_modules', 'postgres');
const FILES = [...new Set(EDITS.map((e) => e.file))];
const read = (dir) => FILES.map((file) => readFileSync(join(dir, file), 'utf-8'));

/** A copy of the installed driver as it is published, for the time of a test. */
function published(t) {
	const dir = mkdtempSync(join(tmpdir(), 'vigie-postgres-'));
	t.after(() => rmSync(dir, { recursive: true, force: true }));
	cpSync(INSTALLED, dir, { recursive: true });
	for (const { file, before, after } of EDITS) {
		const text = readFileSync(join(dir, file), 'utf-8');
		assert.ok(text.includes(after), `npm ci did not correct ${file}`);
		writeFileSync(
			join(dir, file),
			text.replace(after, () => before)
		);
	}
	return dir;
}

test('the installed driver is corrected, and correcting it again changes nothing', () => {
	const installed = read(INSTALLED);
	assert.equal(patchPostgres(INSTALLED), 0);
	assert.deepEqual(read(INSTALLED), installed);
});

test('the published driver gets every correction', (t) => {
	const dir = published(t);
	assert.notDeepEqual(read(dir), read(INSTALLED));
	assert.equal(patchPostgres(dir), EDITS.length);
	assert.deepEqual(read(dir), read(INSTALLED));
});

test('the check counts what is missing and writes nothing', (t) => {
	const dir = published(t);
	const before = read(dir);
	assert.equal(patchPostgres(dir, { write: false }), EDITS.length);
	assert.deepEqual(read(dir), before);
	assert.equal(patchPostgres(INSTALLED, { write: false }), 0);
});

test('--check, the command of the image, refuses the published driver and accepts the corrected one', (t) => {
	const root = mkdtempSync(join(tmpdir(), 'vigie-image-'));
	t.after(() => rmSync(root, { recursive: true, force: true }));
	const script = join(root, 'scripts', 'patch-postgres.mjs');
	mkdirSync(join(root, 'scripts'));
	cpSync(join(import.meta.dirname, 'patch-postgres.mjs'), script);
	cpSync(published(t), join(root, 'node_modules', 'postgres'), { recursive: true });
	const run = (option) => spawnSync(process.execPath, [script, option], { encoding: 'utf-8' });

	const refused = run('--check');
	assert.equal(refused.status, 1);
	assert.match(refused.stderr, /6 of 6 corrections missing/);

	assert.equal(run('--install').status, 0);
	const accepted = run('--check');
	assert.equal(accepted.status, 0);
	assert.match(accepted.stdout, /: corrected/);
});

test('a text that is not there any more stops the installation, and nothing is written', (t) => {
	const dir = published(t);
	const last = EDITS[EDITS.length - 1];
	const file = join(dir, last.file);
	writeFileSync(file, readFileSync(file, 'utf-8').replace(last.before, '\n'));
	const before = read(dir);
	assert.throws(() => patchPostgres(dir), /does not hold once the text to correct/);
	assert.deepEqual(read(dir), before);
});

test('another version of the driver stops the installation', (t) => {
	const dir = published(t);
	const manifest = join(dir, 'package.json');
	writeFileSync(
		manifest,
		JSON.stringify({ ...JSON.parse(readFileSync(manifest, 'utf-8')), version: '4.3.0' })
	);
	assert.throws(() => patchPostgres(dir), /postgres 4\.3\.0 is installed/);
});
