// The module vite.config.ts gives the service worker at the build: the files of the client build kept at their first use.
declare module 'virtual:vigie-first-use' {
	/** `/`-rooted paths (builtOnFirstUse in src/lib/swCache.ts); none in development. */
	export const firstUse: string[];
}

// The words of the page the worker answers without a network, by language (offlineWords in vite.config.ts).
declare module 'virtual:vigie-offline-words' {
	export const words: Record<import('#lib/i18n.js').Lang, import('#lib/offlinePage.js').OfflineWords>;
}
