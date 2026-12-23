// The trial pages (/dev/…) are for the people who work on the site: a public site answers 404.
import { error } from '@sveltejs/kit';
import { dev } from '$app/env';
import { VIGIE_DEV_PAGES } from '$app/env/private';
import type { LayoutServerLoad } from './$types';

export const load: LayoutServerLoad = () => {
	if (!dev && VIGIE_DEV_PAGES !== '1') error(404, 'Not found');
};
