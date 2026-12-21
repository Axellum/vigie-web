// Whether a pull request needs the end-to-end tests (the CI's longest step). It does not when everything it changes
// is the Android app (android/) or documentation (docs/, changelog.d/, a Markdown file outside src/, static/ and
// e2e/): neither the built site nor its end-to-end tests read those. Anything else runs them, and so does a list of
// changes that cannot be read, an empty one, or any run that is not a pull request's (main always runs everything).
// Only the end-to-end tests are concerned: the types, the format and the unit tests always run.
//
//   node scripts/ci-scope.mjs   in a pull request's checkout (its merge commit): writes end_to_end=true|false to
//                               $GITHUB_OUTPUT, and why to the log
import { execFileSync } from 'node:child_process';
import { appendFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

/** A path that neither the built site nor its end-to-end tests read. */
export function outsideEndToEnd(path) {
	if (/^(android|docs|changelog\.d)\//.test(path)) return true;
	return path.endsWith('.md') && !/^(src|static|e2e)\//.test(path);
}

/** True unless the changed paths are known, not empty, and all outside the end-to-end tests. */
export function needsEndToEnd(paths) {
	return !Array.isArray(paths) || paths.length === 0 || !paths.every(outsideEndToEnd);
}

/** What the pull request changes: its merge commit against the base branch (first parent), renames as two paths. */
function changedPaths() {
	const commits = execFileSync('git', ['rev-list', '--parents', '-n', '1', 'HEAD'], { encoding: 'utf8' })
		.trim()
		.split(' ');
	if (commits.length !== 3) return null; // not a merge commit: what changed is not known
	return execFileSync('git', ['diff', '--name-only', '--no-renames', '-z', 'HEAD^1', 'HEAD'], {
		encoding: 'utf8'
	})
		.split('\0')
		.filter(Boolean);
}

function main() {
	let paths = null;
	let why;
	if (process.env.GITHUB_EVENT_NAME !== 'pull_request') {
		why = `a ${process.env.GITHUB_EVENT_NAME || 'local'} run runs everything`;
	} else {
		try {
			paths = changedPaths();
			why = paths === null ? 'the checkout is not a merge commit' : `${paths.length} changed path(s)`;
		} catch (error) {
			why = `the changes could not be read (${error.message.split('\n')[0]})`;
		}
	}
	const endToEnd = needsEndToEnd(paths);
	if (paths)
		for (const path of paths) console.log(`${outsideEndToEnd(path) ? 'outside' : 'inside '}  ${path}`);
	console.log(
		endToEnd
			? `End-to-end tests: run (${why}).`
			: `End-to-end tests: not needed, every change is outside them (${why}).`
	);
	if (process.env.GITHUB_OUTPUT) appendFileSync(process.env.GITHUB_OUTPUT, `end_to_end=${endToEnd}\n`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) main();
