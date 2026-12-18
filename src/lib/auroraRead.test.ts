import { describe, expect, it, vi } from 'vitest';
import { AURORA_SHARE_MS, AuroraReads } from './auroraRead';

const AT = { lat: 48.85, lon: 2.35 };
const aurora = { status: 'ok', kp: 3 };
const good = () => new Response(JSON.stringify(aurora));

describe('the aurora read for whoever asks within a minute', () => {
	it('is one request for two components that ask at once or one after the other', async () => {
		const fetcher = vi.fn(async () => good());
		let now = 1_000_000;
		const reads = new AuroraReads(fetcher, () => now);
		const first = reads.read(AT);
		const second = reads.read(AT);
		expect(await first).toEqual({ status: 'ok', value: aurora });
		expect(await second).toEqual({ status: 'ok', value: aurora });
		now += AURORA_SHARE_MS - 1;
		await reads.read(AT);
		expect(fetcher).toHaveBeenCalledTimes(1);
		expect(fetcher).toHaveBeenCalledWith('/data/aurora.json?lat=48.85&lon=2.35');
	});

	it('is asked again once the share is over, and for another cell', async () => {
		const fetcher = vi.fn(async () => good());
		let now = 0;
		const reads = new AuroraReads(fetcher, () => now);
		await reads.read(AT);
		await reads.read({ lat: 45.75, lon: 4.85 });
		expect(fetcher).toHaveBeenCalledTimes(2);
		now += AURORA_SHARE_MS;
		await reads.read(AT);
		expect(fetcher).toHaveBeenCalledTimes(3);
	});

	it('does not keep a failure or a spent budget: the next one asks again', async () => {
		const answers = [
			() => new Response('{}', { status: 500 }),
			() => new Response(JSON.stringify({ reason: 'budget' }), { status: 503 }),
			good
		];
		const fetcher = vi.fn(async () => answers.shift()!());
		const reads = new AuroraReads(fetcher, () => 0);
		expect((await reads.read(AT)).status).toBe('error');
		expect((await reads.read(AT)).status).toBe('budget');
		expect((await reads.read(AT)).status).toBe('ok');
		expect(fetcher).toHaveBeenCalledTimes(3);
	});

	it('turns a network failure into an error, not an exception', async () => {
		const reads = new AuroraReads(
			async () => Promise.reject(new Error('offline')),
			() => 0
		);
		expect((await reads.read(AT)).status).toBe('error');
	});

	it('does not trust the age of an answer when the clock went back', async () => {
		const fetcher = vi.fn(async () => good());
		let now = 10_000_000;
		const reads = new AuroraReads(fetcher, () => now);
		await reads.read(AT);
		now -= 5_000;
		await reads.read(AT);
		expect(fetcher).toHaveBeenCalledTimes(2);
	});

	it('keeps a few cells only', async () => {
		const fetcher = vi.fn(async () => good());
		const reads = new AuroraReads(fetcher, () => 0);
		for (let i = 0; i < 9; i++) await reads.read({ lat: 40 + i, lon: 2 });
		await reads.read({ lat: 40, lon: 2 });
		expect(fetcher).toHaveBeenCalledTimes(10);
	});
});
