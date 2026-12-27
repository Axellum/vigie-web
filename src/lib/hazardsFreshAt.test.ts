import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { compileModule } from 'svelte/compiler';
import ts from 'typescript';
import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest';
import type { HazardsLoad } from './hazardsFreshAt.svelte';
import { keptOnFailure, pageStaleMs } from './staleCopy';

// The home page keeps the hazards it was loaded with, said old, while they were last read fresh less than three hours ago. When
// that was is worked out in the browser, by an effect: the unit tests run on the server's side, where Svelte never runs one. So
// the module is compiled here as Svelte compiles it for a browser, and run with its effect, on a clock of the test.

interface Runtime {
	state<T>(value: T): unknown;
	get(source: unknown): unknown;
	set(source: unknown, value: unknown): void;
	effect_root(fn: () => void): () => void;
	flush(): void;
}
type Keeper = { value: number | undefined };

const H = 3600_000;
const MIN = 60_000;
const BOUND = pageStaleMs(60_000);
/** When the page arrives, on the browser's clock (the site's is the same here: staleCopy.test.ts sets them apart). */
const T0 = Date.UTC(2026, 11, 21, 9);

let dir: string;
let rt: Runtime;
let hazardsFreshAt: (load: () => HazardsLoad) => Keeper;

beforeAll(async () => {
	const require = createRequire(import.meta.url);
	const client = require.resolve('svelte/internal/client').replaceAll('\\', '/');
	const source = readFileSync(join(import.meta.dirname, 'hazardsFreshAt.svelte.ts'), 'utf-8');
	const js = ts.transpileModule(source, {
		compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext }
	}).outputText;
	const compiled = compileModule(js, { generate: 'client', filename: 'hazardsFreshAt.svelte.js' }).js.code;
	const staleCopy = join(import.meta.dirname, 'staleCopy.ts').replaceAll('\\', '/');
	const code = compiled
		.replaceAll(/(['"])svelte\/internal\/client\1/g, JSON.stringify(client))
		.replaceAll(/(['"])\.\/staleCopy\1/g, JSON.stringify(staleCopy));
	// Every import made absolute: none left to the package's name or relative to the module.
	expect(code, 'every import replaced').not.toMatch(/(?:from|import)\s*['"](?:svelte\/|\.{1,2}\/)/);
	dir = mkdtempSync(join(tmpdir(), 'hazards-fresh-at-'));
	const file = join(dir, 'hazardsFreshAt.client.js');
	writeFileSync(file, code);
	rt = (await import(/* @vite-ignore */ client)) as Runtime;
	({ hazardsFreshAt } = await import(/* @vite-ignore */ pathToFileURL(file).href));
});

afterAll(() => {
	if (dir) rmSync(dir, { recursive: true, force: true });
});

afterEach(() => {
	vi.useRealTimers();
});

/** A load made at `at` (ms) from hazards last read fresh `ageMin` minutes before, from an old copy or not. */
const loadAt = (at: number, ageMin: number, stale = true): HazardsLoad => ({
	hazards: { items: [] },
	stale,
	hazardsReadAt: Math.floor(at / 1000) - ageMin * 60,
	now: Math.floor(at / 1000)
});

/** The page set up at T0 with `first`; `next` gives it another load, as a navigation does. */
function page(first: HazardsLoad) {
	vi.useFakeTimers({ toFake: ['Date'], now: T0 });
	const data = rt.state(first);
	let keeper: Keeper | undefined;
	const stop = rt.effect_root(() => {
		keeper = hazardsFreshAt(() => rt.get(data) as HazardsLoad);
	});
	rt.flush();
	return {
		keeper: keeper!,
		next(load: HazardsLoad) {
			rt.set(data, load);
			rt.flush();
		},
		stop
	};
}

/** Kept on show at `at` when the page cannot read them again. */
const keptAt = (keeper: Keeper, at: number) => {
	vi.setSystemTime(at);
	return keptOnFailure(keeper.value, Date.now(), BOUND);
};

describe('hazardsFreshAt, run as in a browser', () => {
	it('counts an old copy from when the site last read it, though first asked hours after the page arrived', () => {
		const p = page(loadAt(T0, 10));
		// First asked when a reading fails: a copy then 2.98 h old stays, one 3.02 h old leaves.
		expect(keptAt(p.keeper, T0 + 2.98 * H - 10 * MIN)).toBe(true);
		expect(keptAt(p.keeper, T0 + 3.02 * H - 10 * MIN)).toBe(false);
		expect(p.keeper.value).toBe(T0 - 10 * MIN);
		p.stop();
	});

	it('keeps a fresh page that cannot be read again three hours after it arrived, not after its first failure', () => {
		const p = page(loadAt(T0, 0, false));
		vi.setSystemTime(T0 + 2 * H);
		expect(p.keeper.value).toBe(T0);
		expect(keptAt(p.keeper, T0 + 3.02 * H)).toBe(false);
		p.stop();
	});

	it('counts a page the service worker kept for two days from when the site made it, though it says it is fresh', () => {
		const p = page({ ...loadAt(T0 - 48 * H, 0, false) });
		expect(p.keeper.value).toBe(T0 - 48 * H);
		expect(keptAt(p.keeper, T0 + MIN)).toBe(false);
		p.stop();
	});

	it('is not taken for unread by a browser whose clock is late', () => {
		const p = page(loadAt(T0 + 10 * MIN, 0, false));
		expect(p.keeper.value).toBe(T0);
		expect(keptAt(p.keeper, T0 + MIN)).toBe(true);
		p.stop();
	});

	it('counts each new load from when it arrives', () => {
		const p = page(loadAt(T0, 10));
		vi.setSystemTime(T0 + H);
		p.next(loadAt(T0 + H, 5));
		vi.setSystemTime(T0 + 3 * H);
		expect(p.keeper.value).toBe(T0 + H - 5 * MIN);
		expect(keptAt(p.keeper, T0 + H - 5 * MIN + BOUND - 1)).toBe(true);
		expect(keptAt(p.keeper, T0 + H - 5 * MIN + BOUND)).toBe(false);
		// And the one after.
		vi.setSystemTime(T0 + 4 * H);
		p.next(loadAt(T0 + 4 * H, 7));
		vi.setSystemTime(T0 + 6 * H);
		expect(p.keeper.value).toBe(T0 + 4 * H - 7 * MIN);
		p.stop();
	});

	it('takes a later good reading of the page, and is unknown without hazards', () => {
		const p = page(loadAt(T0, 10));
		p.keeper.value = T0 + H;
		expect(keptAt(p.keeper, T0 + H + BOUND - 1)).toBe(true);
		p.next({ ...loadAt(T0 + 2 * H, 0), hazards: null });
		expect(p.keeper.value).toBeUndefined();
		p.stop();
	});
});
