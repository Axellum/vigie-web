// The "Clouds" layer of a map ($lib/cloudField): off by default until the visitor turns it on; then the low, medium and high
// clouds of AROME for the instant chosen with `setTime`, each tier on or off on its own. Fetches `/data/cloud-field` (cached 5 min
// on the server); the images themselves are drawn by $lib/cloudFieldPainter.
//
// To put it on the home map, with its moment ($lib/mapMoment):
//   const clouds = new CloudFieldLayer();
//   clouds.restore();                                   // once in the browser: the visitor's choice
//   clouds.attach(map, before);                         // each time the map's style has loaded (under the first label)
//   $effect(() => clouds.setTime(moment.t));            // the instant of the ruler (epoch seconds)
//   $effect(() => (clouds.on ? moment.offer('clouds', clouds.times, CLOUD_FRAME_OPTIONS) : moment.withdraw('clouds')));
//   clouds.setTheme('dark' | 'light');                  // with the map's theme
//   clouds.sync();                                      // now and then: fetches the list when on and old
//   clouds.destroy();                                   // when the map goes away
import type { Map as MlMap } from 'maplibre-gl';
import { CLOUD_TIERS, type CloudField, type CloudFieldFrame, type CloudTier } from './cloudField';
import { pickFrame, type FrameOptions } from './mapMoment.svelte';
import {
	CloudFieldPainter,
	type CloudBefore,
	type CloudPaintStats,
	type CloudTheme
} from './cloudFieldPainter';

/** The API gives an image an hour: each stands for half an hour on either side of its time (the rule of `MapMoment`). */
export const CLOUD_FRAME_OPTIONS: FrameOptions = { stepS: 3600 };

/** The valid times of the images (epoch seconds), what a layer offers to the map's moment (`MapMoment.offer`). */
export function cloudTimes(field: CloudField | null): number[] {
	return field?.status === 'ok' ? field.frames.map((f) => f.validUtc) : [];
}

/**
 * The image to show at `t` (epoch seconds), chosen as every layer of the map chooses its own (`pickFrame` of $lib/mapMoment; kept out of $lib/cloudField, which the painting worker reads):
 * the nearest, at most half an hour away, the earlier one on a tie. Null when none is that close: no image of another time
 * stands in for it.
 */
export function frameAt(field: CloudField | null, t: number): CloudFieldFrame | null {
	if (!field || field.status !== 'ok' || !Number.isFinite(t)) return null;
	const frame = pickFrame(cloudTimes(field), t, CLOUD_FRAME_OPTIONS);
	return frame ? field.frames[frame.index] : null;
}

export const CLOUD_FIELD_KEY = 'vigie-cloud-field';
const REFRESH_MS = 600_000;
const RETRY_MS = 60_000;
/** The list the API gave while it still made the frames (`complete` false) is asked again after this long, not after `REFRESH_MS`. */
const INCOMPLETE_MS = 30_000;

export type CloudTiers = Record<CloudTier, boolean>;

/** The stored choice: the layer off and every tier on by default. */
export function parseCloudChoice(raw: string | null): { on: boolean; tiers: CloudTiers } {
	const tiers: CloudTiers = { low: true, medium: true, high: true };
	try {
		const v = JSON.parse(raw ?? '') as { on?: unknown; tiers?: unknown };
		const stored =
			typeof v?.tiers === 'object' && v.tiers !== null ? (v.tiers as Record<string, unknown>) : {};
		for (const t of CLOUD_TIERS) if (stored[t] === false) tiers[t] = false;
		return { on: v?.on === true, tiers };
	} catch {
		return { on: false, tiers };
	}
}

export class CloudFieldLayer {
	#on = $state(false);
	#tiers = $state<CloudTiers>({ low: true, medium: true, high: true });
	#time = $state<number | null>(null);
	#retired = $state(false);
	#theme: CloudTheme = 'dark';
	field = $state<CloudField | null>(null);
	status = $state<'idle' | 'loading' | 'ok' | 'failed'>('idle');
	/** What the last painting cost (the demonstration page shows it). */
	stats = $state<CloudPaintStats | null>(null);
	#at = 0;
	readonly #painter: CloudFieldPainter;

	constructor(options: { maxPixels?: number } = {}) {
		this.#painter = new CloudFieldPainter({
			maxPixels: options.maxPixels,
			onStats: (s) => (this.stats = s)
		});
	}

	get on() {
		return this.#on;
	}
	set on(value: boolean) {
		this.#on = value;
		this.#store();
		if (value) this.sync();
		this.#draw();
	}

	/** Held back by the page (the tides are drawn): nothing is drawn, the visitor's choice (`on`, the tiers) is not touched. */
	get retired() {
		return this.#retired;
	}
	set retired(value: boolean) {
		if (value === this.#retired) return;
		this.#retired = value;
		this.#draw();
	}

	get tiers(): CloudTiers {
		return this.#tiers;
	}

	/** Turns one tier on or off. */
	setTier(tier: CloudTier, on: boolean) {
		this.#tiers = { ...this.#tiers, [tier]: on };
		this.#store();
		this.#draw();
	}

	/** The instant of the map, epoch seconds: the image of that hour is shown, none when there is none within half an hour. */
	setTime(t: number) {
		if (t === this.#time) return;
		this.#time = t;
		this.#draw();
	}

	/** The valid times of the images (epoch seconds), for `MapMoment.offer`. */
	readonly times = $derived(cloudTimes(this.field));

	setTheme(theme: CloudTheme) {
		if (theme === this.#theme) return;
		this.#theme = theme;
		this.#draw();
	}

	/** The image shown for the current time, null when none. */
	readonly frame = $derived.by<CloudFieldFrame | null>(() =>
		this.#on && !this.#retired ? frameAt(this.field, this.#time ?? Date.now() / 1000) : null
	);

	/** Adds the layers to `map` under the layer `before` (call again after each new style). */
	attach(map: MlMap, before?: CloudBefore) {
		this.#painter.attach(map, before);
		this.#draw();
	}

	detach() {
		this.#painter.detach();
	}

	destroy() {
		this.#painter.destroy();
	}

	restore() {
		try {
			const choice = parseCloudChoice(localStorage.getItem(CLOUD_FIELD_KEY));
			this.#on = choice.on;
			this.#tiers = choice.tiers;
		} catch {
			// storage blocked: stay off
		}
	}

	sync() {
		if (!this.#on || this.status === 'loading') return;
		if (typeof document !== 'undefined' && document.hidden) return;
		const age = Date.now() - this.#at;
		if (
			this.status === 'idle' ||
			(this.status === 'failed' && age > RETRY_MS) ||
			(this.status === 'ok' && (age > REFRESH_MS || (this.field?.complete === false && age > INCOMPLETE_MS)))
		) {
			void this.#load();
		}
	}

	#store() {
		try {
			localStorage.setItem(CLOUD_FIELD_KEY, JSON.stringify({ on: this.#on, tiers: this.#tiers }));
		} catch {
			// storage blocked: keep for this visit only
		}
	}

	#draw() {
		void this.#painter.show(this.field, this.frame, this.#tiers, this.#theme);
	}

	async #load() {
		this.status = 'loading';
		this.#at = Date.now();
		try {
			// An incomplete list is not taken from the browser's copy: the next one has more frames.
			const response = await fetch(
				'/data/cloud-field',
				this.field?.complete === false ? { cache: 'no-cache' } : undefined
			);
			if (!response.ok) throw new Error(String(response.status));
			this.field = (await response.json()) as CloudField;
			this.status = 'ok';
		} catch {
			this.status = this.field ? 'ok' : 'failed';
		}
		this.#draw();
	}
}
