// The app's first code in the browser, run before the page's. On "Near me" opened with a place in its address, the code of
// the place's cards (PlaceCard, which the page loads on demand) is asked now, alongside the page's own files, rather than
// once the page has started and read the address: about half a second sooner on a slow mobile connection (2026-12-18). The
// page's own import() then finds the same module on its way; a failure is the page's to show (LazyNote).
import type { ClientInit } from '@sveltejs/kit/hooks';
import { nearWithPlace } from '#lib/earlyPlace.js';

export const init: ClientInit = () => {
	if (nearWithPlace(location.pathname, location.hash))
		void import('#lib/components/PlaceCard.svelte').catch(() => undefined);
};
