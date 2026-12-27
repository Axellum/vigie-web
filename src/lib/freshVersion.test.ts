import { describe, expect, it } from 'vitest';
import {
	AGAIN_MS,
	ARRIVED_MS,
	AWAY_MS,
	IDLE_MS,
	inUse,
	keepView,
	mayRenew,
	moved,
	nextPage,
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

	it('the mouse on its way from the tab to the page does not count, over the page it does', () => {
		const back = shown({ awayMs: AWAY_MS });
		expect(moved(back, T + 400)).toBeNull();
		expect(moved(back, T + ARRIVED_MS + 1)).toBe(T + ARRIVED_MS + 1);
		expect(moved({ ...back, touchedAt: T + 300 }, T + 400)).toBe(T + 400);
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
	const page = (marked = false) => ({ querySelector: () => (marked ? {} : null) }) as unknown as Document;
	const field = (value: string, type = 'text', isConnected = true) => ({
		tagName: 'INPUT',
		type,
		value,
		isConnected
	});

	it('the pages of the account, a dialog or what a page marks, a field with something in it', () => {
		for (const path of ['/account', '/account/zones', '/me', '/login', '/join/abc', '/recover'])
			expect(inUse(page(), path, [])).toBe(true);
		expect(inUse(page(true), '/', [])).toBe(true);
		expect(inUse(page(), '/', [field('Biar')])).toBe(true);
		expect(inUse(page(), '/', [{ ...field('a', 'textarea'), tagName: 'TEXTAREA' }])).toBe(true);
	});

	it('not an empty field, a box ticked or the ruler of time, nor a page whose name only starts alike', () => {
		const fields = [field(''), field('on', 'checkbox'), field('12', 'range')];
		expect(inUse(page(), '/', fields)).toBe(false);
		expect(inUse(page(), '/mer', [])).toBe(false);
		expect(inUse(page(), '/mentions', [])).toBe(false);
	});

	it('not a field that is gone with its page', () => {
		expect(inUse(page(), '/', [field('Biar', 'text', false)])).toBe(false);
	});
});

describe('the page asked once a new version is known', () => {
	const url = (path: string) => ({ url: new URL(path, 'https://vigie.example') });
	const move = (type: string, from: string, to: string, willUnload = false) =>
		nextPage({ type, willUnload, from: url(from), to: url(to) });

	it('is loaded whole when a link leads to another page', () => {
		expect(move('link', '/sea', '/about?lang=fr#who')).toBe('https://vigie.example/about?lang=fr#who');
	});

	it('is left to the router between the activities of the sea map, whose view and bubble stay', () => {
		expect(move('link', '/sea/surf', '/sea/kite')).toBeNull();
		expect(move('link', '/sea', '/sea/surf?spot=x')).toBeNull();
		expect(move('link', '/sea/surf', '/sea/places')).toBe('https://vigie.example/sea/places');
		expect(move('link', '/sea/buoys', '/sea')).toBe('https://vigie.example/sea');
		expect(move('link', '/', '/sea')).toBe('https://vigie.example/sea');
	});

	it('is left to the router: the answer of a form, a move of the page itself, the back button, a link in the page', () => {
		// The form of the code sent by e-mail answers at /login, which is not the address with its language.
		expect(move('form', '/login?lang=fr', '/login')).toBeNull();
		expect(move('goto', '/sea', '/sea/surf')).toBeNull();
		expect(move('popstate', '/about', '/sea')).toBeNull();
		expect(move('link', '/sea', '/sea?min=12')).toBeNull();
		expect(move('link', '/sea', '/about', true)).toBeNull();
		expect(nextPage({ type: 'link', willUnload: false, from: url('/sea'), to: null })).toBeNull();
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
