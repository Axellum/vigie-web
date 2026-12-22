// The rain radar of a map: the images of the last half hour, plus optional PIAF +1h forecast frames on France, the one shown,
// and the animation. Kept apart from the page that shows the map, as `tideLayer`. It asks the site for the list of images of
// the area in view (`/data/radar.json?area=`) only while the card is open and the map is on an area the radar covers, and not
// again before `RADAR_REFRESH_MS`: an image comes every 5 minutes, and one request a visit is enough. The list of another area
// is dropped when the map moves there.
import type { Box } from './geo';
import {
	RADAR_COMPUTED_MAX_ZOOM,
	RADAR_GONE_MS,
	RADAR_PROVISIONAL_REFRESH_MS,
	RADAR_REFRESH_MS,
	radarAreaOf,
	radarBetween,
	radarComputedTiles,
	radarCreditKey,
	radarNowcastTiles,
	radarNowcastWanted,
	radarOtherAreas,
	radarStamp,
	radarTiles,
	type Radar,
	type RadarArea,
	type RadarBetween,
	type RadarNowcast,
	type RadarOnMap,
	type RadarTimelineFrame
} from './radar';

const RETRY_MS = 60_000;
/** The time an image stays on screen while playing, and the present/last one a little longer. */
export const STEP_MS = 600;
export const LAST_STEP_MS = 1500;
/** Maximum time playback waits for the next frame's in-view tiles before advancing anyway (404/503/slow network guard). */
export const LOAD_GUARD_MS = 1800;
/** The time playback may wait in all for the computed images between two measured ones, before it goes on without those missing. */
export const COMPUTED_WAIT_MS = 1200;
/** No computed image is asked for this long once the server refused one: what it may ask of the API is counted by the minute. */
export const COMPUTED_HOLD_MS = 60_000;

/** A reader who asked the browser to save data gets the measured images only: the computed ones are several times more tiles. */
const savesData = (): boolean =>
	typeof navigator !== 'undefined' &&
	(navigator as { connection?: { saveData?: boolean } }).connection?.saveData === true;

export class RadarLayer {
	/** The card is open (the rain is drawn); a reader can fold it away. */
	open = $state(true);
	/** `nowcastAsked`: the PIAF frames were asked with these images (the centre of the view was in France), whether or not they came. */
	#loaded = $state<{
		area: RadarArea;
		radar: Radar;
		nowcast: RadarNowcast | null;
		nowcastAsked: boolean;
	} | null>(null);
	#nowcastBusy = false;
	status = $state<'idle' | 'loading' | 'ok' | 'failed'>('idle');
	/** The image chosen with the slider or by the animation; null follows the newest observed frame. */
	#chosen = $state<number | null>(null);
	/** Set during playback so the map mounts a sliding window of frames in playback order; reset on move/zoom when paused. */
	preload = $state(false);
	playing = $state(false);
	#nextEpoch = $state<number | null>(null);
	/** The computed image shown while playing, between the observed image chosen and the next one; null on a measured image. */
	#between = $state<number | null>(null);
	/** What is left of `COMPUTED_WAIT_MS` before the next measured image. */
	#patience = COMPUTED_WAIT_MS;
	#failedEpochs = new Set<number>();
	/** The server refused a tile of a computed image: playing goes from measure to measure until `#heldUntil`. */
	#held = $state(false);
	#heldUntil = 0;
	#view = $state<Box | null>(null);
	#zoom = $state(0);
	#at = 0;
	#timer: ReturnType<typeof setTimeout> | null = null;
	#guardTimer: ReturnType<typeof setTimeout> | null = null;
	#readyEpochs = new Map<number, string>();
	#waiter: { epoch: number; onReady: () => void } | null = null;
	/** A Play pressed on "now" waits for the oldest frame listed before its sweep starts; false once it started. */
	#starting = false;
	/** Driven by the map's ruler of time (`follow`): the card's own player and slider step aside. */
	ruled = $state(false);
	/** The ruler is on an instant the radar has no image of: nothing is drawn. */
	#none = $state(false);

	/** The areas the API had no image for at the last ask (a gateway that stopped reading its source), with the time of that ask. */
	#gone = $state<Partial<Record<RadarArea, number>>>({});
	readonly #goneAreas = $derived(Object.keys(this.#gone) as RadarArea[]);
	#probing = new Set<RadarArea>();

	/** The area the map is on, close enough for the tiles: the card is shown for it (null: no card). */
	readonly area = $derived(
		radarAreaOf(this.#view, this.#zoom, this.#loaded?.radar.minZoom ?? 3, this.#goneAreas)
	);
	/** The text of the credit of the radar of that area on the map (Météo-France, EUMETNET OPERA or ECCC). */
	readonly creditKey = $derived(radarCreditKey(this.area));
	/** The map is on an area of the radar. */
	readonly covered = $derived(this.area !== null);
	/** The other mosaics the view reaches (Europe's and North America's on a wide view over the Atlantic), drawn beside the card's. */
	readonly otherAreas = $derived(
		radarOtherAreas(this.#view, this.#zoom, this.#loaded?.radar.minZoom ?? 3, this.area, this.#goneAreas)
	);
	/** The images of the other mosaics asked so far, by area (`radar` null: the last ask failed, asked again after `RETRY_MS`). */
	#others = $state<Partial<Record<RadarArea, { radar: Radar | null; at: number }>>>({});
	/** The other mosaics of the view whose images are here. */
	readonly drawnOthers = $derived(
		this.open ? this.otherAreas.filter((a) => this.#others[a]?.radar != null) : []
	);
	/** The map shows a radar somewhere: on the card's mosaic or on another the view reaches. */
	readonly reaches = $derived(this.covered || this.otherAreas.length > 0);
	/** The credits of the other mosaics drawn (the text the API gave), for the map's list of sources. */
	readonly otherAttributions = $derived(
		this.drawnOthers.flatMap((a) => {
			const text = this.#others[a]?.radar?.attribution;
			return text ? [text] : [];
		})
	);
	/** The observed images of the area in view; null while they are asked, and for the images of another area. */
	readonly data = $derived(this.#loaded && this.#loaded.area === this.area ? this.#loaded.radar : null);
	/** Optional PIAF +1h rain nowcast frames (France only); null when absent or on another area. */
	readonly nowcast = $derived(this.#loaded && this.#loaded.area === this.area ? this.#loaded.nowcast : null);
	/** Combined chronological timeline: observed radar frames first, followed by the PIAF forecast frames after them. */
	readonly timeline = $derived.by<RadarTimelineFrame[]>(() => {
		const d = this.data;
		if (!d) return [];
		const obs: RadarTimelineFrame[] = d.frames.map((epoch) => ({
			epoch,
			kind: 'observed',
			leadMinutes: null
		}));
		const lastObs = d.frames.at(-1) ?? 0;
		const fc: RadarTimelineFrame[] = (this.nowcast?.frames ?? [])
			.filter((f) => f.epoch > lastObs)
			.map((f) => ({
				epoch: f.epoch,
				kind: 'nowcast',
				leadMinutes: lastObs > 0 ? Math.round((f.epoch - lastObs) / 60) : f.leadMinutes
			}));
		return [...obs, ...fc];
	});
	readonly observedCount = $derived(this.data?.frames.length ?? 0);
	readonly hasNowcast = $derived(this.timeline.length > this.observedCount);
	/** The images the API computes between the observed ones (one a minute): drawn while playing, never on the slider. */
	readonly #computed = $derived<RadarBetween[]>(savesData() ? [] : radarBetween(this.data));
	readonly nowcastAttribution = $derived(this.hasNowcast ? (this.nowcast?.attribution ?? null) : null);
	/** The instants of the images, observed and forecast (epoch seconds), for the ruler of time. */
	readonly times = $derived(this.timeline.map((f) => f.epoch));
	/** The ruler of time is on an instant the radar has no image of. */
	get none() {
		return this.#none;
	}

	/**
	 * The image the map's ruler of time chooses, once it is moved off "now": an instant of `times`, or null when the radar has
	 * none of it (the map then shows no radar rather than another time's). The card's own button and slider step aside.
	 */
	follow(epoch: number | null) {
		if (!this.ruled) this.pause();
		this.ruled = true;
		this.#none = epoch === null;
		if (epoch === null) return;
		this.#chosen = epoch;
	}

	/** The ruler is back on "now": the newest observed image, and the card's own button and slider (the last half hour). */
	release() {
		if (!this.ruled) return;
		this.ruled = false;
		this.#none = false;
		this.#chosen = null;
	}

	/** The card has something to say or show. */
	readonly shown = $derived(
		this.covered && this.status !== 'idle' && (this.data !== null || this.status === 'failed')
	);
	/** Wants the images: asked once the map is on an area of the radar (and the card not folded away). */
	readonly wanted = $derived(this.open && this.covered);

	readonly index = $derived.by(() => {
		const list = this.timeline;
		if (list.length === 0) return -1;
		if (this.#chosen !== null) {
			const i = list.findIndex((f) => f.epoch === this.#chosen);
			if (i >= 0) return i;
		}
		// Default to the newest observed frame ("Now"), not the +60 min forecast.
		return Math.max(0, this.observedCount - 1);
	});
	/** The image shown: that of the slider, or while playing a computed one after it. */
	readonly activeFrame = $derived.by<RadarTimelineFrame | null>(() => {
		const frame = this.index >= 0 ? (this.timeline[this.index] ?? null) : null;
		const between = this.playing ? this.#computed.find((c) => c.epoch === this.#between) : undefined;
		if (!frame || !between || between.start !== frame.epoch) return frame;
		return { epoch: between.epoch, kind: 'computed', leadMinutes: null };
	});
	readonly epoch = $derived(this.activeFrame?.epoch ?? null);
	/** Playing shows computed images between the measured ones: the card says so, but for the minute none is asked. */
	readonly hasComputed = $derived(
		this.#computed.length > 0 && (!this.#held || this.activeFrame?.kind === 'computed')
	);

	/**
	 * The image of another mosaic for the instant the card is on: the newest on "now", else the one nearest the instant the ruler
	 * chose within the interval of the images (none when it has none: nothing is drawn rather than another time's).
	 */
	#otherEpoch(radar: Radar): number | null {
		const chosen = this.ruled ? this.#chosen : null;
		if (chosen === null) return radar.frames.at(-1) ?? null;
		const near = radar.frames.reduce<number | null>(
			(best, e) => (best === null || Math.abs(e - chosen) < Math.abs(best - chosen) ? e : best),
			null
		);
		return near !== null && Math.abs(near - chosen) <= radar.intervalMinutes * 60 ? near : null;
	}

	/**
	 * What the map draws (`credit`: the short credit of the radar for the map's attribution, `creditOf` that of another mosaic);
	 * null when nothing is to be seen.
	 */
	onMap(credit: string, creditOf: (area: RadarArea) => string = () => credit): RadarOnMap | null {
		if (!this.open || this.#none) return null;
		const others: RadarOnMap['frames'] = [];
		for (const other of this.drawnOthers) {
			const radar = this.#others[other]?.radar;
			const epoch = radar ? this.#otherEpoch(radar) : null;
			if (!radar || epoch === null) continue;
			others.push({
				epoch,
				tiles: radarTiles(other, radarStamp(radar, epoch)),
				kind: 'observed',
				bounds: radar.bounds,
				minZoom: radar.minZoom,
				maxZoom: radar.maxZoom,
				other: { key: `${other}-${epoch}`, credit: creditOf(other) }
			});
		}
		const own = this.#onMapOwn(credit);
		if (own === null) {
			const first = this.drawnOthers.map((a) => this.#others[a]?.radar).find((r) => r != null);
			if (others.length === 0 || !first) return null;
			return {
				frames: others,
				active: others[0].epoch,
				preload: false,
				minZoom: first.minZoom,
				maxZoom: first.maxZoom,
				bounds: first.bounds,
				attribution: others[0].other?.credit ?? credit
			};
		}
		return others.length === 0 ? own : { ...own, frames: [...own.frames, ...others] };
	}

	#onMapOwn(credit: string): RadarOnMap | null {
		const d = this.data;
		const nc = this.nowcast;
		const area = this.area;
		if (!d || !area || this.epoch === null) return null;
		return {
			frames: this.timeline.flatMap((f): RadarOnMap['frames'] => [
				f.kind === 'nowcast' && nc
					? {
							epoch: f.epoch,
							tiles: radarNowcastTiles(f.epoch, nc.runUtc),
							kind: 'nowcast',
							bounds: nc.bounds,
							minZoom: nc.minZoom,
							maxZoom: nc.maxZoom
						}
					: {
							epoch: f.epoch,
							tiles: radarTiles(area, radarStamp(d, f.epoch)),
							kind: 'observed'
						},
				...(this.playing
					? this.#computed.filter((c) => c.start === f.epoch && (!this.#held || c.epoch === this.epoch))
					: []
				).map((c) => ({
					epoch: c.epoch,
					tiles: radarComputedTiles(area, c),
					kind: 'computed' as const,
					maxZoom: Math.min(d.maxZoom, RADAR_COMPUTED_MAX_ZOOM[area])
				}))
			]),
			active: this.epoch,
			next: this.playing ? this.#nextEpoch : null,
			playing: this.playing,
			preload: this.preload,
			minZoom: d.minZoom,
			maxZoom: d.maxZoom,
			bounds: d.bounds,
			attribution: credit,
			onFrameReady: (epoch) => this.markFrameReady(epoch),
			onFrameFailed: (epoch) => this.markFrameFailed(epoch),
			onComputedRefused: () => this.holdComputed()
		};
	}

	/** Records that all in-view tiles of `epoch` have finished loading (or errored) in the current viewport. */
	markFrameReady(epoch: number) {
		if (!this.playing && this.#computed.some((c) => c.epoch === epoch)) return;
		const url = this.#frameTileUrl(epoch);
		if (url) this.#readyEpochs.set(epoch, url);
		if (this.#waiter && this.#waiter.epoch === epoch) {
			const onReady = this.#waiter.onReady;
			this.#waiter = null;
			onReady();
		}
	}

	/** Records that a computed image misses a tile in the current viewport: it is skipped, and not waited for. */
	markFrameFailed(epoch: number) {
		this.#failedEpochs.add(epoch);
		if (this.#waiter?.epoch !== epoch) return;
		this.#clearWait();
		this.#tick();
	}

	/**
	 * The server refused a tile of a computed image (all it may ask of the API this minute is used, or the API does not answer): the
	 * computed images leave the map, with their requests still waiting, but for the one shown, and none is asked before `COMPUTED_HOLD_MS`.
	 */
	holdComputed() {
		this.#heldUntil = Date.now() + COMPUTED_HOLD_MS;
		if (this.#held) return;
		this.#held = true;
		const awaited = this.#waiter?.epoch;
		this.#forgetComputed();
		if (awaited === undefined || !this.#computed.some((c) => c.epoch === awaited)) return;
		this.#clearWait();
		this.#tick();
	}

	#frameTileUrl(epoch: number): string | null {
		if (!this.area) return null;
		const between = this.#computed.find((c) => c.epoch === epoch);
		if (between) return radarComputedTiles(this.area, between);
		const frame = this.timeline.find((f) => f.epoch === epoch);
		if (!frame) return null;
		return frame.kind === 'nowcast' && this.nowcast
			? radarNowcastTiles(frame.epoch, this.nowcast.runUtc)
			: radarTiles(this.area, radarStamp(this.data, frame.epoch));
	}

	#isFrameReady(epoch: number): boolean {
		const url = this.#frameTileUrl(epoch);
		return url !== null && this.#readyEpochs.get(epoch) === url;
	}

	move(view: Box | null, zoom: number) {
		const moved =
			this.#zoom !== zoom ||
			this.#view?.[0] !== view?.[0] ||
			this.#view?.[1] !== view?.[1] ||
			this.#view?.[2] !== view?.[2] ||
			this.#view?.[3] !== view?.[3];
		this.#view = view;
		this.#zoom = zoom;
		if (moved) {
			this.#readyEpochs.clear();
			this.#failedEpochs.clear();
		}
		if (!this.covered) this.pause();
		else if (moved && !this.playing) this.preload = false;
		// A move while Play still waits for its first frame waits for that frame again in the new view: stepping on from
		// "now" would skip every observed frame of the first loop.
		else if (moved && this.#starting) this.#waitForStart();
		else if (moved && this.playing) this.#tick();
	}

	choose(index: number) {
		const list = this.timeline;
		const picked = list[Math.max(0, Math.min(list.length - 1, index))];
		this.#chosen = picked?.epoch ?? null;
	}

	toggle() {
		if (this.playing) return this.pause();
		const list = this.timeline;
		if (list.length < 2) return;
		this.preload = true;
		this.playing = true;
		// From the default latest observed frame or the very last frame, sweep from the oldest observed frame,
		// keeping the current loaded frame visible until the oldest frame is ready (guarded by LOAD_GUARD_MS).
		if ((this.index === list.length - 1 || this.#chosen === null) && list[0].epoch !== this.epoch) {
			this.#waitForStart();
			return;
		}
		this.#tick();
	}

	/**
	 * Waits for the oldest frame listed now, then sweeps from it. New images (every five minutes) may drop that frame
	 * meanwhile: it would never be ready, so the wait starts again on the oldest frame of the new list.
	 */
	#waitForStart() {
		const firstEpoch = this.timeline[0]?.epoch;
		this.#starting = firstEpoch !== undefined;
		if (firstEpoch === undefined) return this.#clearWait(); // until `#resume`
		this.#waitThenAdvance(firstEpoch, 0, () => {
			if (!this.playing || this.timeline.length === 0) return void (this.#starting = false);
			if (!this.timeline.some((f) => f.epoch === firstEpoch)) return this.#waitForStart();
			this.#starting = false;
			this.#chosen = firstEpoch;
			this.#tick();
		});
	}

	/**
	 * Playing goes on once the images are here again: the map moved to another area, whose list was still to come, and no image was
	 * waited for any more. It starts at the oldest one, as a Play pressed on "now".
	 */
	#resume() {
		if (this.timeline.length < 2) return this.pause();
		this.#between = null;
		this.#forgetComputed();
		this.#waitForStart();
	}

	pause() {
		this.playing = false;
		this.#starting = false;
		this.#between = null; // back on the measured image before it
		this.#forgetComputed();
		this.#nextEpoch = null;
		this.#waiter = null;
		if (this.#timer) clearTimeout(this.#timer);
		if (this.#guardTimer) clearTimeout(this.#guardTimer);
		this.#timer = null;
		this.#guardTimer = null;
	}

	#tick() {
		const list = this.timeline;
		if (!this.playing) return;
		if (list.length === 0) return this.#clearWait(); // until `#resume`
		const nextEpoch = list[(this.index + 1) % list.length].epoch;
		const pauseHere =
			this.index === list.length - 1 || (this.hasNowcast && this.index === this.observedCount - 1);
		// The computed images up to the next measured one share the time of a step. One whose tiles are not here yet is waited for
		// a little (`COMPUTED_WAIT_MS` for the whole gap), then skipped: at worst the animation goes from measure to measure.
		if (this.#held && Date.now() >= this.#heldUntil) this.#held = false;
		const from = this.epoch ?? nextEpoch;
		const start = list[this.index].epoch;
		const gap = nextEpoch - start;
		const ahead = this.#held
			? []
			: this.#computed.filter((c) => c.start === start && c.epoch > from && !this.#failedEpochs.has(c.epoch));
		const between = this.#patience > 0 ? ahead[0] : ahead.find((c) => this.#isFrameReady(c.epoch));
		if (between) {
			const pace = (STEP_MS * (between.epoch - from)) / gap;
			const since = Date.now();
			this.#waitThenAdvance(
				between.epoch,
				pace,
				() => {
					if (!this.playing) return;
					this.#patience -= Math.max(0, Date.now() - since - pace);
					if (this.#isFrameReady(between.epoch)) this.#between = between.epoch;
					else this.#patience = 0;
					this.#tick();
				},
				pace + this.#patience
			);
			return;
		}
		const left = this.activeFrame?.kind === 'computed' ? (nextEpoch - from) / gap : 1;
		this.#waitThenAdvance(nextEpoch, pauseHere ? LAST_STEP_MS : STEP_MS * left, () => {
			if (!this.playing || this.timeline.length === 0) return;
			this.#between = null;
			this.#forgetComputed(list[this.index]?.epoch);
			const currentList = this.timeline;
			const target = currentList[(this.index + 1) % currentList.length];
			if (target) this.#chosen = target.epoch;
			this.#tick();
		});
	}

	/** The map drops the computed images once played (all of them on a pause): they are to be loaded again before they are shown again. */
	#forgetComputed(start?: number) {
		for (const c of this.#computed)
			if (start === undefined || c.start === start) {
				this.#readyEpochs.delete(c.epoch);
				this.#failedEpochs.delete(c.epoch);
			}
		this.#patience = COMPUTED_WAIT_MS;
	}

	#clearWait() {
		if (this.#timer) clearTimeout(this.#timer);
		if (this.#guardTimer) clearTimeout(this.#guardTimer);
		this.#timer = null;
		this.#guardTimer = null;
		this.#waiter = null;
	}

	#waitThenAdvance(nextEpoch: number, minDelayMs: number, onDone: () => void, guardMs = LOAD_GUARD_MS) {
		this.#clearWait();
		this.#nextEpoch = nextEpoch;

		let delayDone = minDelayMs <= 0;
		let frameDone = this.#isFrameReady(nextEpoch);
		let settled = false;

		const finish = () => {
			if (settled) return;
			settled = true;
			if (this.#timer) clearTimeout(this.#timer);
			if (this.#guardTimer) clearTimeout(this.#guardTimer);
			this.#timer = null;
			this.#guardTimer = null;
			this.#waiter = null;
			onDone();
		};

		if (delayDone && frameDone) {
			finish();
			return;
		}

		if (!delayDone) {
			this.#timer = setTimeout(() => {
				delayDone = true;
				if (frameDone) finish();
			}, minDelayMs);
		}

		if (!frameDone) {
			this.#waiter = {
				epoch: nextEpoch,
				onReady: () => {
					frameDone = true;
					if (delayDone) finish();
				}
			};
			this.#guardTimer = setTimeout(() => {
				frameDone = true;
				if (delayDone) finish();
			}, guardMs);
		}
	}

	/** The time a list of images is kept before it is asked again: 45 seconds while its newest image is provisional, else 5 minutes. */
	static #listWait(radar: Radar | null | undefined): number {
		return radar?.provisional ? RADAR_PROVISIONAL_REFRESH_MS : RADAR_REFRESH_MS;
	}

	/** Load the list of images when it is missing or old. Call it from an effect of the page, and from a timer. */
	sync() {
		this.#syncGone();
		this.#syncOthers();
		const area = this.area;
		if (!this.wanted || area === null || this.status === 'loading') return;
		if (typeof document !== 'undefined' && document.hidden) return;
		// The images held are those of another area (or none): ask for this one now.
		if (this.#loaded?.area !== area) return void this.#load(area);
		// The centre of the view crossed the border of France on Europe's mosaic: the PIAF frames come or go, the images stay.
		if (this.#loaded.nowcastAsked !== radarNowcastWanted(this.#view, area)) void this.#syncNowcast(area);
		const wait = this.status === 'failed' ? RETRY_MS : RadarLayer.#listWait(this.#loaded.radar);
		if (this.status === 'idle' || Date.now() - this.#at > wait) void this.#load(area);
	}

	/** Ask the images of the other mosaics the view reaches, when they are missing or old (one ask each at a time). */
	#syncOthers() {
		if (!this.open || (typeof document !== 'undefined' && document.hidden)) return;
		for (const area of this.otherAreas) {
			const held = this.#others[area];
			if (this.#asking.has(area)) continue;
			const wait = held?.radar == null && held ? RETRY_MS : RadarLayer.#listWait(held?.radar);
			if (held && Date.now() - held.at <= wait) continue;
			void this.#loadOther(area);
		}
	}

	#asking = new Set<RadarArea>();

	/** An area the API had no image for is asked again, off to the side, after `RADAR_GONE_MS`: it comes back when it has images. */
	#syncGone() {
		if (typeof document !== 'undefined' && document.hidden) return;
		for (const [area, at] of Object.entries(this.#gone) as [RadarArea, number][]) {
			if (this.#probing.has(area) || Date.now() - at < RADAR_GONE_MS) continue;
			void this.#probe(area);
		}
	}

	async #probe(area: RadarArea) {
		this.#probing.add(area);
		let back = false;
		try {
			const response = await fetch(`/data/radar.json?area=${area}`);
			if (response.ok) {
				const body = (await response.json()) as Radar;
				back = Array.isArray(body.frames) && body.frames.length > 0;
			}
		} catch {
			// Still out: asked again after `RADAR_GONE_MS`.
		}
		const next = { ...this.#gone };
		if (back) delete next[area];
		else next[area] = Date.now();
		this.#gone = next;
		this.#probing.delete(area);
		this.sync();
	}

	async #loadOther(area: RadarArea) {
		this.#asking.add(area);
		const before = this.#others[area]?.radar ?? null;
		let radar: Radar | null = before;
		try {
			const response = await fetch(`/data/radar.json?area=${area}`);
			// 404: the API has no image of this area now; it is left out of the view until it has (`#gone`).
			if (response.status === 404) this.#gone = { ...this.#gone, [area]: Date.now() };
			if (!response.ok) throw new Error(String(response.status));
			const body = (await response.json()) as Radar;
			if (!Array.isArray(body.frames) || body.frames.length === 0) throw new Error('no image');
			radar = body;
		} catch {
			// The images held stay (the next ask comes at the usual rhythm), or none: asked again in a minute.
		}
		const failed = radar === before;
		this.#others = {
			...this.#others,
			[area]: {
				radar,
				at: failed && before !== null ? Date.now() - RadarLayer.#listWait(before) + RETRY_MS : Date.now()
			}
		};
		this.#asking.delete(area);
	}

	async #loadNowcast(): Promise<RadarNowcast | null> {
		try {
			const response = await fetch('/data/radar/france/nowcast');
			if (!response.ok) return null;
			const body = (await response.json()) as RadarNowcast;
			return Array.isArray(body.frames) && body.frames.length > 0 ? body : null;
		} catch {
			return null;
		}
	}

	/** The PIAF forecast frames only, when the centre of the view moves into or out of France on a mosaic that holds both. */
	async #syncNowcast(area: RadarArea) {
		if (this.#nowcastBusy) return;
		this.#nowcastBusy = true;
		const wanted = radarNowcastWanted(this.#view, area);
		const nowcast = wanted ? await this.#loadNowcast() : null;
		this.#nowcastBusy = false;
		const held = this.#loaded;
		if (held && held.area === area && radarNowcastWanted(this.#view, area) === wanted) {
			this.#loaded = { ...held, nowcast, nowcastAsked: wanted };
		}
	}

	async #load(area: RadarArea) {
		this.status = 'loading';
		this.#at = Date.now();
		// Another area: the slider goes back to its newest image. The same area: the image chosen stays while it is listed.
		if (this.#loaded?.area !== area) this.#chosen = null;
		let missing = false;
		const nowcastAsked = radarNowcastWanted(this.#view, area);
		try {
			const [radarRes, nowcast] = await Promise.all([
				fetch(`/data/radar.json?area=${area}`),
				nowcastAsked ? this.#loadNowcast() : Promise.resolve(null)
			]);
			// 404: the API has no image of this area now (its gateway stopped reading the files of its source): the area is left
			// out of the view, and the mosaic under it (Europe's under France's) takes its place, until the area has images again.
			missing = radarRes.status === 404;
			if (!radarRes.ok) throw new Error(String(radarRes.status));
			const body = (await radarRes.json()) as Radar;
			if (!Array.isArray(body.frames) || body.frames.length === 0) throw new Error('no image');
			// An image that is no longer listed is not chosen any more: the slider goes back to the newest observed.
			const chosen = this.#chosen;
			if (
				chosen !== null &&
				!body.frames.includes(chosen) &&
				!nowcast?.frames.some((f) => f.epoch === chosen)
			)
				this.#chosen = null;
			this.#loaded = { area, radar: body, nowcast, nowcastAsked };
			this.status = 'ok';
		} catch {
			if (missing) {
				this.#gone = { ...this.#gone, [area]: Date.now() };
				if (this.#loaded?.area === area) this.#loaded = null;
				this.status = 'idle';
			} else {
				const held = this.#loaded?.area === area;
				this.status = held ? 'ok' : 'failed';
				// Asked again in a minute, whatever the rhythm of the list held.
				if (held) this.#at = Date.now() - RadarLayer.#listWait(this.#loaded?.radar) + RETRY_MS;
			}
		}
		// The map moved to another area while the images came: ask for that one.
		if (this.area !== area) this.sync();
		else if (this.playing && this.data && !this.#timer && !this.#guardTimer) this.#resume();
	}
}
