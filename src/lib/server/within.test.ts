import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { within } from './within';

beforeEach(() => {
	vi.useFakeTimers();
});
afterEach(() => {
	vi.useRealTimers();
});

const after = <T>(ms: number, end: () => T) =>
	new Promise<T>((resolve, reject) =>
		setTimeout(() => {
			try {
				resolve(end());
			} catch (e) {
				reject(e);
			}
		}, ms)
	);

it('gives the value that comes in time, null included, and undefined for one that is late', async () => {
	const inTime = within(
		after(100, () => null),
		1000
	);
	const late = within(
		after(5000, () => 'tide'),
		1000
	);
	await vi.advanceTimersByTimeAsync(1000);
	expect(await inTime).toBeNull();
	expect(await late).toBeUndefined();
});

it('lets an error in time go up, and drops one that comes late', async () => {
	const fail = () => {
		throw new Error('down');
	};
	const early = expect(within(after(100, fail), 1000)).rejects.toThrow('down');
	const late = within(after(5000, fail), 1000);
	await vi.advanceTimersByTimeAsync(6000);
	await early;
	expect(await late).toBeUndefined();
});
