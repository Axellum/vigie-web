import { LANG_NAMES, type Lang } from './i18n';

/** The public contact of the site, also on its Google Play page. */
export const CONTACT = 'vigie@auxfilsdesidees.fr'; // vie-privee-ok

/**
 * A message about a translation: the language and the kind of page (`page.route.id`, such as `/join/[code]`), never its address,
 * which may hold a place, an account or a code.
 */
export const translationMail = (lang: Lang, route: string | null): string =>
	`mailto:${CONTACT}?subject=${encodeURIComponent(`Vigie, ${LANG_NAMES[lang]}${route ? `: ${route}` : ''}`)}`;
