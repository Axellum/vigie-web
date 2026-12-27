import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { dayRain, hourRain, type RainWord } from './rainWord';

interface Case {
	name: string;
	mm: number | null;
	chancePct: number | null;
	radarWet?: boolean;
	word: RainWord | null;
}
const shared = JSON.parse(
	readFileSync(new URL('../../e2e/fixtures/rain-word.json', import.meta.url), 'utf-8')
) as { hours: Case[]; days: Case[] };

describe('the word of the rain, by the cases shared with the API, the Android app and the Home Assistant card', () => {
	it.each(shared.hours)('an hour: $name', (c) =>
		expect(hourRain(c.mm, c.chancePct, c.radarWet === true)).toBe(c.word)
	);
	it.each(shared.days)('a day: $name', (c) => expect(dayRain(c.mm, c.chancePct)).toBe(c.word));
});
