export const HOME_DRAWER_STORAGE_KEY = 'vigie.home.drawer.open';
export const HOME_TIMELINE_STORAGE_KEY = 'vigie.home.timeline.open';
export const HOME_DRAWER_DESKTOP_MIN_WIDTH = 900;
export const HOME_TIMELINE_DESKTOP_MIN_WIDTH = 640;
/** A phone held sideways: the islands folded, or they would leave nothing of the map (as the low-screen media queries of the page). */
export const HOME_LOW_MAX_HEIGHT = 480;

/** Narrower, it is an upright phone whose keyboard, or another app beside, takes a part of the screen. */
export const HOME_LOW_MIN_WIDTH = 520;

export const isLowScreen = (width: number, height: number): boolean =>
	height <= HOME_LOW_MAX_HEIGHT && width >= HOME_LOW_MIN_WIDTH && width > height;

export interface HomeShellStorage {
	getItem(key: string): string | null;
	setItem(key: string, value: string): void;
}

export interface HomeShellOptions {
	innerWidth?: number;
	innerHeight?: number;
	storage?: HomeShellStorage | null;
	forceDrawerOpen?: boolean;
}

interface PureSnapshot {
	drawerOpen: boolean;
	layersOpen: boolean;
	timelineOpen: boolean;
}

function defaultStorage(): HomeShellStorage | null {
	if (typeof window === 'undefined') return null;
	try {
		return window.localStorage;
	} catch {
		return null;
	}
}

function defaultWidth(): number {
	return typeof window !== 'undefined' ? window.innerWidth : 1280;
}

function defaultHeight(): number {
	return typeof window !== 'undefined' ? window.innerHeight : 800;
}

function readStoredFlag(storage: HomeShellStorage | null, key: string): boolean | null {
	if (!storage) return null;
	try {
		const raw = storage.getItem(key);
		if (raw === '1') return true;
		if (raw === '0') return false;
		return null;
	} catch {
		return null;
	}
}

/**
 * Reactive UI state for the App-First home map shell (`/`):
 * independent collapsible islands (`drawerOpen`, `layersOpen`, `timelineOpen`, `moreMenuOpen`,
 * `sourcesOpen`, `installOpen`), `pureMap` Zen snapshot/restore, and Escape priority handling.
 */
export class HomeShellState {
	drawerOpen = $state(true);
	layersOpen = $state(false);
	timelineOpen = $state(true);
	moreMenuOpen = $state(false);
	sourcesOpen = $state(false);
	installOpen = $state(false);
	pureMap = $state(false);

	#beforePure: PureSnapshot | null = null;
	/**
	 * Whether the screen is that of a phone held sideways: the drawer and the bar of time are folded there, one opens at a time, and
	 * neither is kept for the other screens.
	 */
	#low = false;
	/** How both were before the phone was turned. */
	#upright: Pick<PureSnapshot, 'drawerOpen' | 'timelineOpen'> | null = null;
	/** Whether the drawer was opened for what is chosen on the map, and not closed since: it is there on the other screen too. */
	#asked = false;
	#storage: HomeShellStorage | null;

	constructor(options: HomeShellOptions = {}) {
		this.#storage = options.storage === undefined ? defaultStorage() : options.storage;
		this.hydrate(options);
	}

	/** Re-evaluates responsive & persisted defaults (useful after SSR hydration on mount). */
	hydrate(options: HomeShellOptions = {}): void {
		if (options.storage !== undefined) {
			this.#storage = options.storage;
		}
		const storage = this.#storage;
		const width = options.innerWidth ?? defaultWidth();
		this.#low = isLowScreen(width, options.innerHeight ?? defaultHeight());
		this.#upright = null;
		this.#asked = options.forceDrawerOpen ?? false;
		this.drawerOpen = this.#asked || (!this.#low && this.#drawerKept(width));
		this.timelineOpen = !this.#low && this.#timelineKept(width);
	}

	#drawerKept(width: number): boolean {
		return readStoredFlag(this.#storage, HOME_DRAWER_STORAGE_KEY) ?? width >= HOME_DRAWER_DESKTOP_MIN_WIDTH;
	}

	#timelineKept(width: number): boolean {
		return (
			readStoredFlag(this.#storage, HOME_TIMELINE_STORAGE_KEY) ?? width >= HOME_TIMELINE_DESKTOP_MIN_WIDTH
		);
	}

	/** The phone turned: the drawer and the bar of time fold on a low screen, and are again as they were on the other. */
	resize(width: number, height: number): void {
		const low = isLowScreen(width, height);
		if (low === this.#low) return;
		this.#low = low;
		// Under the pure map, what it gives back once left.
		const at = this.#beforePure ?? this;
		if (low) {
			this.#upright = { drawerOpen: at.drawerOpen, timelineOpen: at.timelineOpen };
			this.#asked = false;
			at.drawerOpen = false;
			at.timelineOpen = false;
			return;
		}
		at.drawerOpen = this.#asked || (this.#upright?.drawerOpen ?? this.#drawerKept(width));
		at.timelineOpen = this.#upright?.timelineOpen ?? this.#timelineKept(width);
		this.#upright = null;
	}

	#writeFlag(key: string, value: boolean): void {
		if (!this.#storage || this.#low) return;
		try {
			this.#storage.setItem(key, value ? '1' : '0');
		} catch {
			// Ignore quota / private-mode storage failures.
		}
	}

	togglePureMap(): void {
		if (this.pureMap) {
			this.exitPureMap();
			return;
		}
		this.#beforePure = {
			drawerOpen: this.drawerOpen,
			layersOpen: this.layersOpen,
			timelineOpen: this.timelineOpen
		};
		this.pureMap = true;
		this.drawerOpen = false;
		this.layersOpen = false;
		this.timelineOpen = false;
		this.moreMenuOpen = false;
		this.sourcesOpen = false;
		this.installOpen = false;
	}

	exitPureMap(): void {
		if (!this.pureMap) return;
		const snap = this.#beforePure;
		this.#beforePure = null;
		this.pureMap = false;
		if (snap) {
			this.drawerOpen = snap.drawerOpen;
			this.layersOpen = snap.layersOpen;
			this.timelineOpen = snap.timelineOpen;
		}
	}

	openDrawer(persist = true): void {
		if (this.pureMap) this.exitPureMap();
		this.drawerOpen = true;
		if (this.#low) this.timelineOpen = false;
		if (persist) this.#writeFlag(HOME_DRAWER_STORAGE_KEY, true);
	}

	/** The drawer opened for what is chosen on the map. */
	showInDrawer(): void {
		this.openDrawer();
		this.#asked = true;
	}

	closeDrawer(persist = true): void {
		this.drawerOpen = false;
		this.#asked = false;
		if (persist) this.#writeFlag(HOME_DRAWER_STORAGE_KEY, false);
	}

	toggleDrawer(): void {
		if (this.pureMap) {
			this.openDrawer();
			return;
		}
		if (this.drawerOpen) this.closeDrawer();
		else this.openDrawer();
	}

	openLayers(): void {
		if (this.pureMap) this.exitPureMap();
		this.moreMenuOpen = false;
		this.layersOpen = true;
	}

	closeLayers(): void {
		this.layersOpen = false;
	}

	toggleLayers(): void {
		if (this.pureMap) {
			this.openLayers();
			return;
		}
		if (this.layersOpen) this.closeLayers();
		else this.openLayers();
	}

	openTimeline(persist = true): void {
		if (this.pureMap) this.exitPureMap();
		this.timelineOpen = true;
		if (this.#low) this.drawerOpen = false;
		if (persist) this.#writeFlag(HOME_TIMELINE_STORAGE_KEY, true);
	}

	closeTimeline(persist = true): void {
		this.timelineOpen = false;
		if (persist) this.#writeFlag(HOME_TIMELINE_STORAGE_KEY, false);
	}

	toggleTimeline(): void {
		if (this.pureMap) {
			this.openTimeline();
			return;
		}
		if (this.timelineOpen) this.closeTimeline();
		else this.openTimeline();
	}

	openMoreMenu(): void {
		if (this.pureMap) this.exitPureMap();
		this.layersOpen = false;
		this.moreMenuOpen = true;
	}

	closeMoreMenu(): void {
		this.moreMenuOpen = false;
	}

	toggleMoreMenu(): void {
		if (this.moreMenuOpen) this.closeMoreMenu();
		else this.openMoreMenu();
	}

	openSources(): void {
		if (this.pureMap) this.exitPureMap();
		this.moreMenuOpen = false;
		this.layersOpen = false;
		this.sourcesOpen = true;
	}

	closeSources(): void {
		this.sourcesOpen = false;
	}

	toggleSources(): void {
		if (this.sourcesOpen) this.closeSources();
		else this.openSources();
	}

	openInstall(): void {
		if (this.pureMap) this.exitPureMap();
		this.moreMenuOpen = false;
		this.layersOpen = false;
		this.installOpen = true;
	}

	closeInstall(): void {
		this.installOpen = false;
	}

	/**
	 * Closes the highest-priority open overlay or exits pureMap:
	 * `installOpen` -> `sourcesOpen` -> `moreMenuOpen` -> `layersOpen` -> `pureMap` -> `detailCard`.
	 * When `pureMap` is active, detail cards are hidden in the UI so Escape exits `pureMap` first
	 * without clearing the underlying selection.
	 * Returns true if an overlay or mode was closed.
	 */
	handleEscape(hasOpenDetailCard = false, closeDetailCard?: () => void): boolean {
		if (this.installOpen) {
			this.installOpen = false;
			return true;
		}
		if (this.sourcesOpen) {
			this.sourcesOpen = false;
			return true;
		}
		if (this.moreMenuOpen) {
			this.moreMenuOpen = false;
			return true;
		}
		if (this.layersOpen) {
			this.layersOpen = false;
			return true;
		}
		if (this.pureMap) {
			this.exitPureMap();
			return true;
		}
		if (hasOpenDetailCard) {
			closeDetailCard?.();
			return true;
		}
		return false;
	}
}
