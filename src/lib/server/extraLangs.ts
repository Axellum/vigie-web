import { VIGIE_EXTRA_LANGS } from '$app/env/private';
import { setOpenLangs } from '#lib/i18n.js';

/**
 * Opens the languages this server offers beside French and English (`VIGIE_EXTRA_LANGS=de,es`, docs/configuration.md). None
 * unless it is set: a translation stays hidden, `?lang=de` included, until it is judged ready.
 */
export function openExtraLangs(setting: string | undefined = VIGIE_EXTRA_LANGS): void {
	setOpenLangs((setting ?? '').toLowerCase().split(/[\s,]+/));
}
