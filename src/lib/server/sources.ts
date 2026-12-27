// The page « Nos sources »: who gives what, where and how often, by subject. The exact credits their licences ask
// for are below on the same page, from the API. `every` is only what the source or its documentation states.
import { creditInLang } from '#lib/credits.js';
import { type Lang, inLang } from '#lib/i18n.js';
import API_CREDITS from './apiCredits.json' with { type: 'json' };

type Text = [fr: string, en: string];
type Every = { min: number } | { h: number } | 'bulletin' | 'computed';
type Source = {
	name: string | Text;
	what: Text;
	where: Text;
	every?: Every;
	url: string;
	only?: 'lightning';
};
export type SubjectKey =
	'rain' | 'weather' | 'warnings' | 'sea' | 'mountain' | 'earth' | 'around' | 'travel' | 'places';
export type SourceSubject = {
	key: SubjectKey;
	title: string;
	sources: { name: string; what: string; where: string; every: string | null; url: string }[];
};

const FRANCE: Text = ['France', 'France'];
const EUROPE: Text = ['Europe', 'Europe'];
const WORLD: Text = ['Monde', 'World'];
const NORTH_AMERICA: Text = ['Amérique du Nord', 'North America'];
const MF = 'https://meteofrance.com/';

const SUBJECTS: { key: SubjectKey; title: Text; sources: Source[] }[] = [
	{
		key: 'rain',
		title: ['La pluie', 'The rain'],
		sources: [
			{
				name: 'Météo-France, radars',
				what: ['La pluie qui tombe', 'The rain falling now'],
				where: ['France, Antilles, Réunion, Nouvelle-Calédonie', 'France, Antilles, Réunion, New Caledonia'],
				every: { min: 5 },
				url: MF
			},
			{
				name: 'Météo-France, PIAF',
				what: ["La pluie de l'heure qui vient", 'The rain of the next hour'],
				where: FRANCE,
				every: { min: 5 },
				url: MF
			},
			{
				name: 'EUMETNET OPERA',
				what: ['Le radar de nos voisins', "Our neighbours' radars"],
				where: EUROPE,
				every: { min: 5 },
				url: 'https://www.eumetnet.eu/'
			},
			{
				name: ['Environnement Canada', 'Environment Canada'],
				what: ['Les radars du Canada et des États-Unis', 'The radars of Canada and the United States'],
				where: NORTH_AMERICA,
				every: { min: 6 },
				url: 'https://weather.gc.ca/'
			},
			{
				name: 'NASA GPM IMERG',
				what: ['La pluie vue par satellite, 4 à 6 h après', 'The rain seen by satellite, 4 to 6 h later'],
				where: WORLD,
				every: { min: 30 },
				url: 'https://gpm.nasa.gov/data/imerg'
			}
		]
	},
	{
		key: 'weather',
		title: ["Le temps qu'il fera", 'The weather to come'],
		sources: [
			{
				name: ['Météo-France, AROME et ARPEGE', 'Météo-France, AROME and ARPEGE'],
				what: ['Température, vent, ciel', 'Temperature, wind, sky'],
				where: FRANCE,
				url: MF
			},
			{
				name: 'EUMETSAT, Meteosat',
				what: ['Les nuages vus par satellite', 'The clouds seen by satellite'],
				where: FRANCE,
				every: { min: 15 },
				url: 'https://view.eumetsat.int/'
			},
			{
				name: 'Deutscher Wetterdienst, Meteosat',
				what: ['Les éclairs vus par satellite', 'The lightning seen by satellite'],
				where: ['France et autour', 'France and around'],
				every: { min: 5 },
				url: 'https://www.dwd.de/copyright',
				only: 'lightning'
			},
			{
				name: 'Météo-France, AROME-PI',
				what: ['Rafales et grêle, 6 heures', 'Gusts and hail, 6 hours'],
				where: FRANCE,
				every: { h: 1 },
				url: MF
			},
			{
				name: 'Open-Meteo',
				what: [
					'Le temps ailleurs, et la suite des jours en France',
					'The weather elsewhere, and the later days in France'
				],
				where: WORLD,
				url: 'https://open-meteo.com/'
			},
			{
				name: 'MET Norway',
				what: ['Le secours si une source tombe', 'The fallback when a source is down'],
				where: WORLD,
				url: 'https://api.met.no/'
			},
			{
				name: 'Météo-France, stations',
				what: ['Le vent et le brouillard mesurés', 'The wind and the fog measured'],
				where: FRANCE,
				url: 'https://meteofrance.com/'
			}
		]
	},
	{
		key: 'warnings',
		title: ['Vigilances officielles', 'Official warnings'],
		sources: [
			{
				name: 'Météo-France',
				what: ['Les vigilances', 'The warnings'],
				where: FRANCE,
				every: 'bulletin',
				url: 'https://vigilance.meteofrance.fr/'
			},
			{
				name: 'Vigicrues',
				what: ['Les crues', 'The floods'],
				where: FRANCE,
				every: 'bulletin',
				url: 'https://www.vigicrues.gouv.fr/'
			},
			{
				name: 'MeteoAlarm',
				what: ['Les vigilances des pays voisins', "Our neighbours' warnings"],
				where: EUROPE,
				every: 'bulletin',
				url: 'https://meteoalarm.org/'
			},
			{
				name: 'DWD',
				what: ["Les vigilances de l'Allemagne", 'The warnings of Germany'],
				where: ['Allemagne', 'Germany'],
				every: 'bulletin',
				url: 'https://www.dwd.de/'
			},
			{
				name: ['NOAA, Environnement Canada', 'NOAA, Environment Canada'],
				what: ['Les alertes', 'The alerts'],
				where: NORTH_AMERICA,
				every: 'bulletin',
				url: 'https://www.weather.gov/'
			},
			{
				name: 'MetService',
				what: ['Les vigilances', 'The warnings'],
				where: ['Nouvelle-Zélande', 'New Zealand'],
				every: 'bulletin',
				url: 'https://www.metservice.com/'
			},
			{
				name: ["Registre de l'OMM", 'WMO registry'],
				what: ["Les services officiels d'autres pays", 'The official services of other countries'],
				where: WORLD,
				every: 'bulletin',
				url: 'https://severeweather.wmo.int/'
			}
		]
	},
	{
		key: 'sea',
		title: ['La mer', 'The sea'],
		sources: [
			{
				name: 'MFWAM, Copernicus Marine',
				what: ['La houle', 'The swell'],
				where: WORLD,
				every: { h: 12 },
				url: 'https://marine.copernicus.eu/'
			},
			{
				name: 'FES2022b, Refmar',
				what: ['Les marées, calculées par Vigie', 'The tides, computed by Vigie'],
				where: WORLD,
				every: 'computed',
				url: 'https://www.aviso.altimetry.fr/'
			},
			{
				name: 'Candhis',
				what: ['Les vagues mesurées par bouées', 'The waves measured by buoys'],
				where: FRANCE,
				every: { h: 1 },
				url: 'https://candhis.cerema.fr/'
			},
			{
				name: 'Madininair',
				what: ['Les gaz des sargasses échouées', 'The gases of stranded sargassum'],
				where: ['Martinique', 'Martinique'],
				every: 'bulletin',
				url: 'https://www.madininair.fr/'
			}
		]
	},
	{
		key: 'mountain',
		title: ['La montagne', 'The mountains'],
		sources: [
			{
				name: 'Météo-France',
				what: ["Risque d'avalanche, neige", 'Avalanche risk, snow'],
				where: FRANCE,
				every: 'bulletin',
				url: MF
			},
			{
				name: 'SLF',
				what: ["Bulletin d'avalanche", 'Avalanche bulletin'],
				where: ['Suisse', 'Switzerland'],
				every: 'bulletin',
				url: 'https://www.slf.ch/'
			},
			{
				name: 'Avalanche.report',
				what: ["Bulletin d'avalanche", 'Avalanche bulletin'],
				where: ['Tyrol, Tyrol du Sud, Trentin', 'Tyrol, South Tyrol, Trentino'],
				every: 'bulletin',
				url: 'https://avalanche.report/'
			},
			{
				name: 'IGN',
				what: ['Le relief, les refuges, les photos aériennes', 'The relief, the refuges, the aerial photos'],
				where: FRANCE,
				url: 'https://www.ign.fr/'
			},
			{
				name: 'SRTM (NASA)',
				what: [
					'Le relief au-delà de la frontière, vu des pistes',
					'The relief beyond the border, seen from the pistes'
				],
				where: ['Autour des Alpes et des Pyrénées', 'Around the Alps and the Pyrenees'],
				url: 'https://www.earthdata.nasa.gov/data/instruments/srtm'
			}
		]
	},
	{
		key: 'earth',
		title: ['La terre et le ciel', 'The earth and the sky'],
		sources: [
			{
				name: 'USGS, EMSC',
				what: ['Les séismes', 'The earthquakes'],
				where: WORLD,
				url: 'https://earthquake.usgs.gov/'
			},
			{
				name: ['USGS, volcans', 'USGS, volcanoes'],
				what: ['Les volcans en alerte', 'The volcanoes on alert'],
				where: ['États-Unis', 'United States'],
				url: 'https://www.usgs.gov/programs/VHP'
			},
			{
				name: 'NOAA, JTWC',
				what: ['Les cyclones et les tsunamis', 'The cyclones and the tsunamis'],
				where: WORLD,
				url: 'https://www.nhc.noaa.gov/'
			},
			{
				name: 'GDACS',
				what: ['Les grandes catastrophes', 'The major disasters'],
				where: WORLD,
				url: 'https://www.gdacs.org/'
			},
			{
				name: 'NASA FIRMS',
				what: ['Les feux vus par satellite', 'The fires seen by satellite'],
				where: WORLD,
				every: { h: 1 },
				url: 'https://firms.modaps.eosdis.nasa.gov/'
			},
			{
				name: ["NOAA, météo de l'espace", 'NOAA, space weather'],
				what: ['Les aurores', 'The aurora'],
				where: WORLD,
				url: 'https://www.swpc.noaa.gov/'
			}
		]
	},
	{
		key: 'around',
		title: ['Autour de chez vous', 'Around your home'],
		sources: [
			{
				name: 'Copernicus CAMS',
				what: ["La qualité de l'air, et les pollens en Europe", 'The air quality, and the pollen in Europe'],
				where: WORLD,
				url: 'https://atmosphere.copernicus.eu/'
			},
			{
				name: 'VigiEau',
				what: ["Les restrictions d'eau", 'The water restrictions'],
				where: FRANCE,
				url: 'https://vigieau.gouv.fr/'
			},
			{
				name: ['Arrêtés CatNat, GASPAR', 'CatNat decrees, GASPAR'],
				what: ['Les catastrophes naturelles reconnues', 'The recognised natural disasters'],
				where: FRANCE,
				url: 'https://www.data.gouv.fr/datasets/arretes-de-catastrophe-naturelle-par-commune'
			}
		]
	},
	{
		key: 'travel',
		title: ['Voyager', 'Travelling'],
		sources: [
			{
				name: ['Cinq gouvernements', 'Five governments'],
				what: [
					'Royaume-Uni, États-Unis, Canada, Australie, Pays-Bas : conseils aux voyageurs',
					'United Kingdom, United States, Canada, Australia, the Netherlands: travel advice'
				],
				where: WORLD,
				url: 'https://www.gov.uk/foreign-travel-advice'
			},
			{
				name: 'ECDC, CDC',
				what: ['Les alertes de santé', 'The health notices'],
				where: WORLD,
				url: 'https://www.ecdc.europa.eu/'
			}
		]
	},
	{
		key: 'places',
		title: ['La carte et les lieux', 'The map and the places'],
		sources: [
			{
				name: 'OpenStreetMap',
				what: [
					'Le fond de carte, les spots, des plages, les pistes de ski',
					'The base map, the spots, some beaches, the ski runs'
				],
				where: WORLD,
				url: 'https://www.openstreetmap.org/copyright'
			},
			{
				name: ['IGN, moteurs d’OpenStreetMap', 'IGN, OpenStreetMap engines'],
				what: [
					'Les itinéraires (Géoplateforme, BRouter, Valhalla, openrouteservice)',
					'The routes (Géoplateforme, BRouter, Valhalla, openrouteservice)'
				],
				where: WORLD,
				url: 'https://geoservices.ign.fr/'
			},
			{
				name: 'OpenMapTiles, OpenFreeMap',
				what: ['Le dessin de la carte', 'The drawing of the map'],
				where: WORLD,
				url: 'https://openmaptiles.org/'
			},
			{
				name: 'GeoNames, Natural Earth',
				what: ['Les noms et les frontières', 'The names and the borders'],
				where: WORLD,
				url: 'https://www.geonames.org/'
			}
		]
	}
];

function everyText(every: Every | undefined, lang: Lang): string | null {
	if (!every) return null;
	if (every === 'bulletin') return inLang(lang, { fr: 'Au bulletin', en: 'Each bulletin' });
	if (every === 'computed') return inLang(lang, { fr: 'Calcul', en: 'Computed' });
	return 'min' in every ? `${every.min}\u00a0min` : `${every.h}\u00a0h`;
}

/** The sources by subject, in one language: a page carries only the words it shows. */
/** `lightning`: this server shows the lightning (`VIGIE_LIGHTNING`); its source is listed only then. */
export function sourceSubjects(lang: Lang, lightning = false): SourceSubject[] {
	const say = (x: string | Text) =>
		(typeof x === 'string' ? x : inLang(lang, { fr: x[0], en: x[1] })).replace(/ ([:;?!])/g, '\u00a0$1');
	return SUBJECTS.map((s) => ({
		key: s.key,
		title: say(s.title),
		sources: s.sources
			.filter((x) => x.only !== 'lightning' || lightning)
			.map((x) => ({
				name: say(x.name),
				what: say(x.what),
				where: say(x.where),
				every: everyText(x.every, lang),
				url: x.url
			}))
	}));
}

/** The credits the API's sources write in their own answers, and the sentences they ask for: outside its table of credits. */
const WRITTEN_BY_THE_SOURCE = [
	'IGN Géoplateforme (BAN, BD TOPO®), Licence Ouverte 2.0',
	'OpenStreetMap (ODbL) · BRouter, Valhalla, openrouteservice',
	'© GeoBasis-DE / BKG (Daten modifiziert)',
	'Copyright Meteorological Service of New Zealand Limited. Licensed under Creative Commons BY 4.0',
	'Time delays between this website and the www.meteoalarm.org website are possible. For the most up-to-date awareness information as published by the participating National Meteorological and Hydrological Services, please refer to www.meteoalarm.org.',
	'The information presented through LANCE, GIBS, Worldview, and FIRMS are provided “as is” and users bear all responsibility and liability for their use of data. Due to the spatial resolution and other characteristics of these data, their use for tactical decision-making or informing about conditions at a local scale are not advised.'
];

/**
 * Every credit the sources ask for, in their exact words (French where the words are Vigie's own): the API's whole table
 * (scripts/record-api-credits.mjs), what the sources write themselves, then what the API says now that the table lacks.
 */
export function exactCredits(lang: Lang, live: string[] = [], year = new Date().getFullYear()): string[] {
	const table = API_CREDITS.filter((c) => c.key !== 'wmo:*').map((c) => c.text);
	const lines = [...table, ...WRITTEN_BY_THE_SOURCE, ...live];
	return [...new Set(lines.map((line) => creditInLang(lang, line).replaceAll('[Year]', String(year))))];
}
