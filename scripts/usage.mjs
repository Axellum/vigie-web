// How many phones used the Android app, day by day, from the hellos it sends (src/lib/server/appUsage.ts), for the person
// who runs the site. Run where the site's database is reachable, with the site's settings, e.g. in the site's container:
//   podman exec vigie-web node scripts/usage.mjs                the last 30 days
//   podman exec vigie-web node scripts/usage.mjs --days 90
//   podman exec vigie-web node scripts/usage.mjs --versions     the same days, by version of the app
// A count is phones, not people: one a day for the app opened, one for its widgets, so a phone with both is in both
// columns. The days are UTC days. Phones behind one address that say hello too often in an hour are under-counted.
import { pathToFileURL } from 'node:url';
import postgres from 'postgres';

/**
 * Reads the counts and prints them; `out` prints a line. Throws an Error with a readable message.
 * @param {import('postgres').Sql} sql
 * @param {string[]} argv
 * @param {(line: string) => void} [out]
 */
export async function run(sql, argv, out = console.log) {
	let days = 30;
	let versions = false;
	for (let i = 0; i < argv.length; i++) {
		const word = argv[i];
		if (word === '--versions') versions = true;
		else if (word === '--days') {
			days = Number(argv[++i]);
			if (!Number.isInteger(days) || days < 1 || days > 3660) throw new Error('--days: 1 to 3660');
		} else throw new Error('usage: usage.mjs [--days n] [--versions]');
	}
	const rows = await sql`
		select day::text as day, platform, version, surface, hellos from app_usage
		where day > (now() at time zone 'utc')::date - ${days}::int
		order by day, platform, version, surface`;
	if (rows.length === 0) {
		out(`no hello in the last ${days} day(s)`);
		return;
	}
	/** @type {Map<string, { app: number, widget: number }>} */
	const byDay = new Map();
	/** @type {Map<string, { app: number, widget: number }>} */
	const byVersion = new Map();
	for (const r of rows) {
		const surface = /** @type {'app' | 'widget'} */ (r.surface);
		const d = byDay.get(r.day) ?? { app: 0, widget: 0 };
		d[surface] += r.hellos;
		byDay.set(r.day, d);
		const key = `${r.day}  ${r.platform} ${r.version}`;
		const v = byVersion.get(key) ?? { app: 0, widget: 0 };
		v[surface] += r.hellos;
		byVersion.set(key, v);
	}
	out(`${'day (UTC)'.padEnd(10)}  ${'app'.padStart(5)}  ${'widgets'.padStart(7)}`);
	for (const [day, c] of byDay) out(`${day}  ${String(c.app).padStart(5)}  ${String(c.widget).padStart(7)}`);
	const seen = [...byDay.values()];
	const most = Math.max(...seen.map((c) => c.app));
	const mean = seen.reduce((sum, c) => sum + c.app, 0) / seen.length;
	out(
		`${seen.length} day(s) with a hello: the app opened on ${mean.toFixed(1)} phone(s) a day, ${most} at most`
	);
	if (versions) {
		out('');
		for (const [key, c] of byVersion) out(`${key}  app ${c.app}  widgets ${c.widget}`);
	}
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
	const { DATABASE_URL } = process.env;
	if (!DATABASE_URL) throw new Error('DATABASE_URL must be set (the site settings)');
	const sql = postgres(DATABASE_URL, { max: 1, onnotice: () => {} });
	try {
		await run(sql, process.argv.slice(2));
	} catch (err) {
		console.error(/** @type {Error} */ (err).message);
		process.exitCode = 1;
	} finally {
		await sql.end();
	}
}
