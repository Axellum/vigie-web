// The module vite.config.ts gives the service worker at the build: the files of the client build kept at their first use.
declare module 'virtual:vigie-first-use' {
	/** `/`-rooted paths (builtOnFirstUse in src/lib/swCache.ts); none in development. */
	export const firstUse: string[];
}
