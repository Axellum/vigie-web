import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Lightning } from './lightning';
import { KEPT_AT } from './swRoutes';
import { LIGHTNING_KEY, LightningLayer } from './lightningLayer.svelte';

const START = 1_782_669_600_000;
const FRANCE: [number, number, number, number] = [-5, 42, 8, 51];
const answer = (over: Partial<Lightning> = {}): Lightning => ({
	delayS: 240,
	imageUtc: START / 1000 - 240,
	flashes: [[3.4, 46.1, 4, 6]],
	windowMin: 60,
	area: [-8, 40, 12, 53],
	attribution: 'Source: Deutscher Wetterdienst',
	heldS: 0,
	...over
});
let next: () => Response;
let asked = 0;
const store = new Map<string, string>();
const settle = () => vi.advanceTimersByTimeAsync(0);

beforeEach(() => {
	vi.useFakeTimers({ now: START });
	asked = 0;
	store.clear();
	next = () => Response.json(answer());
	vi.stubGlobal('localStorage', {
		getItem: (k: string) => store.get(k) ?? null,
		setItem: (k: string, v: string) => void store.set(k, v)
	});
	vi.stubGlobal(
		'fetch',
		vi.fn(async () => {
			asked++;
			return next();
		})
	);
});
afterEach(() => {
	vi.useRealTimers();
	vi.unstubAllGlobals();
});

describe('the lightning layer', () => {
	it('asks for nothing while it is off, nor on a server that does not show it, whatever was kept', async () => {
		const off = new LightningLayer(() => true);
		off.sync();
		store.set(LIGHTNING_KEY, '{"on":true}');
		const hidden = new LightningLayer(() => false);
		hidden.restore();
		hidden.sync();
		await settle();
		expect(asked).toBe(0);
		expect(hidden.on).toBe(false);
		expect(hidden.features).toBeNull();
	});

	it('keeps the choice, reads when turned on, then every 2 minutes', async () => {
		const layer = new LightningLayer(() => true);
		layer.on = true;
		expect(store.get(LIGHTNING_KEY)).toBe('{"on":true}');
		expect(layer.state).toBeNull(); // not answered yet: nothing is said
		layer.sync();
		await settle();
		expect(layer.state).toBe('ok');
		expect(layer.delayMin).toBe(4);
		expect(layer.seen(FRANCE)).toBe(1);
		expect(layer.features?.features).toHaveLength(1);
		vi.setSystemTime(START + 60_000);
		layer.sync();
		await settle();
		expect(asked).toBe(1);
		expect(layer.delayMin).toBe(5); // it ages between two answers
		vi.setSystemTime(START + 120_000);
		layer.sync();
		await settle();
		expect(asked).toBe(2);
	});

	it('never says "no lightning" when the source stops: late, then unknown, and back', async () => {
		const layer = new LightningLayer(() => true);
		layer.on = true;
		layer.sync();
		await settle();
		next = () => new Response('', { status: 502 });
		vi.setSystemTime(START + 7 * 60_000);
		layer.sync();
		await settle();
		expect(layer.state).toBe('late');
		expect(layer.features?.features).toHaveLength(1);
		vi.setSystemTime(START + 17 * 60_000);
		layer.sync();
		await settle();
		expect(layer.state).toBe('unknown');
		expect(layer.features).toBeNull();
		next = () => Response.json(answer({ flashes: [] }));
		vi.setSystemTime(START + 18 * 60_000);
		layer.sync();
		await settle();
		expect(layer.state).toBe('ok');
		expect(layer.features?.features).toEqual([]);
	});

	it('a first reading that fails is unknown', async () => {
		next = () => new Response('', { status: 502 });
		const layer = new LightningLayer(() => true);
		layer.on = true;
		layer.sync();
		await settle();
		expect(layer.state).toBe('unknown');
		expect(layer.delayMin).toBeNull();
	});

	it('a copy the service worker kept, given without a network, has the age it has', async () => {
		const layer = new LightningLayer(() => true);
		layer.on = true;
		const kept = (minutes: number) => () =>
			Response.json(answer({ flashes: [] }), {
				headers: { [KEPT_AT]: String(Date.now() - minutes * 60_000) }
			});
		next = kept(8);
		layer.sync();
		await settle();
		expect([layer.state, layer.delayMin]).toEqual(['late', 12]);
		vi.setSystemTime(START + 180 * 60_000);
		next = kept(180);
		layer.sync();
		await settle();
		expect(asked).toBe(2);
		expect(layer.state).toBe('unknown');
	});

	it('an answer read long after it was asked for (the computer slept) is not taken for a new one', async () => {
		next = () => {
			vi.setSystemTime(START + 40 * 60_000);
			return Response.json(answer());
		};
		const layer = new LightningLayer(() => true);
		layer.on = true;
		layer.sync();
		await settle();
		expect(layer.state).toBe('unknown');
	});

	it('a clock that goes back drops what was held and reads again at once', async () => {
		const layer = new LightningLayer(() => true);
		layer.on = true;
		layer.sync();
		await settle();
		next = () => new Response('', { status: 502 });
		vi.setSystemTime(START - 120 * 60_000);
		layer.sync();
		await settle();
		expect(asked).toBe(2);
		expect(layer.state).toBe('unknown');
	});

	it('turned on again after a while, it does not show the old ages', async () => {
		const layer = new LightningLayer(() => true);
		layer.on = true;
		layer.sync();
		await settle();
		layer.on = false;
		vi.setSystemTime(START + 30 * 60_000);
		layer.on = true;
		expect(layer.state).toBe('unknown');
	});
});
