// The data of a card whose code is loaded on demand ($lib/lazy.svelte): the card asks for it when it starts, which would wait for
// its code first. So the page asks for the same addresses as it opens the card, in parallel with the code, and the card takes
// these answers instead of asking again (each reader a copy: a card and a part of it may read the same address, like the tide of
// a spot). An answer is kept a short while only.

/** How long an answer asked early waits for its card. */
export const EARLY_KEEP_MS = 30_000;

const early = new Map<string, { at: number; response: Promise<Response> }>();

function dropOld(now: number) {
	for (const [url, entry] of early) if (now - entry.at > EARLY_KEEP_MS) early.delete(url);
}

/** Asks for `url` now, for a card that will read it with `fetchEarly` once its code is here. */
export function askEarly(url: string, now = Date.now()): void {
	dropOld(now);
	if (early.has(url)) return;
	const response = fetch(url);
	early.set(url, { at: now, response });
	// Only a good answer is kept for the next readers: after a failure, the card's "try again" asks the site again. The card
	// handles a failure it takes; one nobody takes must not be reported as unhandled.
	const drop = () => early.get(url)?.response === response && early.delete(url);
	response.then((r) => r.ok || drop(), drop);
}

/** A copy of the answer asked early for `url`, while it is kept; else a request made now. */
export function fetchEarly(url: string, now = Date.now()): Promise<Response> {
	dropOld(now);
	const entry = early.get(url);
	return entry ? entry.response.then((response) => response.clone()) : fetch(url);
}
