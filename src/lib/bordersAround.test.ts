import { describe, expect, it } from 'vitest';
import { borderArea } from './borderAreas';
import { BordersAround } from './bordersAround.svelte';
import { countryAt, type Borders } from './near';

const PARIS = { lat: 48.857, lon: 2.352 };
const LYON = { lat: 45.76, lon: 4.84 };
const TOKYO = { lat: 35.68, lon: 139.76 };

describe('the borders around a place', () => {
	it('are read once per area, and never matched with a place of another', async () => {
		const around = new BordersAround();
		const asked: string[] = [];
		const read = async (area: string) => {
			asked.push(area);
			return { XX: [] } as Borders;
		};
		expect(around.of(PARIS)).toBeNull();
		await Promise.all([around.load(PARIS, read), around.load(LYON, read)]);
		expect(asked).toEqual([borderArea(PARIS)]);
		expect(around.of(LYON)).toEqual({ XX: [] });
		// The place moves to another area: unknown again until that one is read, not « in no country ».
		expect(around.of(TOKYO)).toBeNull();
		expect(around.failed(TOKYO)).toBe(false);
		await around.load(TOKYO, read);
		expect(asked).toEqual([borderArea(PARIS), borderArea(TOKYO)]);
		expect(around.of(TOKYO)).not.toBeNull();
	});

	it('that could not be read say so for their area only', async () => {
		const around = new BordersAround();
		await around.load(PARIS, () => Promise.reject(new Error('the file is gone')));
		expect([around.of(LYON), around.failed(LYON), around.failed(TOKYO)]).toEqual([null, true, false]);
	});

	it('that could not be read are asked again for the next place, and known once they come', async () => {
		const around = new BordersAround();
		await around.load(PARIS, () => Promise.reject(new Error('no network')));
		expect(around.failed(LYON)).toBe(true);
		await around.load(LYON);
		expect([around.failed(LYON), countryAt(around.of(LYON)!, LYON)]).toEqual([false, 'FR']);
	});

	it('are read from the files of the site', async () => {
		const around = new BordersAround();
		await around.load(TOKYO);
		expect(countryAt(around.of(TOKYO)!, TOKYO)).toBe('JP');
	});
});
