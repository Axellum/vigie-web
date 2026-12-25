// The bounds of the words and blues of a rain rate, mm/h, for every page, widget and screen of the site: light under 2, moderate
// from 2, heavy from 8. They are those of the API's rain of now (ADR 0101 of vigie-api), which the owner chose for every client on
// 2026-12-20 at 17:21 ("C : 2 et 8 mm/h"); the Home Assistant card, the app and Méridien move to them too.

/** A rate of rain is moderate from this, mm/h. */
export const RAIN_MODERATE_FROM_MM_H = 2;
/** A rate of rain is heavy from this, mm/h. */
export const RAIN_HEAVY_FROM_MM_H = 8;

/** The word of a rain rate that is not nil. */
export const rainStrength = (mmH: number): 'light' | 'moderate' | 'heavy' =>
	mmH >= RAIN_HEAVY_FROM_MM_H ? 'heavy' : mmH >= RAIN_MODERATE_FROM_MM_H ? 'moderate' : 'light';
