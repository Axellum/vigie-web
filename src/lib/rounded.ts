// One rounding for a figure and its colour, with no import: the widget reads it too.

/**
 * A value rounded to `digits` decimals as the card writes it (`fmt` of vigie-card.js): halves up, so -0.5 is 0 and -1.5 is -1.
 * The figure written and the colour it takes (`tempTone` of ./widget/stripTones) both come from it, so they cannot part.
 */
export function rounded(value: number, digits = 0): number {
	const k = 10 ** digits;
	const r = Math.round(value * k) / k;
	// -0 is 0; a value that is no number stays one (NaN), never made 0: an unknown is not invented.
	return r === 0 ? 0 : r;
}
