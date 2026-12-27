import { loadLang, setOpenLangs } from '#lib/i18n.js';
import type { LayoutLoad } from './$types';

// The page starts in its language: its dictionary, preloaded with the page's code, is ready before anything is drawn; and
// when the visit changes language without leaving the page (the settings of an account), the other one is fetched first.
export const load: LayoutLoad = async ({ data }) => {
	setOpenLangs(data.langs);
	await loadLang(data.lang);
	return data;
};
