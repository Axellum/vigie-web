import { translator, type Lang } from './i18n';

/**
 * The words of a drawn zone: in the list of the account (`list`, one decimal under 10 km²) and on the page of a zone kept with too
 * many corners to be drawn there (`page`, whole km²). Its surface when it is known, the words alone otherwise: never a 0 made up.
 */
export function drawnZoneWords(lang: Lang, km2: number | null | undefined, where: 'list' | 'page'): string {
	const tr = translator(lang);
	if (km2 == null || !Number.isFinite(km2))
		return tr(where === 'list' ? 'zones.describe.polygonBare' : 'zones.manyCornersBare');
	const digits = where === 'list' && km2 < 10 ? 1 : 0;
	const surface = new Intl.NumberFormat(lang, { maximumFractionDigits: digits }).format(km2);
	return tr(where === 'list' ? 'zones.describe.polygon' : 'zones.manyCorners', { km2: surface });
}
