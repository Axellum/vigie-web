// The built site stops by itself when it is told to (SIGTERM, what Podman sends at a restart), with its pool of database
// connections open and its loops of alerts running. Until 20 December 2026 it did not: adapter-node closes the HTTP
// server and waits for the event loop to empty, and the pool kept it busy, so Podman killed it after 10 s, at every
// deploy. A call to the API still waiting (up to 90 s) kept it busy too, when the API was slow at that moment: the site now
// exits once its pool is closed. The site runs here against its own database (PGlite on a free port), as in
// e2e/test-db.spec.ts.
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, writeFileSync } from 'node:fs';
import { createServer, type Socket } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { PGlite } from '@electric-sql/pglite';
import { postgis } from '@electric-sql/pglite-postgis';
import { PGLiteSocketServer } from '@electric-sql/pglite-socket';
import webpush from 'web-push';
import { expect, test } from './test';
import { serializeBatches } from './pglite-batches.mjs';

// Podman waited 10 s before it killed the container (its default; StopTimeout of deploy/vps/vigie-web.container is now 15):
// the site, with no request in flight, has to stop well within that.
const PODMAN_STOP_S = 10;

async function freePort(): Promise<number> {
	return new Promise((resolve, reject) => {
		const server = createServer();
		server.once('error', reject);
		server.listen(0, '127.0.0.1', () => {
			const { port } = server.address() as { port: number };
			server.close(() => resolve(port));
		});
	});
}

/** Runs the built site against its own database and an API at `api`, waits a few rounds of its loops, starts what
 * `during` starts, sends SIGTERM and says how many seconds the site took to exit (`running` if it did not within
 * PODMAN_STOP_S + 5 s). */
async function stopTheSite(
	api: string,
	env: Record<string, string>,
	during: (site: string) => void = () => {}
): Promise<{ code: number | null | 'running'; seconds: number; output: string }> {
	const db = await PGlite.create({ extensions: { postgis } });
	const dbServer = new PGLiteSocketServer({ db, port: 0, host: '127.0.0.1', maxConnections: 16 });
	serializeBatches(dbServer);
	await dbServer.start();

	// Windows has no SIGTERM to send to another process (kill ends it at once): there, a file asks the site to run its
	// SIGTERM handlers, as Node does when the signal comes (it emits it on `process`).
	const dir = mkdtempSync(join(tmpdir(), 'vigie-e2e-stop-'));
	const flag = join(dir, 'stop');
	const preload = join(dir, 'stop-on-flag.mjs');
	writeFileSync(
		preload,
		`import { existsSync } from 'node:fs';
const t = setInterval(() => {
	if (!existsSync(${JSON.stringify(flag)})) return;
	clearInterval(t);
	process.emit('SIGTERM', 'SIGTERM');
}, 100);
t.unref();
`
	);

	const port = await freePort();
	const vapid = webpush.generateVAPIDKeys();
	const site = spawn(
		process.execPath,
		[...(process.platform === 'win32' ? ['--import', pathToFileURL(preload).href] : []), 'build'],
		{
			env: {
				...process.env,
				PORT: String(port),
				HOST: '127.0.0.1',
				ORIGIN: `http://127.0.0.1:${port}`,
				DATABASE_URL: `postgres://postgres@${dbServer.getServerConn()}/postgres`,
				VIGIE_API_URL: api,
				// Notifications on, as on the server: the loop of the sends runs every 5 s here.
				VIGIE_VAPID_PUBLIC_KEY: vapid.publicKey,
				VIGIE_VAPID_PRIVATE_KEY: vapid.privateKey,
				VIGIE_VAPID_SUBJECT: 'mailto:vigie@example.org',
				VIGIE_MATCH_INTERVAL_S: '5',
				...env
			},
			stdio: ['ignore', 'pipe', 'pipe']
		}
	);
	let output = '';
	site.stdout.on('data', (chunk) => (output += chunk));
	site.stderr.on('data', (chunk) => (output += chunk));
	const exited = new Promise<number | null>((resolve) => site.once('exit', (code) => resolve(code)));

	try {
		// Migrated and listening (adapter-node runs the init hook, which opens the pool, before it listens).
		await expect
			.poll(
				async () => {
					const r = await fetch(`http://127.0.0.1:${port}/about`, {
						headers: { 'x-forwarded-for': '127.0.0.1' }
					}).catch(() => null);
					return r?.status ?? 0;
				},
				{ timeout: 60_000, intervals: [500] }
			)
			.toBe(200);
		// A few rounds of the loops (the first match at 5 s, then every 5 s), as on a server that has run for a while.
		await new Promise((resolve) => setTimeout(resolve, 7_000));
		during(`http://127.0.0.1:${port}`);
		await new Promise((resolve) => setTimeout(resolve, 500));

		const asked = performance.now();
		if (process.platform === 'win32') writeFileSync(flag, '');
		else site.kill('SIGTERM');
		const code = await Promise.race([
			exited,
			new Promise<'running'>((resolve) => setTimeout(() => resolve('running'), PODMAN_STOP_S * 1000 + 5_000))
		]);
		const seconds = (performance.now() - asked) / 1000;
		console.log(
			`the site ${code === 'running' ? 'still runs' : 'stopped'} ${seconds.toFixed(1)} s after SIGTERM`
		);
		return { code, seconds, output };
	} finally {
		if (site.exitCode === null) site.kill('SIGKILL');
		await exited;
		await dbServer.stop();
		await new Promise((resolve) => setImmediate(resolve));
		await db.close();
	}
}

test('the site stops by itself on SIGTERM, with its database pool open', async () => {
	test.setTimeout(120_000);
	expect(existsSync('build/index.js'), 'run npm run build first').toBe(true);

	// No API answers: the loops still take their connections from the pool.
	const { code, seconds, output } = await stopTheSite('http://127.0.0.1:9', {});
	expect(code, `still running ${seconds.toFixed(1)} s after SIGTERM\n${output}`).toBe(0);
	expect(seconds, output).toBeLessThan(PODMAN_STOP_S - 2);
});

test('the site stops by itself on SIGTERM while a request and a loop wait for an API that does not answer', async () => {
	test.setTimeout(120_000);
	expect(existsSync('build/index.js'), 'run npm run build first').toBe(true);

	// An API that takes the connections and never answers, as one that has just restarted: the loop of the alerts waits
	// for it (90 s), and so does the request of a visitor (60 s).
	const sockets: Socket[] = [];
	const silent = createServer((socket) => {
		// The site's end of the connection goes with the site: its reset is expected.
		socket.on('error', () => {});
		sockets.push(socket);
	});
	await new Promise<void>((resolve) => silent.listen(0, '127.0.0.1', resolve));
	const api = `http://127.0.0.1:${(silent.address() as { port: number }).port}`;
	const visitor = new AbortController();
	try {
		const { code, seconds, output } = await stopTheSite(api, { SHUTDOWN_TIMEOUT: '2' }, (site) => {
			void fetch(`${site}/data/point.json?lat=48.85&lon=2.35`, {
				headers: { 'x-forwarded-for': '127.0.0.1' },
				signal: visitor.signal
			}).catch(() => {});
		});
		expect(sockets.length, 'the site did not call the API').toBeGreaterThan(0);
		expect(code, `still running ${seconds.toFixed(1)} s after SIGTERM\n${output}`).toBe(0);
		// 2 s for the request, then the pool (5 s at most): well under what Podman waits.
		expect(seconds, output).toBeLessThan(PODMAN_STOP_S - 2);
	} finally {
		visitor.abort();
		for (const socket of sockets) socket.destroy();
		await new Promise((resolve) => silent.close(resolve));
	}
});
