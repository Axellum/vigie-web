import { beforeEach, describe, expect, it, vi } from 'vitest';
import { OPEN_ROWS_KEY, parseOpenRows } from './openRows.svelte';

const kept = new Map<string, string>();
beforeEach(() => {
	kept.clear();
	vi.resetModules();
	vi.stubGlobal('localStorage', {
		getItem: (k: string) => kept.get(k) ?? null,
		setItem: (k: string, v: string) => void kept.set(k, v),
		removeItem: (k: string) => void kept.delete(k)
	});
});

describe('the rows left open', () => {
	it('are read back, each once, and anything else gives none', () => {
		expect(parseOpenRows('["a","b","a"]')).toEqual(['a', 'b']);
		expect(parseOpenRows('["a",3,null]')).toEqual(['a']);
		for (const bad of [null, '', '{', '{"a":1}', '3', 'null']) expect(parseOpenRows(bad)).toEqual([]);
	});

	it('stay open on the next page, until they are closed', async () => {
		const first = (await import('./openRows.svelte')).openRows;
		first.start();
		first.set('surf.hours', true);
		vi.resetModules();
		const next = (await import('./openRows.svelte')).openRows;
		expect(next.has('surf.hours')).toBe(false);
		next.start();
		expect(next.has('surf.hours')).toBe(true);
		next.set('surf.hours', false);
		expect(kept.has(OPEN_ROWS_KEY)).toBe(false);
	});

	it('last as long as the page where the browser keeps nothing', async () => {
		vi.stubGlobal('localStorage', {
			getItem: () => {
				throw new Error('blocked');
			},
			setItem: () => {
				throw new Error('blocked');
			}
		});
		const { openRows } = await import('./openRows.svelte');
		openRows.start();
		openRows.set('a', true);
		expect(openRows.has('a')).toBe(true);
	});
});
