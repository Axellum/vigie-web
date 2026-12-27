import { beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({
	VIGIE_MAX_APP_DEVICES: '100',
	VIGIE_FCM_SERVICE_ACCOUNT: undefined,
	VIGIE_FCM_BASE_URL: undefined
}));
vi.mock('#lib/server/db.js', () => ({ accountsEnabled: () => true, db: async () => ({}) }));
vi.mock('#lib/server/fcm.js', async (real) => ({
	...(await real<typeof import('./fcm')>()),
	fcmEnabled: () => true
}));
// The database is left out: `register` is given what the real one asks `admit` (appDevices.db.test.ts).
const register = vi.fn();
const remove = vi.fn();
vi.mock('#lib/server/appDevices.js', async (real) => ({
	...(await real<typeof import('./appDevices')>()),
	registerAppDevice: (...args: unknown[]) => register(...args),
	removeAppDevice: (...args: unknown[]) => remove(...args)
}));

const { AppDeviceError, NewDeviceShare } = await import('./appDevices');

const HOUR = 3_600_000;
const taken = (n: number, take: () => boolean) => Array.from({ length: n }, take).filter(Boolean).length;

describe('the new devices of a network address', () => {
	it('are 60 a day, and 20 once half the places are taken', () => {
		const share = new NewDeviceShare();
		expect(taken(100, () => share.take('203.0.113.1', 0, 5000))).toBe(60);
		expect(taken(100, () => share.take('203.0.113.2', 2499, 5000))).toBe(60);
		expect(taken(100, () => share.take('203.0.113.3', 2500, 5000))).toBe(20);
		// Those of the day count, whatever the places taken when they came.
		expect(taken(30, () => share.take('203.0.113.4', 2499, 5000))).toBe(30);
		expect(share.take('203.0.113.4', 2500, 5000)).toBe(false);
		expect(share.take('203.0.113.4', 2499, 5000)).toBe(true);
	});

	it('are counted by the /56 of an IPv6 address, for 24 hours', () => {
		let now = 0;
		const share = new NewDeviceShare(() => now);
		let i = 0;
		expect(
			taken(100, () => share.take(`2001:db8:1:2${(i++).toString(16).padStart(2, '0')}::1`, 0, 5000))
		).toBe(60);
		expect(share.take('2001:db8:1:300::1', 0, 5000)).toBe(true);
		now = 24 * HOUR - 1;
		expect(share.take('2001:db8:1:2ff::1', 0, 5000)).toBe(false);
		now = 24 * HOUR;
		expect(share.take('2001:db8:1:2ff::1', 0, 5000)).toBe(true);
	});

	it('are counted by the /48 around it too, as three networks', () => {
		const share = new NewDeviceShare();
		let i = 0;
		const line = () => `2001:db8:1:${((i++ % 256) << 8).toString(16)}::1`;
		expect(taken(1000, () => share.take(line(), 0, 5000))).toBe(180);
		expect(share.take('2001:db8:2::1', 0, 5000)).toBe(true);
	});
});

describe('POST /account/app/device', () => {
	const post = async (address: string) => {
		const { POST } = await import('../../routes/account/app/device/+server');
		const request = new Request('https://site.test/account/app/device', {
			method: 'POST',
			body: JSON.stringify({ token: `ok1:APA91b${'x'.repeat(140)}`, places: [] })
		});
		try {
			return (await POST({ request, getClientAddress: () => address } as never)).status;
		} catch (e) {
			return (e as { status?: number }).status;
		}
	};

	/** The app turns its last bell off. */
	const removeOne = async (address: string) => {
		const { DELETE } = await import('../../routes/account/app/device/+server');
		const request = new Request('https://site.test/account/app/device', {
			method: 'DELETE',
			headers: { authorization: `Bearer ${'s'.repeat(43)}` }
		});
		try {
			return (await DELETE({ request, getClientAddress: () => address } as never)).status;
		} catch (e) {
			return (e as { status?: number }).status;
		}
	};

	beforeEach(() => {
		register.mockReset();
		remove.mockReset();
	});

	it('asks the share of the address of who registers, with the places of the server, and answers 429 beyond it', async () => {
		const places: number[] = [];
		register.mockImplementation(async (_sql, _input, max: number, admit: (held: number) => boolean) => {
			places.push(max);
			if (!admit(50)) throw new AppDeviceError('address');
			return 's'.repeat(43);
		});
		const answers: (number | undefined)[] = [];
		for (let i = 0; i < 21; i++) answers.push(await post('203.0.113.7'));
		expect(answers).toEqual([...Array(20).fill(201), 429]);
		expect(places).toEqual(Array(21).fill(100));
		expect(await post('203.0.113.8')).toBe(201);
	});

	it('counts the devices kept: not one the database did not take, nor one removed since', async () => {
		let down = true;
		register.mockImplementation(async (_sql, _input, _max, admit: (held: number) => boolean) => {
			if (!admit(50)) throw new AppDeviceError('address');
			if (down) throw new Error('down');
			return 's'.repeat(43);
		});
		for (let i = 0; i < 5; i++) expect(await post('203.0.113.10')).toBeUndefined();
		down = false;
		for (let i = 0; i < 20; i++) expect(await post('203.0.113.10')).toBe(201);
		expect(await post('203.0.113.10')).toBe(429);
		// A device the server does not know frees no place.
		remove.mockResolvedValue(false);
		expect(await removeOne('203.0.113.10')).toBe(401);
		expect(await post('203.0.113.10')).toBe(429);
		remove.mockResolvedValue(true);
		expect(await removeOne('203.0.113.10')).toBe(200);
		expect(await post('203.0.113.10')).toBe(201);
		expect(await post('203.0.113.10')).toBe(429);
	});

	it('answers 503 on a full server', async () => {
		register.mockRejectedValue(new AppDeviceError('full'));
		expect(await post('203.0.113.9')).toBe(503);
	});
});
