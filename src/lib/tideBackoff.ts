// While the tides are drawn on the map, the rain (radar, forecast, observed) and the clouds step back: they would cover the
// sea. The visitor's own choices (the layers' switches, kept in the browser) are never changed: the page only stops drawing
// them, and draws them again as soon as the tides are off, or as soon as the visitor asks for them back ("restored").

/** Whether the rain and the clouds are held back: the tides are on and the visitor has not asked for the rain back. */
export function rainStepsBack(tidesOn: boolean, restored: boolean): boolean {
	return tidesOn && !restored;
}

/** The "asked for the rain back" choice after the tides change: it lasts as long as the tides stay on, and no longer. */
export function restoredWhile(tidesOn: boolean, restored: boolean): boolean {
	return tidesOn && restored;
}

/** Whether there is anything to hold back (a rain or cloud layer is on): the note is shown only then. */
export function hasRainOrClouds(layers: {
	radar: boolean;
	rainField: boolean;
	observedRain: boolean;
	clouds: boolean;
}): boolean {
	return layers.radar || layers.rainField || layers.observedRain || layers.clouds;
}
