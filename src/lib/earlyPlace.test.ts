import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { nearWithPlace, PLACE_IN_HASH } from './earlyPlace';
import { parsePlace } from './near';

describe('nearWithPlace', () => {
	it('agrees with parsePlace on the addresses of "Near me"', () => {
		for (const hash of [
			'#48.853,2.349',
			'#45.92,6.87',
			'#-33.9,151.2',
			'#48.853,2.349,300',
			'#48.853,2.349,300,surf',
			' #48.853,2.349 ',
			'',
			'#',
			'#paris',
			'#48.853',
			'#48.853,2.349,',
			'#48.853,2.349,300,Surf',
			'#lat=48.8&lon=2.3'
		])
			expect(nearWithPlace('/near', hash), hash).toBe(parsePlace(hash) !== null);
	});

	it('only on "Near me"', () => {
		expect(nearWithPlace('/', '#48.853,2.349')).toBe(false);
		expect(nearWithPlace('/me', '#48.853,2.349')).toBe(false);
		expect(nearWithPlace('/near/x', '#48.853,2.349')).toBe(false);
	});
});

describe('the mark of a place in the address, before the first paint', () => {
	// The script of src/app.html itself, run against a stand-in of the page: it must mark a page the page's code takes for one
	// with a place (nearWithPlace), and only those, and give the room back after 8 s if the page's code never starts.
	const html = readFileSync(join(import.meta.dirname, '..', 'app.html'), 'utf-8');
	const script = /<script nonce="%sveltekit\.nonce%">([\s\S]*?)<\/script>/.exec(html)?.[1] ?? '';

	function run(pathname: string, hash: string) {
		const dataset: Record<string, string> = {};
		const timers: { fn: () => void; ms: number }[] = [];
		const page = {
			location: { pathname, hash },
			document: { documentElement: { dataset } },
			localStorage: { getItem: () => null },
			setTimeout: (fn: () => void, ms: number) => timers.push({ fn, ms })
		};
		new Function(...Object.keys(page), script)(...Object.values(page));
		return { dataset, timers };
	}

	it('marks the page exactly where the page takes its address for a place', () => {
		const hashes = [
			'#48.853,2.349',
			'#48.853,2.349,300,surf',
			' #45.92,6.87 ',
			'',
			'#paris',
			'#48.853',
			'#48.853,2.349,'
		];
		for (const pathname of ['/near', '/', '/near/x', '/me'])
			for (const hash of hashes)
				expect('nearPlace' in run(pathname, hash).dataset, `${pathname}${hash}`).toBe(
					nearWithPlace(pathname, hash)
				);
	});

	it('gives the room back after 8 s, should the page not start to take it', () => {
		const { dataset, timers } = run('/near', '#48.853,2.349');
		expect(timers.map((t) => t.ms)).toEqual([8000]);
		timers[0].fn();
		expect('nearPlace' in dataset).toBe(false);
		expect(run('/', '#48.853,2.349').timers).toEqual([]);
	});

	it('uses the rule of earlyPlace.ts', () => {
		expect(script).toContain(PLACE_IN_HASH.source);
	});
});
