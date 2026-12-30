import { readFileSync } from 'node:fs';
import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import type { ActivitiesForecast } from '../activities';
import CoastalWarning from './CoastalWarning.svelte';

const line = (vigilance: object) => {
	const { body } = render(CoastalWarning, {
		props: { lang: 'fr', vigilance: vigilance as ActivitiesForecast['vigilance'] }
	});
	return {
		tone: /--sev-(\w+)/.exec(body)?.[1] ?? null,
		text: body
			.replace(/<!--[^]*?-->|<[^>]+>/g, '')
			.replace(/\s+/g, ' ')
			.trim()
	};
};
const alert = (id: string, level: string | null) => ({ id, source: 'meteofrance', level });

describe('the line of the coastal warnings', () => {
	it('gives each warning with its level, in the colour of the highest', () => {
		const said = line({ status: 'alerts', alerts: [alert('a', 'YELLOW'), alert('b', 'ORANGE')] });
		expect(said.tone).toBe('orange');
		expect(said.text).toContain('Vigilance côtière en cours');
		expect(said.text).toMatch(/jaune.*orange/);
	});

	it('says that they could not be read, and nothing when they were and there is none', () => {
		expect(line({ status: 'unknown', alerts: [] }).text).not.toBe('');
		expect(line({ status: 'none', alerts: [] }).text).toBe('');
	});

	it('is over the sea on the page of a spot, out of its folded rows', () => {
		const page = readFileSync('src/routes/surf/[id]/+page.svelte', 'utf-8');
		const at = page.indexOf('<CoastalWarning');
		expect(at).toBeGreaterThan(0);
		expect(at).toBeLessThan(page.indexOf('<BeachBoard'));
		expect(at).toBeLessThan(page.indexOf('<MoreRows'));
	});
});
