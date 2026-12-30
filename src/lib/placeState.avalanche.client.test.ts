import { flushSync } from 'svelte';
// @ts-expect-error The runtime of Svelte has no types of its own.
import * as client from 'svelte/internal/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { loadAvalancheRegions } from './avalancheRegions';
import bordersJson from './data/borders.json';
import { placeRows } from './placeRows';
import { PlaceState } from './placeState.svelte';

// The effects of the page run here, on a network of our own: the row is what the reader is told, and the requests what the server sees.
const T0 = Date.parse('2026-12-30T12:00:00Z') / 1000;
const CHAMONIX = { lat: 45.924, lon: 6.869 };
const TOULOUSE = { lat: 43.6, lon: 1.44 };
/** One cell: its node is in a massif, the other place is in none. */
const AT_NODE = { lat: 44.2, lon: 6.5 };
const NO_MASSIF = { lat: 44.2, lon: 6.48 };
const iso = (s: number) => new Date(s * 1000).toISOString();

const summary = (end: number) => ({
	status: 'active',
	coveredBy: 'x',
	regionName: 'X',
	maxLevel: 3,
	validFrom: null,
	validUntil: iso(end),
	stale: false,
	attribution: null
});
function answer(end: number, region: string) {
	const part = {
		coveredBy: 'x',
		status: 'active',
		maxLevel: 3,
		bulletins: [{ id: 'b', maxLevel: 3, validFrom: null, validUntil: iso(end), ratings: [], problems: [] }]
	};
	return { ...part, cellRegions: [{ ...part, regionId: region }] };
}

const net = {
	summary: null as unknown,
	full: null as unknown,
	asked: [] as string[],
	hold: null as Promise<void> | null
};
let end = () => {};
beforeEach(() => {
	vi.useFakeTimers({ toFake: ['Date'], now: T0 * 1000 });
	Object.assign(net, { summary: null, full: null, asked: [], hold: null });
	vi.stubGlobal('document', {
		hidden: false,
		visibilityState: 'visible',
		addEventListener() {},
		removeEventListener() {}
	});
	vi.stubGlobal('fetch', async (url: string) => {
		if (url.includes('sea-shores')) return Response.json({ open: [], calm: [] });
		if (url.startsWith('/data/point.json')) {
			net.asked.push(url);
			await net.hold;
			return Response.json({
				utcOffsetS: 3600,
				current: { tempC: 1, code: 3 },
				daily: [],
				marine: null,
				avalanche: net.summary
			});
		}
		if (url.startsWith('/data/avalanches')) {
			net.asked.push(url);
			if (net.full) return Response.json(net.full);
		}
		return new Response('', { status: 502 });
	});
});
afterEach(() => {
	end();
	vi.unstubAllGlobals();
	vi.useRealTimers();
});

async function settle() {
	for (let i = 0; i < 20; i++) {
		await new Promise((r) => setImmediate(r));
		flushSync();
	}
}

async function open(first: { lat: number; lon: number }, fine = false) {
	const place = client.state(first);
	const now = client.state(T0);
	const outlines = await loadAvalancheRegions();
	let ps!: PlaceState;
	end = client.effect_root(() => {
		ps = new PlaceState(() => ({
			place: client.get(place),
			now: client.get(now),
			fine,
			compact: true,
			radiusKm: 50,
			profile: null,
			lang: 'fr' as const,
			hazards: [],
			hazardsAttribution: null,
			served: [],
			uncovered: []
		}));
		ps.around.give(bordersJson as never);
		ps.regionOutlines = outlines;
	});
	flushSync();
	await settle();
	return {
		ps,
		row: () =>
			placeRows(ps, null)
				.flatMap((g) => g.rows)
				.find((r) => r.id === 'avalanche')?.text,
		async go(to: { lat: number; lon: number }) {
			client.set(place, to);
			flushSync();
			await settle();
		},
		async at(s: number) {
			vi.setSystemTime((T0 + s) * 1000);
			client.set(now, T0 + s);
			flushSync();
			await settle();
		}
	};
}

it('a danger that ended stays said as not read when the weather, read again, has no summary any more', async () => {
	net.summary = summary(T0 + 700);
	const page = await open(CHAMONIX, true);
	expect(page.ps.avalancheSummary?.maxLevel).toBe(3);
	net.summary = null;
	await page.at(720);
	await page.at(1100);
	expect(net.asked.filter((u) => u.startsWith('/data/point')).length).toBeGreaterThan(1);
	expect(page.ps.w?.avalanche).toBeNull();
	// What the home page reads, which shows no row.
	expect(page.ps.avalancheOver).toBe(true);
	expect(page.row()).toBe('lecture en échec');
	net.summary = { ...summary(0), status: 'confirmed_none', maxLevel: null };
	await page.at(1900);
	expect(page.ps.avalancheOver).toBe(false);
});

it('coming back to a place says nothing failed while its weather is on its way', async () => {
	net.summary = summary(T0 + 70_000);
	const page = await open(CHAMONIX);
	net.summary = null;
	await page.go(TOULOUSE);
	let arrive = () => {};
	net.hold = new Promise((r) => (arrive = r));
	net.summary = summary(T0 + 70_000);
	await page.go(CHAMONIX);
	expect(page.ps.avalancheSummary).toBeNull();
	expect(page.ps.avalancheOver).toBe(false);
	arrive();
	await settle();
	expect(page.ps.avalancheSummary?.maxLevel).toBe(3);
});

it('a place in no massif has no row, and asks as its node does (ADR 0092)', async () => {
	const seen: string[][] = [];
	for (const at of [AT_NODE, NO_MASSIF]) {
		vi.setSystemTime(T0 * 1000);
		net.asked = [];
		net.summary = summary(T0 + 700);
		net.full = answer(T0 + 700, 'FR-BRA-22');
		const page = await open(at);
		for (let s = 60; s <= 1080; s += 60) await page.at(s);
		if (at === NO_MASSIF) expect(page.row()).toBeUndefined();
		seen.push(net.asked);
		end();
	}
	expect(seen[0].some((u) => u.startsWith('/data/avalanches'))).toBe(true);
	expect(seen[1]).toEqual(seen[0]);
});
