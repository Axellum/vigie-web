// How each real place is painted: its houses, its trees, the colours of its rock, its grass and its water.
import type { Place } from './picture';
const MED = { grassLit: '#b9bd76', grassShade: '#5d8464', woodLit: '#7fa861', woodShade: '#26503f' },
	PINES = { dark: '#24513f', mid: '#457a4a', lit: '#8fb25e' },
	FIRS = { dark: '#1d4a48', mid: '#2f6a58', lit: '#6fa270' };
const PALMS = { dark: '#1c5a42', mid: '#3a8650', lit: '#8cc060' };
const OCEAN = { seaShallow: '#b4dccb', sea: '#5aa9b2', seaDeep: '#2f7396' },
	CHANNEL = {
		seaShallow: '#b9d6c4',
		sea: '#69a7a6',
		seaDeep: '#3c7686',
		sandLit: '#efdfbd',
		sandShade: '#bfa684'
	},
	LAGOON = {
		seaShallow: '#a9ecd8',
		sea: '#35bcc4',
		seaDeep: '#1477a6',
		sandLit: '#fdf0d2',
		sandShade: '#d8c098'
	};
const town = (walls: string[], roofs: string[], shade = '#61708f') => ({ walls, roofs, shade });
const SOUTH = town(
	['#f0d9b5', '#e8c08e', '#f3e6cf', '#dfa67c', '#f6eede', '#e9cfa4', '#d9b48f'],
	['#c8714a', '#b8623f', '#d58358', '#a95a41'],
	'#5b6a8c'
);
const WHITE = town(
	['#f7f1e6', '#fbf8f1', '#efe3cf', '#f4ead8', '#e6d3b6', '#fdfbf6'],
	['#cfc4b8', '#c97a55', '#b96a48', '#d9d2c8', '#d58e66']
);
const SLATE = town(
	['#e6ddcc', '#f2ece0', '#cfc3b0', '#f6f1e6', '#d8cbb6', '#bfb3a3'],
	['#5e6a7a', '#6b7685', '#525d6d', '#77808c'],
	'#55637f'
);
const WOOD = town(
	['#a5714a', '#8d6040', '#bd9468', '#75533a', '#d9c6a6', '#9a6b48'],
	['#77695f', '#6a5f5c', '#857367'],
	'#36465f'
);
const STONE = town(
	['#e0d3bd', '#cbbba2', '#eee4d2', '#b9a78e', '#d9c4a2', '#a98c6c'],
	['#5a6472', '#66707c', '#6e6a6a', '#515a68'],
	'#46546c'
);
const p = (
	seed: number,
	t: Place['town'],
	tones: Place['tones'] = {},
	trees = PINES,
	leaf: 5 | 6 = 5
): Place => ({ seed, town: t, tones, trees, leaf });
export const PLACES: Record<string, Place> = {
	calvi: p(12, SOUTH, { rockLit: '#ecd3ac', rockShade: '#8b8494', ...MED }),
	arcachon: p(
		5,
		town(
			['#f4ead8', '#f7f2e8', '#e9d3b4', '#efe0c6', '#fbf8f1', '#d9b99a'],
			['#c4714d', '#b3644a', '#cf8259', '#8d8a90', '#a86047']
		),
		{ ...MED, ...OCEAN }
	),
	baule: p(
		9,
		town(
			['#fbf8f1', '#f7f1e6', '#efe6d6', '#f3ead9', '#e8dcc6'],
			['#6b7685', '#7d8590', '#b9714f', '#cfc8be', '#5e6a7a']
		),
		{ ...MED, ...OCEAN }
	),
	cannes: p(14, WHITE, { ...MED, rockLit: '#e2a47e', rockShade: '#8d6f78' }),
	pampelonne: p(17, SOUTH, { ...MED, seaShallow: '#a6e6d8', sea: '#38b2c4' }),
	argeles: p(
		19,
		town(
			['#f6e6cb', '#f3d3ac', '#fbf5ea', '#eec29a', '#e9b184', '#f7efe0'],
			['#cf7a4e', '#bd6a44', '#d98d61']
		),
		MED
	),
	dinard: p(23, SLATE, {
		...MED,
		grassLit: '#aec178',
		grassShade: '#4f7f63',
		seaShallow: '#b2ddc8',
		sea: '#4aa3a5',
		seaDeep: '#2a6c84',
		rockLit: '#d9c7ae',
		rockShade: '#767b8a'
	}),
	erquy: p(94, SLATE, {
		...MED,
		grassLit: '#b3bf78',
		grassShade: '#557f62',
		seaShallow: '#acdccb',
		sea: '#48a4a9',
		seaDeep: '#286b87',
		rockLit: '#eab592',
		rockShade: '#96696f',
		sandLit: '#f5e0bf',
		sandShade: '#c6a488'
	}),
	touquet: p(
		27,
		town(
			['#f7f1e6', '#e9dcc6', '#c98d72', '#fbf8f1', '#b9785e', '#efe4d0'],
			['#a8573f', '#93503f', '#6b7685', '#b9684a']
		),
		{ ...MED, ...CHANNEL }
	),
	salines: p(
		31,
		WHITE,
		{ ...LAGOON, grassLit: '#c4cf77', grassShade: '#4c8a5c', woodLit: '#6fb05c', woodShade: '#1c5a42' },
		PALMS,
		6
	),
	boucan: p(
		35,
		town(
			['#fdfbf6', '#f7f1e6', '#f4e3c0', '#e9f0ea', '#f2d9b8'],
			['#b5543f', '#d9d2c8', '#c46a4b', '#8f9aa3']
		),
		{
			...LAGOON,
			grassLit: '#cdc67c',
			grassShade: '#66855c',
			rockLit: '#c9a88a',
			rockShade: '#6d6470',
			woodLit: '#7bb05c',
			woodShade: '#20563f'
		},
		PALMS,
		6
	),
	'val-thorens': p(
		21,
		town(
			['#a2683f', '#8b573a', '#b98458', '#cdb294', '#76492f', '#dccbb0'],
			['#6b5a55', '#7a675c', '#5c5458'],
			'#33435c'
		)
	),
	'les-arcs': p(33, WOOD, {}, FIRS),
	'la-plagne': p(41, WOOD, {}, FIRS),
	courchevel: p(
		43,
		town(
			['#b98a5e', '#a06e48', '#d9c6a6', '#8d6040', '#c9a47a', '#e6dac6'],
			['#6e625c', '#7b6d62', '#5f585a'],
			'#3a4a62'
		),
		{},
		FIRS
	),
	'les-deux-alpes': p(
		45,
		town(
			['#efe6d6', '#d9c6a6', '#a5714a', '#f4ecde', '#bd9468', '#e0d0b6'],
			['#7a6a60', '#8a5f4c', '#6a6468'],
			'#3f4d68'
		),
		{},
		FIRS
	),
	'serre-chevalier': p(
		47,
		town(
			['#eadfca', '#d9c4a2', '#c9ad86', '#f2eadb', '#a98260'],
			['#7d6f66', '#8f6a55', '#6c6a70'],
			'#46546c'
		),
		{},
		{ dark: '#28504a', mid: '#4a7a55', lit: '#93b56c' }
	),
	'font-romeu': p(49, STONE, {}, FIRS),
	'saint-lary': p(
		51,
		STONE,
		{ grassLit: '#b7cc78', grassShade: '#47806a' },
		{ dark: '#24524a', mid: '#3f7852', lit: '#88b566' }
	),
	metabief: p(
		53,
		town(
			['#f4ecde', '#e6d8bf', '#fbf6ec', '#d6c3a4', '#efe2ca'],
			['#a5604a', '#8f5546', '#b87258', '#7b6a66'],
			'#4c5a72'
		),
		{ grassLit: '#b9cf74', grassShade: '#4a8562' },
		FIRS
	),
	'super-besse': p(
		55,
		town(
			['#efe3cb', '#e2cfae', '#f6efe0', '#c9ab84', '#b08a66'],
			['#5f5b62', '#6d666a', '#7d6a60'],
			'#46546c'
		),
		{ grassLit: '#b5cc72', grassShade: '#47815f' },
		FIRS
	),
	hossegor: p(
		61,
		town(
			['#fbf8f1', '#f7f1e6', '#e9d3b4', '#f3ead9', '#fdfbf6'],
			['#c4714d', '#b3644a', '#cf8259', '#b9714f']
		),
		{ ...MED, ...OCEAN }
	),
	biarritz: p(
		62,
		town(
			['#fbf8f1', '#f4ead8', '#e6d3b6', '#f7f1e6', '#d9b99a', '#fdfbf6'],
			['#b3644a', '#c4714d', '#7d8590', '#a86047', '#cfc8be']
		),
		{ ...MED, ...OCEAN, rockLit: '#e6cda6', rockShade: '#857b85' }
	),
	pilat: p(63, WOOD, {
		...MED,
		...OCEAN,
		sandLit: '#f7e0ae',
		sandShade: '#c9a272',
		rockLit: '#f7e0ae',
		rockShade: '#c9a272'
	}),
	etretat: p(64, SLATE, {
		...CHANNEL,
		grassLit: '#b3c672',
		grassShade: '#538562',
		rockLit: '#fbf4e2',
		rockShade: '#a3a3ad',
		sandLit: '#d9d2c2',
		sandShade: '#a09c9a',
		woodLit: '#7fa861',
		woodShade: '#26503f'
	}),
	stguirec: p(65, SLATE, {
		...MED,
		seaShallow: '#a9ddcc',
		sea: '#43a3ad',
		seaDeep: '#246a8a',
		rockLit: '#f0b795',
		rockShade: '#9a6f78',
		sandLit: '#f5dcbc',
		sandShade: '#c99f86'
	}),
	sables: p(
		66,
		town(
			['#fbf8f1', '#fdfbf6', '#f4ead8', '#efe0c6', '#e6d9c4'],
			['#c97a55', '#d58e66', '#b96a48', '#cfc8be']
		),
		{ ...MED, ...OCEAN }
	),
	envau: p(67, SOUTH, {
		...MED,
		seaShallow: '#8fe3d2',
		sea: '#27b0bd',
		seaDeep: '#14779c',
		rockLit: '#fbf0da',
		rockShade: '#9b97a8'
	}),
	palombaggia: p(68, SOUTH, {
		...MED,
		seaShallow: '#a3e8da',
		sea: '#2fb4c2',
		seaDeep: '#15749e',
		rockLit: '#e9ab84',
		rockShade: '#946f74',
		sandLit: '#fbf0d8',
		sandShade: '#d6bd9a'
	}),
	saintmalo: p(
		69,
		town(
			['#d9ccb6', '#c9bba4', '#e6ddcc', '#bfb09a', '#efe6d6'],
			['#5e6a7a', '#6b7685', '#525d6d', '#77808c'],
			'#55637f'
		),
		{ ...MED, ...CHANNEL, sea: '#57a3a5', seaDeep: '#2d6c84' }
	),
	deauville: p(
		70,
		town(
			['#f4ead8', '#e9dcc6', '#d9b99a', '#fbf8f1', '#c9a58a'],
			['#a8573f', '#8f5546', '#6b7685', '#b9684a', '#7d6a66']
		),
		{ ...MED, ...CHANNEL }
	),
	wissant: p(
		71,
		town(
			['#fbf8f1', '#f4ead8', '#e6d3b6', '#c98d72', '#f7f1e6'],
			['#c4714d', '#b3644a', '#6b7685', '#a86047']
		),
		{ ...CHANNEL, grassLit: '#bccb7a', grassShade: '#5a8a66', woodLit: '#7fa861', woodShade: '#26503f' }
	),
	conche: p(72, town(['#fdfbf6', '#fbf8f1', '#f7f1e6'], ['#d58358', '#c8714a', '#dc9468']), {
		...MED,
		...OCEAN
	}),
	luz: p(
		73,
		town(
			['#fdfbf6', '#fbf8f1', '#f4ead8', '#f7f1e6', '#efe0c6'],
			['#b3563f', '#c4694a', '#a64f3b', '#cf7a56']
		),
		{ ...MED, ...OCEAN, grassLit: '#aecb72', grassShade: '#47855f' }
	),
	collioure: p(
		74,
		{
			...town(
				['#f3d3ac', '#eec29a', '#f6e6cb', '#e9a88a', '#f0d08e', '#fbf5ea', '#e2b1a0'],
				['#c8714a', '#b8623f', '#d58358']
			),
			stone: '#cba987'
		},
		{ ...MED, rockLit: '#d9b48c', rockShade: '#7d6f7c' }
	),
	cassis: p(75, SOUTH, {
		...MED,
		seaShallow: '#9fe2d4',
		sea: '#33aebb',
		seaDeep: '#1a7299',
		rockLit: '#eec098',
		rockShade: '#8f7683'
	}),
	nice: p(
		76,
		town(
			['#f3d3ac', '#f0dfc0', '#fbf5ea', '#eec29a', '#e9b184', '#f7efe0'],
			['#c8714a', '#d58358', '#b8623f', '#cfc4b8']
		),
		{
			...MED,
			seaShallow: '#9be3da',
			sea: '#2ea9c0',
			seaDeep: '#15699c',
			sandLit: '#e9e0cf',
			sandShade: '#b0a89f'
		}
	),
	chamonix: p(81, WOOD, {}, FIRS),
	'la-grave': p(82, STONE, {}, FIRS),
	'la-clusaz': p(83, WOOD, { grassLit: '#b9d074', grassShade: '#478660' }, FIRS),
	gavarnie: p(
		84,
		STONE,
		{ grassLit: '#b7cc78', grassShade: '#47806a', rockLit: '#ecd8b8', rockShade: '#8b8494' },
		FIRS
	),
	'gresse-en-vercors': p(
		85,
		town(['#e6d8bf', '#d9c4a2', '#f2eadb', '#c9ad86'], ['#8f6a55', '#7d6f66', '#a5735a'], '#46546c'),
		{ rockLit: '#f1e2c6', rockShade: '#8f8a9a' },
		FIRS
	),
	'mont-dore': p(86, STONE, { grassLit: '#b5cc72', grassShade: '#47815f' }, FIRS),
	'la-mongie': p(
		87,
		town(['#efe6d6', '#d9c6a6', '#f4ecde', '#c9ab84'], ['#5f6672', '#6d7380', '#7a6a60'], '#46546c'),
		{ grassLit: '#b7cc78', grassShade: '#47806a' },
		FIRS
	),
	avoriaz: p(
		88,
		town(
			['#a2683f', '#8b573a', '#96603f', '#76492f', '#b98458'],
			['#7a5a48', '#6b5047', '#87654f'],
			'#33435c'
		),
		{},
		FIRS
	),
	tignes: p(
		89,
		town(
			['#efe6d6', '#c9a47a', '#a06e48', '#e0d0b6', '#8d6040'],
			['#6e625c', '#7b6d62', '#5f585a'],
			'#3a4a62'
		),
		{},
		FIRS
	),
	'alpe-d-huez': p(
		90,
		town(
			['#d9c6a6', '#a5714a', '#efe6d6', '#bd9468', '#8d6040'],
			['#77695f', '#8a5f4c', '#6a6468'],
			'#3f4d68'
		),
		{},
		FIRS
	),
	'le-lioran': p(91, STONE, { grassLit: '#b0ca6c', grassShade: '#44805a' }, FIRS),
	'la-bresse': p(
		92,
		town(
			['#f4ecde', '#e6d8bf', '#a5714a', '#fbf6ec', '#c9ad86'],
			['#8f5546', '#a5604a', '#6e6a6a'],
			'#4c5a72'
		),
		{ grassLit: '#b3ca70', grassShade: '#44805e' },
		FIRS
	),
	megeve: p(
		93,
		town(
			['#a5714a', '#8d6040', '#f1e8d8', '#e3d2b4', '#bd9468', '#75533a'],
			['#6b6260', '#7a6b62', '#5d5a60'],
			'#3a4a62'
		),
		{ grassLit: '#b9d074', grassShade: '#478660' },
		FIRS
	),
	// The landscapes of a region, for the places nobody drew.
	azur: p(101, SOUTH, {
		...MED,
		seaShallow: '#a6e6d8',
		sea: '#38b2c4',
		rockLit: '#e2b48e',
		rockShade: '#86707a'
	}),
	basque: p(
		102,
		town(['#fdfbf6', '#fbf8f1', '#f4ead8', '#f7f1e6'], ['#b3563f', '#c4694a', '#a64f3b', '#cf7a56']),
		{ ...MED, ...OCEAN, grassLit: '#aecb72', grassShade: '#47855f', rockLit: '#ead7b2', rockShade: '#a59a92' }
	),
	bretagne: p(103, SLATE, {
		...MED,
		seaShallow: '#a9ddcc',
		sea: '#46a3a9',
		seaDeep: '#276b86',
		grassLit: '#b2c676',
		grassShade: '#517f60',
		rockLit: '#cfc4b2',
		rockShade: '#747a88'
	}),
	charente: p(104, town(['#fdfbf6', '#fbf8f1', '#f4ead8', '#efe0c6'], ['#d58358', '#c8714a', '#dc9468']), {
		...MED,
		...OCEAN
	}),
	corse: p(105, SOUTH, { ...MED, ...LAGOON, sandLit: '#fbf3e0', rockLit: '#d8c2a0', rockShade: '#7e7a86' }),
	fleurie: p(
		106,
		town(
			['#f4ead8', '#e9dcc6', '#d9b99a', '#fbf8f1', '#c9a58a'],
			['#a8573f', '#8f5546', '#6b7685', '#b9684a']
		),
		{ ...MED, ...CHANNEL, rockLit: '#d2c7b0', rockShade: '#7f7d84' }
	),
	granit: p(107, SLATE, {
		...MED,
		seaShallow: '#a9ddcc',
		sea: '#43a3ad',
		seaDeep: '#246a8a',
		rockLit: '#f0b795',
		rockShade: '#9a6f78',
		sandLit: '#f5dcbc',
		sandShade: '#c99f86'
	}),
	landes: p(108, WOOD, { ...MED, ...OCEAN, sandLit: '#f8e2b2', sandShade: '#cba676' }),
	languedoc: p(109, town(['#f6e6cb', '#fbf5ea', '#f3d3ac', '#f7efe0'], ['#cf7a4e', '#d98d61', '#cfc4b8']), {
		...MED,
		sea: '#3fa6ba'
	}),
	opale: p(110, town(['#fbf8f1', '#f4ead8', '#c98d72', '#f7f1e6'], ['#c4714d', '#b3644a', '#6b7685']), {
		...CHANNEL,
		grassLit: '#bccb7a',
		grassShade: '#5a8a66',
		woodLit: '#7fa861',
		woodShade: '#26503f'
	}),
	reunion: p(
		111,
		town(
			['#fdfbf6', '#f7f1e6', '#f4e3c0', '#e9f0ea', '#f2d9b8'],
			['#b5543f', '#d9d2c8', '#c46a4b', '#8f9aa3']
		),
		{
			...LAGOON,
			grassLit: '#cdc67c',
			grassShade: '#66855c',
			rockLit: '#a99684',
			rockShade: '#5f5a66',
			woodLit: '#7bb05c',
			woodShade: '#20563f'
		},
		PALMS,
		6
	),
	tropical: p(
		112,
		WHITE,
		{
			...LAGOON,
			grassLit: '#c4cf77',
			grassShade: '#4c8a5c',
			woodLit: '#6fb05c',
			woodShade: '#1c5a42',
			rockLit: '#a99684',
			rockShade: '#5f5a66'
		},
		PALMS,
		6
	),
	sand: p(113, SLATE, { ...MED, ...OCEAN, sandLit: '#f6e4bd', sandShade: '#c9a981' }),
	cliff: p(114, SLATE, {
		...CHANNEL,
		grassLit: '#b3c672',
		grassShade: '#538562',
		rockLit: '#fbf4e2',
		rockShade: '#a3a3ad',
		sandLit: '#d9d2c2',
		sandShade: '#a09c9a',
		woodLit: '#7fa861',
		woodShade: '#26503f'
	}),
	cove: p(115, SOUTH, {
		...MED,
		seaShallow: '#8fe3d2',
		sea: '#27b0bd',
		seaDeep: '#14779c',
		rockLit: '#f6e6c8',
		rockShade: '#95909f'
	}),
	town: p(116, WHITE, { ...MED, ...OCEAN }),
	auvergne: p(121, STONE, { grassLit: '#b5cc72', grassShade: '#47815f' }, FIRS),
	jura: p(
		122,
		town(
			['#f4ecde', '#e6d8bf', '#fbf6ec', '#d6c3a4'],
			['#a5604a', '#8f5546', '#b87258', '#7b6a66'],
			'#4c5a72'
		),
		{ grassLit: '#b9cf74', grassShade: '#4a8562' },
		FIRS
	),
	pyrenees: p(
		123,
		STONE,
		{ grassLit: '#b7cc78', grassShade: '#47806a' },
		{ dark: '#24524a', mid: '#3f7852', lit: '#88b566' }
	),
	south: p(
		124,
		town(['#eadfca', '#d9c4a2', '#c9ad86', '#a98260'], ['#7d6f66', '#8f6a55', '#6c6a70'], '#46546c'),
		{},
		{ dark: '#28504a', mid: '#4a7a55', lit: '#93b56c' }
	),
	high: p(127, WOOD, {}, FIRS),
	forest: p(128, WOOD, { grassLit: '#b7cf74', grassShade: '#468560' }, FIRS),
	gentle: p(
		129,
		town(
			['#f2eadb', '#e6d8bf', '#c9ad86', '#fbf6ec', '#d9c4a2'],
			['#8f6a55', '#7d6f66', '#a5735a'],
			'#46546c'
		),
		{ grassLit: '#b9cf74', grassShade: '#4a8562' },
		FIRS
	),
	needles: p(
		126,
		town(
			['#e9d6b6', '#dcc19a', '#f0e2c8', '#c9ab86', '#e3cba6'],
			['#b8694a', '#a85c42', '#8d6a5c'],
			'#5b5f7c'
		),
		{ ...MED, rockLit: '#f0c8a4', rockShade: '#7c6f86' },
		PINES
	),
	vosges: p(
		125,
		town(['#f4ecde', '#fbf6ec', '#efe2ca', '#e2c9a8'], ['#a5604a', '#b87258', '#8f5546'], '#4c5a72'),
		{ grassLit: '#b3ca70', grassShade: '#44805e' },
		FIRS
	)
};
