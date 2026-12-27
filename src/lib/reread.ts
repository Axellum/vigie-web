// When a page left open on screen reads again what may have come out since: a warning, a hazard. The page asks at each minute of
// its own clock whether the time has come, never while it is hidden (`pollWhileVisible`).

/** How long a page left open on screen waits before it reads the warnings again, as the home map does for the hazards: one that
 *  comes out must not wait there for the next visit, nor for the day the reading is too old to tell an absence. */
export const REREAD_MS = 5 * 60_000;
/** The same after a request that got no answer, such as that of a phone awake before its network: at the next minute of the page. */
export const RETRY_MS = 50_000;

/** Whether the time to read again has come; a clock that went back is no reason to wait longer. */
export function due(againAt: number | undefined, now: number): boolean {
	return againAt == null || againAt <= now || againAt > now + REREAD_MS;
}

/**
 * When to read again after a request made at `askedAt` and over at `now`. Counted from the request when it was answered, a little
 * short: the fifth minute of the page after it must not come just too early.
 */
export function nextReading(answered: boolean, askedAt: number, now: number): number {
	return answered ? askedAt + REREAD_MS - 10_000 : now + RETRY_MS;
}

/**
 * When what a page was loaded with was read, on the browser's clock (ms). The site tells it on its own (`readAtS`, seconds): for a
 * browser whose clock is a few seconds late, that would be in the future, and a page just made would pass for one never read. So it
 * is never after the moment the load, known by its `key`, arrived.
 */
export function readAtOfLoad(): (key: string, readAtS: number | null) => number | undefined {
	let arrived: { key: string; at: number } | null = null;
	return (key, readAtS) => {
		if (arrived?.key !== key) arrived = { key, at: Date.now() };
		return readAtS == null ? undefined : Math.min(readAtS * 1000, arrived.at);
	};
}
