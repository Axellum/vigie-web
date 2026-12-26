// While the tides are drawn on the map, the other layers step back (the alerts, the wind, the fires, the rain, the clouds, the
// beaches, the ski), but the weather of the towns, which is on the land and makes room for the labels of the ports: the colours and the lines of the tides are read on an empty sea. The page says so beside the
// tides, with a button. The visitor's own choices (the layers' switches, kept in the browser) are never changed: the page only
// stops drawing them, and draws them again as soon as the tides are off, or as soon as the visitor asks for them ("restored").
// Asked for by the button, or by a layer turned on: the page keeps it in the browser, for the next tides and the next visits,
// until the visitor holds them back again. Brought back by an alert opened: for these tides only (`restoredWhile`).

/** Whether the other layers are held back: the tides are on and the visitor has not asked for the others. */
export function othersStepBack(tidesOn: boolean, restored: boolean): boolean {
	return tidesOn && !restored;
}

/** The others brought back by an alert opened, after the tides change: it lasts as long as the tides stay on, and no longer. */
export function restoredWhile(tidesOn: boolean, restored: boolean): boolean {
	return tidesOn && restored;
}

/** Turning another layer on while the tides are drawn asks for it: more layers on than a moment ago brings them back. */
export function askedBack(tidesOn: boolean, before: number, now: number): boolean {
	return tidesOn && now > before;
}
