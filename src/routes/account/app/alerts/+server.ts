import { error, json } from '@sveltejs/kit';
import { bearer, deviceBySecret } from '#lib/server/appDevices.js';
import { accountsEnabled, db } from '#lib/server/db.js';
import { fcmEnabled } from '#lib/server/fcm.js';
import { listDeviceRules, parseRules, RuleError, setDeviceRules } from '#lib/server/rainAlerts.js';
import type { RequestHandler } from './$types';

// The alerts on criteria of a device of the app (rainAlerts.ts, spotAlerts.ts, gustAlerts.ts, auroraAlerts.ts), with
// `Authorization: Bearer <secret>` as /account/app/device: GET its rules (each `on`, `paused` when its place, spot or area could
// not be read lately, `outside` where nothing is read for it, or `waiting` before its first reading) and what they told in 30
// days; PUT `{ rules: [...] }` makes them be these: `{ kind: 'rain_soon', lat, lon, leadMinutes? }`,
// `{ kind: 'gusts_soon', lat, lon, thresholdKmh? }`, `{ kind: 'hail_soon', lat, lon }` or
// `{ kind: 'aurora_visible', lat, lon, auroraLevel?, night? }` on one of the device's places (named by its point, sent
// first with /account/app/device), `{ kind: 'activity_slot', target: { id, name, lat, lon }, activity, evening?, morning? }`
// on a spot, `{ kind: 'fresh_snow', target: { id, name, lat, lon }, thresholdCm? }` on a ski area (the API's ids). JSON,
// called by the app only; under /account because the site's proxy lets only /account write.
const NO_STORE = { 'cache-control': 'private, no-store', 'x-robots-tag': 'noindex, nofollow' };

function open(): void {
	if (!accountsEnabled() || !fcmEnabled()) error(404, 'The app’s notifications are not open on this server');
}

async function device(request: Request) {
	const secret = bearer(request.headers.get('authorization'));
	if (!secret) error(401, 'A device secret is expected');
	const sql = await db();
	const found = await deviceBySecret(sql, secret);
	if (!found) error(401, 'Unknown device');
	return { sql, id: found.id };
}

export const GET: RequestHandler = async ({ request }) => {
	open();
	const { sql, id } = await device(request);
	return json(await listDeviceRules(sql, id), { headers: NO_STORE });
};

export const PUT: RequestHandler = async ({ request }) => {
	open();
	const { sql, id } = await device(request);
	const rules = parseRules(await request.json().catch(() => null));
	if (rules instanceof RuleError) error(400, `Bad request (${rules.code})`);
	try {
		await setDeviceRules(sql, id, rules);
	} catch (err) {
		if (err instanceof RuleError) error(400, `Bad request (${err.code})`);
		throw err;
	}
	return json(await listDeviceRules(sql, id), { headers: NO_STORE });
};
