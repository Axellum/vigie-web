import { describe, expect, it, vi } from 'vitest';
import {
	HOME_DRAWER_STORAGE_KEY,
	HOME_TIMELINE_STORAGE_KEY,
	HomeShellState,
	type HomeShellStorage
} from './homeShell.svelte';

function createMemoryStorage(initial: Record<string, string> = {}): HomeShellStorage & {
	data: Record<string, string>;
} {
	const data: Record<string, string> = { ...initial };
	return {
		data,
		getItem: (key) => (key in data ? data[key] : null),
		setItem: (key, value) => {
			data[key] = value;
		}
	};
}

describe('HomeShellState', () => {
	it('uses desktop vs mobile defaults for drawerOpen and timelineOpen', () => {
		const desktop = new HomeShellState({ innerWidth: 1280, storage: null });
		expect(desktop.drawerOpen).toBe(true);
		expect(desktop.timelineOpen).toBe(true);
		expect(desktop.layersOpen).toBe(false);
		expect(desktop.moreMenuOpen).toBe(false);
		expect(desktop.sourcesOpen).toBe(false);
		expect(desktop.installOpen).toBe(false);
		expect(desktop.pureMap).toBe(false);

		const tablet = new HomeShellState({ innerWidth: 800, storage: null });
		expect(tablet.drawerOpen).toBe(false);
		expect(tablet.timelineOpen).toBe(true);

		const mobile = new HomeShellState({ innerWidth: 375, storage: null });
		expect(mobile.drawerOpen).toBe(false);
		expect(mobile.timelineOpen).toBe(false);
	});

	it('respects forceDrawerOpen on mobile when URL hash or mode is active', () => {
		const storage = createMemoryStorage({ [HOME_DRAWER_STORAGE_KEY]: '0' });
		const shell = new HomeShellState({ innerWidth: 375, storage, forceDrawerOpen: true });
		expect(shell.drawerOpen).toBe(true);
		expect(shell.timelineOpen).toBe(false);
	});

	it('folds the islands on a phone held sideways, whatever was kept, and keeps nothing of what is opened there', () => {
		const storage = createMemoryStorage({
			[HOME_DRAWER_STORAGE_KEY]: '1',
			[HOME_TIMELINE_STORAGE_KEY]: '1'
		});
		const shell = new HomeShellState({ innerWidth: 740, innerHeight: 360, storage });
		expect([shell.drawerOpen, shell.timelineOpen]).toEqual([false, false]);
		shell.toggleTimeline();
		shell.toggleTimeline();
		shell.toggleDrawer();
		shell.toggleDrawer();
		expect(storage.data).toEqual({ [HOME_DRAWER_STORAGE_KEY]: '1', [HOME_TIMELINE_STORAGE_KEY]: '1' });
		// What is chosen on the map is still shown.
		const chosen = new HomeShellState({ innerWidth: 740, innerHeight: 360, storage, forceDrawerOpen: true });
		expect(chosen.drawerOpen).toBe(true);
	});

	it('folds the bar of time as the phone turns, and gives it back as it was kept', () => {
		const storage = createMemoryStorage({ [HOME_TIMELINE_STORAGE_KEY]: '1' });
		const shell = new HomeShellState({ innerWidth: 375, innerHeight: 740, storage });
		expect(shell.timelineOpen).toBe(true);
		// The keyboard takes half of an upright screen: that is not a phone turned.
		shell.resize(375, 400);
		expect(shell.timelineOpen).toBe(true);
		shell.resize(360, 330);
		expect(shell.timelineOpen).toBe(true);
		shell.resize(740, 360);
		expect(shell.timelineOpen).toBe(false);
		shell.toggleTimeline();
		// A bar of the browser that comes and goes does not fold it again.
		shell.resize(740, 330);
		expect(shell.timelineOpen).toBe(true);
		shell.resize(375, 740);
		expect(shell.timelineOpen).toBe(true);

		// The map alone, and the phone turned meanwhile.
		shell.togglePureMap();
		shell.resize(740, 360);
		expect(shell.timelineOpen).toBe(false);
		shell.exitPureMap();
		expect(shell.timelineOpen).toBe(false);
	});

	it('folds the drawer as the phone turns, and gives it back as it was', () => {
		const storage = createMemoryStorage();
		const shell = new HomeShellState({ innerWidth: 375, innerHeight: 740, storage });
		shell.openDrawer();
		shell.resize(740, 360);
		expect(shell.drawerOpen).toBe(false);
		shell.resize(375, 740);
		expect(shell.drawerOpen).toBe(true);
		shell.closeDrawer();
		shell.resize(740, 360);
		shell.openDrawer();
		shell.resize(375, 740);
		expect(shell.drawerOpen).toBe(false);

		// Loaded sideways: upright it is as it was kept, or open for what the address asks for.
		storage.data[HOME_DRAWER_STORAGE_KEY] = '1';
		const loaded = new HomeShellState({ innerWidth: 740, innerHeight: 360, storage });
		loaded.resize(375, 740);
		expect(loaded.drawerOpen).toBe(true);
		const asked = new HomeShellState({
			innerWidth: 740,
			innerHeight: 360,
			storage: null,
			forceDrawerOpen: true
		});
		asked.toggleTimeline();
		asked.resize(375, 740);
		expect(asked.drawerOpen).toBe(true);

		// A place chosen sideways has its card upright too, unless it was closed.
		const place = new HomeShellState({ innerWidth: 375, innerHeight: 740, storage: null });
		expect(place.drawerOpen).toBe(false);
		place.resize(740, 360);
		place.showInDrawer();
		place.resize(375, 740);
		expect(place.drawerOpen).toBe(true);
		place.closeDrawer();
		place.resize(740, 360);
		place.showInDrawer();
		place.toggleDrawer();
		place.resize(375, 740);
		expect(place.drawerOpen).toBe(false);

		// A low window on a computer, made higher.
		const window = new HomeShellState({ innerWidth: 1200, innerHeight: 450, storage: null });
		expect(window.drawerOpen).toBe(false);
		window.resize(1200, 900);
		expect([window.drawerOpen, window.timelineOpen]).toEqual([true, true]);
	});

	it('opens one island at a time on a phone held sideways, both on another screen', () => {
		const shell = new HomeShellState({ innerWidth: 740, innerHeight: 360, storage: null });
		shell.toggleTimeline();
		shell.toggleDrawer();
		expect([shell.drawerOpen, shell.timelineOpen]).toEqual([true, false]);
		shell.toggleTimeline();
		expect([shell.drawerOpen, shell.timelineOpen]).toEqual([false, true]);
		const wide = new HomeShellState({ innerWidth: 1280, innerHeight: 800, storage: null });
		wide.closeDrawer();
		wide.openDrawer();
		expect([wide.drawerOpen, wide.timelineOpen]).toEqual([true, true]);
	});

	it('persists drawerOpen and timelineOpen toggles to storage and reads them back', () => {
		const storage = createMemoryStorage();
		const shell = new HomeShellState({ innerWidth: 1280, storage });

		shell.toggleDrawer();
		expect(shell.drawerOpen).toBe(false);
		expect(storage.data[HOME_DRAWER_STORAGE_KEY]).toBe('0');

		shell.toggleTimeline();
		expect(shell.timelineOpen).toBe(false);
		expect(storage.data[HOME_TIMELINE_STORAGE_KEY]).toBe('0');

		const reloaded = new HomeShellState({ innerWidth: 1280, storage });
		expect(reloaded.drawerOpen).toBe(false);
		expect(reloaded.timelineOpen).toBe(false);

		reloaded.openDrawer();
		reloaded.openTimeline();
		expect(storage.data[HOME_DRAWER_STORAGE_KEY]).toBe('1');
		expect(storage.data[HOME_TIMELINE_STORAGE_KEY]).toBe('1');
	});

	it('ignores invalid storage values and failing storage safely', () => {
		const badStorage = createMemoryStorage({
			[HOME_DRAWER_STORAGE_KEY]: 'unexpected',
			[HOME_TIMELINE_STORAGE_KEY]: 'invalid'
		});
		const shell = new HomeShellState({ innerWidth: 1024, storage: badStorage });
		expect(shell.drawerOpen).toBe(true);
		expect(shell.timelineOpen).toBe(true);

		const throwingStorage: HomeShellStorage = {
			getItem: () => {
				throw new Error('blocked');
			},
			setItem: () => {
				throw new Error('blocked');
			}
		};
		const safeShell = new HomeShellState({ innerWidth: 360, storage: throwingStorage });
		expect(safeShell.drawerOpen).toBe(false);
		expect(safeShell.timelineOpen).toBe(false);
		expect(() => safeShell.toggleDrawer()).not.toThrow();
		expect(safeShell.drawerOpen).toBe(true);
	});

	it('toggles pureMap with exact snapshot and restore without overwriting storage', () => {
		const storage = createMemoryStorage({
			[HOME_DRAWER_STORAGE_KEY]: '1',
			[HOME_TIMELINE_STORAGE_KEY]: '0'
		});
		const shell = new HomeShellState({ innerWidth: 1280, storage });
		shell.openLayers();
		expect(shell.drawerOpen).toBe(true);
		expect(shell.layersOpen).toBe(true);
		expect(shell.timelineOpen).toBe(false);

		shell.togglePureMap();
		expect(shell.pureMap).toBe(true);
		expect(shell.drawerOpen).toBe(false);
		expect(shell.layersOpen).toBe(false);
		expect(shell.timelineOpen).toBe(false);
		expect(shell.moreMenuOpen).toBe(false);
		expect(storage.data[HOME_DRAWER_STORAGE_KEY]).toBe('1');
		expect(storage.data[HOME_TIMELINE_STORAGE_KEY]).toBe('0');

		shell.togglePureMap();
		expect(shell.pureMap).toBe(false);
		expect(shell.drawerOpen).toBe(true);
		expect(shell.layersOpen).toBe(true);
		expect(shell.timelineOpen).toBe(false);
	});

	it('exits pureMap first and overrides only the newly opened island when opened programmatically', () => {
		const shell = new HomeShellState({ innerWidth: 1280, storage: null });
		// Initial: drawerOpen = true, layersOpen = false, timelineOpen = true
		shell.togglePureMap();
		expect(shell.pureMap).toBe(true);

		// Opening layers while pureMap is active restores drawerOpen=true, timelineOpen=true and opens layers.
		shell.openLayers();
		expect(shell.pureMap).toBe(false);
		expect(shell.layersOpen).toBe(true);
		expect(shell.drawerOpen).toBe(true);
		expect(shell.timelineOpen).toBe(true);

		// Close drawer, re-enter pureMap, then openTimeline -> drawer stays false, timeline becomes true.
		shell.closeDrawer(false);
		shell.closeLayers();
		shell.closeTimeline(false);
		shell.togglePureMap();
		shell.openTimeline(false);
		expect(shell.pureMap).toBe(false);
		expect(shell.drawerOpen).toBe(false);
		expect(shell.layersOpen).toBe(false);
		expect(shell.timelineOpen).toBe(true);

		// Enter pureMap with timeline=true, layers=false, drawer=false -> openDrawer restores timeline & opens drawer.
		shell.togglePureMap();
		shell.openDrawer(false);
		expect(shell.pureMap).toBe(false);
		expect(shell.drawerOpen).toBe(true);
		expect(shell.timelineOpen).toBe(true);
		expect(shell.layersOpen).toBe(false);
	});

	it('keeps popovers mutually clean between layers, moreMenu, sources, and install modals', () => {
		const shell = new HomeShellState({ innerWidth: 1280, storage: null });
		shell.openLayers();
		expect(shell.layersOpen).toBe(true);

		shell.toggleMoreMenu();
		expect(shell.moreMenuOpen).toBe(true);
		expect(shell.layersOpen).toBe(false);

		shell.openSources();
		expect(shell.sourcesOpen).toBe(true);
		expect(shell.moreMenuOpen).toBe(false);

		shell.closeSources();
		shell.openMoreMenu();
		shell.openInstall();
		expect(shell.installOpen).toBe(true);
		expect(shell.moreMenuOpen).toBe(false);
	});

	it('follows the exact Escape priority chain', () => {
		const shell = new HomeShellState({ innerWidth: 1280, storage: null });
		let detailOpen = true;
		const closeDetail = vi.fn(() => {
			detailOpen = false;
		});

		shell.togglePureMap();
		// Open everything in reverse order or set states directly to verify strict priority
		shell.exitPureMap();
		shell.togglePureMap();
		// Simulate overlays + pureMap scenario step-by-step
		shell.openInstall(); // exits pureMap and opens installOpen
		shell.sourcesOpen = true;
		shell.moreMenuOpen = true;
		shell.layersOpen = true;

		expect(shell.handleEscape(detailOpen, closeDetail)).toBe(true);
		expect(shell.installOpen).toBe(false);
		expect(shell.sourcesOpen).toBe(true);
		expect(closeDetail).not.toHaveBeenCalled();

		expect(shell.handleEscape(detailOpen, closeDetail)).toBe(true);
		expect(shell.sourcesOpen).toBe(false);
		expect(shell.moreMenuOpen).toBe(true);

		expect(shell.handleEscape(detailOpen, closeDetail)).toBe(true);
		expect(shell.moreMenuOpen).toBe(false);
		expect(shell.layersOpen).toBe(true);

		expect(shell.handleEscape(detailOpen, closeDetail)).toBe(true);
		expect(shell.layersOpen).toBe(false);
		expect(detailOpen).toBe(true);

		expect(shell.handleEscape(detailOpen, closeDetail)).toBe(true);
		expect(closeDetail).toHaveBeenCalledTimes(1);
		expect(detailOpen).toBe(false);

		shell.togglePureMap();
		expect(shell.pureMap).toBe(true);
		expect(shell.handleEscape(detailOpen, closeDetail)).toBe(true);
		expect(shell.pureMap).toBe(false);

		expect(shell.handleEscape(detailOpen, closeDetail)).toBe(false);
	});

	it('exits pureMap on Escape without closing a hidden detail card', () => {
		const shell = new HomeShellState({ innerWidth: 1280, storage: null });
		let detailOpen = true;
		const closeDetail = vi.fn(() => {
			detailOpen = false;
		});

		shell.togglePureMap();
		expect(shell.pureMap).toBe(true);

		expect(shell.handleEscape(detailOpen, closeDetail)).toBe(true);
		expect(shell.pureMap).toBe(false);
		expect(closeDetail).not.toHaveBeenCalled();
		expect(detailOpen).toBe(true);

		// Subsequent Escape closes the now-visible detail card.
		expect(shell.handleEscape(detailOpen, closeDetail)).toBe(true);
		expect(closeDetail).toHaveBeenCalledTimes(1);
		expect(detailOpen).toBe(false);
	});

	it('hydrates defaults cleanly after SSR initialization', () => {
		const shell = new HomeShellState({ innerWidth: 1280, storage: null });
		expect(shell.drawerOpen).toBe(true);
		expect(shell.timelineOpen).toBe(true);

		const storage = createMemoryStorage();
		shell.hydrate({ innerWidth: 390, storage });
		expect(shell.drawerOpen).toBe(false);
		expect(shell.timelineOpen).toBe(false);
	});
});
