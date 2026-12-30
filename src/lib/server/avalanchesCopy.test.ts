import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { AvalanchesResponse } from '../avalanches';
import { avalanchesHeaders, avalanchesLeftS } from './vigie';

const NOW = Date.parse('2026-12-30T16:00:00Z');
const answer = (minutes: number | null, over: Partial<AvalanchesResponse> = {}) =>
	({
		status: 'active',
		stale: false,
		bulletins: [
			{ validFrom: null, validUntil: minutes == null ? null : new Date(NOW + minutes * 60_000).toISOString() }
		],
		cellRegions: [],
		...over
	}) as unknown as AvalanchesResponse;
const header = (a: AvalanchesResponse) => avalanchesHeaders(a)['cache-control'];

describe('a copy of the bulletins never outlives them', () => {
	beforeEach(() => void vi.useFakeTimers({ now: NOW }));
	afterEach(() => void vi.useRealTimers());

	it('counts to the first end, a neighbour region’s too', () => {
		expect(avalanchesLeftS(answer(5))).toBe(300);
		expect(avalanchesLeftS(answer(60, { cellRegions: [answer(10)] as never }))).toBe(600);
		expect(avalanchesLeftS(answer(-5))).toBe(0);
		expect(avalanchesLeftS(answer(null))).toBe(Infinity);
		expect(avalanchesLeftS(null)).toBe(Infinity);
	});

	it('keeps its usual times far from the end, and none past it', () => {
		expect(header(answer(600))).toBe('public, max-age=900, s-maxage=1800, stale-while-revalidate=3600');
		expect(header(answer(null))).toBe('public, max-age=900, s-maxage=1800, stale-while-revalidate=3600');
		expect(header(answer(20))).toBe('public, max-age=900, s-maxage=1200, stale-while-revalidate=300');
		expect(header(answer(5))).toBe('public, max-age=300, s-maxage=300, stale-while-revalidate=0');
	});
});
