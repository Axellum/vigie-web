import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import {
	countryFromApi,
	decodeEntities,
	feedState,
	healthCredits,
	healthFromApi,
	healthGroups,
	healthItemNote,
	healthText,
	legend,
	mapLevel,
	overviewFromApi,
	statusLabel,
	textBlocks,
	TRAVEL_KEYS,
	whyNotRead,
	wholeCountry
} from './travel';

// Real answers of the API: every country (2026-10-29); Uganda (the ministries disagree) and the health publications, the
// ECDC's and the CDC's travel notices (2026-12-01, vigie-api 2f7de1d; Smartraveller is off by default since 2026-11-01).
const recorded = JSON.parse(readFileSync('e2e/fixtures/travel.json', 'utf-8'));
const uganda = JSON.parse(readFileSync('e2e/fixtures/travel-UG.json', 'utf-8'));
const health = JSON.parse(readFileSync('e2e/fixtures/travel-health.json', 'utf-8'));

describe('the ministries’ HTML as words', () => {
	it('keeps every word, in its order, without a tag', () => {
		const blocks = textBlocks(
			'<h3>Safety</h3><p>Avoid the <a href="https://x">border</a> area.<br>Stay&nbsp;alert.</p><ul><li>One</li><li>Two &amp; three</li></ul><script>alert(1)</script>'
		);
		expect(blocks).toEqual([
			{ kind: 'h', text: 'Safety' },
			{ kind: 'p', text: 'Avoid the border area.' },
			{ kind: 'p', text: 'Stay alert.' },
			{ kind: 'li', text: 'One' },
			{ kind: 'li', text: 'Two & three' }
		]);
	});

	it('decodes the entities it knows and leaves the others as written', () => {
		expect(decodeEntities('Côte d&#039;Ivoire &eacute; &#x2019; &unknown;')).toBe(
			"Côte d'Ivoire é ’ &unknown;"
		);
	});

	it('turns every recorded text into words with no markup left', () => {
		const detail = countryFromApi(uganda);
		for (const advice of detail?.advices ?? [])
			for (const text of advice.texts)
				for (const block of text.blocks) expect(block.text).not.toMatch(/<[a-z/][^>]*>/i);
	});
});

describe('the overview', () => {
	it('keeps each ministry and each country the API gave', () => {
		const o = overviewFromApi(recorded);
		expect(o.ministries.map((m) => m.id)).toEqual(recorded.ministries.map((m: { id: string }) => m.id));
		expect(o.countries.length).toBe(recorded.countries.length);
		const ug = o.countries.find((c) => c.country === 'UG');
		expect(ug?.comparison).toMatchObject({ disagree: true, gap: 2, strictest: ['us'] });
	});

	it('colours the map with the ministry’s own step, and the FCDO’s statuses (Vigie’s choice)', () => {
		const o = overviewFromApi(recorded);
		const ru = o.countries.find((c) => c.country === 'RU')!;
		expect(mapLevel(wholeCountry(ru.advices, 'gb')!)).toBe('RED');
		expect(mapLevel(wholeCountry(ru.advices, 'us')!)).toBe('RED');
		// The Dutch summary names several colours for Russia: no colour.
		expect(mapLevel(wholeCountry(ru.advices, 'nl')!)).toBeNull();
		expect(
			mapLevel({ ministry: 'gb', level: null, statuses: ['avoid_all_travel_to_parts'], commonMin: 1 })
		).toBe('YELLOW');
		expect(mapLevel({ ministry: 'gb', level: null, statuses: [], commonMin: 1 })).toBe('GREEN');
		expect(mapLevel({ ministry: 'gb', level: null, statuses: [], commonMin: null })).toBeNull();
		expect(mapLevel({ ministry: 'au', level: 3, statuses: [], commonMin: 3 })).toBe('ORANGE');
	});

	it('gives each colour of the legend the ministry’s words, or says the label is Vigie’s', () => {
		const o = overviewFromApi(recorded);
		const us = o.ministries.find((m) => m.id === 'us')!;
		expect(legend('fr', us).map((l) => [l.level, l.text, l.ours])).toEqual([
			['GREEN', 'Level 1: Exercise Normal Precautions', false],
			['YELLOW', 'Level 2: Exercise Increased Caution', false],
			['ORANGE', 'Level 3: Reconsider Travel', false],
			['RED', 'Level 4: Do Not Travel', false]
		]);
		const ca = o.ministries.find((m) => m.id === 'ca')!;
		expect(legend('fr', ca)[3]).toMatchObject({ language: 'fr', ours: false });
		const gb = o.ministries.find((m) => m.id === 'gb')!;
		expect(legend('fr', gb).every((l) => l.ours)).toBe(true);
	});
});

describe('one country', () => {
	it('keeps the advices, their words, the archive and the health items that name it', () => {
		const d = countryFromApi(uganda)!;
		expect(d.country).toBe('UG');
		expect(d.advices.map((a) => a.ministry).sort()).toEqual(['ca', 'gb', 'nl', 'us']);
		const ca = d.advices.find((a) => a.ministry === 'ca')!;
		expect(ca.texts.map((t) => t.language)).toEqual(['en', 'fr']);
		expect(ca.levelTexts.fr).toBe('Éviter tout voyage non-essentiel (avec avertissements régionaux)');
		expect(d.history.length).toBe(uganda.history.length);
		expect(d.health?.items.length).toBe(uganda.health.items.length);
		expect(statusLabel('fr', d.advices.find((a) => a.ministry === 'gb')!.statuses)).toBe(
			'Ne déconseille pas de voyager'
		);
	});

	it('is null for an answer that is not a country', () => {
		expect(countryFromApi({ country: 'France' })).toBeNull();
	});
});

describe('the health answer', () => {
	it('keeps the ECDC’s items and the CDC’s notices, and says why the WHO is linked only', () => {
		const h = healthFromApi(health);
		expect(h.items.length).toBe(health.items.length);
		expect(h.agencies.map((a) => [a.id, a.read])).toEqual([
			['ecdc', true],
			['who', false],
			['cdc', true]
		]);
		expect(whyNotRead('fr', h.agencies[1])).toContain('commerciale');
		expect(h.items.every((i) => i.countries === null || Array.isArray(i.countries))).toBe(true);
	});

	it('keeps each agency apart, with its own title and credit, and a CDC notice by its level, never its text', () => {
		const h = healthFromApi(health);
		const groups = healthGroups(h);
		expect(groups.map((g) => g.id)).toEqual(['ecdc', 'cdc']);
		const [ecdc, cdc] = groups;
		expect(ecdc.items.length + cdc.items.length).toBe(h.items.length);
		expect(ecdc.items.every((i) => i.source === 'ecdc' && i.level === null)).toBe(true);
		expect(cdc.items.length).toBeGreaterThan(0);
		for (const item of cdc.items) {
			expect(item.summary).toEqual([]);
			expect(item.title.startsWith(`Level ${item.level} - `)).toBe(true);
			expect(item.levelText).not.toBeNull();
		}
		// The API's top-level credit is the ECDC's only: the CDC's comes from its agency, and both are shown.
		expect(ecdc.attribution).toMatch(/^Source: European Centre for Disease Prevention and Control/);
		expect(cdc.attribution).toMatch(/^Source: U\.S\. Centers for Disease Control and Prevention/);
		expect(healthCredits(h)).toEqual([h.attribution, ecdc.attribution, cdc.attribution]);
		expect(healthText('fr', 'healthTitle', cdc)).toBe(
			'Centers for Disease Control and Prevention des États-Unis (CDC)'
		);
		expect(healthText('en', 'healthNone', cdc)).toBe('No CDC notice names this country.');
		// The CDC's words stay in English, apart; the French colon has its space.
		const notice = { ...cdc.items[0], published: null, level: 2, levelText: 'Practice Enhanced Precautions' };
		// An unknown date is left out with its separator, never « · – »; a known one before the level.
		expect(healthItemNote('fr', notice).text).toBe('· niveau 2 du CDC : ');
		expect(healthItemNote('fr', { ...notice, published: 1_797_000_000 }).text).toMatch(
			/^· \d+ \S+ \d{4} · niveau 2 du CDC : $/
		);
		expect(healthItemNote('en', notice)).toEqual({
			text: '· CDC level 2: ',
			english: 'Practice Enhanced Precautions'
		});
		expect(healthItemNote('fr', ecdc.items[0]).english).toBeNull();
	});

	it('shows no item of an agency the instance does not read, and names an agency it has no words for', () => {
		const h = healthFromApi({
			agencies: [
				{ id: 'ecdc', name: 'ECDC', read: true },
				{ id: 'cdc', name: 'CDC', read: false },
				{ id: 'xyz', name: 'Some agency', read: true, attribution: 'Source: some agency' }
			],
			items: [
				{ source: 'cdc', kind: 'travel_notice', title: 'Level 2 - x', url: 'https://a', level: 2 },
				{ title: 'Old answer, no source', url: 'https://b' },
				{ source: 'xyz', kind: 'x', title: 'y', url: 'https://c', level: 7 }
			]
		});
		const groups = healthGroups(h);
		expect(groups.map((g) => [g.id, g.items.map((i) => i.url)])).toEqual([
			['ecdc', ['https://b']],
			['xyz', ['https://c']]
		]);
		expect(groups[1].items[0].level).toBeNull(); // not a level of 1 to 4
		expect(healthText('fr', 'healthTitle', groups[1])).toBe('Some agency');
		expect(healthText('fr', 'healthIntro', groups[1])).toBe('');
		expect(groups[1].attribution).toBe('Source: some agency');
	});
});

it('says why Smartraveller is not read on an instance that turns it off, in the page’s language', () => {
	// The API's sentence when VIGIE_ENABLE_SMARTRAVELLER is not set (2026-11-22): its server refuses hosting providers.
	const au = {
		id: 'au',
		whyNotRead:
			'Its server refuses this service (its protection blocks hosting providers); its pages are linked, not read.'
	};
	expect(whyNotRead('fr', au)).toBe(
		'Son serveur refuse ce service : sa protection bloque les hébergeurs. Lien seulement.'
	);
	expect(whyNotRead('en', au)).toBe(
		'Its server refuses this service: its protection blocks hosting providers. Linked only.'
	);
});

it('says a ministry that does not answer, without claiming a version is kept', () => {
	expect(feedState('fr', 'ok')).toBeNull();
	expect(feedState('fr', null)).toBeNull();
	expect(feedState('fr', 'loading')).toBe('en cours de lecture');
	// Its last read failed and nothing read before is served (Smartraveller, 2026-11-01).
	expect(feedState('fr', 'unavailable')).toBe('ne répond pas pour l’instant');
	expect(feedState('en', 'unavailable')).toBe('does not answer for now');
	expect(feedState('fr', 'stale')).toBe('dernière version relue (le ministère ne répond pas)');
	expect(feedState('fr', 'kept')).toBe('dernière version relue (le ministère ne répond pas)');
});

it('has the same texts in French and English', () => {
	expect(TRAVEL_KEYS.en.sort()).toEqual(TRAVEL_KEYS.fr.sort());
});
