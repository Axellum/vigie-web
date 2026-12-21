import type { Lang } from './i18n';

/**
 * The address of the page in another language: `lang` set, the rest of its query and its fragment kept (the place of
 * « Autour de moi » is in the fragment), so that changing language keeps what the page shows. Relative: the path stays the
 * page's. The fragment is known in the browser only: the server's first answer keeps the query, the page then its fragment.
 */
export function langHref(url: Pick<URL, 'search' | 'hash'>, lang: Lang): string {
	const query = new URLSearchParams(url.search);
	query.set('lang', lang);
	return `?${query}${url.hash}`;
}
