// The site stops by itself before Podman kills it. After SIGTERM adapter-node lets the requests in flight finish for
// SHUTDOWN_TIMEOUT seconds, then the site writes what it has just sent and closes its database pool (dispatcher.stop, closeDb,
// src/hooks.server.ts); Podman sends SIGKILL after StopTimeout. adapter-node's default of 30 s against Podman's 10 s ended a stop
// in SIGKILL whenever a request was in flight.
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const ROOT = join(import.meta.dirname, '..', '..', '..');
const read = (path: string) => readFileSync(join(ROOT, path), 'utf8');

function seconds(text: string, pattern: RegExp, what: string): number {
	const match = pattern.exec(text);
	expect(match, `${what} is not set`).not.toBeNull();
	return Number(match![1]);
}

describe('the stop of the site on the rented server', () => {
	it('ends before Podman sends SIGKILL', () => {
		const quadlet = read('deploy/vps/vigie-web.container');
		const shutdown = seconds(quadlet, /^Environment=SHUTDOWN_TIMEOUT=(\d+)$/m, 'SHUTDOWN_TIMEOUT');
		const stop = seconds(quadlet, /^StopTimeout=(\d+)$/m, 'StopTimeout');
		const hooks = read('src/hooks.server.ts');
		const pool = seconds(hooks, /closeDb\((\d+)\)/, 'the timeout of closeDb');
		const sending = seconds(hooks, /dispatcher\?\.stop\((\d+)_000\)/, 'the timeout of dispatcher.stop');
		expect(shutdown + sending + pool).toBeLessThan(stop);
	});
});
