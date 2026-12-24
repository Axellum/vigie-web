// The passes over the outbox of the notifications (dispatchDeliveries, notify.ts), one at a time: asked for by the loops of the
// alerts as soon as they queued something, and every few seconds for what must be tried again. When the site stops, nothing
// more leaves, and what became of the pushes that left is written before the pool of the database closes.
import type { Sql } from './db';
import { dispatchDeliveries } from './notify';

export interface Dispatcher {
	/** One pass; 0 at once when one is under way or the site stops. Never rejects. */
	dispatch(logIdle?: boolean): Promise<number>;
	/** Nothing more leaves; waits, `timeoutMs` at most, for the outcomes of what left. */
	stop(timeoutMs: number): Promise<void>;
}

export function createDispatcher(db: () => Promise<Sql>, baseDelayMs: number): Dispatcher {
	const stopping = new AbortController();
	const { signal } = stopping;
	let pass: Promise<number> | null = null;
	const run = async (logIdle: boolean) => {
		try {
			const sent = await dispatchDeliveries(await db(), { baseDelayMs, signal });
			if (sent && logIdle) console.log(`notify: ${sent} queued notification(s) sent`);
			return sent;
		} catch (e) {
			console.error(`notify: retry dispatch failed (${(e as Error).message})`);
			return 0;
		}
	};
	return {
		async dispatch(logIdle = true) {
			if (pass || signal.aborted) return 0;
			pass = run(logIdle);
			try {
				return await pass;
			} finally {
				pass = null;
			}
		},
		async stop(timeoutMs) {
			stopping.abort();
			if (!pass) return;
			let timer: NodeJS.Timeout | undefined;
			const late = new Promise<void>((resolve) => (timer = setTimeout(resolve, timeoutMs)));
			await Promise.race([pass, late]);
			clearTimeout(timer);
		}
	};
}
