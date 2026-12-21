import { error, redirect } from '@sveltejs/kit';
import { sessionUser } from '#lib/server/accounts.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { getZone } from '#lib/server/zones.js';
import type { PageServerLoad } from './$types';

// One zone of the account, on a map (a drawn zone has no public page to show it): the only page that loads the corners of a
// drawn zone (getZone), which the list of the account leaves out; one kept before the bound on corners shows its surface.
export const load: PageServerLoad = async ({ cookies, url, params, setHeaders }) => {
	if (!accountsEnabled()) error(404, 'Accounts are not open on this server');
	setHeaders({ 'cache-control': 'private, no-store' });
	const sql = await db();
	const user = await sessionUser(sql, cookies, url.protocol === 'https:');
	if (!user) redirect(303, '/login');
	const zone = await getZone(sql, user.id, params.id);
	if (!zone) error(404, 'No such zone');
	return { zone };
};
