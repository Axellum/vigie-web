// What the workflows promise about drafts and required checks: node --test scripts/ (no network).
// GitHub counts a skipped job as passed for a required check. On a draft the long jobs are skipped, so none of them may
// then carry a required name: the check has to be missing until the pull request is ready and everything has run.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';

/** The names the branch protection of main asks for (GitHub settings), but the secret scan, which always runs. */
const REQUIRED = [
	'Types, format, unit and end-to-end tests',
	'Container image builds and serves',
	'Caddy of the rented server builds and accepts its Caddyfile'
];
const DRAFT = 'github.event.pull_request.draft';

const read = (name) =>
	readFileSync(new URL(`../.github/workflows/${name}`, import.meta.url), 'utf8').replaceAll('\r\n', '\n');

/** The jobs of a workflow: id, name and condition, read from their own lines (four spaces). */
function jobs(text) {
	const body = text.slice(text.indexOf('\njobs:\n') + 7);
	return body
		.split(/^ {2}(?=[\w-]+:$)/m)
		.slice(1)
		.map((block) => ({
			id: block.slice(0, block.indexOf(':')),
			name: /^ {4}name: (.*)$/m.exec(block)?.[1],
			if: /^ {4}if: (.*)$/m.exec(block)?.[1],
			block
		}));
}

/** The name a job shows on a draft and on a ready pull request (or main). */
function names(name) {
	const choice = new RegExp(`^\\$\\{\\{ ${DRAFT} && '([^']+)' \\|\\| '([^']+)' \\}\\}$`).exec(name);
	return choice ? { draft: choice[1], ready: choice[2] } : { draft: name, ready: name };
}

test('a name chosen by an expression holds no ": ", which would break the YAML', () => {
	for (const job of jobs(read('ci.yml')))
		if (job.name.startsWith('${{')) assert.ok(!/: | #/.test(job.name), job.id);
});

test('each required check is one job, which never bears that name on a draft', () => {
	const all = jobs(read('ci.yml'));
	for (const required of REQUIRED) {
		const found = all.filter((job) => names(job.name).ready === required);
		assert.equal(found.length, 1, required);
		assert.ok(found[0].if.includes(`!${DRAFT}`), `${required}: not run on a draft`);
	}
	for (const job of all) assert.ok(!REQUIRED.includes(names(job.name).draft), job.id);
});

test('only the unit job runs on a draft, and it is not a required check by itself', () => {
	const quick = jobs(read('ci.yml')).filter((job) => !job.if?.includes(`!${DRAFT}`));
	assert.deepEqual(
		quick.map((job) => job.id),
		['unit']
	);
});

test('the last job fails unless the unit job and the end-to-end tests both passed', () => {
	const last = jobs(read('ci.yml')).find((job) => job.id === 'test');
	assert.match(last.block, /^ {4}needs: \[unit, e2e\]$/m);
	// Also when one of them failed: a skipped last job would count as passed.
	assert.equal(last.if, `\${{ !cancelled() && !${DRAFT} }}`);
	assert.match(last.block, /test "\$UNIT" = success && test "\$E2E" = success/);
});

test('marking a pull request ready starts the CI and the Android build', () => {
	for (const name of ['ci.yml', 'android.yml'])
		assert.match(
			read(name),
			/^ {2}pull_request:\n {4}types: \[opened, synchronize, reopened, ready_for_review\]$/m,
			name
		);
});

test('a newer commit of main replaces the run that waits, never the one in progress', () => {
	const ci = read('ci.yml');
	assert.ok(
		ci.includes("group: ci-${{ github.event_name == 'workflow_dispatch' && github.run_id || github.ref }}")
	);
	assert.ok(ci.includes("cancel-in-progress: ${{ github.event_name == 'pull_request' }}"));
});
