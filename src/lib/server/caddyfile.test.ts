import { execFileSync } from 'node:child_process';
import { readdirSync, readFileSync } from 'node:fs';
import { join, relative, sep } from 'node:path';
import { describe, expect, it } from 'vitest';

const ROOT = join(import.meta.dirname, '..', '..', '..');
const CADDYFILE_PATH = join(ROOT, 'deploy', 'vps', 'Caddyfile');
const ROUTES_DIR = join(ROOT, 'src', 'routes');

type MatcherClause =
	| { kind: 'method'; negate: boolean; methods: string[] }
	| { kind: 'path'; negate: boolean; patterns: string[] };

interface NamedMatcher {
	name: string;
	clauses: MatcherClause[];
}

interface ParsedCaddyfile {
	apiWriteMethods: string[];
	basemapRegex: RegExp;
	siteMatchers: Map<string, NamedMatcher>;
	siteResponds: { matcher: string; status: number }[];
	siteLines: string[];
}

function stripComment(line: string): string {
	const trimmed = line.trim();
	if (!trimmed || trimmed.startsWith('#')) return '';
	return trimmed;
}

function extractBlock(text: string, header: string): string {
	const lines = text.split(/\r?\n/);
	const start = lines.findIndex((line) => line.trim() === `${header} {`);
	expect(start, `block "${header}" in Caddyfile`).toBeGreaterThanOrEqual(0);
	let depth = 0;
	const out: string[] = [];
	for (let i = start; i < lines.length; i++) {
		const line = lines[i];
		for (const ch of line) {
			if (ch === '{') depth++;
			else if (ch === '}') depth--;
		}
		out.push(line);
		if (depth === 0) return out.join('\n');
	}
	throw new Error(`Unclosed block "${header}"`);
}

function parseClause(tokens: string[]): MatcherClause {
	let negate = false;
	let i = 0;
	if (tokens[0] === 'not') {
		negate = true;
		i = 1;
	}
	const directive = tokens[i];
	const args = tokens.slice(i + 1);
	if (directive === 'method') {
		return { kind: 'method', negate, methods: args.map((m) => m.toUpperCase()) };
	}
	if (directive === 'path') {
		return { kind: 'path', negate, patterns: args };
	}
	throw new Error(`Unsupported Caddy matcher clause: ${tokens.join(' ')}`);
}

function parseCaddyfile(source: string): ParsedCaddyfile {
	const apiBlock = extractBlock(source, '(api)');
	const basemapBlock = extractBlock(source, '(basemap)');
	const siteBlock = extractBlock(source, '(site)');

	const apiWriteMatch = /@write\s+not\s+method\s+([^\r\n]+)/.exec(apiBlock);
	expect(apiWriteMatch, '@write matcher in (api)').toBeTruthy();
	expect(apiBlock).toMatch(/respond\s+@write\s+405/);
	const apiWriteMethods = apiWriteMatch![1]
		.trim()
		.split(/\s+/)
		.map((m) => m.toUpperCase());

	const basemapMatch = /@basemap\s+path_regexp\s+([^\s\r\n]+)/.exec(basemapBlock);
	expect(basemapMatch, '@basemap path_regexp in (basemap)').toBeTruthy();
	const basemapRegex = new RegExp(basemapMatch![1]);

	const siteMatchers = new Map<string, NamedMatcher>();
	const siteResponds: { matcher: string; status: number }[] = [];
	const siteLines = siteBlock.split(/\r?\n/);

	let currentMatcher: NamedMatcher | null = null;
	for (const rawLine of siteLines.slice(1, -1)) {
		const line = stripComment(rawLine);
		if (!line) continue;
		if (currentMatcher) {
			if (line === '}') {
				siteMatchers.set(currentMatcher.name, currentMatcher);
				currentMatcher = null;
			} else {
				currentMatcher.clauses.push(parseClause(line.split(/\s+/)));
			}
			continue;
		}
		const blockMatcher = /^(@[A-Za-z0-9_]+)\s+\{$/.exec(line);
		if (blockMatcher) {
			currentMatcher = { name: blockMatcher[1], clauses: [] };
			continue;
		}
		const singleLineMatcher = /^(@[A-Za-z0-9_]+)\s+(.+)$/.exec(line);
		if (singleLineMatcher) {
			siteMatchers.set(singleLineMatcher[1], {
				name: singleLineMatcher[1],
				clauses: [parseClause(singleLineMatcher[2].split(/\s+/))]
			});
			continue;
		}
		const respondMatch = /^respond\s+(@[A-Za-z0-9_]+)\s+(\d+)$/.exec(line);
		if (respondMatch) {
			siteResponds.push({ matcher: respondMatch[1], status: Number(respondMatch[2]) });
		}
	}

	return { apiWriteMethods, basemapRegex, siteMatchers, siteResponds, siteLines };
}

function matchCaddyPath(pathname: string, pattern: string): boolean {
	if (pattern.endsWith('/*')) {
		const prefix = pattern.slice(0, -1); // keep trailing '/'
		return pathname.startsWith(prefix);
	}
	return pathname === pattern;
}

function matchesNamed(matcher: NamedMatcher, method: string, pathname: string): boolean {
	for (const clause of matcher.clauses) {
		let matched = false;
		if (clause.kind === 'method') {
			matched = clause.methods.includes(method.toUpperCase());
		} else {
			matched = clause.patterns.some((p) => matchCaddyPath(pathname, p));
		}
		if (clause.negate) matched = !matched;
		if (!matched) return false;
	}
	return true;
}

function simulateSite(parsed: ParsedCaddyfile, method: string, target: string): number {
	const upperMethod = method.toUpperCase();
	const pathname = new URL(target, 'https://vigie.example').pathname;

	// `(site)` imports `(api)` first (`handle @api` runs before `respond` and `reverse_proxy`).
	if (matchCaddyPath(pathname, '/v1') || matchCaddyPath(pathname, '/v1/*')) {
		if (!parsed.apiWriteMethods.includes(upperMethod)) return 405;
		return 200;
	}

	// `(site)` imports `(basemap)` second.
	if (parsed.basemapRegex.test(pathname)) {
		return 200;
	}

	// Evaluate `respond @matcher <status>` directives in `(site)`.
	for (const rule of parsed.siteResponds) {
		const matcher = parsed.siteMatchers.get(rule.matcher);
		if (!matcher) throw new Error(`Missing matcher definition for ${rule.matcher}`);
		if (matchesNamed(matcher, upperMethod, pathname)) return rule.status;
	}

	return 200;
}

function collectFiles(dir: string): string[] {
	const files: string[] = [];
	for (const entry of readdirSync(dir, { withFileTypes: true })) {
		const full = join(dir, entry.name);
		if (entry.isDirectory()) files.push(...collectFiles(full));
		else files.push(full);
	}
	return files;
}

function routePathFromFile(filePath: string): string {
	const relDir = relative(ROUTES_DIR, join(filePath, '..'));
	if (!relDir) return '/';
	const segments = relDir
		.split(sep)
		.filter((seg) => seg && !(seg.startsWith('(') && seg.endsWith(')')))
		.map((seg) => {
			if (seg.startsWith('[...') && seg.endsWith(']')) return 'a/b';
			if (seg.startsWith('[') && seg.endsWith(']')) return 'sample';
			return seg;
		});
	return segments.length ? `/${segments.join('/')}` : '/';
}

describe('deploy/vps/Caddyfile routing and method enforcement', () => {
	const source = readFileSync(CADDYFILE_PATH, 'utf-8');
	const parsed = parseCaddyfile(source);
	const globalBlock = source.match(/^\{\r?\n([\s\S]*?)\r?\n\}/m)?.[1] ?? '';

	it('keeps (site) directive ordering with api/basemap before respond 405 and reverse_proxy', () => {
		const cleanLines = parsed.siteLines.map(stripComment).filter(Boolean);
		const apiIdx = cleanLines.indexOf('import api');
		const basemapIdx = cleanLines.indexOf('import basemap');
		const proxyIdx = cleanLines.indexOf('reverse_proxy 127.0.0.1:3000');
		const unexpectedIdx = cleanLines.indexOf('respond @unexpected 405');
		const pageWriteIdx = cleanLines.indexOf('respond @unexpected_page_write 405');
		const internalMetricsIdx = cleanLines.indexOf('respond @internal_metrics 403');

		expect(apiIdx).toBeGreaterThan(0);
		expect(basemapIdx).toBeGreaterThan(apiIdx);
		expect(unexpectedIdx).toBeGreaterThan(basemapIdx);
		expect(pageWriteIdx).toBeGreaterThan(basemapIdx);
		expect(internalMetricsIdx).toBeGreaterThan(pageWriteIdx);
		expect(proxyIdx).toBeGreaterThan(unexpectedIdx);
		expect(proxyIdx).toBeGreaterThan(pageWriteIdx);
		expect(proxyIdx).toBeGreaterThan(internalMetricsIdx);
	});

	it('enables localhost-only Caddy metrics with zero access logs and blocks /internal/metrics', () => {
		expect(globalBlock).toMatch(/^\s*admin\s+127\.0\.0\.1:2019\s*$/m);
		expect(globalBlock).toMatch(/^\s*metrics\s*$/m);
		expect(globalBlock).not.toMatch(/^\s*admin\s+off\s*$/m);

		const nonCommentLines = source.replace(globalBlock, '').split(/\r?\n/).map(stripComment).filter(Boolean);
		for (const line of nonCommentLines) {
			expect(line, 'Caddyfile must not enable access logs').not.toMatch(/^log(?:\s|$|\{)/);
		}

		expect(simulateSite(parsed, 'GET', '/internal/metrics')).toBe(403);
		expect(simulateSite(parsed, 'HEAD', '/internal/metrics')).toBe(403);
		expect(simulateSite(parsed, 'GET', '/internal/metrics/extra')).toBe(403);
	});

	it('leaves the visitor out of what Caddy says of itself', () => {
		// What it does with the real image: deploy/vps/caddy/check-log.mjs, run by the CI.
		const lines = (text: string) => text.split(/\r?\n/).map(stripComment).filter(Boolean);
		const logs = lines(globalBlock).filter((line) => /^log(?:\s|$|\{)/.test(line));
		expect(logs).toEqual(['log default {', 'log failures {']);
		const [everything, failures] = logs.map((log) => lines(extractBlock(globalBlock, log.slice(0, -2))));
		for (const log of [everything, failures]) expect(log).toContain('import no_visitor');
		// The text of these errors may hold an address, and no filter reads it.
		expect(everything).toContain('exclude http.log.error http.stdlib');
		expect(failures).toContain('include http.log.error http.stdlib');
		expect(failures).toContain('message_key ""');

		const hidden = lines(extractBlock(source, '(no_visitor)'));
		for (const field of [
			'request',
			'remote_ip',
			'remote_port',
			'remote_addr',
			'remote',
			'uri',
			'user_agent',
			'filename'
		])
			expect(hidden).toContain(`${field} delete`);
		expect(hidden).toContain('error regexp "->\\S+" "->*:"');

		// The metrics of the rate limit are by address.
		const limits = lines(source);
		const starts = limits.flatMap((line, i) => (/^rate_limit\b/.test(line) ? [i] : []));
		expect(starts.length).toBeGreaterThan(0);
		for (const i of starts) expect(limits[i + 1]).toBe('disable_metrics');
	});

	it('allows GET and HEAD across site, data, and API routes', () => {
		const paths = [
			'/',
			'/near',
			'/login',
			'/login/google',
			'/login/google/callback',
			'/recover',
			'/me',
			'/me/places',
			'/account',
			'/account/export.json',
			'/tv/pair',
			'/tv/pair/poll',
			'/tv/p/secret',
			'/data/point.json?lat=48.85&lon=2.35',
			'/v1/point'
		];
		for (const path of paths) {
			expect(simulateSite(parsed, 'GET', path), `GET ${path}`).toBe(200);
			expect(simulateSite(parsed, 'HEAD', path), `HEAD ${path}`).toBe(200);
		}
	});

	it('allows POST on /login, /recover, /me, /me/*, and /account/* including SvelteKit action queries', () => {
		const paths = [
			'/login',
			'/login?/code',
			'/login?/verify',
			'/login?/code&lang=en',
			'/recover',
			'/recover?lang=fr',
			'/me',
			'/me?/prefs',
			'/me?/save',
			'/me?/linkMake',
			'/me?/linkRevoke',
			'/me?/linkPair',
			'/me/places',
			'/me/places?/add',
			'/me/places?/update',
			'/me/places?/home',
			'/me/places?/import',
			'/me/places?/alerts',
			'/me/places?/remove',
			'/account',
			'/account?/logout',
			'/account?/rename&welcome=google',
			'/account/zones/new',
			'/account/places.json',
			'/account/push',
			'/account/passkey/login',
			'/account/app/device',
			'/account/app/hello',
			'/account/app/link',
			'/account/app/link/poll',
			'/api/route/plan',
			'/api/route/geocode',
			'/api/route/weather',
			'/api/route/parse-gmaps'
		];
		for (const path of paths) {
			expect(simulateSite(parsed, 'POST', path), `POST ${path}`).toBe(200);
		}
	});

	it('allows PUT/DELETE on /account/app/* and OPTIONS on /v1/*', () => {
		expect(simulateSite(parsed, 'PUT', '/account/app/device')).toBe(200);
		expect(simulateSite(parsed, 'DELETE', '/account/app/device')).toBe(200);
		expect(simulateSite(parsed, 'PUT', '/account/app/account')).toBe(200);
		expect(simulateSite(parsed, 'DELETE', '/account/app/account')).toBe(200);
		expect(simulateSite(parsed, 'PUT', '/account/app/alerts')).toBe(200);
		expect(simulateSite(parsed, 'OPTIONS', '/v1/point')).toBe(200);
		expect(simulateSite(parsed, 'OPTIONS', '/v1/vigilances')).toBe(200);
	});

	it('returns 405 for disallowed methods and paths', () => {
		const readOnlyPaths = [
			'/',
			'/near',
			'/screens',
			'/join/abc',
			'/login/google',
			'/login/google/callback',
			'/tv/pair',
			'/tv/pair/poll',
			'/tv/p/secret',
			'/data/hazards.json',
			'/account-other',
			'/login-other',
			'/me-other',
			'/recover/other'
		];
		for (const path of readOnlyPaths) {
			for (const method of ['POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS']) {
				expect(simulateSite(parsed, method, path), `${method} ${path}`).toBe(405);
			}
		}

		for (const apiPath of ['/v1/point', '/v1/vigilances']) {
			for (const method of ['POST', 'PUT', 'PATCH', 'DELETE']) {
				expect(simulateSite(parsed, method, apiPath), `${method} ${apiPath}`).toBe(405);
			}
		}

		const postOnlyPagePaths = [
			'/login',
			'/login?/code',
			'/recover',
			'/me',
			'/me?/save',
			'/me/places',
			'/me/places?/add',
			'/api/route/plan',
			'/api/route/geocode',
			'/api/route/weather',
			'/api/route/parse-gmaps'
		];
		for (const path of postOnlyPagePaths) {
			for (const method of ['PUT', 'PATCH', 'DELETE', 'OPTIONS']) {
				expect(simulateSite(parsed, method, path), `${method} ${path}`).toBe(405);
			}
		}
	});

	it('allows every SvelteKit form action and write handler in src/routes/**', () => {
		const files = collectFiles(ROUTES_DIR);
		const discovered: { method: string; path: string; file: string }[] = [];

		for (const file of files) {
			if (file.endsWith('.test.ts')) continue;
			if (file.endsWith('+page.server.ts')) {
				const content = readFileSync(file, 'utf-8');
				if (/\bexport\s+(?:const|let)\s+actions\b/.test(content)) {
					discovered.push({ method: 'POST', path: routePathFromFile(file), file });
				}
			} else if (file.endsWith('+server.ts')) {
				const content = readFileSync(file, 'utf-8');
				const re = /\bexport\s+(?:async\s+function|function|const|let)\s+(POST|PUT|PATCH|DELETE)\b/g;
				for (const match of content.matchAll(re)) {
					discovered.push({ method: match[1], path: routePathFromFile(file), file });
				}
			}
		}

		expect(discovered.length).toBeGreaterThan(0);
		for (const entry of discovered) {
			expect(
				simulateSite(parsed, entry.method, entry.path),
				`Route ${entry.method} ${entry.path} (${relative(ROOT, entry.file)}) must not be blocked by Caddyfile`
			).toBe(200);
		}
	});

	it('optionally runs caddy validate when caddy with http.handlers.rate_limit is installed locally', () => {
		let modules = '';
		try {
			modules = execFileSync('caddy', ['list-modules'], { encoding: 'utf-8', stdio: 'pipe' });
		} catch {
			// Local caddy binary is absent; CI job validates with caddy-ratelimit module.
			return;
		}
		if (!modules.includes('http.handlers.rate_limit')) return;
		const result = execFileSync('caddy', ['validate', '--config', CADDYFILE_PATH, '--adapter', 'caddyfile'], {
			encoding: 'utf-8',
			stdio: 'pipe'
		});
		expect(result).toBeDefined();
	});
});
