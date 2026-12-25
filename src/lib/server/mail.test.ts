// What the journal says when a message does not leave: codes, never the address. Against a relay on a local port that
// refuses the recipient and repeats the address, as real ones do.
import { createServer, type Server, type Socket } from 'node:net';
import { afterEach, describe, expect, it } from 'vitest';
import { mailFailure, smtpMailer } from './mail';

const ADDRESS = 'personne.inventee@exemple.fr';
const message = { to: ADDRESS, subject: 'x', text: 'x' };

let relay: Server | null = null;
const sockets = new Set<Socket>();
afterEach(async () => {
	for (const s of sockets) s.destroy();
	sockets.clear();
	await new Promise<void>((done) => (relay ? relay.close(() => done()) : done()));
	relay = null;
});

/** A relay without TLS that answers `reply` to the command that names the recipient. */
async function refusing(reply: string): Promise<string> {
	const server = createServer((socket) => {
		sockets.add(socket);
		socket.on('error', () => {});
		socket.write('220 relay ESMTP\r\n');
		socket.on('data', (data) => socket.write(/^RCPT TO/i.test(String(data)) ? `${reply}\r\n` : '250 ok\r\n'));
	});
	relay = server;
	await new Promise<void>((done) => server.listen(0, '127.0.0.1', done));
	return `smtp://127.0.0.1:${(server.address() as { port: number }).port}?requireTLS=false&ignoreTLS=true`;
}

const failure = (url: string): Promise<Error> =>
	smtpMailer(url, 'vigie@example.org')
		.send(message)
		.then(
			() => {
				throw new Error('the message left');
			},
			(e: Error) => e
		);

describe('the reason a message did not leave', () => {
	it('is told in codes, without the address the relay repeats', async () => {
		const e = await failure(await refusing(`550 5.1.1 <${ADDRESS}> User unknown`));
		expect(e.message).toContain(ADDRESS);
		expect(mailFailure(e)).toBe('EENVELOPE, RCPT TO, 550 5.1.1');
	});

	it('keeps the reply code of a relay that gives no other', async () => {
		const e = await failure(await refusing(`450 ${ADDRESS} try again later`));
		expect(mailFailure(e)).toBe('EENVELOPE, RCPT TO, 450');
	});

	it('takes only a reply code and an enhanced code for one, whatever the relay writes there', async () => {
		expect(mailFailure(await failure(await refusing('550 5.39.80.12 blocked')))).toBe(
			'EENVELOPE, RCPT TO, 550'
		);
		expect(mailFailure(Object.assign(new Error('x'), { code: 'EENVELOPE', responseCode: 33612345678 }))).toBe(
			'EENVELOPE'
		);
	});

	it('says which wait ran out', () => {
		const e = Object.assign(new Error('Greeting never received'), {
			code: 'ETIMEDOUT',
			command: 'CONN',
			timeoutType: 'GREETING_TIMEOUT'
		});
		expect(mailFailure(e)).toBe('ETIMEDOUT, GREETING_TIMEOUT, CONN');
	});

	it('names what kept the relay from being reached', async () => {
		const url = await refusing('250 ok');
		await new Promise<void>((done) => relay!.close(() => done()));
		relay = null;
		const told = mailFailure(await failure(url));
		expect(told).toContain('ECONNREFUSED');
		expect(told).not.toContain('127.0.0.1');
	});

	it('never repeats the words of an error it does not know', () => {
		expect(mailFailure(new TypeError(`no ${ADDRESS}`))).toBe('TypeError');
		expect(mailFailure(Object.assign(new Error('x'), { code: ADDRESS, command: ADDRESS }))).toBe('Error');
		expect(mailFailure(ADDRESS)).toBe('unknown error');
	});
});
