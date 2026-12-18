// The data of a card whose code is loaded on demand ($lib/lazy.svelte): the card asks for it when it starts, which would wait for
// its code first. So the page asks for the same addresses as it opens the card, in parallel with the code, and the card takes
// these answers instead of asking again. An answer nobody takes is dropped after a while.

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
	// The card handles a failure when it takes the answer; one nobody takes must not be reported as unhandled.
	response.catch(() => {});
	early.set(url, { at: now, response });
}

/** The answer asked early for `url`, taken once; else a request made now. */
export function fetchEarly(url: string, now = Date.now()): Promise<Response> {
	dropOld(now);
	const entry = early.get(url);
	if (!entry) return fetch(url);
	early.delete(url);
	return entry.response;
}
