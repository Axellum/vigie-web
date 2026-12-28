import { describe, expect, it } from 'vitest';
import type { CardWarnings } from './homeCard';
import {
	KEPT_KEY,
	KEPT_MAX_AGE_S,
	keepCard,
	keptWarnings,
	readKept,
	usableKept,
	type KeptCard
} from './keptCard';

const NOW = 1_795_770_000;
const iso = (s: number) => new Date(s * 1000).toISOString();

function kept(over: Partial<KeptCard> = {}): KeptCard {
	return {
		version: 1,
		cell: '42.3,9.15',
		lang: 'fr',
		at: NOW - 600,
		answer: { point: { current: { temp_c: 12 } }, read_utc: NOW - 700 },
		warnings: null,
		...over
	};
}

function memory(): Storage {
	const m = new Map<string, string>();
	return {
		getItem: (k) => m.get(k) ?? null,
		setItem: (k, v) => void m.set(k, v),
		removeItem: (k) => void m.delete(k),
		clear: () => m.clear(),
		key: () => null,
		get length() {
			return m.size;
		}
	};
}

describe('usableKept', () => {
	it('takes a copy of this cell, in this language, recent enough', () => {
		expect(usableKept(kept(), '42.3,9.15', 'fr', NOW)).not.toBeNull();
	});
	it('leaves another cell, another language, an old copy, or something else', () => {
		expect(usableKept(kept(), '43.3,5.35', 'fr', NOW)).toBeNull();
		expect(usableKept(kept(), '42.3,9.15', 'en', NOW)).toBeNull();
		expect(usableKept(kept({ at: NOW - KEPT_MAX_AGE_S - 1 }), '42.3,9.15', 'fr', NOW)).toBeNull();
		expect(usableKept(kept({ at: NOW + 3600 }), '42.3,9.15', 'fr', NOW)).toBeNull();
		expect(usableKept({ ...kept(), version: 2 }, '42.3,9.15', 'fr', NOW)).toBeNull();
		expect(usableKept({ ...kept(), answer: null }, '42.3,9.15', 'fr', NOW)).toBeNull();
		expect(usableKept('x', '42.3,9.15', 'fr', NOW)).toBeNull();
		expect(usableKept(null, '42.3,9.15', 'fr', NOW)).toBeNull();
	});
});

describe('keptWarnings', () => {
	const w: CardWarnings = {
		max_level: 'orange',
		server_utc: NOW - 600,
		note: null,
		attribution: 'Météo-France',
		vigilances: [
			{ id: 'a', source: 'mf', country: 'FR', level: 'orange', expires: iso(NOW - 60) },
			{ id: 'b', source: 'mf', country: 'FR', level: 'yellow', expires: iso(NOW + 3600) }
		]
	};
	it('leaves out a warning past its end, and the highest level follows', () => {
		const now = keptWarnings(w, NOW)!;
		expect(now.vigilances.map((v) => v.id)).toEqual(['b']);
		expect(now.max_level).toBe('yellow');
		expect(now.server_utc).toBe(NOW);
		expect(keptWarnings({ ...w, vigilances: [w.vigilances[0]] }, NOW)!.max_level).toBe('none');
	});
	it('tells no absence once they have ended when the page could not tell what follows', () => {
		expect(
			keptWarnings({ ...w, vigilances: [w.vigilances[0]], unknown_after: true }, NOW)!.max_level
		).toBeNull();
		expect(keptWarnings({ ...w, unknown_after: true }, NOW)!.max_level).toBe('yellow');
	});
	it('tells no absence when they were read over three hours ago, and keeps those in force', () => {
		const old = NOW - 3 * 3600 - 1;
		expect(keptWarnings({ ...w, max_level: 'none', vigilances: [] }, NOW, old)!.max_level).toBeNull();
		expect(keptWarnings(w, NOW, old)!.max_level).toBe('yellow');
	});
	it('tells nothing when the copy did not know them', () => {
		expect(keptWarnings(null, NOW)).toBeNull();
		expect(keptWarnings({ ...w, max_level: null }, NOW)!.max_level).toBeNull();
	});
});

describe('readKept and keepCard', () => {
	it('keeps in the browser and posts to the app, then reads the newest of both', () => {
		const store = memory();
		const posted: unknown[] = [];
		const app = { chrome: { webview: { postMessage: (m: unknown) => posted.push(m) } } };
		const g = globalThis as { localStorage?: Storage };
		const before = g.localStorage;
		g.localStorage = store;
		try {
			const own = kept({ at: NOW - 900 });
			keepCard(own, app);
			expect(JSON.parse(store.getItem(KEPT_KEY)!)).toEqual(own);
			expect(posted).toEqual([{ type: 'vigie-card', version: 1, card: own }]);
			expect(readKept('42.3,9.15', 'fr', NOW, {})?.at).toBe(NOW - 900);
			// The app's copy, newer, wins; a broken copy of the browser is left.
			const given = kept({ at: NOW - 60 });
			expect(readKept('42.3,9.15', 'fr', NOW, { vigieKeptCard: given })?.at).toBe(NOW - 60);
			store.setItem(KEPT_KEY, '{not json');
			expect(readKept('42.3,9.15', 'fr', NOW, { vigieKeptCard: given })?.at).toBe(NOW - 60);
			expect(readKept('42.3,9.15', 'fr', NOW, {})).toBeNull();
		} finally {
			g.localStorage = before;
		}
	});
});
