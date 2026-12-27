import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import type { DayHour } from './dayPage';
import { rainAhead } from './rainAhead';
import type { ShortTermStep } from './types';

// The facts of the cases shared with the Android app and the Home Assistant card, before any word of them (`dayPage.test.ts`).
interface Case {
	name: string;
	now: number;
	fact: { kind: string; until?: number | null; at?: number } | null;
	wetHours: Record<string, [number, number | null]>;
	unknownHours?: number[];
	quarters?: { end: number; kind: string | null; mm: number | null }[];
	radar?: number[];
}
const doc = JSON.parse(
	readFileSync(new URL('../../e2e/fixtures/rain-sentence.json', import.meta.url), 'utf-8')
) as { firstHour: number; hours: number; cases: Case[] };

const hoursOf = (c: Case) =>
	Array.from({ length: doc.hours }, (_, i) => {
		const [mm, code] = c.wetHours[i + 10] ?? [0, 3];
		return {
			t: doc.firstHour + i * 3600,
			mm: c.unknownHours?.includes(i + 10) ? null : mm,
			code
		} as DayHour;
	});
const quartersOf = (c: Case) =>
	(c.quarters ?? []).map((q) => ({ t: q.end, precipitation: q.kind, rainMm: q.mm }) as ShortTermStep);

describe('the rain from now on', () => {
	// What the radar sees within the hour, and the sky of now, are said before it (`next12Hours`).
	const own = doc.cases.filter((c) => !c.radar?.some(Boolean) && c.fact?.kind !== 'sky');
	it('has cases to answer', () => expect(own.length).toBeGreaterThan(15));
	it.each(own)('$name', (c) => {
		const dryTo = c.radar ? c.now + 3600 : null;
		const ahead = rainAhead(hoursOf(c), quartersOf(c), dryTo, c.now, c.now + 12 * 3600);
		const fact =
			ahead && (ahead.dry ? { kind: 'dry', until: ahead.until } : { kind: ahead.snow ? 'snow' : 'rain' });
		expect(fact).toEqual(c.fact);
	});
});
