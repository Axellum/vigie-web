// The address the browser shows, for what is written outside the pages (the dock, the ribbon, the link of the language). The router
// has it in two places: `page.shallow` after an address written by the page itself, `page.url` after a link, a `#…` one included,
// which leaves the former as it was. The browser's own is always the last one; the two are read to follow its changes.
import { browser } from '$app/env';
import { page } from '$app/state';

export function currentAddress(): URL {
	const routed = (page.shallow?.url ?? page.url) as URL;
	void page.url;
	return browser ? new URL(location.href) : routed;
}
