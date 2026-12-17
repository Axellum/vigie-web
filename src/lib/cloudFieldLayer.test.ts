import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cloudFieldFromApi } from './cloudField';
import { CloudFieldLayer } from './cloudFieldLayer.svelte';

const fixture = JSON.parse(
	readFileSync(join(import.meta.dirname, '../../e2e/fixtures/cloud-field.json'), 'utf-8')
);

describe('a list of forecast clouds the API gave while it still made the frames', () => {
	let fetcher: ReturnType<typeof vi.fn>;
	let answers: object[];
	beforeEach(() => {
		vi.useFakeTimers();
		answers = [{ ...cloudFieldFromApi(fixture)!, complete: false }, cloudFieldFromApi(fixture)!];
		fetcher = vi.fn(async () => new Response(JSON.stringify(answers.shift() ?? cloudFieldFromApi(fixture))));
		vi.stubGlobal('fetch', fetcher);
		vi.stubGlobal('document', { hidden: false });
	});
	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('is asked again after 30 s, past the browser’s copy, until it is complete, then at the usual rhythm', async () => {
		const l = new CloudFieldLayer();
		l.on = true;
		l.sync();
		await vi.advanceTimersByTimeAsync(0);
		expect(fetcher).toHaveBeenCalledTimes(1);
		expect(l.field?.complete).toBe(false);
		await vi.advanceTimersByTimeAsync(20_000);
		l.sync();
		expect(fetcher).toHaveBeenCalledTimes(1);
		await vi.advanceTimersByTimeAsync(11_000);
		l.sync();
		await vi.advanceTimersByTimeAsync(0);
		expect(fetcher).toHaveBeenCalledTimes(2);
		expect(fetcher).toHaveBeenLastCalledWith('/data/cloud-field', { cache: 'no-cache' });
		expect(l.field?.complete).toBe(true);
		await vi.advanceTimersByTimeAsync(120_000);
		l.sync();
		expect(fetcher).toHaveBeenCalledTimes(2);
	});
});
