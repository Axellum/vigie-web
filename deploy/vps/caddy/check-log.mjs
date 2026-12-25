// Checks that Caddy, with the Caddyfile of the rented server, writes nothing about a visitor: neither in its log nor in its
// metrics. Behind it, a made-up site; in front, a visitor who leaves in the middle of an answer, sends a form that makes no
// sense, stops halfway through hundreds of others, asks too often, then finds the site down. What failed must have left its
// line, and no line may say who or which page.
//   node deploy/vps/caddy/check-log.mjs <the command that runs Caddy in the foreground>     (needs ports 2019, 3000, 8082, 8090)
import { spawn } from 'node:child_process';
import { createServer, get } from 'node:http';
import { connect } from 'node:net';
import { setTimeout as wait } from 'node:timers/promises';

// Another loopback address than the one of the servers, so that finding it can only mean the visitor.
const VISITOR = '127.0.0.2';
const EXPECTED = {
	'an answer cut short': /aborting with incomplete response/,
	'a limit reached': /rate limit exceeded/,
	'a failed request': /"logger":"http\.log\.error".*"status":502/
};
const FORBIDDEN = {
	'the address': /127\.0\.0\.2/,
	'the page': /visited/,
	'the browser': /a-browser/,
	// Now and then the address, when many leave at once: never the text, rather than wait for the day it has one.
	'the text of an error': /"logger":"http\.log\.error".*"msg"/
};

/** One request of the visitor on a connection of its own, with the end of its head and its body; `leave` cuts it on the way. */
function visit(head, { rest = '\r\n', leave = false } = {}) {
	return new Promise((resolve, reject) => {
		const socket = connect({ host: '127.0.0.1', port: 8090, localAddress: VISITOR });
		let answer = '';
		socket.setTimeout(10_000, () => socket.destroy(new Error(`no answer to ${head}`)));
		socket.on('connect', () => {
			socket.write(
				`${head} HTTP/1.1\r\nHost: localhost:8090\r\nUser-Agent: a-browser\r\nConnection: close\r\n`
			);
			socket.write(rest);
			if (leave && rest !== '\r\n') setTimeout(() => socket.resetAndDestroy(), 100);
		});
		socket.on('data', (chunk) => {
			answer += chunk.toString('latin1').slice(0, 200);
			// Read no more, then leave: Caddy, stuck in a write, names both ends of the connection in its error.
			if (!leave) return;
			socket.pause();
			setTimeout(() => socket.resetAndDestroy(), 300);
		});
		socket.on('error', (error) => (leave ? resolve(answer) : reject(error)));
		socket.on('close', () => resolve(answer));
	});
}

/** The metrics of Caddy (not with fetch: it says it comes from a page, which the administration of Caddy refuses). */
function readMetrics() {
	return new Promise((resolve, reject) => {
		get('http://127.0.0.1:2019/metrics', async (response) => {
			let text = '';
			for await (const chunk of response) text += chunk;
			resolve(text);
		}).on('error', reject);
	});
}

let seen; // the visitor, as Caddy sees them
const site = createServer((request, response) => {
	seen = request.headers['x-forwarded-for'];
	request.on('error', () => {});
	if (!request.url.startsWith('/visited/long')) return request.resume().on('end', () => response.end('{}'));
	const more = setInterval(() => response.write('x'.repeat(200_000)), 5);
	response.on('close', () => clearInterval(more));
});
const api = createServer((_request, response) => response.end('{}'));
await Promise.all(
	[site, api].map((server, i) => new Promise((done) => server.listen([3000, 8082][i], '127.0.0.1', done)))
);

function stop(server) {
	return new Promise((done) => {
		server.close(done);
		server.closeAllConnections();
	});
}

const [command, ...args] = process.argv.slice(2);
const caddy = spawn(command, args, { stdio: ['ignore', 'pipe', 'pipe'] });
let log = '';
for (const output of [caddy.stdout, caddy.stderr]) output.on('data', (chunk) => (log += chunk));
const over = new Promise((done) => caddy.on('close', done));

const failures = [];
let metrics = '';
try {
	for (let i = 0; ; i++) {
		if (await readMetrics().catch(() => '')) break;
		if (i === 50) throw new Error('Caddy does not start');
		await wait(200);
	}
	await visit('GET /visited/long', { leave: true });
	await visit('POST /login?visited', { rest: 'Transfer-Encoding: chunked\r\n\r\nnonsense\r\n' });
	const half = { rest: 'Content-Length: 1000\r\n\r\nhalf=', leave: true };
	for (let i = 0; i < 8; i++)
		await Promise.all(Array.from({ length: 50 }, () => visit('POST /login?visited', half)));
	for (let i = 0; i < 12; i++) await visit('GET /v1/point?lat=1&lon=1&visited');
	await stop(site);
	await visit('GET /visited/down');
	await wait(500);
	metrics = await readMetrics();
} catch (error) {
	failures.push(error.message);
} finally {
	caddy.kill();
	await over;
	await Promise.all([site, api].map(stop));
}

console.log(log);
if (seen !== VISITOR) failures.push(`Caddy saw the visitor as ${seen}, not as ${VISITOR}`);
for (const [what, pattern] of Object.entries(EXPECTED))
	if (!pattern.test(log)) failures.push(`no line for ${what}`);
for (const [what, pattern] of Object.entries(FORBIDDEN)) {
	for (const line of log.split('\n')) if (pattern.test(line)) failures.push(`${what} is in the log: ${line}`);
	const kept = metrics.split('\n').filter((line) => pattern.test(line));
	if (kept.length) failures.push(`${what} is in ${kept.length} metrics, as ${kept[0]}`);
}
if (!/^caddy_http_requests_total/m.test(metrics)) failures.push('the metrics of Caddy are missing');
for (const failure of failures) console.error(`FAILED: ${failure}`);
process.exitCode = failures.length ? 1 : 0;
