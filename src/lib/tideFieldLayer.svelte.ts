// The map of the tides as the page sees it (vigie-api ADR 0104/0105): the view chosen, the instant, and what it loads:
// `/data/tide-field.json` once an hour, `/data/tide-field/grid.bin?bbox=...&v=...` per box of 10 degrees, and
// `/data/tide-ports.json` near the ports of France. Moving the time or changing the view asks nothing more. The code that draws
// comes with the first tide shown, not with the page: most visits show none.
import type { PinPlace } from './tidePins';
import type { Map as MlMap } from 'maplibre-gl';
import { untrack } from 'svelte';
import type { Box } from './geo';
import type { Lang } from './i18n';
import {
	parseTideView,
	parseVtid,
	snapTideBox,
	TIDE_VIEW_KEY,
	type TideFieldGrid,
	type TideFieldMeta,
	type TideView
} from './tideField';
import type { TidePaletteTheme } from './tideFieldPalette';
import type { TideBefore, TideFieldPainter } from './tideFieldPainter';
import { portsInView, TIDE_PORTS, type TidePort, type TidePortsData } from './tidePorts';

const META_REFRESH_MS = 3_600_000;
const PORTS_REFRESH_MS = 600_000;
const RETRY_MS = 60_000;
const MAX_CACHED_GRIDS = 12;
/** The time the picture takes to run from one instant to the next: that of a notch of the ruler while it plays. */
const RUN_MS = 700;
/** Past this gap (seconds) the picture jumps: running through several tides in under a second says nothing. */
const RUN_MAX_S = 13 * 3600;
/** The styles of the map before its three views: the key is cleaned. */
const OLD_STYLE_KEY = 'vigie-tide-style';

type Status = 'idle' | 'loading' | 'ok' | 'failed';

/**
 * What the page and the map call from their effects (`attach`, `move`, `sync`, `setTime`…) reads the state untracked: an effect that
 * depended on the instant or the view would call it again at each hour of ▶, and stop the picture on its way.
 */
export class TideFieldLayer {
	#on = $state(false);
	#view = $state<TideView>('now');
	#time = $state<number | null>(null);
	/** The instant on screen, on its way to `#time`. */
	#shown: number | null = null;
	/** The ruler's ▶ is on: the next instant is about to come. */
	#playing = false;
	#raf = 0;
	/** The picture is on its way from one instant to the next. */
	#running = false;
	#theme: TidePaletteTheme = 'dark';
	#lang: Lang = 'fr';
	#mapView = $state.raw<Box | null>(null);
	#box: string | null = null;
	meta = $state.raw<TideFieldMeta | null>(null);
	ports = $state.raw<TidePortsData | null>(null);
	status = $state<Status>('idle');
	gridStatus = $state<Status>('idle');
	portsStatus = $state<Status>('idle');
	#metaAt = 0;
	#portsAt = 0;
	#grids = new Map<string, TideFieldGrid>();
	#inFlight = new Set<string>();
	#painter: TideFieldPainter | null = null;
	#painterLoading = false;
	#attached: { map: MlMap; ml: typeof import('maplibre-gl'); before?: TideBefore } | null = null;
	/** A port was touched on the map. */
	onport: ((port: TidePort) => void) | null = null;
	/** The labels of the ports have been laid out again, or are gone (`portPlaces` says where they are). */
	onplaced: (() => void) | null = null;

	get portPlaces(): readonly PinPlace[] {
		return this.#painter?.portPlaces ?? [];
	}

	get on(): boolean {
		return this.#on;
	}
	set on(value: boolean) {
		untrack(() => {
			if (value === this.#on) return;
			this.#on = value;
			if (value) this.sync();
			this.#draw();
		});
	}

	get view(): TideView {
		return this.#view;
	}
	setView(view: TideView): void {
		if (view === this.#view) return;
		this.#view = view;
		try {
			localStorage.setItem(TIDE_VIEW_KEY, view);
		} catch {
			// Storage may be blocked: the choice lasts for this visit.
		}
		this.#draw();
	}

	/** The middle of the map, for the drawing of the Earth; null before there is a map. */
	readonly centreLon = $derived(this.#mapView ? (this.#mapView[0] + this.#mapView[2]) / 2 : null);
	/** The ports in view: their hours, the coefficients and the gauges are for these coasts. */
	readonly near = $derived(this.#on ? portsInView(this.#mapView) : []);
	readonly attributions = $derived.by((): string[] => {
		if (!this.#on) return [];
		return [this.meta?.attribution, ...(this.near.length ? (this.ports?.attributions ?? []) : [])].filter(
			(a): a is string => Boolean(a)
		);
	});

	/** How far the instants of the map go: the answer's constants hold for a week, the ports' list for a little less. */
	static readonly REACH_S = 6 * 86_400;
	/** Whether the instant chosen is one of them: past them, nothing is drawn rather than another time's tide. */
	readonly reaches = $derived.by(() => {
		const last = this.times[this.times.length - 1];
		return this.#time === null || last === undefined || this.#time <= last;
	});

	/** The hours offered to the ruler of time. */
	readonly times = $derived.by<number[]>(() => {
		if (!this.#on || !this.meta) return [];
		const base = this.meta.referenceUtc;
		const out: number[] = [];
		const reach = Math.min(TideFieldLayer.REACH_S, this.meta.validWindowDays * 86_400);
		for (let t = base - 6 * 3600; t <= base + reach; t += 3600) out.push(t);
		return out;
	});

	restore(): void {
		try {
			this.#view = parseTideView(localStorage.getItem(TIDE_VIEW_KEY));
			localStorage.removeItem(OLD_STYLE_KEY);
		} catch {
			this.#view = 'now';
		}
	}

	/**
	 * The page tells where the map is (`move`) once MapLibre says it has loaded, every tile of its base map included, or once it
	 * has moved. The first view is read here, from the map itself: the ports, their hours and the coefficient need none of these
	 * tiles, and came seconds late on a slow connection.
	 */
	attach(map: MlMap, ml: typeof import('maplibre-gl'), before?: TideBefore): void {
		this.#attached = { map, ml, before };
		untrack(() => {
			if (!this.#mapView) {
				const b = map.getBounds();
				this.move([b.getWest(), b.getSouth(), b.getEast(), b.getNorth()]);
			}
			this.#painter?.attach(map, ml, before);
			this.#draw();
		});
	}

	detach(): void {
		// Also called by the server, which draws nothing, when it has made the page.
		if (!this.#attached) return;
		cancelAnimationFrame(this.#raf);
		this.#attached = null;
		this.#painter?.detach();
	}

	destroy(): void {
		this.detach();
		this.#painter = null;
		this.#grids.clear();
		this.#inFlight.clear();
	}

	setTheme(theme: TidePaletteTheme): void {
		if (theme === this.#theme) return;
		this.#theme = theme;
		untrack(() => this.#draw());
	}

	setLang(lang: Lang): void {
		if (lang === this.#lang) return;
		this.#lang = lang;
		untrack(() => this.#draw());
	}

	/** Null: now. */
	setTime(t: number | null): void {
		untrack(() => {
			if (t === this.#time) return;
			this.#time = t;
			this.#run();
		});
	}

	/** ▶ or ❚❚: the sharp picture and its words wait for the end. */
	setPlaying(playing: boolean): void {
		if (playing === this.#playing) return;
		this.#playing = playing;
		// Stopped between two instants, the run goes to its end and draws it.
		if (!playing && !this.#running) untrack(() => this.#draw());
	}

	/** Null: the page has not been told where the map is yet. The view read from the map, if any, stays. */
	move(view: Box | null): void {
		untrack(() => {
			if (!view) return;
			this.#mapView = view;
			this.#box = snapTideBox(view, this.meta?.latBounds);
			this.sync();
		});
	}

	/** Every minute too: "now" moves on, and what is too old, or failed, is asked again. */
	sync(): void {
		untrack(() => this.#sync());
	}

	#sync(): void {
		if (!this.#on) return;
		this.#loadPainter();
		const now = Date.now();
		const wait = this.status === 'failed' ? RETRY_MS : META_REFRESH_MS;
		if (this.status !== 'loading' && (!this.meta || now - this.#metaAt > wait)) void this.#loadMeta();
		else if (this.meta && this.#box) void this.#loadGrid(this.meta.version, this.#box);
		// The API missed some: the server asks it again a minute later, and so does the page.
		const missing = this.ports !== null && this.ports.ports.length < TIDE_PORTS.length;
		const portsWait = this.portsStatus === 'failed' || missing ? RETRY_MS : PORTS_REFRESH_MS;
		if (this.near.length && this.portsStatus !== 'loading' && now - this.#portsAt > portsWait)
			void this.#loadPorts();
	}

	#loadPainter(): void {
		if (this.#painter || this.#painterLoading) return;
		this.#painterLoading = true;
		void import('./tideFieldPainter')
			.then(({ TideFieldPainter }) => {
				this.#painter = new TideFieldPainter(
					(port) => this.onport?.(port),
					() => this.onplaced?.()
				);
				const a = this.#attached;
				if (a) this.#painter.attach(a.map, a.ml, a.before);
				this.#draw();
			})
			// Asked again at the next move of the map.
			.catch(() => {})
			.finally(() => (this.#painterLoading = false));
	}

	/** Runs the picture from the instant on screen to the one chosen, at an even pace, so that the wave is seen to travel. */
	#run(): void {
		cancelAnimationFrame(this.#raf);
		const from = this.#shown;
		const to = this.#time ?? Math.floor(Date.now() / 1000);
		const still =
			!this.#on ||
			!this.#painter?.drawn ||
			from === null ||
			from === to ||
			Math.abs(to - from) > RUN_MAX_S ||
			matchMedia('(prefers-reduced-motion: reduce)').matches;
		if (still) {
			this.#draw();
			return;
		}
		this.#running = true;
		const started = performance.now();
		const step = (now: number) => {
			const x = Math.min(1, Math.max(0, (now - started) / RUN_MS));
			this.#shown = from + (to - from) * x;
			this.#running = x < 1;
			// Asked before this one is drawn: a picture that fails does not stop the run half-way.
			if (x < 1) this.#raf = requestAnimationFrame(step);
			if (x < 1 || this.#playing) this.#paint(true);
			else this.#draw();
		};
		this.#raf = requestAnimationFrame(step);
	}

	#draw(): void {
		cancelAnimationFrame(this.#raf);
		this.#running = false;
		this.#shown = this.#time ?? Math.floor(Date.now() / 1000);
		this.#paint(false);
	}

	/** Something was read: on its way to another instant, the picture takes it at its next step. */
	#redraw(): void {
		if (!this.#running) this.#draw();
	}

	#paint(running: boolean): void {
		if (!this.#painter) return;
		if (!this.#on || !this.meta || !this.#box || !this.reaches) return this.#painter.clear();
		const grid = this.#grids.get(`${this.meta.version}:${this.#box}`);
		// The grid of the new view is on its way: the last picture stays meanwhile.
		if (!grid || this.#shown === null) return;
		this.#painter.draw({
			meta: this.meta,
			grid,
			view: this.#view,
			t: this.#shown,
			present: this.#time === null,
			theme: this.#theme,
			lang: this.#lang,
			ports: this.near.length ? (this.ports?.ports ?? null) : null,
			portsT: this.#time ?? Math.floor(Date.now() / 1000),
			running
		});
	}

	async #loadMeta(): Promise<void> {
		this.status = 'loading';
		this.#metaAt = Date.now();
		try {
			const res = await fetch('/data/tide-field.json');
			if (!res.ok) throw new Error(String(res.status));
			const meta = (await res.json()) as TideFieldMeta;
			this.meta = meta;
			this.status = 'ok';
			// The answer says how far north and south it goes (-80 to 80 with FES2022b): the box is cut again.
			this.#box = snapTideBox(this.#mapView, meta.latBounds);
			if (this.#on) void this.#loadGrid(meta.version, this.#box);
		} catch {
			this.status = 'failed';
			// The last ones hold for days: the picture stays, and goes on with the clock.
			if (this.meta) this.#redraw();
			else this.#painter?.clear();
		}
	}

	async #loadGrid(version: string, box: string): Promise<void> {
		const key = `${version}:${box}`;
		if (this.#grids.has(key)) {
			this.gridStatus = 'ok';
			this.#redraw();
			return;
		}
		if (this.#inFlight.has(key)) return;
		this.#inFlight.add(key);
		this.gridStatus = 'loading';
		try {
			const params = new URLSearchParams({ bbox: box, v: version });
			const res = await fetch(`/data/tide-field/grid.bin?${params}`);
			if (!res.ok) throw new Error(String(res.status));
			this.#grids.set(key, parseVtid(await res.arrayBuffer(), version));
			while (this.#grids.size > MAX_CACHED_GRIDS) {
				const oldest = this.#grids.keys().next().value;
				if (oldest !== undefined) this.#grids.delete(oldest);
			}
			this.gridStatus = 'ok';
			this.#redraw();
		} catch {
			this.gridStatus = 'failed';
		} finally {
			this.#inFlight.delete(key);
		}
	}

	async #loadPorts(): Promise<void> {
		this.portsStatus = 'loading';
		this.#portsAt = Date.now();
		try {
			const res = await fetch('/data/tide-ports.json');
			if (!res.ok) throw new Error(String(res.status));
			this.ports = (await res.json()) as TidePortsData;
			this.portsStatus = 'ok';
			this.#redraw();
		} catch {
			// The last ones stay: the hours of a tide do not change.
			this.portsStatus = 'failed';
		}
	}
}
