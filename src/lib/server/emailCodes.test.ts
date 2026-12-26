import { describe, expect, it } from 'vitest';
import { ASKER, CodeAskers } from './emailCodes';

const HOUR = 3_600_000;

describe('the share of a network address in the codes by e-mail', () => {
	it('is a number of requests an hour, an IPv6 address counted by its /56', () => {
		let now = 0;
		const askers = new CodeAskers(() => now);
		for (let i = 0; i < ASKER.hour; i++) expect(askers.mayAsk(`2001:db8:1:12${i}::1`)).toBe(true);
		expect(askers.mayAsk('2001:db8:1:1ff::1')).toBe(false);
		expect(askers.mayAsk('2001:db8:1:200::1')).toBe(true);
		now = HOUR;
		expect(askers.mayAsk('2001:db8:1:1ff::1')).toBe(true);
	});

	it('is a number of codes a day, smaller once half of the site’s day is used', () => {
		let now = 0;
		const askers = new CodeAskers(() => now);
		const ask = (i: number, half = false) => askers.maySend('192.0.2.1', `a${i}@exemple.fr`, half);
		for (let i = 0; i < ASKER.dayOnceHalfUsed; i++) expect(ask(i, true)).toBe(true);
		expect(ask(100, true)).toBe(false);
		for (let i = ASKER.dayOnceHalfUsed; i < ASKER.day; i++) expect(ask(i)).toBe(true);
		expect(ask(100)).toBe(false);
		expect(askers.maySend('192.0.2.2', 'a100@exemple.fr', true)).toBe(true);
		now = 24 * HOUR;
		expect(ask(100, true)).toBe(true);
	});

	it('is counted for each e-mail address too, a refusal counting nothing, until a code is typed right', () => {
		let now = 0;
		const askers = new CodeAskers(() => now);
		const ask = (email = 'a@exemple.fr') => askers.maySend('192.0.2.1', email, false);
		const hour = () => Array.from({ length: ASKER.addressHour + 1 }, () => ask()).filter(Boolean).length;
		expect(hour()).toBe(ASKER.addressHour);
		now += HOUR;
		expect(hour()).toBe(ASKER.addressDay - ASKER.addressHour);
		now += HOUR;
		expect(hour()).toBe(0);
		expect(ask('b@exemple.fr')).toBe(true);
		askers.proved('192.0.2.2', 'a@exemple.fr');
		expect(ask()).toBe(false);
		askers.proved('192.0.2.1', 'a@exemple.fr');
		expect(hour()).toBe(ASKER.addressHour);
	});

	it('takes back one code that could not be sent, and only that one', () => {
		let now = 0;
		const askers = new CodeAskers(() => now);
		const ask = () => askers.maySend('192.0.2.1', 'a@exemple.fr', false);
		askers.notSent('192.0.2.1', 'a@exemple.fr');
		for (let i = 0; i < ASKER.addressHour; i++) expect(ask()).toBe(true);
		askers.notSent('192.0.2.1', 'a@exemple.fr');
		expect([ask(), ask()]).toEqual([true, false]);
		now = HOUR;
		for (let i = ASKER.addressHour; i < ASKER.addressDay; i++) expect(ask()).toBe(true);
		askers.notSent('192.0.2.1', 'a@exemple.fr');
		expect([ask(), ask()]).toEqual([true, false]);
	});
});
