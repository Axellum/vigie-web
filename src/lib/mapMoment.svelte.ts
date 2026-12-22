// The one moment of the home map: every layer (the rain, the wind, the clouds, the towns' weather) shows the instant chosen
// on the ruler of time (TimeRuler.svelte), and the ruler's ▶ moves it a notch at a time. A layer says which instants it
// has images for (`offer`) and gets the one to show (`frame`): the nearest, never more than half its step after the
// instant chosen, or none ("no image here") rather than an image of another time.
import { untrack } from 'svelte';
import {
	notchAtTime,
	rulerAnchor,
	rulerNotches,
	zoneRange,
	type Notch,
	type RulerZoneKey
} from './timeRuler';

/** The time a notch stays on screen while playing. */
export const PLAY_STEP_MS = 700;

/** The image of a layer to show: its instant and its index in the list the layer gave. */
export interface Frame {
	t: number;
	index: number;
}

export interface FrameOptions {
	/**
	 * The step of the layer's images, in seconds. Without it, each image's is the gap to its nearest neighbour; a lone image
	 * needs it, or is shown only at its own instant.
	 */
	stepS?: number;
	/**
	 * How long before the instant chosen an image may still stand for it, in seconds; half the step by default. The latest
	 * radar image is 5 to 15 minutes old when "now" is chosen: its layer gives more.
	 */
	maxAgeS?: number;
	/**
	 * The step of the image at an instant, when the images of the list do not all have the same one (the 3-hourly ARPEGE beside
	 * the quarters of the AROME-PI): it replaces the gap to the nearest neighbour, which would make a 3-hour image stand for
	 * only a few minutes and leave holes between it and a quarter.
	 */
	stepOfS?: (t: number) => number | undefined;
}

/** The step of the image `i` of a sorted list: the gap to its nearest neighbour, or `stepS` when given. */
function stepAt(
	times: readonly number[],
	i: number,
	stepS?: number,
	stepOfS?: (t: number) => number | undefined
): number {
	if (stepS != null) return stepS;
	const own = stepOfS?.(times[i]);
	if (own != null) return own;
	const before = i > 0 ? times[i] - times[i - 1] : Infinity;
	const after = i + 1 < times.length ? times[i + 1] - times[i] : Infinity;
	const gap = Math.min(before, after);
	return Number.isFinite(gap) ? gap : 0;
}

/**
 * The image of `times` (epoch seconds, in any order) to show at `chosen`: the nearest one that is at most half its step
 * after it and at most `maxAgeS` (half its step by default) before it; the earlier one on a tie. Null when none is close
 * enough: the layer then shows nothing, not an image of another time.
 */
export function pickFrame(times: readonly number[], chosen: number, opts: FrameOptions = {}): Frame | null {
	const order = times.map((t, index) => ({ t, index })).sort((a, b) => a.t - b.t);
	const sorted = order.map((o) => o.t);
	let best: Frame | null = null;
	let gap = Infinity;
	for (let i = 0; i < order.length; i++) {
		const o = order[i];
		const half = stepAt(sorted, i, opts.stepS, opts.stepOfS) / 2;
		const ahead = o.t - chosen;
		if (ahead > half || -ahead > (opts.maxAgeS ?? half)) continue;
		// Sorted, so on a tie the earlier one is already kept.
		const d = Math.abs(ahead);
		if (d < gap) {
			gap = d;
			best = { t: o.t, index: o.index };
		}
	}
	return best;
}

interface Offer {
	times: readonly number[];
	opts: FrameOptions;
}

/**
 * The instant chosen on the home map, shared by its layers and its ruler. One per map: the page makes it, gives it to the
 * ruler and to each layer, and calls `setNow` as the clock goes (every minute is enough) and `destroy` when it leaves.
 */
export class MapMoment {
	#now = $state(0);
	/** The instant chosen (epoch seconds); before the first notch, it is "now" and follows the clock. */
	#chosen = $state(0);
	#offers = $state.raw<Record<string, Offer>>({});
	#timer: ReturnType<typeof setTimeout> | null = null;
	/** The stretch of the ruler being played: the one the instant was in when ▶ was pressed. */
	#playing = $state<RulerZoneKey | null>(null);

	/** The notches of the ruler from now: 5 min for 1 h, 15 min to 6 h, 1 h to 48 h, 6 h to 7 d, daily to 14 d. */
	readonly notches = $derived<Notch[]>(rulerNotches(this.#now));
	/** The index of the notch chosen. */
	readonly index = $derived(Math.max(0, notchAtTime(this.notches, this.#chosen)));
	/** The instant every layer shows (epoch seconds). */
	readonly t = $derived(this.notches[this.index]?.t ?? this.#now);
	/** Whether the instant is "now" (the first notch). */
	readonly isNow = $derived(this.index === 0);
	/** The stretch of the ruler the instant is in. */
	readonly zone = $derived<RulerZoneKey>(this.notches[this.index]?.zone ?? 'nowcast');
	/** Whether ▶ is on. */
	readonly playing = $derived(this.#playing !== null);
	/** The layers that have offered images but none for the instant chosen. */
	readonly missing = $derived(Object.keys(this.#offers).filter((id) => this.frame(id) === null));

	readonly stepMs: number;

	/**
	 * The least time ▶ moves at once, in seconds, set by a layer that shows nothing new five minutes later (the tides: an hour); 0
	 * for every notch. ▶ then goes from hour to hour up to + 48 h, whatever the stretch, and stops there.
	 */
	strideS = 0;

	/** `now`: the clock's time (epoch seconds); `stepMs`: how long a notch stays on screen while playing. */
	constructor(now: number, stepMs = PLAY_STEP_MS) {
		this.#now = now;
		this.#chosen = rulerAnchor(now);
		this.stepMs = stepMs;
	}

	/** The clock's time, epoch seconds. */
	get now(): number {
		return this.#now;
	}

	/** Moves the clock: the notches move with it; the instant chosen stays (or becomes "now" once passed). */
	setNow(now: number): void {
		this.#now = now;
	}

	/** Chooses a notch by its index (kept within the ruler). */
	select(index: number): void {
		const n = this.notches[Math.min(Math.max(0, Math.round(index)), this.notches.length - 1)];
		if (n) this.#chosen = n.t;
	}

	/** Chooses the notch nearest an instant. */
	selectTime(t: number): void {
		this.select(notchAtTime(this.notches, t));
	}

	/** One notch later (`by` > 0) or earlier. */
	step(by: number): void {
		this.select(this.index + by);
	}

	/**
	 * One stretch later or earlier (the Page keys): the start of the next stretch (the end of the ruler from the last one);
	 * back, the start of the current stretch, or of the previous one when already there.
	 */
	stepZone(by: 1 | -1): void {
		const keys: RulerZoneKey[] = ['nowcast', 'short', 'hourly', 'extended'];
		const z = keys.indexOf(this.zone);
		const [first] = zoneRange(this.notches, this.zone);
		if (by > 0) {
			const next = keys[z + 1];
			this.select(next ? zoneRange(this.notches, next)[0] : this.notches.length - 1);
		} else if (this.index > first) {
			this.select(first);
		} else if (z > 0) {
			this.select(zoneRange(this.notches, keys[z - 1])[0]);
		}
	}

	/**
	 * ▶: moves a notch every `stepMs`, looping over the short stretches (`nowcast`, `short`); from `hourly`, plays
	 * seamlessly into `extended` and pauses at + 14 d (`J+14`). From the end of `extended`, starts again from its beginning.
	 */
	play(): void {
		if (this.#playing) return;
		if (this.strideS) {
			if (this.#nextStride() === null) this.select(0);
			this.#playing = 'hourly';
			return this.#schedule();
		}
		const [first, last] = zoneRange(this.notches, this.zone);
		if (this.zone !== 'hourly' && this.index >= last) this.select(first);
		this.#playing = this.zone;
		this.#schedule();
	}

	/** ❚❚ */
	pause(): void {
		this.#playing = null;
		if (this.#timer) clearTimeout(this.#timer);
		this.#timer = null;
	}

	toggle(): void {
		if (this.#playing) this.pause();
		else this.play();
	}

	#schedule(): void {
		if (this.#timer) clearTimeout(this.#timer);
		this.#timer = setTimeout(() => this.#advance(), this.stepMs);
	}

	/** The first notch a whole stride of the clock later; null past the end of the hourly stretch. */
	#nextStride(): number | null {
		const [, last] = zoneRange(this.notches, 'hourly');
		const from = (Math.floor(this.t / this.strideS) + 1) * this.strideS;
		const i = this.notches.findIndex((n) => n.t >= from);
		return i < 0 || i > last ? null : i;
	}

	#advance(): void {
		const zone = this.#playing;
		if (!zone) return;
		if (this.strideS) {
			const next = this.#nextStride();
			if (next === null) return this.pause();
			this.select(next);
			return this.#schedule();
		}
		const [first, last] = zoneRange(this.notches, zone);
		if (first < 0 || this.index < first || this.index > last) return this.pause();
		if (this.index < last) {
			this.select(this.index + 1);
		} else if (zone === 'hourly') {
			const [extFirst] = zoneRange(this.notches, 'extended');
			if (extFirst < 0) return this.pause();
			this.#playing = 'extended';
			this.select(extFirst);
		} else if (zone === 'extended') {
			return this.pause();
		} else {
			this.select(first);
		}
		this.#schedule();
	}

	/**
	 * A layer says which instants it has images for (epoch seconds) under a name of its own; it calls it again when the
	 * list changes. `frame(id)` then gives the one to show.
	 */
	offer(id: string, times: readonly number[], opts: FrameOptions = {}): void {
		// Not a dependency of the effect that calls it: it writes what it would read.
		const offers = untrack(() => this.#offers);
		this.#offers = { ...offers, [id]: { times: [...times], opts } };
	}

	/** A layer turned off or gone: it no longer counts. */
	withdraw(id: string): void {
		const offers = untrack(() => this.#offers);
		if (!(id in offers)) return;
		const rest = { ...offers };
		delete rest[id];
		this.#offers = rest;
	}

	/** The image the layer `id` shows at the instant chosen, or null ("no image here", or a layer that has offered none). */
	frame(id: string): Frame | null {
		const o = this.#offers[id];
		return o ? pickFrame(o.times, this.t, o.opts) : null;
	}

	/** The same for a list of instants that was not offered (a layer that keeps its own). */
	frameOf(times: readonly number[], opts: FrameOptions = {}): Frame | null {
		return pickFrame(times, this.t, opts);
	}

	/** Stops ▶; call it when the map goes away. */
	destroy(): void {
		this.pause();
	}
}
