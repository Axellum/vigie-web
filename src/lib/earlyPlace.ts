// Whether the address the browser opened is "Near me" with a place (`/near#48.853,2.349`, parsePlace in near.ts), as the
// app's first code reads it (src/hooks.client.ts), before the page's: a test without near.ts, which most pages do not load.
// It may accept an address parsePlace refuses (a latitude past 90): the cards' code is then asked for nothing.
export const PLACE_IN_HASH = /^#?-?\d{1,2}(?:\.\d+)?,-?\d{1,3}(?:\.\d+)?(?:,\d{1,4}(?:,[a-z]{1,20})?)?$/;

export function nearWithPlace(pathname: string, hash: string): boolean {
	return pathname === '/near' && PLACE_IN_HASH.test(hash.trim());
}
