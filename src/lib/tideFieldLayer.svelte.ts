// Reactive Svelte 5 wrapper for the open-ocean tide field map layer (`vigie-api` ADR 0104/0105).
// Loads `/data/tide-field.json` once per hour and `/data/tide-field/grid.bin?bbox=...&v=...` per 10°-snapped box.
// Scrubbing time or switching between the 3 styles ('shaded' | 'isolines' | 'prisms') runs 100% locally.
import type { Map as MlMap } from 'maplibre-gl';
import type { Box } from './geo';
import {
	parseTideStyle,
	parseVtid,
	snapTideBox,
	TIDE_STYLE_KEY,
	type TideFieldGrid,
	type TideFieldMeta,
	type TideFieldStyle
} from './tideField';
import { TideFieldPainter, type TideBefore, type TideTheme } from './tideFieldPainter';

const META_REFRESH_MS = 3_600_000;
const RETRY_MS = 60_000;
const MAX_CACHED_GRIDS = 12;

export class TideFieldLayer {
	#on = $state(false);
	#style = $state<TideFieldStyle>('shaded');
	#time = $state<number | null>(null);
	#theme: TideTheme = 'dark';
	#lang: 'fr' | 'en' = 'fr';
	#lastView: Box | null = null;
	#box = $state<string | null>(null);
	meta = $state<TideFieldMeta | null>(null);
	status = $state<'idle' | 'loading' | 'ok' | 'failed'>('idle');
	gridStatus = $state<'idle' | 'loading' | 'ok' | 'failed'>('idle');
	#metaAt = 0;
	#grids = new Map<string, TideFieldGrid>();
	#inFlight = new Set<string>();
	readonly #painter = new TideFieldPainter();

	get on(): boolean {
		return this.#on;
	}
	set on(value: boolean) {
		if (value === this.#on) return;
		this.#on = value;
		if (value) this.sync();
		this.#draw();
	}

	get style(): TideFieldStyle {
		return this.#style;
	}
	setStyle(style: TideFieldStyle): void {
		if (style === this.#style) return;
		this.#style = style;
		try {
			localStorage.setItem(TIDE_STYLE_KEY, JSON.stringify({ style }));
		} catch {
			// Storage may be blocked; choice persists for this visit only.
		}
		this.#draw();
	}

	readonly attribution = $derived(this.#on && this.meta?.attribution ? this.meta.attribution : null);

	/** Hourly instants offered to the global map timeline (-6 h .. +48 h around reference). */
	readonly times = $derived.by<number[]>(() => {
		if (!this.#on || !this.meta) return [];
		const base = this.meta.referenceUtc;
		const out: number[] = [];
		for (let h = -6; h <= 48; h++) out.push(base + h * 3600);
		return out;
	});

	restore(): void {
		try {
			this.#style = parseTideStyle(localStorage.getItem(TIDE_STYLE_KEY));
		} catch {
			this.#style = 'shaded';
		}
	}

	attach(map: MlMap, before?: TideBefore): void {
		this.#painter.setTheme(this.#theme);
		this.#painter.setLang(this.#lang);
		this.#painter.attach(map, before);
		this.#draw();
	}

	detach(): void {
		this.#painter.detach();
	}

	destroy(): void {
		this.#painter.destroy();
		this.#grids.clear();
		this.#inFlight.clear();
	}

	setTheme(theme: TideTheme): void {
		if (theme === this.#theme) return;
		this.#theme = theme;
		this.#painter.setTheme(theme);
		this.#draw();
	}

	setLang(lang: 'fr' | 'en'): void {
		if (lang === this.#lang) return;
		this.#lang = lang;
		this.#painter.setLang(lang);
		this.#draw();
	}

	setTime(t: number | null): void {
		if (t === this.#time) return;
		this.#time = t;
		this.#draw();
	}

	move(view: Box | null): void {
		this.#lastView = view;
		const snapped = snapTideBox(view, this.meta?.latBounds);
		if (snapped === this.#box) return;
		this.#box = snapped;
		if (this.#on) this.sync();
	}

	sync(): void {
		if (!this.#on) return;
		const now = Date.now();
		const wait = this.status === 'failed' ? RETRY_MS : META_REFRESH_MS;
		if (this.status !== 'loading' && (!this.meta || now - this.#metaAt > wait)) {
			void this.#loadMeta();
		} else if (this.meta && this.#box) {
			void this.#loadGrid(this.meta.version, this.#box);
		}
	}

	#draw(): void {
		if (!this.#on || !this.meta || !this.#box) {
			this.#painter.clear();
			return;
		}
		const grid = this.#grids.get(`${this.meta.version}:${this.#box}`);
		if (!grid) {
			this.#painter.clear();
			return;
		}
		const timeUtc = this.#time ?? Math.floor(Date.now() / 1000);
		this.#painter.draw(this.meta, grid, timeUtc, this.#style);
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
			// Re-snap the current viewport using the server-reported latitude bounds (e.g. -80..80 for FES2022b).
			if (this.#lastView || this.#box) {
				this.#box = snapTideBox(this.#lastView, meta.latBounds);
			}
			if (this.#box && this.#on) void this.#loadGrid(meta.version, this.#box);
			else this.#draw();
		} catch {
			this.status = 'failed';
			this.#painter.clear();
		}
	}

	async #loadGrid(version: string, box: string): Promise<void> {
		const key = `${version}:${box}`;
		if (this.#grids.has(key)) {
			this.gridStatus = 'ok';
			this.#draw();
			return;
		}
		if (this.#inFlight.has(key)) return;
		this.#inFlight.add(key);
		this.gridStatus = 'loading';
		try {
			const params = new URLSearchParams({ bbox: box, v: version });
			const res = await fetch(`/data/tide-field/grid.bin?${params}`);
			if (!res.ok) throw new Error(String(res.status));
			const grid = parseVtid(await res.arrayBuffer(), version);
			this.#grids.set(key, grid);
			while (this.#grids.size > MAX_CACHED_GRIDS) {
				const oldest = this.#grids.keys().next().value;
				if (oldest !== undefined) this.#grids.delete(oldest);
			}
			this.gridStatus = 'ok';
			this.#draw();
		} catch {
			this.gridStatus = 'failed';
		} finally {
			this.#inFlight.delete(key);
		}
	}
}
