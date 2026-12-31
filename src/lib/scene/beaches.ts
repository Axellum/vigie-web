// The beaches Vigie draws, by the bathing sites whose page shows them, and what each is called. Their views are in `place/views/`.
import { inLang, type Lang } from '../i18n';

export interface BeachOf {
	/** The bathing sites whose page shows it (ids of the API's catalogue). */
	places: readonly string[];
	/**
	 * The beaches beside it, by their ids in the API's lists of the beaches and of the bathing sites, for a place that is at one of them:
	 * on the `same` sand, which this drawing shows too, or on an `other` shore, which it does not though it is near. Their own pages do
	 * not change.
	 */
	beside?: { same?: readonly string[]; other?: readonly string[] };
	/** Its view in `place/views/`. */
	file: string;
	subject: { fr: string; en: string };
}

export const BEACHES: readonly BeachOf[] = [
	{
		places: ['bathing-plage-centrale-sud-27f1'],
		// One beach along the ocean, with the sea on the same side.
		beside: { same: ['bathing-la-graviere-0480', 'beach-plage-de-la-graviere-af27'] },
		file: 'hossegor',
		subject: { fr: 'La plage d’Hossegor', en: 'The beach of Hossegor' }
	},
	{
		places: ['bathing-grande-plage-nord-palais-cf73', 'bathing-grande-plage-sud-casino-db56'],
		beside: {
			other: [
				'bathing-miramar-548d',
				'beach-plage-miramar-fb2f',
				'bathing-port-vieux-1bcb',
				'beach-plage-du-port-vieux-85a6',
				'beach-portu-zaharra-e2b3'
			]
		},
		file: 'biarritz',
		subject: { fr: 'La Grande Plage de Biarritz', en: 'The Grande Plage of Biarritz' }
	},
	{
		places: ['bathing-pyla-la-corniche-b005'],
		file: 'pilat',
		subject: { fr: 'La dune du Pilat', en: 'The Dune of Pilat' }
	},
	{
		places: ['bathing-etretat-plage-9297'],
		file: 'etretat',
		subject: { fr: 'Les falaises d’Étretat', en: 'The cliffs of Étretat' }
	},
	{
		places: ['bathing-saint-guirec-e5f0'],
		beside: { other: ['beach-plage-de-la-bastille-3c4a'] },
		file: 'stguirec',
		subject: { fr: 'L’anse de Saint-Guirec', en: 'The cove of Saint-Guirec' }
	},
	{
		places: ['bathing-grande-plage-horloge-8d1e', 'bathing-grande-plage-palais-de-justice-e70e'],
		file: 'sables',
		subject: { fr: 'La Grande Plage des Sables-d’Olonne', en: 'The Grande Plage of Les Sables-d’Olonne' }
	},
	{
		places: ['bathing-en-vau-1c80'],
		file: 'envau',
		subject: { fr: 'La calanque d’En-Vau', en: 'The Calanque d’En-Vau' }
	},
	{
		places: ['bathing-palombaggia-902c'],
		file: 'palombaggia',
		subject: { fr: 'La plage de Palombaggia', en: 'Palombaggia beach' }
	},
	{
		places: ['bathing-le-sillon-7527', 'bathing-la-hoguette-a99e', 'bathing-l-eventail-6dc2'],
		file: 'saintmalo',
		subject: { fr: 'Les remparts de Saint-Malo', en: 'The ramparts of Saint-Malo' }
	},
	{
		places: ['bathing-plage-des-six-fusilles-e74f'],
		file: 'deauville',
		subject: { fr: 'La plage de Deauville', en: 'The beach of Deauville' }
	},
	{
		places: ['bathing-wissant-centre-plage-310c'],
		file: 'wissant',
		subject: { fr: 'Le cap Blanc-Nez, vu de Wissant', en: 'Cap Blanc-Nez, seen from Wissant' }
	},
	{
		places: ['bathing-plage-de-la-conche-des-baleines-80d6'],
		file: 'conche',
		subject: {
			fr: 'La Conche des Baleines, sur l’île de Ré',
			en: 'The Conche des Baleines, on the Île de Ré'
		}
	},
	{
		places: ['bathing-grande-plage-sud-rue-garat-d3ab', 'bathing-grande-plage-nord-cale-aux-chevaux-1e5d'],
		file: 'luz',
		subject: { fr: 'La baie de Saint-Jean-de-Luz', en: 'The bay of Saint-Jean-de-Luz' }
	},
	{
		places: [
			'bathing-plage-des-pecheurs-1ba2',
			'bathing-plage-saint-vincent-4984',
			'bathing-plage-du-faubourg-bc55'
		],
		file: 'collioure',
		subject: { fr: 'Le clocher de Collioure', en: 'The bell tower of Collioure' }
	},
	{
		places: ['bathing-grande-mer-4876', 'bathing-bestouan-58ad'],
		file: 'cassis',
		subject: { fr: 'Le cap Canaille, à Cassis', en: 'Cap Canaille, at Cassis' }
	},
	{
		places: [
			'bathing-sporting-b16a',
			'bathing-blue-beach-9c37',
			'bathing-lido-80f1',
			'bathing-neptune-16a3',
			'bathing-ruhl-bc5e',
			'bathing-galion-11f6',
			'bathing-forum-c3e0',
			'bathing-centenaire-742d',
			'bathing-paillon-epi-a686',
			'bathing-voilier-9389',
			'bathing-beau-rivage-6d29',
			'bathing-florida-6f6f',
			'bathing-opera-532c',
			'bathing-poincare-347f'
		],
		file: 'nice',
		subject: { fr: 'La baie des Anges, à Nice', en: 'The Baie des Anges, in Nice' }
	},
	{
		places: [
			'bathing-face-av-du-gal-de-gaulle-c741',
			'bathing-plage-benoit-fb09',
			'bathing-face-av-de-la-grande-dune-edca'
		],
		file: 'baule',
		subject: { fr: 'La baie de La Baule', en: 'The bay of La Baule' }
	},
	{
		places: ['bathing-jetee-thiers-12d2'],
		file: 'arcachon',
		subject: { fr: 'La jetée Thiers, à Arcachon', en: 'The Thiers pier, in Arcachon' }
	},
	{
		places: [
			'bathing-carlton-d385',
			'bathing-mandorian-a364',
			'bathing-gabres-21ca',
			'bathing-nouveau-palais-7bb5'
		],
		file: 'cannes',
		subject: { fr: 'La Croisette, à Cannes', en: 'La Croisette, in Cannes' }
	},
	{
		places: [
			'bathing-plage-pampelonne-tamaris-0449',
			'bathing-plage-pampelonne-patch-ee83',
			'bathing-plage-pampelonne-le-pinet-05bc',
			'bathing-plage-pampelonne-gros-vallat-adc3'
		],
		file: 'pampelonne',
		subject: { fr: 'La plage de Pampelonne', en: 'Pampelonne beach' }
	},
	{
		places: [
			'bathing-plage-centre-les-pins-d07d',
			'bathing-plage-sud-argeles-a93e',
			'bathing-plage-de-la-marenda-tamariguier-a068'
		],
		file: 'argeles',
		subject: { fr: 'Les Albères, vues d’Argelès', en: 'The Albères, seen from Argelès' }
	},
	{
		places: ['bathing-l-ecluse-c0b4'],
		beside: { other: ['beach-anse-du-bec-de-la-vallee-b577', 'beach-plage-de-port-salut-1a90'] },
		file: 'dinard',
		subject: { fr: 'La plage de l’Écluse, à Dinard', en: 'The Plage de l’Écluse, in Dinard' }
	},
	{
		places: ['bathing-le-touquet-centre-plage-773f'],
		file: 'touquet',
		subject: { fr: 'La plage du Touquet', en: 'The beach of Le Touquet' }
	},
	{
		places: [
			'bathing-gde-anse-salines-face-local-tourisme-01b6',
			'bathing-salines-milieu-table-du-diable-4d15'
		],
		beside: { other: ['beach-plage-de-la-grande-terre-des-salines-095c'] },
		file: 'salines',
		subject: { fr: 'La Grande Anse des Salines', en: 'The Grande Anse des Salines' }
	},
	{
		places: ['bathing-plage-de-boucan-canot-297f'],
		beside: { other: ['beach-ti-boucan-3c2c'] },
		file: 'boucan',
		subject: { fr: 'Boucan Canot', en: 'Boucan Canot' }
	},
	{
		places: [
			'bathing-le-blockos-b5b6',
			'bathing-padule-bd52',
			'bathing-sun-beach-2a53',
			'bathing-club-olympique-cd5f'
		],
		file: 'calvi',
		subject: { fr: 'La citadelle de Calvi', en: 'The citadel of Calvi' }
	},
	{
		places: ['bathing-caroual-centre-edab', 'bathing-caroual-nord-740c'],
		// The beach of the town, behind the point.
		beside: { other: ['bathing-du-centre-2139', 'beach-plage-du-bourg-f89a'] },
		file: 'erquy',
		subject: { fr: 'La plage de Caroual, à Erquy', en: 'The Plage de Caroual, in Erquy' }
	}
];

/** The drawing of a bathing site, if it has one. */
export const beachOf = (placeId: string): BeachOf | undefined =>
	BEACHES.find((b) => b.places.includes(placeId));
export const beachSubject = (lang: Lang, beach: BeachOf) => inLang(lang, beach.subject);
