// The API restarting: it answers 200 with a body cut in the middle (e2e/mock-api.mjs with MOCK_API_CUT). Until 21 December 2026 the
// site read such a body as a fault of its own (a SyntaxError, not an `ApiError`), and the home page answered 500. It now reads it as
// an API that does not answer: the page is served without what the API did not give. The site runs here on its own port, against
// its own stand-in of the API, without a database (the accounts are off).
import { spawn, type ChildProcess } from 'node:child_process';
import { existsSync } from 'node:fs';
import { createServer } from 'node:net';
import { expect, test } from './test';

test.skip(({ isMobile }) => isMobile, 'a request of the server: the same on a phone');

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

async function answering(url: string): Promise<void> {
	await expect
		.poll(
			async () =>
				(await fetch(url, { headers: { 'x-forwarded-for': '127.0.0.1' } }).catch(() => null))?.status ?? 0,
			{
				timeout: 60_000,
				intervals: [500]
			}
		)
		.toBe(200);
}

async function stop(child: ChildProcess): Promise<void> {
	if (child.exitCode !== null) return;
	const exited = new Promise((resolve) => child.once('exit', resolve));
	child.kill();
	await exited;
}

test('the home page answers 200, not 500, while the API answers bodies cut in the middle', async () => {
	test.setTimeout(120_000);
	expect(existsSync('build/index.js'), 'run npm run build first').toBe(true);
	const apiPort = await freePort();
	const api = spawn(process.execPath, ['e2e/mock-api.mjs'], {
		env: { ...process.env, MOCK_API_PORT: String(apiPort), MOCK_API_CUT: '1' },
		stdio: 'ignore'
	});
	const sitePort = await freePort();
	const site = `http://127.0.0.1:${sitePort}`;
	const env: NodeJS.ProcessEnv = {
		...process.env,
		PORT: String(sitePort),
		HOST: '127.0.0.1',
		ORIGIN: site,
		VIGIE_API_URL: `http://127.0.0.1:${apiPort}`
	};
	delete env.DATABASE_URL;
	let output = '';
	const server = spawn(process.execPath, ['build'], { env, stdio: ['ignore', 'pipe', 'pipe'] });
	server.stdout.on('data', (chunk) => (output += chunk));
	server.stderr.on('data', (chunk) => (output += chunk));
	try {
		await answering(`http://127.0.0.1:${apiPort}/v1/health`);
		await answering(`${site}/about`);
		const cut = await (
			await fetch(`http://127.0.0.1:${apiPort}/v1/vigilances/countries?uncovered=true`)
		).text();
		expect(() => JSON.parse(cut), 'the stand-in cuts its answers').toThrow();

		const home = await fetch(`${site}/`, { headers: { 'x-forwarded-for': '127.0.0.1' } });
		expect(home.status, output).toBe(200);
		expect(await home.text()).toContain('<h1');

		// A `/data/*` answer says the API did not answer, without the request it made.
		const hazards = await fetch(`${site}/data/hazards.json`, { headers: { 'x-forwarded-for': '127.0.0.1' } });
		expect(hazards.status).toBe(502);
		const said = await hazards.text();
		expect(said).toContain('unreadable');
		expect(said).not.toContain('/v1/');
		expect(output).not.toContain('SyntaxError');
	} finally {
		await stop(server);
		await stop(api);
	}
});
