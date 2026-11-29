import { error, redirect } from '@sveltejs/kit';
import { BASEMAP_HOST } from '#lib/basemap.js';
import {
	BASEMAP_BROWSER_TTL_S,
	BASEMAP_STYLES,
	basemapBase,
	getBasemapStyle,
	withVigieBase,
	type BasemapTheme
} from '#lib/server/basemap.js';
import type { RequestHandler } from './$types';

// The style of the base map with the address of its tiles written in: /data/basemap/light.json, /data/basemap/dark.json.
// With Vigie's own base map (VIGIE_BASEMAP), the low zooms come from it (`withVigieBase`). When the site cannot make the style
// (OpenFreeMap not reached since the site started), the map is sent to OpenFreeMap's own style, as before.
export const GET: RequestHandler = async ({ params, url }) => {
	const theme = params.theme;
	if (!Object.hasOwn(BASEMAP_STYLES, theme)) error(404, 'No such style');
	let style: Record<string, unknown>;
	try {
		style = (await getBasemapStyle(theme as BasemapTheme)).value;
	} catch {
		redirect(302, BASEMAP_STYLES[theme as BasemapTheme], { external: [BASEMAP_HOST] });
	}
	const base = basemapBase();
	if (base) style = withVigieBase(style, theme as BasemapTheme, base, url.origin);
	return Response.json(style, { headers: { 'cache-control': `public, max-age=${BASEMAP_BROWSER_TTL_S}` } });
};
