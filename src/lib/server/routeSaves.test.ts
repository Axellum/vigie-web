// The share of route saves, at the two endpoints that write one: a shape counts, a rename and a schedule do not.
import { beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('$app/env/private', () => ({ VIGIE_PLAN_LIMITS: undefined }));
vi.mock('./db', () => ({ accountsEnabled: () => true, db: async () => ({}) }));
const user = { id: '' };
vi.mock('./accounts', () => ({ appSessionUser: async () => user, sessionUser: async () => user }));
vi.mock('./subscriptions', async (original) => ({
	...(await original<typeof import('./subscriptions')>()),
	entitlement: async () => ({ enforced: false, limits: {} })
}));
const saved = { id: 'r', geomCoords: [] };
const createRoute = vi.fn(async () => saved);
const updateRoute = vi.fn(async () => saved);
const upsertRouteSchedule = vi.fn(async () => ({}));
vi.mock('./routes', async (original) => ({
	...(await original<typeof import('./routes')>()),
	createRoute,
	updateRoute,
	upsertRouteSchedule,
	getRoute: async () => saved,
	listRoutes: async () => []
}));

const app = await import('../../routes/account/app/routes/+server');
const page = await import('../../routes/me/routes/+server');

const point = (lat: number, lon: number) => ({ lat, lon, offsetS: 0, distM: 0 });
const route = {
	name: 'Home to work',
	profile: 'car',
	waypoints: [point(48.8, 2.3), point(48.9, 2.4)],
	samples: [point(48.8, 2.3), point(48.9, 2.4)],
	distanceM: 12_000,
	nominalDurationS: 1200,
	geomCoords: [
		[2.3, 48.8],
		[2.4, 48.9]
	]
};

let address = '';
function send(handler: unknown, method: string, body: unknown): Promise<Response> {
	const url = new URL('https://vigie.test/routes');
	const request = new Request(url, {
		method,
		headers: { authorization: `Bearer ${'t'.repeat(43)}`, 'content-type': 'application/json' },
		body: JSON.stringify(body)
	});
	const event = { request, url, cookies: {}, getClientAddress: () => address };
	return (handler as (event: unknown) => Promise<Response>)(event);
}
const fromApp = (body: object) => send(app.POST, 'POST', body);
const fromPage = (body: object) => send(page.POST, 'POST', body);

let seq = 0;
beforeEach(() => {
	seq++;
	user.id = `00000000-0000-4000-8000-${String(seq).padStart(12, '0')}`;
	address = `192.0.2.${seq}`;
	vi.clearAllMocks();
});

describe('the share of route saves', () => {
	it('is 30 an hour for an account, the app and the page together', async () => {
		for (let i = 0; i < 15; i++) {
			expect((await fromApp(route)).status).toBe(201);
			expect((await fromPage({ action: 'create', ...route })).status).toBe(201);
		}
		for (const answer of [
			await fromApp(route),
			await fromPage({ action: 'create', ...route }),
			await fromPage({ action: 'update', id: 'r', geomCoords: route.geomCoords }),
			await send(app.PUT, 'PUT', { id: 'r', points: route.waypoints })
		]) {
			expect(answer.status).toBe(429);
			expect(await answer.json()).toEqual({ error: 'slow' });
		}
		expect(createRoute).toHaveBeenCalledTimes(30);
		expect(updateRoute).not.toHaveBeenCalled();

		// What carries no shape goes on.
		expect((await fromPage({ action: 'update', id: 'r', name: 'Office' })).status).toBe(200);
		expect((await send(app.PUT, 'PUT', { id: 'r', name: 'Office' })).status).toBe(200);
		const schedule = { action: 'upsertSchedule', routeId: 'r', departureLocalTime: '08:00' };
		expect((await fromPage(schedule)).status).toBe(200);
		expect((await fromApp(schedule)).status).toBe(200);
		expect(updateRoute).toHaveBeenCalledTimes(2);
		expect(upsertRouteSchedule).toHaveBeenCalledTimes(2);
	});

	it('counts a save before its shape is read, even a shape that is refused', async () => {
		const wrong = { ...route, geomCoords: 'not a shape' };
		for (let i = 0; i < 10; i++) {
			expect((await fromApp(wrong)).status).toBe(400);
			expect((await fromPage({ action: 'create', ...wrong })).status).toBe(400);
			expect((await send(app.PUT, 'PUT', { id: 'r', points: 'not a shape' })).status).toBe(400);
		}
		for (const answer of [
			await fromApp(wrong),
			await fromPage({ action: 'create', ...wrong }),
			await fromPage({ action: 'update', id: 'r', points: 'not a shape' }),
			await send(app.PUT, 'PUT', { id: 'r', points: 'not a shape' })
		]) {
			expect(answer.status).toBe(429);
		}
	});

	it('is 60 an hour for a network address, whatever the accounts', async () => {
		const answers: number[] = [];
		for (let i = 0; i < 61; i++) {
			user.id = `00000000-0000-4000-9000-${String(i % 3).padStart(12, '0')}`;
			answers.push((await fromApp(route)).status);
		}
		expect(answers.slice(0, 60)).toEqual(Array(60).fill(201));
		expect(answers[60]).toBe(429);
		address = '198.51.100.7';
		expect((await fromApp(route)).status).toBe(201);
	});
});
