// The words of the page the service worker answers without a network (src/lib/offlinePage.ts), by the property that holds them and
// their key in the dictionaries. Read by the build (vite.config.ts), which has neither the site's aliases nor its `?url` imports.
export const OFFLINE_KEYS = {
	title: 'offline.title',
	unreachable: 'offline.unreachable',
	detail: 'offline.detail',
	back: 'offline.back',
	retry: 'lazy.retry',
	home: 'nav.home',
	map: 'nav.mapShort',
	sea: 'nav.sea',
	mountain: 'nav.mountain',
	place: 'nav.placeShort'
} as const;

export type OfflineWords = Record<keyof typeof OFFLINE_KEYS, string>;

/** These words in every language; a text without its translation is said in English (docs/translations.md). */
export function pickOfflineWords<Base extends string, Other extends string>(
	base: Record<Base, Readonly<Record<string, string>>> & { en: Readonly<Record<string, string>> },
	translations: Record<Other, Readonly<Record<string, string>>>
): Record<Base | Other, OfflineWords> {
	const pick = (text: (key: string) => string) =>
		Object.fromEntries(Object.entries(OFFLINE_KEYS).map(([name, key]) => [name, text(key)])) as OfflineWords;
	const all: Record<string, OfflineWords> = {};
	for (const [lang, texts] of Object.entries<Readonly<Record<string, string>>>(base))
		all[lang] = pick((key) => texts[key]);
	for (const [lang, texts] of Object.entries<Readonly<Record<string, string>>>(translations))
		all[lang] = pick((key) => {
			const english = base.en[key];
			return texts[`${key} ¦ ${english}`] ?? texts[english] ?? english;
		});
	return all as Record<Base | Other, OfflineWords>;
}
