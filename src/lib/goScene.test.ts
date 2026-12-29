import { describe, expect, it } from 'vitest';
import { bandOf, beachSeenAt } from './goScene';
import { BEACHES } from './scene/beaches';

describe('the large landscape', () => {
	it('is that of the drawn beach the place is at, and of no other place', () => {
		expect(beachSeenAt({ lat: 43.4836, lon: -1.5586 })?.file).toBe('biarritz'); // vie-privee-ok
		expect(beachSeenAt({ lat: 43.45, lon: -1.59 })).toBeNull();
	});
	it('knows where every drawn beach is', () => {
		const seen = [
			[43.662, -1.4436], // vie-privee-ok
			[43.4848, -1.5586], // vie-privee-ok
			[44.5998, -1.2106], // vie-privee-ok
			[49.7088, 0.2028], // vie-privee-ok
			[48.8328, -3.486], // vie-privee-ok
			[46.4946, -1.7839], // vie-privee-ok
			[43.2025, 5.4978], // vie-privee-ok
			[41.5601, 9.3301], // vie-privee-ok
			[48.6518, -2.0196], // vie-privee-ok
			[49.3615, 0.0657], // vie-privee-ok
			[50.8972, 1.6729], // vie-privee-ok
			[46.243, -1.5479], // vie-privee-ok
			[43.3935, -1.6601], // vie-privee-ok
			[42.524, 3.0851], // vie-privee-ok
			[43.2132, 5.5371], // vie-privee-ok
			[43.6949, 7.2655] // vie-privee-ok
		].map(([lat, lon]) => beachSeenAt({ lat, lon })?.file);
		expect(seen.toSorted()).toEqual(BEACHES.map((b) => b.file).toSorted());
	});
	it('has a band from 8:00 to 20:00, without the hours gone by', () => {
		expect(bandOf(0, -5000)).toEqual({ from: 8 * 3600, to: 20 * 3600 });
		expect(bandOf(0, 13.5 * 3600)).toEqual({ from: 13 * 3600, to: 20 * 3600 });
		expect(bandOf(0, 19.8 * 3600).from).toBe(19 * 3600);
	});
});
