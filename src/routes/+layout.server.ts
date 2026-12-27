import { accountsEnabled } from '#lib/server/db.js';
import { basemapBase } from '#lib/server/basemap.js';
import { publicOrigin } from '#lib/server/origin.js';
import { openLangs } from '#lib/i18n.js';
import type { LayoutServerLoad } from './$types';

// The same for every visitor (public pages are cached): whether this server has accounts, not who is signed in.
export const load: LayoutServerLoad = ({ locals }) => ({
	lang: locals.lang,
	// The languages this server offers: the browser reads them here (src/routes/+layout.ts).
	langs: openLangs(),
	accounts: accountsEnabled(),
	origin: publicOrigin(),
	// Where Vigie's own base map is served, if it is: the maps show its still picture while MapLibre loads.
	basemap: basemapBase()
});
