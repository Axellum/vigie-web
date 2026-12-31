// @vitest-environment node
import { readFileSync, readdirSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import { isPlaceId } from '../sea/places';
import { APP_BEACHES, BEACHES, beachOf, beachSubject } from './beaches';
import { BEACH_STYLES } from './beachStyles';
import { readBeach } from './beachPaint';
import { HORIZON, crestAt, lookAt, towersOf } from './coast';
import type { LandHour, Spot } from './coast';
import { parasols, sails, tents } from './landmarks';
import { rhune } from './landmarks2';
import { weatherOf } from './light';

const DATA = new URL('./coasts/', import.meta.url);
const beach = (file: string) => {
	const raw = gunzipSync(readFileSync(new URL(`${file}.bin`, DATA)));
	return readBeach(raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength) as ArrayBuffer, file);
};

describe('the beaches that have a drawing', () => {
	it('have a file and a style each for the app, and no file is left over', () => {
		const files = APP_BEACHES.map((b) => b.file).sort();
		expect(readdirSync(DATA).filter((f) => f.endsWith('.bin'))).toEqual(files.map((f) => `${f}.bin`));
		expect(Object.keys(BEACH_STYLES).sort()).toEqual(files);
	});

	it('are found by the page of their bathing sites only', () => {
		const ids = BEACHES.flatMap((b) => b.places);
		expect(new Set(ids).size).toBe(ids.length);
		for (const id of ids) expect(isPlaceId(id)).toBe(true);
		expect(beachSubject('fr', beachOf('bathing-etretat-plage-9297')!)).toBe('Les falaises d’Étretat');
		expect(beachSubject('en', beachOf('bathing-etretat-plage-9297')!)).toBe('The cliffs of Étretat');
		expect(beachOf('bathing-plage-du-rey-0000')).toBeUndefined();
	});

	it.each(APP_BEACHES.map((b) => b.file))('%s: the sand comes to the eye, the sea to the horizon', (file) => {
		const { coast, style } = beach(file);
		// The width of the drawing on a phone, then on a screen.
		for (const W of [640, 700]) {
			const look = lookAt(coast, W);
			let sand = 0;
			for (let x = 0; x <= W; x += 10) {
				const shore = look.shore(x);
				// The water never climbs over the horizon.
				expect(shore).toBeGreaterThanOrEqual(HORIZON);
				if (shore < 400) sand++;
			}
			expect(sand).toBeGreaterThan(5);
			for (const { x, top, foot } of towersOf(coast, look, style)) {
				expect(Number.isFinite(x)).toBe(true);
				expect(top).toBeLessThan(foot);
			}
		}
	});
});

describe('what stands on a beach', () => {
	const at = (month: number, weather: Partial<LandHour['weather']> = {}, night = 0) =>
		({
			month,
			weather: { ...weatherOf({ code: 1, mm: 0, windKmh: 10 }), ...weather },
			light: { night }
		}) as LandHour;

	it('is out in the fine days of the season only', () => {
		for (const things of [tents, parasols]) {
			expect(things.folded!(at(7))).toBe(false);
			expect(things.folded!(at(12))).toBe(true);
			expect(things.folded!(at(7, { rain: 1 }))).toBe(true);
			expect(things.folded!(at(7, { windKmh: 70 }))).toBe(true);
			expect(things.folded!(at(7, {}, 1))).toBe(true);
		}
	});

	it('sees no sail at night, in the fog, under a storm nor in a gale', () => {
		for (const sail of sails) {
			expect(sail.away!(at(12))).toBe(false);
			for (const h of [at(7, {}, 1), at(7, { fog: true }), at(7, { storm: true }), at(7, { windKmh: 60 })])
				expect(sail.away!(h)).toBe(true);
		}
	});
});

describe('the antenna of La Rhune', () => {
	const { coast } = beach('luz'),
		look = lookAt(coast, 640);
	const { azimuth, metres } = rhune.at as { azimuth: number; metres: number };
	const crest = (from: number) => crestAt(coast, look, from, metres);
	/** The heights its mast goes through, drawn over a relief whose crest is at `top`. */
	function mast(top: number | undefined) {
		const ys: number[] = [];
		const g = new Proxy({} as Record<string, unknown>, {
			get: (own, key: string) =>
				own[key] ?? (key === 'moveTo' || key === 'lineTo' ? (_x: number, y: number) => ys.push(y) : () => {}),
			set: (own, key: string, value) => ((own[key] = value), true)
		});
		rhune.draw(
			g as unknown as Parameters<typeof rhune.draw>[0],
			{ x: 200, y: () => 90, T: { near: '#334455' }, crest: () => top } as unknown as Spot
		);
		return ys;
	}

	it('stands on the summit the relief draws, where nothing beside it is higher', () => {
		const top = crest(azimuth)!;
		expect(top).toBeLessThan(HORIZON);
		for (let aside = -4; aside <= 4; aside += 0.05)
			expect(crest(azimuth + aside) ?? HORIZON).toBeGreaterThanOrEqual(top);
		// Its foot in the relief, its head over it.
		const [foot, head] = mast(top);
		expect(foot).toBeGreaterThan(top);
		expect(foot - top).toBeLessThan(5);
		expect(top - head).toBeGreaterThan(10);
	});

	it('stands at its altitude where no relief is drawn there', () => {
		expect(crestAt(coast, look, azimuth + 180, metres)).toBeUndefined();
		expect(mast(undefined)).toEqual(mast(90));
	});
});
