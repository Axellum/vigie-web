import { describe, expect, it } from 'vitest';
import { boardPalette } from './board';
import { iconSvg } from './boardArt';
import { discSvg, unsureFrom } from './iconCertainty';
import { ICONS, type IconKind } from './familyIcons';

const kinds = Object.keys(ICONS) as IconKind[];
/** A drawing with the ids of its masks, unique to each, taken out. */
const bare = (svg: string) => svg.replace(/vb\d+/g, 'vb');

describe('the certainty of an icon', () => {
	it('is kept only when it is worth a mark', () => {
		expect(['low', 'medium'].map(unsureFrom)).toEqual(['low', 'medium']);
		expect(['high', 'LOW', '', 1, 0.3, true, null, undefined, {}].map(unsureFrom)).toEqual(
			Array(9).fill(null)
		);
	});

	it('changes nothing of an icon that is sure, or of which nothing is said', () => {
		for (const theme of ['light', 'dark', 'sky'] as const) {
			const P = boardPalette(theme);
			for (const kind of kinds) {
				const before = bare(iconSvg(P, kind, 30));
				expect(before).not.toContain('vb-c');
				expect(bare(iconSvg(P, kind, 30, undefined, null))).toBe(before);
				expect(bare(iconSvg(P, kind, 30, undefined, undefined))).toBe(before);
			}
		}
		expect(iconSvg(boardPalette('dark'), null, 30, undefined, 'low')).toBe('');
	});

	it('keeps the colours and the box of an unsure icon, and adds a grey disc of the ground it is on', () => {
		// The full part of the disc ends at 4 o'clock (a third) or at 8 o'clock (two thirds).
		const full = {
			low: 'A17.25 17.25 0 0 1 122.94 34.63Z"/></g></svg>',
			medium: 'A17.25 17.25 0 1 1 93.06 34.63Z"/></g></svg>'
		};
		for (const theme of ['light', 'dark', 'sky'] as const) {
			const P = boardPalette(theme);
			for (const kind of kinds)
				for (const step of ['low', 'medium'] as const) {
					const plain = bare(iconSvg(P, kind, 30)),
						marked = bare(iconSvg(P, kind, 30, undefined, step));
					const [box, body] = [
						plain.slice(0, plain.indexOf('>') + 1),
						plain.slice(plain.indexOf('>') + 1, -6)
					];
					expect(marked.startsWith(box), kind).toBe(true);
					expect(marked, kind).toContain(`<g mask="url(#vb-c)">${body}</g><g color="${P.t2}" transform=`);
					expect(marked.endsWith(full[step]), `${kind} ${step}`).toBe(true);
				}
		}
	});

	it('draws the disc 9 px wide in an icon of any size, in the middle of its cut', () => {
		for (const size of [30, 34, 60]) {
			const svg = iconSvg(boardPalette('dark'), 'soleil', size, undefined, 'low');
			expect(svg).toContain('<circle cx="108" cy="26" r="27" fill="#000"/>');
			const [k, , , , x, y] = /transform="matrix\(([^)]+)\)"/.exec(svg)![1].split(' ').map(Number);
			expect((40 * k * size) / 128).toBeCloseTo(9, 1);
			expect(108 * k + x).toBeCloseTo(108, 1);
			expect(26 * k + y).toBeCloseTo(26, 1);
		}
	});

	it('gives each drawing a cut of its own', () => {
		const P = boardPalette('light');
		const ids = [0, 1].flatMap(() =>
			[...iconSvg(P, 'averses', 30, undefined, 'low').matchAll(/mask id="([^"]+)"/g)].map((m) => m[1])
		);
		expect(ids).toHaveLength(4);
		expect(new Set(ids).size).toBe(4);
	});

	it('fills a third or two thirds of the disc, clockwise from the top', () => {
		// The centre is 108, 26; the radius of the full part 17.25: a third ends at 4 o'clock, two thirds at 8 o'clock.
		expect(discSvg('low', 13)).toContain('M108 26L108 8.75A17.25 17.25 0 0 1 122.94 34.63Z');
		expect(discSvg('medium', 13)).toContain('M108 26L108 8.75A17.25 17.25 0 1 1 93.06 34.63Z');
	});
});
