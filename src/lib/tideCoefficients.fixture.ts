// The tide at four places on 28 and 29 December 2026, as the API gave it on the 28th, for the tests of the coefficients.
import type { TideExtreme } from './tides';

/** The high waters of Brest and their coefficients. */
export const BREST = [
	{ t: 1798351680, value: 102 },
	{ t: 1798396620, value: 93 },
	{ t: 1798440900, value: 94 },
	{ t: 1798485780, value: 84 },
	{ t: 1798530180, value: 84 }
];

const turns = (...all: [kind: 'high' | 'low', t: number, coefficient: number][]) =>
	all.map(([kind, t, coefficient]) => ({ kind, t, h: kind === 'high' ? 2 : -2, range: 4, coefficient }));

/** The turns of the sea there, each with the coefficient of its tide: the high water of Brest it comes from. */
export const PLACES: Record<
	string,
	{ lat: number; lon: number; turns: (TideExtreme & { coefficient: number })[] }
> = {
	Hossegor: {
		lat: 43.66,
		lon: -1.45,
		turns: turns(
			['high', 1798394940, 93],
			['low', 1798416060, 93],
			['high', 1798439220, 94],
			['low', 1798461420, 94],
			['high', 1798484400, 84],
			['low', 1798505460, 84]
		)
	},
	'Saint-Malo': {
		lat: 48.65,
		lon: -2.03,
		turns: turns(
			['high', 1798404540, 93],
			['low', 1798429080, 93],
			['high', 1798448580, 94],
			['low', 1798473840, 94],
			['high', 1798493460, 84],
			['low', 1798518000, 84]
		)
	},
	'Le Havre': {
		lat: 49.5,
		lon: 0.09,
		turns: turns(
			['low', 1798398720, 102],
			['high', 1798420740, 93],
			['low', 1798443180, 93],
			['high', 1798459560, 94],
			['low', 1798487940, 94],
			['high', 1798509960, 84]
		)
	},
	Dunkerque: {
		lat: 51.05,
		lon: 2.37,
		turns: turns(
			['low', 1798405680, 102],
			['high', 1798425180, 93],
			['low', 1798450320, 93],
			['high', 1798470060, 94],
			['low', 1798494720, 94],
			['high', 1798514400, 84]
		)
	}
};

/** Midnight in France, between the two days. */
export const MIDNIGHT = 1798498800;
