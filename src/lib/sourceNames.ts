// The names of the sources as a reader knows them: « Météo-France », never the API's own id (`meteofrance`). Apart from
// `credits.ts`, whose table of credits is heavy, so that a drawing can name its source without it.
import { type Lang, type BaseLang, inLang } from './i18n';

const SOURCE_NAMES: Record<string, Record<BaseLang, string>> = {
	meteoalarm: { fr: 'MeteoAlarm', en: 'MeteoAlarm' },
	vigicrues: { fr: 'Vigicrues', en: 'Vigicrues' },
	dwd: { fr: 'Deutscher Wetterdienst (DWD)', en: 'Deutscher Wetterdienst (DWD)' },
	meteofrance: { fr: 'Météo-France', en: 'Météo-France' },
	eccc: { fr: 'Environnement et Changement climatique Canada', en: 'Environment and Climate Change Canada' },
	metservice: { fr: 'MetService', en: 'MetService' },
	knmi: { fr: 'KNMI (Pays-Bas)', en: 'KNMI (Netherlands)' },
	smhi: { fr: 'SMHI (Suède)', en: 'SMHI (Sweden)' },
	geosphere: { fr: 'GeoSphere Austria', en: 'GeoSphere Austria' },
	noaa_nws: { fr: 'NOAA National Weather Service', en: 'NOAA National Weather Service' },
	tsunami: {
		fr: 'Centres d’alerte aux tsunamis des États-Unis (tsunami.gov)',
		en: 'U.S. Tsunami Warning Centers (tsunami.gov)'
	},
	swic: {
		fr: 'Service météorologique national (registre de l’OMM)',
		en: 'National meteorological service (WMO registry)'
	}
};

/** The name of a source of warnings (`coverage[].source`) or of a forecast (`provider`); an unknown one keeps the API's words. */
export function sourceName(lang: Lang, source: string): string {
	const names = SOURCE_NAMES[source];
	return names ? inLang(lang, names) : source;
}
