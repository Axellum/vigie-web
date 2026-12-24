// For the tests only: the line between the site and its database, cut as a restart of the database or of its network cuts it.
import { connect, createServer, type Server, type Socket } from 'node:net';

/** How a connection ends: closed by the other side, reset, or closed after the message of a database that shuts down. */
export type Cut = 'closed' | 'reset' | 'shut down';

/** PostgreSQL's message to its clients when it is told to stop (ErrorResponse, SQLSTATE 57P01). */
const SHUT_DOWN = (() => {
	const fields = Buffer.from(
		'SFATAL\0VFATAL\0C57P01\0Mterminating connection due to administrator command\0\0'
	);
	const head = Buffer.alloc(5);
	head[0] = 0x45;
	head.writeInt32BE(4 + fields.length, 1);
	return Buffer.concat([head, fields]);
})();

export interface Trap {
	/** Springs when the site sends a message that holds this text: the database never gets it. */
	asked?: string;
	/** Springs when the database sends an answer that holds this text: it did it, and the site never knows. */
	answered?: string;
	how: Cut;
	/** The other connections are cut at the same time (just before). */
	all?: boolean;
}

export class CutLine {
	/** Sprung once. */
	trap: Trap | null = null;
	/** True while the database does not answer: a new connection is refused. */
	down = false;
	private readonly open = new Set<(how: Cut) => void>();
	private readonly server: Server;

	/** The line to a database that listens on `port` of this machine. */
	constructor(port: number) {
		this.server = createServer((site) => this.join(site, port));
	}

	/** Its address, once it listens. */
	async listen(): Promise<string> {
		await new Promise<void>((resolve) => this.server.listen(0, '127.0.0.1', resolve));
		return `postgres://postgres@127.0.0.1:${(this.server.address() as { port: number }).port}/postgres`;
	}

	/** How many connections of the site are open. */
	get size(): number {
		return this.open.size;
	}

	/** Cuts every connection. */
	cut(how: Cut): void {
		for (const end of [...this.open]) end(how);
	}

	async close(): Promise<void> {
		const closed = new Promise((resolve) => this.server.close(resolve));
		this.cut('closed');
		await closed;
	}

	private join(site: Socket, port: number): void {
		site.on('error', () => {});
		if (this.down) return void site.resetAndDestroy();
		const database = connect(port, '127.0.0.1');
		const end = (how: Cut) => {
			this.open.delete(end);
			database.destroy();
			if (how === 'reset') site.resetAndDestroy();
			else if (how === 'shut down') site.end(SHUT_DOWN);
			else site.end();
		};
		this.open.add(end);
		const sprung = (message: Buffer, text: string | undefined) => {
			if (!text || !message.includes(text)) return false;
			const { how, all } = this.trap!;
			this.trap = null;
			if (all) for (const other of [...this.open]) if (other !== end) other(how);
			end(how);
			return true;
		};
		database.on('error', () => {});
		database.on('close', () => site.end());
		database.on('data', (answer) => {
			if (!sprung(answer, this.trap?.answered) && site.writable) site.write(answer);
		});
		site.on('close', () => {
			this.open.delete(end);
			database.destroy();
		});
		site.on('data', (message) => {
			if (!sprung(message, this.trap?.asked) && database.writable) database.write(message);
		});
	}
}
