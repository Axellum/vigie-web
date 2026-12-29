// The beaches Vigie draws, by the bathing sites whose page shows them, and what each is called. How each is drawn is in
// `beachStyles.ts`, its land in `coasts/`.
import { inLang, type Lang } from '../i18n';

export interface BeachOf {
	/** The bathing sites whose page shows it (ids of the API's catalogue). */
	places: readonly string[];
	/** Drawn by hand: no relief in it, so none is credited. */
	composed?: boolean;
	/**
	 * The beaches beside it, by their ids in the API's lists of the beaches and of the bathing sites, for a place that is at one of them:
	 * on the `same` sand, which this drawing shows too, or on an `other` shore, which it does not though it is near. Their own pages do
	 * not change.
	 */
	beside?: { same?: readonly string[]; other?: readonly string[] };
	/** Its file in `coasts/`, and its style. */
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
		composed: true,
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
	}
];

/** The drawing of a bathing site, if it has one. */
export const beachOf = (placeId: string): BeachOf | undefined =>
	BEACHES.find((b) => b.places.includes(placeId));
export const beachSubject = (lang: Lang, beach: BeachOf) => inLang(lang, beach.subject);
