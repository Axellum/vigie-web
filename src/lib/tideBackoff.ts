// While the tides are drawn on the map, every other layer steps back (the alerts, the weather, the wind, the fires, the rain, the
// clouds, the beaches, the ski): the colours and the lines of the tides are read on an empty sea. The page says so beside the
// tides, with a button. The visitor's own choices (the layers' switches, kept in the browser) are never changed: the page only
// stops drawing them, and draws them again as soon as the tides are off, or as soon as the visitor asks for them ("restored").

/** Whether the other layers are held back: the tides are on and the visitor has not asked for the others. */
export function othersStepBack(tidesOn: boolean, restored: boolean): boolean {
	return tidesOn && !restored;
}

/** The "asked for the others" choice after the tides change: it lasts as long as the tides stay on, and no longer. */
export function restoredWhile(tidesOn: boolean, restored: boolean): boolean {
	return tidesOn && restored;
}

/** Turning another layer on while the tides are drawn asks for it: more layers on than a moment ago brings them back. */
export function askedBack(tidesOn: boolean, before: number, now: number): boolean {
	return tidesOn && now > before;
}
