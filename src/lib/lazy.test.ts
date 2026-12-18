import { describe, expect, it, vi } from 'vitest';
import { LazyComponent } from './lazy.svelte';

describe('LazyComponent', () => {
	it('loads the code once, however many cards ask for it meanwhile', async () => {
		const component = { name: 'card' };
		const load = vi.fn(async () => ({ default: component }));
		const lazy = new LazyComponent(load);
		expect(lazy.current).toBeNull();
		const [a, b] = await Promise.all([lazy.load(), lazy.load()]);
		expect(a).toBe(component);
		expect(b).toBe(component);
		expect(lazy.current).toBe(component);
		await lazy.load();
		expect(load).toHaveBeenCalledTimes(1);
	});

	it('answers null on a failure, and asks again at the next call', async () => {
		const component = { name: 'card' };
		const load = vi
			.fn<() => Promise<{ default: typeof component }>>()
			.mockRejectedValueOnce(new TypeError('Failed to fetch dynamically imported module'))
			.mockResolvedValueOnce({ default: component });
		const lazy = new LazyComponent(load);
		expect(await lazy.load()).toBeNull();
		expect(lazy.current).toBeNull();
		expect(await lazy.load()).toBe(component);
		expect(load).toHaveBeenCalledTimes(2);
	});
});
