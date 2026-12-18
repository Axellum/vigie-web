// The "Forecast rain (world)" layer of a map ($lib/rainField): off by default until the visitor turns it on.
// Fetches `/data/rain-field` (cached 5 min on the server) and stacks the models (ARPEGE World, ARPEGE Europe, AROME France)
// that reach the current zoom and view for the chosen lead time (+1 h .. +24 h); the legend names the finest of them.
import { boxesOverlap, type Box } from './geo';
import type { FrameOptions } from './mapMoment.svelte';
import {
	availableLeadHours,
	frameNear,
	pickRainOverlay,
	pickRainStack,
	type RainField,
	type RainFieldFrame,
	type RainFieldLevel,
	type RainFieldOnMap
} from './rainField';

export const RAIN_FIELD_KEY = 'vigie-rain-field';
/** The leads a page offers as buttons: the API gives every hour to +48 h and every quarter to +6 h, too many to choose from. */
const BUTTON_LEADS = [1, 2, 3, 6, 12, 24, 48];
const REFRESH_MS = 600_000;
const RETRY_MS = 60_000;
/** The list the API gave while it still made the frames (`complete` false) is asked again after this long, not after `REFRESH_MS`. */
const INCOMPLETE_MS = 30_000;
/** After an image went missing, the list is asked again once it is at least this old. */
const MISSING_MS = 30_000;

/** Reads stored toggle preference; defaults to OFF. */
export function parseRainFieldChoice(raw: string | null): boolean {
	try {
		return (JSON.parse(raw ?? '') as { on?: unknown })?.on === true;
	} catch {
		return false;
	}
}

/**
 * Asks the painter of the rain ($lib/rainFieldPainter) as soon as the rain is on: it loads while the list of images does, and the
 * map, which imports it with the first stack, has it at once. A visit that never turns the rain on never loads it.
 */
function warmPainter() {
	import('./rainFieldPainter').catch(() => {
		// the map asks it again with the first stack
	});
}

export class RainFieldLayer {
	#on = $state(false);
	#view = $state<Box | null>(null);
	#zoom = $state(0);
	/**
	 * The view and zoom the images are chosen for: those of `#view` once a move is over, and, while the map moves (`moving`),
	 * where it is now, so that the levels follow the map instead of staying those of where it started.
	 */
	#drawView = $state<Box | null>(null);
	#drawZoom = $state(0);
	field = $state<RainField | null>(null);
	status = $state<'idle' | 'loading' | 'ok' | 'failed'>('idle');
	/** Chosen lead time in hours (defaults to the first available, typically +1 h). */
	#lead = $state<number | null>(null);
	#at = 0;
	/** An image of the list went missing: the list is asked again, past the browser's copy. */
	#stale = false;

	get on() {
		return this.#on;
	}
	set on(value: boolean) {
		this.#on = value;
		if (value) warmPainter();
		try {
			localStorage.setItem(RAIN_FIELD_KEY, JSON.stringify({ on: value }));
		} catch {
			// storage blocked: keep for this visit only
		}
	}

	readonly leads = $derived(availableLeadHours(this.field));

	readonly leadHours = $derived.by(() => {
		const list = this.leads;
		if (list.length === 0) return this.#lead ?? 1;
		// By default the first whole hour (+1 h), not a quarter of the nowcast.
		return this.#lead !== null && list.includes(this.#lead)
			? this.#lead
			: (list.find((h) => Number.isInteger(h) && h > 0) ?? list[0]);
	});

	/** The leads of the buttons of a page that chooses them (the sea map): the usual whole hours the answer has. */
	readonly buttonLeads = $derived(this.leads.filter((h) => BUTTON_LEADS.includes(h)));

	setLead(hours: number) {
		this.#lead = hours;
	}

	/** The ruler of time is on an instant the forecast has no image of (in this view): nothing is drawn. */
	#none = $state(false);
	get none() {
		return this.#none || (this.#on && this.field?.status === 'ok' && this.#stack.length === 0);
	}

	/** The levels the view can show: the world always, a finer one from its zoom and over its box. */
	#usable(level: RainFieldLevel): boolean {
		if (level.id === 'world') return true;
		const view = this.#view;
		return view !== null && this.#zoom >= level.minZoom && boxesOverlap(view, level.bounds);
	}

	/**
	 * The instants of the images (epoch seconds), one per lead, for the ruler of time: those of the levels the view can show, so
	 * that the quarters of the nowcast are offered only where it is drawn (over France, from its zoom).
	 */
	readonly times = $derived.by(() => {
		const at = new Map<number, number>();
		for (const l of this.field?.levels ?? [])
			if (this.#usable(l))
				for (const f of l.frames) if (!at.has(f.leadHours)) at.set(f.leadHours, f.validUtc);
		return [...at.entries()].sort((a, b) => a[0] - b[0]).map(([, t]) => t);
	});

	/**
	 * The image the map's ruler of time chooses: the instant of one of `times`, or null when the forecast has none of the
	 * instant (the map then shows no forecast rain rather than another time's).
	 */
	follow(validUtc: number | null) {
		const lead =
			validUtc === null
				? undefined
				: this.field?.levels.flatMap((l) => l.frames).find((f) => f.validUtc === validUtc)?.leadHours;
		this.#none = lead === undefined;
		if (lead !== undefined) this.#lead = lead;
	}

	readonly active = $derived.by<{
		overlay: RainFieldOnMap;
		level: RainFieldLevel;
		frame: RainFieldFrame;
	} | null>(() => {
		if (!this.#on || this.none) return null;
		return pickRainOverlay(this.field, this.#view, this.#zoom, this.leadHours, '');
	});

	/** The image shown is of the AROME-PI nowcast (a quarter of an hour), not of a model's hour. */
	readonly quarter = $derived(this.active?.level.id === 'france_pi');

	/**
	 * The texts of the badge and of the legend: with the lead time (+3 h) for a model's later hour, without it for a quarter of the
	 * nowcast and for the step in progress of a 3-hourly level (a lead of 0 or less), which is no "+0 h".
	 */
	readonly badgeKey = $derived(
		this.quarter
			? 'rainField.badgeQuarter'
			: (this.active?.frame.leadHours ?? 1) <= 0
				? 'rainField.badgeNow'
				: 'rainField.badge'
	);
	readonly legendKey = $derived(
		this.quarter
			? 'rainField.legendQuarter'
			: (this.active?.frame.leadHours ?? 1) <= 0
				? 'rainField.legendNow'
				: 'rainField.legend'
	);

	/**
	 * How the ruler of time reads `times`: each instant stands for half the step of the coarsest level that has an image of it
	 * (the ARPEGE of 3 hours, not the 30 minutes to the next quarter of the AROME-PI), so that no instant falls between two images.
	 */
	readonly frameOptions = $derived.by<FrameOptions>(() => {
		const step = new Map<number, number>();
		for (const l of this.field?.levels ?? []) {
			if (!this.#usable(l)) continue;
			let own = Infinity;
			for (let i = 1; i < l.frames.length; i++)
				own = Math.min(own, l.frames[i].validUtc - l.frames[i - 1].validUtc);
			if (!Number.isFinite(own) || own <= 0) continue;
			for (const f of l.frames) step.set(f.validUtc, Math.max(step.get(f.validUtc) ?? 0, own));
		}
		return { stepOfS: (t) => step.get(t) };
	});

	readonly #stack = $derived(pickRainStack(this.field, this.#drawView, this.#drawZoom, this.leadHours, ''));

	/**
	 * The images of the two coarsest levels at the chosen lead time, asked before any zoom needs them: leaving a finer level (a
	 * zoom out from France) the map draws the coarser one at once, with no wait for its image, and so no bare map.
	 */
	readonly warm = $derived.by<string[]>(() => {
		if (!this.#on || this.none || this.field?.status !== 'ok') return [];
		return this.field.levels
			.filter((l) => l.id === 'world' || l.id === 'europe')
			.flatMap((l) => {
				const frame = frameNear(l, this.leadHours);
				return frame ? [frame.url] : [];
			});
	});

	onMap(credit: string): RainFieldOnMap[] | null {
		if (!this.#on || this.none) return null;
		return pickRainStack(this.field, this.#drawView, this.#drawZoom, this.leadHours, credit);
	}

	restore() {
		try {
			this.#on = parseRainFieldChoice(localStorage.getItem(RAIN_FIELD_KEY));
		} catch {
			// storage blocked: stay off
		}
		if (this.#on) warmPainter();
	}

	/** The map stopped on this view: the levels, the ruler of time and the legend follow it. */
	move(view: Box | null, zoom: number) {
		this.#view = view;
		this.#zoom = zoom;
		this.#drawView = view;
		this.#drawZoom = zoom;
	}

	/**
	 * The map is moving, now here: only the images drawn follow it (the ruler of time and the legend wait for the end of the move,
	 * so that the instant chosen does not jump on the way). Without it, a zoom out from France kept the one image of France on
	 * a bare world until the end of the move, and a zoom in kept the world's coarse image until it.
	 */
	moving(view: Box | null, zoom: number) {
		this.#drawView = view;
		this.#drawZoom = zoom;
	}

	sync() {
		if (!this.#on || this.status === 'loading') return;
		if (typeof document !== 'undefined' && document.hidden) return;
		const age = Date.now() - this.#at;
		if (
			this.status === 'idle' ||
			(this.status === 'failed' && age > RETRY_MS) ||
			(this.status === 'ok' &&
				(age > REFRESH_MS ||
					(this.#stale && age > MISSING_MS) ||
					(this.field?.complete === false && age > INCOMPLETE_MS)))
		) {
			void this.#load();
		}
	}

	/**
	 * The map could not have an image of the list: most often one the site no longer lists, a newer run having replaced it. The
	 * list is then asked again, now if it is old enough, else at the next `sync`.
	 */
	missing() {
		this.#stale = true;
		this.sync();
	}

	async #load() {
		this.status = 'loading';
		this.#at = Date.now();
		// An incomplete list is not taken from the browser's copy either: the next one has more frames.
		const fresh = this.#stale || this.field?.complete === false;
		this.#stale = false;
		try {
			const response = await (fresh
				? fetch('/data/rain-field', { cache: 'no-cache' })
				: fetch('/data/rain-field'));
			if (!response.ok) throw new Error(String(response.status));
			this.field = (await response.json()) as RainField;
			this.status = 'ok';
		} catch {
			this.status = this.field ? 'ok' : 'failed';
		}
	}
}
