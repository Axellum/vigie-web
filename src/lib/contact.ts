import { LANG_NAMES, type Lang } from './i18n';

/** The public contact of the site, also on its Google Play page. */
export const CONTACT = 'vigie@auxfilsdesidees.fr'; // vie-privee-ok

/** A message about a translation: the language and the page, never its query nor its fragment, which may hold a place. */
export const translationMail = (lang: Lang, path: string): string =>
	`mailto:${CONTACT}?subject=${encodeURIComponent(`Vigie, ${LANG_NAMES[lang]}: ${path}`)}`;
