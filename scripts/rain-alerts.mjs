// The alerts on criteria of the site (src/lib/server/rainAlerts.ts), for the person who runs it: list the zones and their
// rules, and put the rain soon on a zone or take it off, until the app sets them itself. Run where the site's database is
// reachable, with the site's settings, e.g. in the site's container:
//   podman exec vigie-web node scripts/rain-alerts.mjs --list
//   podman exec vigie-web node scripts/rain-alerts.mjs --add <zone id> [lead time in minutes: 5, 10, 15, 20 or 30]
//   podman exec vigie-web node scripts/rain-alerts.mjs --remove <zone id>
// A zone is a place of an account or of a device of the app; only a zone with a point (a circle) can have the rain soon. The
// positions are never printed.
import postgres from 'postgres';

const LEADS = [5, 10, 15, 20, 30];
const [action, zoneId, leadArg] = process.argv.slice(2);
const usage = 'usage: rain-alerts.mjs --list | --add <zone id> [minutes] | --remove <zone id>';
if (!['--list', '--add', '--remove'].includes(action)) throw new Error(usage);
if (action !== '--list' && !/^[0-9a-f-]{36}$/.test(zoneId ?? '')) throw new Error(usage);
const lead = leadArg === undefined ? 15 : Number(leadArg);
if (!LEADS.includes(lead)) throw new Error(`the lead time is one of ${LEADS.join(', ')} minutes`);
const { DATABASE_URL } = process.env;
if (!DATABASE_URL) throw new Error('DATABASE_URL must be set (the site settings)');

const sql = postgres(DATABASE_URL, { max: 1, onnotice: () => {} });
try {
	if (action === '--list') {
		const zones = await sql`
			select z.id, z.name, coalesce('account ' || u.name, 'app device ' || left(z.device_id::text, 8)) as owner,
				r.lead_minutes, r.status, r.read_at, r.last_sent_at
			from zones z
			left join users u on u.id = z.user_id
			left join alert_rules r on r.zone_id = z.id and r.kind = 'rain_soon'
			where z.lat is not null
			order by owner, z.name`;
		for (const z of zones) {
			const rule = z.lead_minutes
				? `rain soon ${z.lead_minutes} min, ${z.status ?? 'not read yet'}` +
					(z.read_at ? `, read ${z.read_at.toISOString()}` : '') +
					(z.last_sent_at ? `, last sent ${z.last_sent_at.toISOString()}` : '')
				: '-';
			console.log(`${z.id}  ${z.owner}  ${z.name}  [${rule}]`);
		}
		console.log(`${zones.length} zone(s) with a point`);
	} else if (action === '--add') {
		const added = await sql`
			insert into alert_rules (id, user_id, device_id, zone_id, kind, lead_minutes)
			select gen_random_uuid(), z.user_id, z.device_id, z.id, 'rain_soon', ${lead}
			from zones z where z.id = ${zoneId} and z.lat is not null
			on conflict (zone_id, kind) do update set lead_minutes = excluded.lead_minutes
			returning id`;
		if (!added.length) throw new Error(`no zone ${zoneId} with a point`);
		console.log(`the rain soon is on, ${lead} min ahead; the next run reads it (VIGIE_RAIN_INTERVAL_S)`);
	} else {
		const removed =
			await sql`delete from alert_rules where zone_id = ${zoneId} and kind = 'rain_soon' returning id`;
		console.log(removed.length ? 'the rain soon is off, with what it told' : 'no rain soon on this zone');
	}
} finally {
	await sql.end();
}
