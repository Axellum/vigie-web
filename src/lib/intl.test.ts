import { afterEach, describe, expect, it, vi } from 'vitest';
import { dateFormat, MAX_FORMATTERS, numberFormat } from './intl';

afterEach(() => vi.unstubAllEnvs());

describe('dateFormat', () => {
	it('makes a formatter once for a language, a time zone and a way to write', () => {
		const hour = { hour: '2-digit', hourCycle: 'h23', timeZone: 'Europe/Paris' } as const;
		expect(dateFormat('en-GB', hour)).toBe(dateFormat('en-GB', { ...hour }));
		expect(dateFormat('fr-FR', hour)).not.toBe(dateFormat('en-GB', hour));
		expect(dateFormat('en-GB', { ...hour, timeZone: 'Indian/Reunion' }).format(0)).toBe('04');
		expect(dateFormat('en-GB', hour).format(0)).toBe('01');
	});

	it("follows the reader's own time zone when none is given", () => {
		const hour = { hour: '2-digit', hourCycle: 'h23' } as const;
		vi.stubEnv('TZ', 'Europe/Paris');
		expect(dateFormat('en-GB', hour).format(0)).toBe('01');
		vi.stubEnv('TZ', 'Indian/Reunion');
		expect(dateFormat('en-GB', hour).format(0)).toBe('04');
	});

	it('refuses an unknown time zone each time, as Intl does', () => {
		for (let i = 0; i < 2; i++)
			expect(() => dateFormat('en-GB', { timeZone: 'Nowhere/Land' })).toThrow(RangeError);
	});
});

describe('numberFormat', () => {
	it('writes as toLocaleString, with one formatter', () => {
		const digits = { maximumFractionDigits: 1 };
		for (const v of [0, 0.04, 1.25, -3.5, 1234.56, 1e7])
			expect(numberFormat('fr-FR', digits).format(v)).toBe(v.toLocaleString('fr-FR', digits));
		expect(numberFormat('fr-FR', digits)).toBe(numberFormat('fr-FR', { ...digits }));
	});

	it('keeps a bounded number of formatters', () => {
		const first = numberFormat('en-GB', { minimumIntegerDigits: 2 });
		for (let i = 0; i <= MAX_FORMATTERS; i++) numberFormat(`en-GB-x-t${i}`, { minimumIntegerDigits: 2 });
		expect(numberFormat('en-GB', { minimumIntegerDigits: 2 })).not.toBe(first);
	});
});
