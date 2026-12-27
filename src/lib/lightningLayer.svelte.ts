// The "Lightning" layer of the map ($lib/lightning): off until the visitor turns it on, the choice kept in this browser. It reads
// `/data/lightning.json` while it is on and the page in sight. The ages go on between two answers: a source that stops makes the
// dots fade, then the map says that it does not know.
import type { FeatureCollection } from 'geojson';
import type { Box } from './geo';
import { copyAgeMs } from './swRoutes';
import {
	flashesInView,
	flashesNow,
	flashFeatures,
	lightningCover,
	lightningState,
	type Lightning,
	type LightningCover,
	type LightningState
} from './lightning';

export const LIGHTNING_KEY = 'vigie-lightning';
/** An image comes about every 5 minutes: asked a little oftener, so that it is not shown much later than it is there. */
const REFRESH_MS = 120_000;
const RETRY_MS = 60_000;

export class LightningLayer {
	#on = $state(false);
	/** This server shows the layer (`VIGIE_LIGHTNING`): off, a choice kept from before asks for nothing. */
	readonly #enabled: () => boolean;
	#held = $state.raw<{ value: Lightning; at: number } | null>(null);
	status = $state<'idle' | 'loading' | 'ok' | 'failed'>('idle');
	#now = $state(Date.now());
	#askedAt = 0;

	constructor(enabled: () => boolean) {
		this.#enabled = enabled;
	}

	get on() {
		return this.#on && this.#enabled();
	}
	set on(value: boolean) {
		this.#on = value;
		this.#now = Date.now();
		try {
			localStorage.setItem(LIGHTNING_KEY, JSON.stringify({ on: value }));
		} catch {
			// storage blocked: kept for this visit only
		}
	}

	restore() {
		try {
			const kept = JSON.parse(localStorage.getItem(LIGHTNING_KEY) ?? 'null') as { on?: unknown } | null;
			this.#on = kept?.on === true;
		} catch {
			// storage blocked or garbled: stays off
		}
	}

	readonly #elapsedS = $derived(this.#held ? Math.max(0, (this.#now - this.#held.at) / 1000) : 0);
	readonly #said = $derived(this.#held ? lightningState(this.#held.value, this.#elapsedS) : null);
	/** Null: nothing was answered yet. A failure without an answer in hand is "unknown". */
	readonly state = $derived<LightningState | null>(
		this.#said?.state ?? (this.status === 'failed' ? 'unknown' : null)
	);
	/** The age of the newest image, in whole minutes. */
	readonly delayMin = $derived(
		this.#said?.delayS == null ? null : Math.max(0, Math.floor(this.#said.delayS / 60))
	);
	readonly imageUtc = $derived(this.#held?.value.imageUtc ?? null);
	readonly attribution = $derived(this.on ? (this.#held?.value.attribution ?? null) : null);
	readonly #flashes = $derived(
		this.#held && this.state !== 'unknown' ? flashesNow(this.#held.value, this.#elapsedS) : []
	);
	readonly features = $derived<FeatureCollection | null>(
		this.on && this.#held && this.state !== 'unknown' ? flashFeatures(this.#flashes) : null
	);

	cover(view: Box | null): LightningCover {
		// Before an answer the box is not known: nothing is said of the place.
		return this.#held ? lightningCover(this.#held.value.area, view) : 'all';
	}
	seen(view: Box | null): number {
		return flashesInView(this.#flashes, view);
	}

	/** Ages what is held, and reads it again when it is old. Call it from an effect of the page and from a timer. */
	sync() {
		if (!this.on) return;
		this.#now = Date.now();
		// The clock of the device went back (set right after a start): the age of what is held is lost, so it is dropped and read again.
		if (this.#now < Math.max(this.#held?.at ?? 0, this.#askedAt)) {
			this.#held = null;
			if (this.status !== 'loading') this.status = 'idle';
		}
		if (this.status === 'loading' || (typeof document !== 'undefined' && document.hidden)) return;
		const wait = this.status === 'failed' || this.state === 'unknown' ? RETRY_MS : REFRESH_MS;
		// A timer of one minute may ring a little early: 5 s of grace, or it would wait one more turn.
		if (this.status !== 'idle' && Date.now() - this.#askedAt < wait - 5_000) return;
		void this.#load();
	}

	async #load() {
		this.status = 'loading';
		const askedAt = (this.#askedAt = Date.now());
		try {
			const response = await fetch('/data/lightning.json');
			if (!response.ok) throw new Error(String(response.status));
			const value = (await response.json()) as Lightning;
			// Counted from the request (a computer may have slept on the way), and from when the service worker kept the answer: without
			// a network it gives its last copy, whatever its age.
			this.#held = { value, at: askedAt - copyAgeMs(response.headers, Date.now()) };
			this.status = 'ok';
		} catch {
			// What is held keeps ageing: late, then unknown.
			this.status = 'failed';
		}
		this.#now = Date.now();
	}
}
