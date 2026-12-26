// How sure the icon of a day is (`icon_certainty` of a day of vigie-api, from the fourth day after today on, today + 4, counted
// from the 51 scenarios of the European model; absent from an API that does not work it out). An icon the scenarios do not back
// takes a small grey disc cut into its corner, a third or two thirds full: « juste 1 fois sur 3 », « 2 fois sur 3 » (the owner,
// 2026-12-26: « Là, on va prendre les camemberts »). The icon itself keeps its colours every day (the owner, the same evening:
// « on va peut-être garder l'icône colorée »). An icon they back takes no mark, nor does one of which nothing is said.
import type { BoardPalette } from './board';

/** The two steps that show: the icon proved right about one time in three, or two times in three, on past days. */
export type Unsure = 'low' | 'medium';

/** What the API said of the icon of a day, when it is worth a mark; null for a sure icon and for one of which nothing is said. */
export const unsureFrom = (v: unknown): Unsure | null => (v === 'low' || v === 'medium' ? v : null);

/** How many times out of three the icon proved right. */
export const TIMES_OF_3: Record<Unsure, 1 | 2> = { low: 1, medium: 2 };

// The mark, in the 128 units of the icons: at the top right corner, inside the box, so that neither the icon nor its cell moves.
const X = 108,
	Y = 26,
	R = 20,
	RING = 5.5;
/**
 * The gap around the mark, a little wider than that of the clouds of the icons (5): it takes the whole ray of the sun that ends
 * there, and parts the mark from a grey cloud.
 */
const GAP = 7;
/** How wide the mark is, in pixels, whatever the size of the icon (the owner's choice, at 9 px). */
const PX = 9;
const r2 = (v: number) => Math.round(v * 100) / 100;

/** The disc: a ring, and the part of it that is full, clockwise from the top. */
function disc(step: Unsure): string {
	const r = R - RING / 2,
		turn = (2 * Math.PI * TIMES_OF_3[step]) / 3;
	return (
		`<circle cx="${X}" cy="${Y}" r="${r}" fill="none" stroke="currentColor" stroke-width="${RING}"/>` +
		`<path d="M${X} ${Y}L${X} ${r2(Y - r)}A${r} ${r} 0 ${turn > Math.PI ? 1 : 0} 1 ${r2(X + r * Math.sin(turn))} ${r2(Y - r * Math.cos(turn))}Z"/>`
	);
}

/** The disc alone, for the legend; `currentColor`. */
export const discSvg = (step: Unsure, size: number): string =>
	`<svg width="${size}" height="${size}" viewBox="${X - R} ${Y - R} ${2 * R} ${2 * R}" fill="currentColor" aria-hidden="true">${disc(step)}</svg>`;

/**
 * The drawing of an icon `size` wide with the mark cut into its corner, in the grey of the second texts of the palette; `id` is
 * unique in the page.
 */
export function markUnsure(P: BoardPalette, body: string, step: Unsure, id: string, size: number): string {
	// The cut is part of the icon and grows with it; the disc in it does not.
	const k = Math.round((PX * 128_000) / (2 * R * size)) / 1000,
		fit = `transform="matrix(${k} 0 0 ${k} ${r2(X * (1 - k))} ${r2(Y * (1 - k))})"`;
	return (
		`<mask id="${id}-c" maskUnits="userSpaceOnUse" x="-64" y="-64" width="256" height="256"><rect x="-64" y="-64" width="256" height="256" fill="#fff"/><circle cx="${X}" cy="${Y}" r="${R + GAP}" fill="#000"/></mask>` +
		`<g mask="url(#${id}-c)">${body}</g><g color="${P.t2}" ${fit}>${disc(step)}</g>`
	);
}
