import { describe, expect, it } from 'vitest';
import {
	AGAIN_MS,
	ARRIVED_MS,
	AWAY_MS,
	IDLE_MS,
	inUse,
	keepView,
	mayRenew,
	noteRenewal,
	renewedAt,
	takeView,
	type Presence
} from './freshVersion';

const T = 1_800_000_000_000;
const shown = (more: Partial<Presence> = {}): Presence => ({
	shownAt: T,
	hiddenAt: null,
	awayMs: 0,
	touchedAt: null,
	renewedAt: null,
	...more
});

describe('a page of an old version renews itself when nobody is using it', () => {
	it('back after a long absence, before anything is touched, and not later', () => {
		const back = shown({ awayMs: AWAY_MS });
		expect(mayRenew(back, T + 500)).toBe(true);
		expect(mayRenew({ ...back, touchedAt: T + 300 }, T + 500)).toBe(false);
		expect(mayRenew(back, T + ARRIVED_MS + 1)).toBe(false);
	});

	it('not after a look at another tab', () => {
		expect(mayRenew(shown({ awayMs: AWAY_MS - 1 }), T + 500)).toBe(false);
	});

	it('just opened from an old copy (a tab the browser brings back)', () => {
		expect(mayRenew(shown({ awayMs: Infinity }), T + 2000)).toBe(true);
	});

	it('hidden for a while', () => {
		const hidden = shown({ shownAt: null, hiddenAt: T });
		expect(mayRenew(hidden, T + AWAY_MS - 1)).toBe(false);
		expect(mayRenew(hidden, T + AWAY_MS)).toBe(true);
	});

	it('on a screen left on, half an hour after the last touch', () => {
		const used = shown({ touchedAt: T + 60_000 });
		expect(mayRenew(used, T + IDLE_MS)).toBe(false);
		expect(mayRenew(used, T + 60_000 + IDLE_MS)).toBe(true);
		expect(mayRenew(shown(), T + IDLE_MS)).toBe(true);
	});

	it('once an hour at most: a page that still comes from an old copy is not reloaded again and again', () => {
		const back = shown({ awayMs: Infinity, renewedAt: T - 1000 });
		expect(mayRenew(back, T + 500)).toBe(false);
		expect(mayRenew({ ...back, renewedAt: T - AGAIN_MS }, T + 500)).toBe(true);
	});
});

describe('what a reload would lose', () => {
	const page = (fields: { tagName: string; type: string; value: string }[], marked = false) =>
		({
			querySelector: () => (marked ? {} : null),
			querySelectorAll: () => fields
		}) as unknown as Document;
	const field = (value: string, type = 'text') => ({ tagName: 'INPUT', type, value });

	it('the pages of the account, a dialog or what a page marks, a field with something in it', () => {
		for (const path of ['/account', '/account/zones', '/me', '/login', '/join/abc', '/recover'])
			expect(inUse(page([]), path)).toBe(true);
		expect(inUse(page([], true), '/')).toBe(true);
		expect(inUse(page([field('Biar')]), '/')).toBe(true);
		expect(inUse(page([{ tagName: 'TEXTAREA', type: 'textarea', value: 'a' }]), '/')).toBe(true);
	});

	it('not an empty field, a box ticked or the ruler of time, nor a page whose name only starts alike', () => {
		const fields = [field(''), field('on', 'checkbox'), field('12', 'range')];
		expect(inUse(page(fields), '/')).toBe(false);
		expect(inUse(page([]), '/mer')).toBe(false);
		expect(inUse(page([]), '/mentions')).toBe(false);
	});
});

describe('what the tab keeps for the new page', () => {
	const store = () => {
		const kept = new Map<string, string>();
		return {
			getItem: (k: string) => kept.get(k) ?? null,
			setItem: (k: string, v: string) => void kept.set(k, v),
			removeItem: (k: string) => void kept.delete(k)
		};
	};

	it('the view of the map, once, and only just after', () => {
		const s = store();
		const view = { lon: -0.33, lat: 42.95, zoom: 9.6 };
		expect(takeView(s, T)).toBeNull();
		keepView(s, view, T);
		expect(takeView(s, T + 2000)).toEqual(view);
		expect(takeView(s, T + 2001)).toBeNull();
		keepView(s, view, T);
		expect(takeView(s, T + 61_000)).toBeNull();
		s.setItem('vigie-renewed-view', '{');
		expect(takeView(s, T)).toBeNull();
	});

	it('when it renewed itself', () => {
		const s = store();
		expect(renewedAt(s)).toBeNull();
		noteRenewal(s, T);
		expect(renewedAt(s)).toBe(T);
	});
});
