import { execFileSync } from 'node:child_process';
import { createECDH, randomBytes, type ECDH } from 'node:crypto';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import postgres from 'postgres';
import { expect, test, type APIRequestContext, type BrowserContext, type Page } from './test';
import { openSettings } from './near';
import { offlineBasemap } from './basemap-tiles';

// Accounts: invitation, passkey, sign-in, export, deletion, notifications. The passkeys are made by Chromium's
// virtual authenticator; the invitations by the script the owner uses (scripts/invite.mjs), on the test
// database; the notifications go to e2e/mock-push.mjs.
const SITE = 'http://localhost:4174';
const DATABASE_URL = 'postgres://postgres@127.0.0.1:15433/postgres';
const PUSH = 'http://127.0.0.1:18282';
// What a browser does with a notification (RFC 8291), by the library web-push itself encrypts with.
const ece = createRequire(import.meta.url)('http_ece') as {
	decrypt(body: Buffer, params: { version: string; privateKey: ECDH; authSecret: string }): Buffer;
};

function invite(...args: string[]): string {
	const out = execFileSync(process.execPath, ['scripts/invite.mjs', ...args], {
		env: { ...process.env, DATABASE_URL, ORIGIN: SITE },
		encoding: 'utf-8'
	});
	const link = out.split('\n').find((line) => line.startsWith(`${SITE}/join/`));
	if (!link) throw new Error(`no link in: ${out}`);
	return link.slice(SITE.length).trim();
}

/** A passkey authenticator for this page, as a phone or a computer would be. */
async function authenticator(page: Page): Promise<void> {
	const cdp = await page.context().newCDPSession(page);
	await cdp.send('WebAuthn.enable');
	await cdp.send('WebAuthn.addVirtualAuthenticator', {
		options: {
			protocol: 'ctap2',
			transport: 'internal',
			hasResidentKey: true,
			hasUserVerification: true,
			isUserVerified: true,
			automaticPresenceSimulation: true
		}
	});
}

// The codes sent by e-mail: written by the site into this folder (VIGIE_MAIL_OUTBOX of playwright.config.ts).
const OUTBOX = join(tmpdir(), 'vigie-e2e-outbox');

/** The code of the last message sent to this address, as the person reads it in the subject ("482 713 est…"). */
async function codeSentTo(email: string): Promise<string> {
	let code = '';
	await expect
		.poll(() => {
			if (!existsSync(OUTBOX)) return '';
			const messages = readdirSync(OUTBOX)
				.filter((f) => f.endsWith('.json'))
				.map(
					(f) =>
						JSON.parse(readFileSync(join(OUTBOX, f), 'utf-8')) as { to: string; at: string; subject: string }
				)
				.filter((m) => m.to === email)
				.sort((a, b) => a.at.localeCompare(b.at));
			code = messages.at(-1)?.subject.slice(0, 7).replace(' ', '') ?? '';
			return code;
		})
		.toMatch(/^\d{6}$/);
	return code;
}

/** Asks for a code on the sign-in page and types it; the page then goes where the site sends it. */
async function signInByCode(page: Page, email: string): Promise<void> {
	await page.goto('/login');
	await page.getByLabel('Adresse e-mail').fill(email);
	await page.getByRole('button', { name: 'Recevoir un code' }).click();
	await expect(page.getByRole('heading', { level: 1, name: 'Votre code' })).toBeVisible();
	await page.getByLabel('Code à 6 chiffres reçu par e-mail').fill(await codeSentTo(email));
}

async function createAccount(page: Page, name: string): Promise<void> {
	await page.goto(invite(`e2e ${name}`));
	await page.getByLabel('Votre nom dans Vigie').fill(name);
	await page.getByRole('button', { name: 'Créer le compte avec une passkey' }).click();
	await expect(page).toHaveURL(/\/account$/);
	await expect(page.getByRole('heading', { level: 1, name })).toBeVisible();
}

test.describe.configure({ mode: 'serial' });

// The forms and passkeys are checked against the site's origin: ORIGIN (playwright.config.ts), as in production.
// X-Forwarded-Proto is sent as Caddy sends it; it only counts for a server without ORIGIN. Added to the site's requests only: on the map's tiles it would turn them
// into cross-origin requests that need a preflight.
const PROXY = { 'x-forwarded-proto': 'http' };
const forwardedProto = (context: BrowserContext) =>
	context.route(`${SITE}/**`, (route) =>
		route.continue({ headers: { ...route.request().headers(), ...PROXY } })
	);
test.beforeEach(({ context }) => forwardedProto(context));

const unique = (prefix: string) => `${prefix} ${randomBytes(3).toString('hex')}`;

/** Two circle zones for an account, written with the simple query protocol: the test database serves one PostgreSQL
 *  session to everybody, and a statement in several steps can be cut by the site's own queries ("portal does not exist"). */
async function seedZones(sql: postgres.Sql, userId: string): Promise<void> {
	for (const [zone, lat, lon, radius, profile] of [
		['Plage', 43.66, -1.44, 50, 'surf'],
		['Maison', 48.85, 2.35, 25, null]
	] as const)
		await sql.unsafe(`
			insert into zones (id, user_id, name, kind, lat, lon, radius_km, profile, kinds, geom)
			values (gen_random_uuid(), '${userId}', '${zone}', 'circle', ${lat}, ${lon}, ${radius},
				${profile ? `'${profile}'` : 'null'}, '{VIGILANCE}',
				ST_Buffer(ST_SetSRID(ST_MakePoint(${lon}, ${lat}), 4326)::geography, ${radius * 1000})::geography(Polygon, 4326))`);
}

async function cookieNames(context: BrowserContext): Promise<string[]> {
	return (await context.cookies()).map((c) => c.name).sort();
}

test('an invitation opens an account with a passkey, which signs in again', async ({ page, context }) => {
	await authenticator(page);
	const name = unique('Camille');
	const path = invite('e2e first');
	await page.goto(path);
	await expect(page.getByText(/Invitation valable jusqu’au/)).toBeVisible();
	await page.getByLabel('Votre nom dans Vigie').fill(name);
	await page.getByRole('button', { name: 'Créer le compte avec une passkey' }).click();
	await expect(page).toHaveURL(/\/account$/);
	await expect(page.getByRole('heading', { level: 1, name })).toBeVisible();
	await expect(page.locator('.keys li')).toHaveCount(1);

	// The one cookie of an account: HttpOnly, SameSite=Lax.
	expect(await cookieNames(context)).toEqual(['vigie-session']);
	const session = (await context.cookies()).find((c) => c.name === 'vigie-session')!;
	expect(session.httpOnly).toBe(true);
	expect(session.sameSite).toBe('Lax');

	// The account page is never cached.
	const answer = await page.request.get('/account');
	expect(answer.headers()['cache-control']).toBe('private, no-store');

	// An invitation is used once.
	await page.goto(path);
	await expect(page.getByText('Cette invitation n’est plus valable')).toBeVisible();

	await page.goto('/account');
	await page.getByRole('button', { name: 'Se déconnecter' }).click();
	await expect(page).toHaveURL(`${SITE}/`);
	await page.goto('/account');
	await expect(page).toHaveURL(/\/login$/);
	await page.getByRole('button', { name: 'Se connecter avec une passkey' }).click();
	await expect(page).toHaveURL(/\/account$/);
	await expect(page.getByRole('heading', { level: 1, name })).toBeVisible();
	await expect(page.locator('.keys li')).toContainText('Dernière utilisation');
});

test('the data of an account can be downloaded, and deleting it leaves nothing', async ({ page }) => {
	await authenticator(page);
	const name = unique('Dominique');
	await createAccount(page, name);

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [user] = await sql`select id from users where name = ${name}`;
		expect(user).toBeTruthy();

		// What the person keeps for "My page": a place, a page, and a private link to it.
		const [pageRow] = await sql`
			insert into pages (id, user_id, title) values (gen_random_uuid(), ${user.id}, 'Ma page') returning id`;
		await sql`
			insert into places (id, user_id, name, lat, lon) values (gen_random_uuid(), ${user.id}, 'Plage', 43.67, -1.45)`;
		await sql`
			insert into page_links (token_hash, page_id, user_id, label)
			values (decode('0a0b0c', 'hex'), ${pageRow.id}, ${user.id}, 'Cuisine')`;

		const exported = await (await page.request.get('/account/export.json')).json();
		expect(exported.account.name).toBe(name);
		expect(exported.passkeys).toHaveLength(1);
		expect(JSON.stringify(exported)).not.toContain('public_key');
		expect(exported.places).toMatchObject([{ name: 'Plage', kind: 'place', lat: 43.67, lon: -1.45 }]);
		expect(exported.pages).toMatchObject([{ title: 'Ma page', blocks: [] }]);
		expect(exported.page_links).toMatchObject([{ label: 'Cuisine', revoked_at: null }]);
		expect(exported.account.prefs).toEqual({});
		// The secret of a link is never exported, not even its fingerprint.
		expect(JSON.stringify(exported)).not.toContain('token_hash');
		expect(JSON.stringify(exported)).not.toContain('0a0b0c');

		// The box must be ticked.
		await page.getByRole('button', { name: 'Supprimer le compte' }).click();
		await expect(page.getByText('Cochez la case pour confirmer.')).toBeVisible();
		await page.getByLabel('Je veux supprimer mon compte').check();
		await page.getByRole('button', { name: 'Supprimer le compte' }).click();
		await expect(page).toHaveURL(/\/login\?deleted=1$/);
		await expect(page.getByText('Votre compte a été supprimé')).toBeVisible();

		const left = await sql`
			select (select count(*) from users where id = ${user.id})::int as users,
				(select count(*) from passkeys where user_id = ${user.id})::int as passkeys,
				(select count(*) from sessions where user_id = ${user.id})::int as sessions,
				(select count(*) from places where user_id = ${user.id})::int as places,
				(select count(*) from pages where user_id = ${user.id})::int as pages,
				(select count(*) from page_links where user_id = ${user.id})::int as page_links`;
		expect(left[0]).toEqual({ users: 0, passkeys: 0, sessions: 0, places: 0, pages: 0, page_links: 0 });
	} finally {
		await sql.end();
	}

	// The passkey still on the device no longer opens anything.
	await page.getByRole('button', { name: 'Se connecter avec une passkey' }).click();
	await expect(page.getByText('Cette passkey n’est pas connue du site')).toBeVisible();
});

test('"My page" is made from the zones followed, one place at a time, and only its owner reads it', async ({
	page
}) => {
	await authenticator(page);
	const name = unique('Camille');
	await createAccount(page, name);

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [user] = await sql`select id from users where name = ${name}`;
		await seedZones(sql, user.id);

		// The header leads to it; the page is private and made once from the zones.
		await page.getByRole('link', { name: 'Ma page' }).click();
		await expect(page).toHaveURL(/\/me$/);
		await expect(page.getByRole('heading', { level: 1, name: 'Ma page' })).toBeVisible();
		await expect(page.getByRole('button', { name: 'Tous' })).toHaveAttribute('aria-pressed', 'true');
		await expect(page.getByRole('button', { name: /^Plage/ })).toBeVisible();
		await expect(page.getByRole('button', { name: /^Maison/ })).toBeVisible();
		// Cards of both places, each titled with its place.
		const weather = page.getByRole('region', { name: /^Météo · Maison/ });
		await expect(weather).toBeVisible();
		await expect(weather).toContainText('°C');
		await expect(page.getByRole('region', { name: /^Surf · .* · Plage/ })).toBeVisible();
		const made = await sql`select (select count(*) from places where user_id = ${user.id})::int as places,
			(select count(*) from pages where user_id = ${user.id})::int as pages`;
		expect(made[0]).toEqual({ places: 2, pages: 1 });

		// One place alone: no place name in the titles, the address keeps the choice, the sentence appears.
		await page.getByRole('button', { name: /^Maison/ }).click();
		await expect(page).toHaveURL(/\/me\?place=[0-9a-f-]{36}$/);
		await expect(page.getByRole('region', { name: 'Météo', exact: true })).toBeVisible();
		await expect(page.getByRole('region', { name: /Plage/ })).toHaveCount(0);
		await expect(page.locator('.sentence')).toContainText('17 °C');
		await page.reload();
		await expect(page.getByRole('button', { name: /^Maison/ })).toHaveAttribute('aria-pressed', 'true');

		// Opening it again does not make it again.
		const again = await sql`select (select count(*) from places where user_id = ${user.id})::int as places,
			(select count(*) from pages where user_id = ${user.id})::int as pages`;
		expect(again[0]).toEqual({ places: 2, pages: 1 });

		// Private: never cached, and without a session it leads to the sign-in page.
		const response = await page.request.get('/me');
		expect(response.headers()['cache-control']).toBe('private, no-store');
		await page.context().clearCookies();
		await page.goto('/me');
		await expect(page).toHaveURL(/\/login$/);
	} finally {
		await sql.end();
	}
});

test('the page is composed: add, move, resize and remove blocks, saved when done, dropped when cancelled', async ({
	page
}) => {
	await authenticator(page);
	const name = unique('Alix');
	await createAccount(page, name);

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [user] = await sql`select id from users where name = ${name}`;
		await seedZones(sql, user.id);
		const stored = async () => {
			const [row] = await sql`select title, blocks from pages where user_id = ${user.id}`;
			return row as { title: string; blocks: { id: string; type: string; place: string; size: string }[] };
		};

		await page.goto('/me');
		await expect(page.getByRole('heading', { level: 1, name: 'Ma page' })).toBeVisible();
		const first = await stored();
		const count = first.blocks.length;
		expect(count).toBeGreaterThanOrEqual(5);

		// Composing shows every block with its tools; nothing is sent until "Terminer".
		await page.getByRole('button', { name: 'Modifier' }).click();
		await expect(page.getByRole('button', { name: 'Terminer' })).toBeVisible();
		const names = page.locator('.tools .name');
		await expect(names).toHaveCount(count);
		const [one, two] = [await names.nth(0).innerText(), await names.nth(1).innerText()];
		const last = await names.nth(count - 1).innerText();

		await page.getByRole('button', { name: `Descendre : ${one}` }).click();
		await expect(names.nth(0)).toHaveText(two);
		await expect(names.nth(1)).toHaveText(one);
		await expect(page.getByRole('status')).toContainText('position 2');
		// The button used keeps the focus, so that the block can be moved again from the keyboard.
		await expect(page.getByRole('button', { name: `Descendre : ${one}` })).toBeFocused();

		await page.getByRole('group', { name: one, exact: true }).getByRole('button', { name: 'Grand' }).click();
		await expect(page.locator('.block.size-l')).toHaveCount(1);
		await page.getByRole('button', { name: `Retirer : ${last}` }).click();
		await expect(names).toHaveCount(count - 1);

		await page.getByRole('button', { name: '+ Ajouter un bloc' }).click();
		await expect(page.getByRole('dialog')).toBeVisible();
		await page.getByRole('radio', { name: 'Air' }).check();
		await page.getByRole('radio', { name: 'Maison' }).check();
		await page.getByRole('dialog').getByRole('button', { name: 'Ajouter' }).click();
		await expect(names).toHaveCount(count);
		await expect(names.nth(count - 1)).toHaveText('Air · Maison');
		expect((await stored()).blocks).toEqual(first.blocks); // nothing saved yet

		// A phone: the tools are touchable and nothing overflows.
		await page.setViewportSize({ width: 375, height: 812 });
		expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
		const tool = await page.getByRole('button', { name: `Retirer : Air · Maison` }).boundingBox();
		expect(tool?.width).toBeGreaterThanOrEqual(44);
		expect(tool?.height).toBeGreaterThanOrEqual(44);
		await page.setViewportSize({ width: 1280, height: 720 });

		// Done: saved, in the order, the size and the cards chosen, and the page reads it again.
		await page.getByLabel('Titre de la page').fill('Ma côte');
		await page.getByRole('button', { name: 'Terminer' }).click();
		await expect(page.getByRole('button', { name: 'Modifier' })).toBeVisible();
		await expect(page.getByRole('heading', { level: 1, name: 'Ma côte' })).toBeVisible();
		const saved = await stored();
		expect(saved.title).toBe('Ma côte');
		expect(saved.blocks).toHaveLength(count);
		expect(saved.blocks[0].id).toBe(first.blocks[1].id);
		expect(saved.blocks[1]).toMatchObject({ id: first.blocks[0].id, size: 'l' });
		expect(saved.blocks.at(-1)).toMatchObject({ type: 'air', size: 'm' });
		expect(saved.blocks.some((b) => b.id === first.blocks.at(-1)!.id)).toBe(false);
		await page.reload();
		await expect(page.getByRole('region', { name: /^Air · Maison/ })).toBeVisible();

		// Cancel drops what was done.
		await page.getByRole('button', { name: 'Modifier' }).click();
		await page
			.getByRole('button', { name: /^Retirer\s: / })
			.first()
			.click();
		await expect(page.getByText('Modifications non enregistrées.')).toBeVisible();
		await page.getByRole('button', { name: 'Annuler' }).click();
		await expect(page.getByRole('button', { name: 'Modifier' })).toBeVisible();
		expect((await stored()).blocks).toEqual(saved.blocks);

		// A block whose place is gone is not shown.
		await sql`delete from places where user_id = ${user.id} and name = 'Maison'`;
		await page.reload();
		await expect(page.getByRole('region', { name: /Maison/ })).toHaveCount(0);
	} finally {
		await sql.end();
	}
});

test('my places: a home kept to about 1 km, a place found by name with its first cards, edited, deleted', async ({
	page
}) => {
	await authenticator(page);
	const name = unique('Noa');
	await createAccount(page, name);

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [user] = await sql`select id from users where name = ${name}`;
		const places = async () =>
			(await sql`select id, name, kind, lat, lon, radius_km, public from places where user_id = ${user.id} order by kind desc, position`) as unknown as {
				id: string;
				name: string;
				kind: string;
				lat: number;
				lon: number;
				radius_km: number;
				public: boolean;
			}[];
		const blocks = async () =>
			((await sql`select blocks from pages where user_id = ${user.id}`)[0]?.blocks ?? []) as {
				place: string;
			}[];

		// An account with no place: the page says where to start.
		await page.goto('/me');
		await page.getByRole('link', { name: 'Ajouter un lieu' }).click();
		await expect(page).toHaveURL(/\/me\/places$/);
		await expect(page.getByRole('heading', { level: 1, name: 'Mes lieux' })).toBeVisible();
		await expect(page.getByText('Aucun autre lieu pour l’instant.')).toBeVisible();

		// The home: the point is shown as it is kept, to about 1 km, and stored so; nothing is sent before "Enregistrer".
		await page.getByRole('button', { name: 'Indiquer ma maison' }).click();
		await expect(page.getByLabel('Nom du lieu')).toHaveValue('Maison');
		await page.getByLabel('Chercher un lieu').fill('Corte');
		await page
			.getByRole('button', { name: /^Corte/ })
			.first()
			.click();
		await expect(page.locator('#picked')).toContainText(/à environ 1 km près\s: 42\.3\d, 9\.1\d$/);
		expect(await places()).toHaveLength(0);
		await page.getByRole('button', { name: 'Enregistrer' }).click();
		await expect(page.locator('.status')).toHaveText('Votre maison est enregistrée.');
		const [home] = await places();
		expect(home).toMatchObject({ name: 'Maison', kind: 'home', radius_km: 25, public: false });
		expect(Math.round(home.lat * 100) / 100).toBe(home.lat);
		expect(Math.round(home.lon * 100) / 100).toBe(home.lon);
		expect((await blocks()).filter((b) => b.place === home.id)).toHaveLength(3);

		// A place found by name, its radius chosen, its first cards put on the page.
		await page.getByRole('button', { name: '+ Ajouter un lieu' }).click();
		await page.getByLabel('Chercher un lieu').fill('Corte');
		await page
			.getByRole('button', { name: /^Corte/ })
			.first()
			.click();
		await expect(page.getByLabel('Nom du lieu')).toHaveValue(/^Corte, /);
		await page.getByLabel('Rayon regardé').selectOption('10');
		await page.getByRole('button', { name: 'Enregistrer' }).click();
		await expect(page.locator('.status')).toHaveText('Le lieu est ajouté.');
		const added = (await places()).find((p) => p.kind === 'place')!;
		expect(added).toMatchObject({ radius_km: 10, public: false });
		expect(Math.round(added.lat * 1000) / 1000).toBe(added.lat);
		expect((await blocks()).filter((b) => b.place === added.id)).toHaveLength(3);

		// Edited: the name changes, the point stays.
		await page.getByRole('button', { name: `Modifier ${added.name}` }).click();
		await page.getByLabel('Nom du lieu').fill('Mon coin');
		await page.getByRole('button', { name: 'Enregistrer' }).click();
		await expect(page.locator('.status')).toHaveText('Le lieu est modifié.');
		const edited = (await places()).find((p) => p.id === added.id)!;
		expect(edited).toMatchObject({ name: 'Mon coin', lat: added.lat, lon: added.lon, radius_km: 10 });

		// A phone: the editor fits, and what is asked before a deletion is not a pop-up.
		await page.getByRole('button', { name: 'Modifier Mon coin' }).click();
		await page.setViewportSize({ width: 375, height: 812 });
		expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
		await page.setViewportSize({ width: 1280, height: 720 });
		await page.getByRole('button', { name: 'Annuler' }).click();

		// Deleted only once confirmed, and its cards leave the page with it.
		await page.getByRole('button', { name: 'Supprimer Mon coin' }).click();
		await expect(page.getByText('Supprimer « Mon coin » ?')).toBeVisible();
		await page.getByRole('button', { name: 'Non, garder' }).click();
		expect(await places()).toHaveLength(2);
		await page.getByRole('button', { name: 'Supprimer Mon coin' }).click();
		await page.getByRole('button', { name: 'Oui, supprimer' }).click();
		await expect(page.locator('.status')).toHaveText('Le lieu est supprimé.');
		expect((await places()).map((p) => p.kind)).toEqual(['home']);
		expect((await blocks()).every((b) => b.place === home.id)).toBe(true);

		// The page itself reads the places again, and the home is a place like the others there.
		await page.getByRole('link', { name: 'Ma page' }).first().click();
		await expect(
			page.getByRole('navigation', { name: 'Vos lieux' }).getByRole('button', { name: 'Maison' })
		).toBeVisible();
	} finally {
		await sql.end();
	}
});

test('the alerts of a place are a zone: turned on, followed when the place changes, turned off, limited', async ({
	page
}) => {
	await authenticator(page);
	const name = unique('Alix');
	await createAccount(page, name);

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		// Simple protocol, like the other helpers that read while the site writes: the test database serves one
		// PostgreSQL session to everybody, and a statement in several steps can be cut by the site's own queries.
		const [user] = await sql.unsafe(`select id from users where name = '${name}'`);
		await sql.unsafe(
			`insert into places (id, user_id, name, lat, lon, radius_km) values (gen_random_uuid(), '${user.id}', 'Plage', 43.67, -1.45, 25)`
		);
		const zones = async () =>
			(await sql.unsafe(
				`select id, name, kind, lat, lon, radius_km, min_level, kinds from zones where user_id = '${user.id}' order by created_at`
			)) as unknown as {
				id: string;
				name: string;
				kind: string;
				lat: number;
				lon: number;
				radius_km: number;
				min_level: string;
				kinds: string[];
			}[];
		const linked = async () =>
			(await sql.unsafe(`select zone_id from places where user_id = '${user.id}' and name = 'Plage'`))[0]
				.zone_id as string | null;

		await page.goto('/me/places');
		await expect(page.getByRole('button', { name: /^Alertes\s: non/ })).toBeVisible();
		expect(await zones()).toHaveLength(0);

		// On: a zone of the place's own point and radius, linked to it, with the levels a new zone starts from.
		await page.getByRole('button', { name: 'Alertes : non · Plage' }).click();
		await expect(page.locator('.status')).toHaveText('Les alertes de ce lieu sont activées.');
		await expect(page.getByRole('button', { name: 'Alertes : oui · Plage' })).toBeVisible();
		const [zone] = await zones();
		expect(zone).toMatchObject({
			name: 'Plage',
			kind: 'circle',
			lat: 43.67,
			lon: -1.45,
			radius_km: 25,
			min_level: 'YELLOW'
		});
		expect(zone.kinds).toContain('VIGILANCE');
		expect(await linked()).toBe(zone.id);
		// The account page lists it like any zone.
		await page.goto('/account');
		await expect(page.getByText('Plage').first()).toBeVisible();

		// Changing the radius of the place changes its zone; the question before a deletion says the alerts stop.
		await page.goto('/me/places');
		await page.setViewportSize({ width: 375, height: 812 });
		expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
		await page.setViewportSize({ width: 1280, height: 720 });
		await page.getByRole('button', { name: 'Modifier Plage' }).click();
		await page.getByLabel('Rayon regardé').selectOption('50');
		await page.getByRole('button', { name: 'Enregistrer' }).click();
		await expect(page.locator('.status')).toHaveText('Le lieu est modifié.');
		expect((await zones())[0]).toMatchObject({ id: zone.id, radius_km: 50 });
		await page.getByRole('button', { name: 'Supprimer Plage' }).click();
		await expect(page.getByText('ses alertes s’arrêtent')).toBeVisible();
		await page.getByRole('button', { name: 'Non, garder' }).click();

		// Another place with its alerts, deleted: its zone goes with it, the one of the first place stays.
		await sql.unsafe(`
			with z as (insert into zones (id, user_id, name, kind, lat, lon, radius_km, kinds, geom)
				values (gen_random_uuid(), '${user.id}', 'Port', 'circle', 43.68, -1.45, 25, '{VIGILANCE}',
					ST_Buffer(ST_SetSRID(ST_MakePoint(-1.45, 43.68), 4326)::geography, 25000)::geography(Polygon, 4326)) returning id)
			insert into places (id, user_id, name, kind, lat, lon, radius_km, zone_id, position)
			select gen_random_uuid(), '${user.id}', 'Port', 'place', 43.68, -1.45, 25, id, 9 from z`);
		await page.reload();
		await page.getByRole('button', { name: 'Supprimer Port' }).click();
		await page.getByRole('button', { name: 'Oui, supprimer' }).click();
		await expect(page.locator('.status')).toContainText('supprimé');
		await expect(page.getByRole('button', { name: 'Supprimer Port' })).toHaveCount(0);
		expect((await zones()).map((z) => z.id)).toEqual([zone.id]);

		// Off: the zone goes, the place stays.
		await page.getByRole('button', { name: 'Alertes : oui · Plage' }).click();
		await expect(page.locator('.status')).toHaveText('Les alertes de ce lieu sont coupées.');
		expect(await zones()).toHaveLength(0);
		expect(await linked()).toBeNull();

		// An account that already follows the most zones is told so, and nothing is half done.
		for (let i = 0; i < 10; i++)
			await sql.unsafe(`
				insert into zones (id, user_id, name, kind, lat, lon, radius_km, kinds, geom)
				values (gen_random_uuid(), '${user.id}', 'Z${i}', 'circle', ${40 + i}, 2, 25, '{VIGILANCE}',
					ST_Buffer(ST_SetSRID(ST_MakePoint(2, ${40 + i}), 4326)::geography, 25000)::geography(Polygon, 4326))`);
		await page.getByRole('button', { name: 'Alertes : non · Plage' }).click();
		await expect(page.getByRole('alert')).toContainText('suit déjà 10 zones');
		expect(await zones()).toHaveLength(10);
		expect(await linked()).toBeNull();
	} finally {
		await sql.end();
	}
});

test('the units and the language are kept in the account, and the cards of the page follow them', async ({
	page,
	context
}) => {
	await authenticator(page);
	const name = unique('Lou');
	await createAccount(page, name);

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [user] = await sql`select id from users where name = ${name}`;
		await seedZones(sql, user.id);

		// As the site always wrote it: °C and km/h.
		await page.goto('/me');
		await expect(page.getByText(/\d\s°C/).first()).toBeVisible({ timeout: 15_000 });
		await expect(page.getByText(/\d\skm\/h/).first()).toBeVisible();
		await expect(page.getByText(/\d\s°F/)).toHaveCount(0);

		// Settings: nothing changes until they are saved; then the cards, at once, and the site, in the language chosen.
		await page.getByText('Réglages', { exact: true }).click();
		await page.getByLabel('Température').selectOption('f');
		await page.getByLabel('Vent').selectOption('kn');
		await page.getByLabel('Langue').selectOption('en');
		await expect(page.getByText(/\d\s°F/)).toHaveCount(0);
		// The page is not reloaded: the site's code changes its language (and fetches the English texts first).
		await page.evaluate(() => ((window as unknown as { vigieStayed?: boolean }).vigieStayed = true));
		await page.getByRole('button', { name: 'Enregistrer les réglages' }).click();
		await expect(page.getByRole('link', { name: 'My page' })).toBeVisible();
		await expect(page.getByText('Settings saved.')).toBeVisible();
		expect(await page.evaluate(() => (window as unknown as { vigieStayed?: boolean }).vigieStayed)).toBe(
			true
		);
		await expect(page.getByText(/\d\s°F/).first()).toBeVisible({ timeout: 15_000 });
		// The first knots in the page may be a current in the sea details of a place, folded away: the one that is shown is meant.
		await expect(
			page
				.getByText(/\d\skn\b/)
				.filter({ visible: true })
				.first()
		).toBeVisible();
		await expect(page.getByText(/\d\s°C/)).toHaveCount(0);
		expect((await cookieNames(context)).includes('vigie-lang')).toBe(true);

		const [row] = await sql`select lang, prefs from users where id = ${user.id}`;
		expect(row.lang).toBe('en');
		expect(row.prefs).toEqual({ units: { temperature: 'f', wind: 'kn', height: 'm' } });

		// Read again from the account: a new visit, with the cookie of the language gone, still in °F.
		await page.reload();
		await expect(page.getByText(/\d\s°F/).first()).toBeVisible({ timeout: 15_000 });
		await expect(page.getByLabel('Temperature')).toHaveValue('f');
	} finally {
		await sql.end();
	}
});

test('the places of this browser are added to the account only when asked, and "Near me" offers a place to the page', async ({
	page
}) => {
	await authenticator(page);
	const name = unique('Eli');
	await createAccount(page, name);

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [user] = await sql`select id from users where name = ${name}`;
		const stored = async () =>
			(await sql`select name, lat, lon, radius_km from places where user_id = ${user.id} order by position`) as unknown as {
				name: string;
				lat: number;
				lon: number;
				radius_km: number;
			}[];

		// Places followed without an account sit in the browser; the site has seen none of them.
		// (set once: the script runs on every page, and must not put back what the page did not touch)
		await page.addInitScript(() => {
			if (localStorage.getItem('vigie-places') !== null) return;
			localStorage.setItem(
				'vigie-places',
				JSON.stringify([
					{ lat: 43.66, lon: -1.44, radiusKm: 50, name: 'Hossegor', profile: 'surf' },
					{ lat: 48.85, lon: 2.35, radiusKm: 25, name: null, profile: null },
					{ lat: 42.306, lon: 9.15, radiusKm: 10, name: 'Corte', profile: null }
				])
			);
		});
		let sent = 0;
		page.on('request', (r) => {
			if (r.method() === 'POST' && r.url().includes('/me/places')) sent++;
		});
		await page.goto('/me/places');
		await expect(
			page.getByRole('heading', { level: 2, name: 'Lieux suivis dans ce navigateur' })
		).toBeVisible();
		expect(sent).toBe(0);
		expect(await stored()).toHaveLength(0);

		// The person leaves one out and adds the others, with their first cards.
		await page.getByRole('checkbox', { name: /Corte/ }).uncheck();
		await page.getByRole('button', { name: 'Ajouter les lieux cochés (2)' }).click();
		await expect(page.locator('.status')).toHaveText('Lieux ajoutés à votre compte : 2.');
		expect((await stored()).map((p) => [p.name, p.lat, p.lon, p.radius_km])).toEqual([
			['Hossegor', 43.66, -1.44, 50],
			['48.850, 2.350', 48.85, 2.35, 25]
		]);
		const [{ blocks }] = await sql`select blocks from pages where user_id = ${user.id}`;
		expect(blocks).toHaveLength(6);
		// What was added is no longer offered; the one left out still is, and stays in the browser.
		await expect(page.getByRole('checkbox', { name: /Hossegor/ })).toHaveCount(0);
		await expect(page.getByRole('checkbox', { name: /Corte/ })).toBeVisible();
		expect(await page.evaluate(() => JSON.parse(localStorage.getItem('vigie-places') ?? '[]').length)).toBe(
			3
		);

		// "Near me" offers the place it shows to the page: the form opens with its point and radius.
		await page.goto('/near#42.306,9.15,10');
		await page.getByRole('link', { name: 'Ajouter à ma page' }).click();
		await expect(page).toHaveURL(/\/me\/places#42\.306,9\.15,10$/);
		await expect(page.getByRole('heading', { level: 2, name: 'Nouveau lieu' })).toBeVisible();
		await expect(page.locator('#picked')).toContainText('42.31, 9.15');
		await expect(page.getByLabel('Rayon regardé')).toHaveValue('10');
		await page.getByLabel('Nom du lieu').fill('Mon village');
		await page.getByRole('button', { name: 'Enregistrer' }).click();
		await expect(page.locator('.status')).toHaveText('Le lieu est ajouté.');
		expect((await stored()).at(-1)).toMatchObject({
			name: 'Mon village',
			lat: 42.31,
			lon: 9.15,
			radius_km: 10
		});
	} finally {
		await sql.end();
	}
});

test('a recovery invitation adds a passkey to an account; the last one cannot be removed', async ({
	page,
	browser
}) => {
	await authenticator(page);
	const name = unique('Sacha');
	await createAccount(page, name);
	await expect(page.getByRole('button', { name: 'Retirer' })).toHaveCount(0);

	const sql = postgres(DATABASE_URL, { max: 1 });
	const [user] = await sql`select id from users where name = ${name}`;
	await sql.end();
	const listed = execFileSync(process.execPath, ['scripts/invite.mjs', '--list'], {
		env: { ...process.env, DATABASE_URL, ORIGIN: SITE },
		encoding: 'utf-8'
	});
	expect(listed).toContain(`${user.id}  ${name}`);

	// Another device, with no passkey yet.
	const other = await browser.newContext();
	await offlineBasemap(other);
	await forwardedProto(other);
	const phone = await other.newPage();
	await authenticator(phone);
	await phone.goto(invite('--recover', user.id, 'new phone'));
	await expect(phone.getByRole('heading', { level: 1 })).toHaveText(
		`Ajouter une passkey au compte « ${name} »`
	);
	await phone.getByRole('button', { name: 'Ajouter une passkey sur cet appareil' }).click();
	await expect(phone).toHaveURL(/\/account$/);
	await expect(phone.locator('.keys li')).toHaveCount(2);
	await phone.getByRole('button', { name: 'Retirer' }).first().click();
	await expect(phone.getByText('Passkey retirée.')).toBeVisible();
	await expect(phone.locator('.keys li')).toHaveCount(1);
	await expect(phone.getByRole('button', { name: 'Retirer' })).toHaveCount(0);
	await other.close();
});

test('a code by e-mail opens an account, which offers a passkey and asks for recovery codes, and signs in again', async ({
	page
}) => {
	await authenticator(page);
	const email = `noor-${randomBytes(3).toString('hex')}@exemple.fr`;
	const name = unique('Noor');
	await page.goto('/login');
	await expect(
		page.getByRole('heading', { level: 1, name: 'Se connecter ou créer un compte' })
	).toBeVisible();
	await expect(page.getByRole('link', { name: 'Continuer avec Google' })).toBeVisible();
	await expect(page.getByText('Pas encore de compte ? Il se crée tout seul la première fois.')).toBeVisible();
	await page.getByLabel('Adresse e-mail').fill(email.toUpperCase());
	await page.getByRole('button', { name: 'Recevoir un code' }).click();
	await expect(page.getByRole('heading', { level: 1, name: 'Votre code' })).toBeVisible();
	await expect(page.getByText(email)).toBeVisible();
	const code = await codeSentTo(email);

	// A wrong code says how many tries are left and is cleared, and the wait before another code goes on (the page is
	// drawn anew after each answer); the right one, typed, is sent by itself.
	const waitLeft = async () =>
		Number((await page.locator('form.again').textContent())?.match(/dans (\d+) s/)?.[1] ?? Number.NaN);
	await expect.poll(waitLeft).toBeLessThan(44);
	const before = await waitLeft();
	const field = page.getByLabel('Code à 6 chiffres reçu par e-mail');
	await field.fill(code === '000000' ? '111111' : '000000');
	await expect(page.getByText('Ce n’est pas le bon code. Essais restants : 4.')).toBeVisible();
	await expect(field).toHaveValue('');
	expect(await waitLeft()).toBeLessThanOrEqual(before);
	await field.fill(code);

	// A new account: the welcome, a name, a passkey offered.
	await expect(page).toHaveURL(/\/account\?welcome$/);
	await expect(page.getByRole('heading', { level: 1, name: 'Bienvenue sur Vigie' })).toBeVisible();
	await expect(page.getByText('Votre compte est créé.')).toBeVisible();
	await page.getByLabel('Comment vous appeler ?').fill(name);
	await page.getByRole('button', { name: 'Enregistrer' }).click();
	await expect(page.getByText('C’est noté.')).toBeVisible();
	await page.getByRole('button', { name: 'Ajouter une passkey' }).click();
	await expect(page).toHaveURL(/\/account$/);
	await expect(page.getByRole('heading', { level: 1, name })).toBeVisible();
	await expect(page.locator('#email').getByText(email)).toBeVisible();
	await expect(page.locator('.keys li')).toHaveCount(1);
	// The account has an address to sign in with: its only passkey may go.
	await expect(page.getByRole('button', { name: 'Retirer' })).toHaveCount(1);

	// A new account has no recovery code, and the page says what that costs.
	const recovery = page.locator('#recovery');
	await expect(recovery.getByText('Vous n’avez aucun code de secours')).toBeVisible();
	await recovery.getByRole('button', { name: 'Faire mes codes de secours' }).click();
	await expect(recovery.getByText('ils ne seront plus affichés')).toBeVisible();
	await expect(recovery.locator('.codes code')).toHaveCount(8);
	await page.reload();
	await expect(recovery.locator('.codes code')).toHaveCount(0);
	await expect(recovery.getByText('Codes de secours encore valables : 8 sur 8.')).toBeVisible();

	// Signed out, the same address finds the same account, with no welcome.
	await page.getByRole('button', { name: 'Se déconnecter' }).click();
	await signInByCode(page, email);
	await expect(page).toHaveURL(/\/account$/);
	await expect(page.getByRole('heading', { level: 1, name })).toBeVisible();

	// The old form of a name and a passkey alone leads to the sign-in page.
	await page.getByRole('button', { name: 'Se déconnecter' }).click();
	await page.goto('/join');
	await expect(page).toHaveURL(/\/login$/);
});

test('continue with Google opens an account, finds it again, and meets the one of a code; a refusal is said', async ({
	page
}) => {
	// Google's way back and the site's own redirects after it are redirects, which a route does not see: the header
	// goes on every request of this test instead (this page loads no map tile, which it would make cross-origin).
	await page.context().setExtraHTTPHeaders(PROXY);
	const email = `leo-${randomBytes(3).toString('hex')}@gmail.com`;
	const google = async (answer: 'Continuer' | 'Refuser') => {
		await page.goto('/login');
		await page.getByRole('link', { name: 'Continuer avec Google' }).click();
		await expect(page.getByRole('heading', { name: 'Google (tests)' })).toBeVisible();
		await page.getByLabel('Adresse du compte Google').fill(email);
		await page.getByRole('button', { name: answer }).click();
	};

	await google('Refuser');
	await expect(page).toHaveURL(/\/login\?error=cancelled$/);
	await expect(page.getByText('Connexion avec Google annulée.')).toBeVisible();

	await google('Continuer');
	await expect(page).toHaveURL(/\/account\?welcome=google$/);
	await expect(page.getByText('Votre compte est créé avec votre compte Google.')).toBeVisible();
	await page.getByRole('link', { name: 'Plus tard' }).click();
	await expect(page).toHaveURL(/\/account$/);
	await expect(page.locator('#email').getByText(email)).toBeVisible();
	await expect(page.getByText('Aucune passkey pour le moment')).toBeVisible();
	// The cookie of the sign-in is gone; only the session is left.
	expect(await cookieNames(page.context())).not.toContain('vigie-google');

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [user] = await sql`select id from users where email = ${email}`;
		const [link] = await sql`select provider, user_id from identities where email = ${email}`;
		expect(link).toMatchObject({ provider: 'google', user_id: user.id });
	} finally {
		await sql.end();
	}

	// Signed out: Google finds the account at once, and a code to the same address finds the same one.
	await page.getByRole('button', { name: 'Se déconnecter' }).click();
	await google('Continuer');
	await expect(page).toHaveURL(/\/account$/);
	const name = await page.getByRole('heading', { level: 1 }).textContent();
	await page.getByRole('button', { name: 'Se déconnecter' }).click();
	await signInByCode(page, email);
	await expect(page).toHaveURL(/\/account$/);
	await expect(page.getByRole('heading', { level: 1 })).toHaveText(name ?? '');
});

test('an account opened by an invitation adds an address by a code, and its last passkey may then go', async ({
	page
}) => {
	await authenticator(page);
	const name = unique('Inès');
	await createAccount(page, name);
	const section = page.locator('#email');
	await expect(section.getByText('Pas encore d’adresse')).toBeVisible();
	await expect(page.getByRole('button', { name: 'Retirer' })).toHaveCount(0);
	const email = `ines-${randomBytes(3).toString('hex')}@exemple.fr`;
	await section.getByLabel('Adresse à ajouter').fill(email);
	await section.getByRole('button', { name: 'Recevoir un code' }).click();
	await expect(section.getByText(email)).toBeVisible();
	await section.getByLabel('Code à 6 chiffres reçu par e-mail').fill(await codeSentTo(email));
	await section.getByRole('button', { name: 'Valider l’adresse' }).click();
	await expect(section.getByText('Adresse enregistrée.')).toBeVisible();
	await expect(page.getByRole('main').getByText(email).first()).toBeVisible();
	await expect(page.getByRole('button', { name: 'Retirer' })).toHaveCount(1);
});

test('a recovery code adds a passkey to an account once, and a wrong one tells nothing', async ({
	page,
	browser
}) => {
	await authenticator(page);
	const name = unique('Jules');
	await createAccount(page, name);
	await page.getByRole('button', { name: 'Faire mes codes de secours' }).click();
	await expect(page.locator('#recovery .codes code')).toHaveCount(8);
	const codes = await page.locator('#recovery .codes code').allTextContents();
	expect(codes).toHaveLength(8);
	expect(codes[0]).toMatch(/^[0-9A-Z]{5}(-[0-9A-Z]{5}){3}$/);

	// Another device with no passkey and no session: the sign-in page leads to the recovery page.
	const other = await browser.newContext();
	await offlineBasemap(other);
	await forwardedProto(other);
	const phone = await other.newPage();
	await authenticator(phone);
	await phone.goto('/login');
	await phone.getByRole('link', { name: 'Utiliser un code de secours' }).click();
	await expect(phone).toHaveURL(/\/recover$/);

	// A wrong code and a badly written one get the same answer.
	await phone.getByLabel('Code de secours').fill('AAAAA-AAAAA-AAAAA-AAAAA');
	await phone.getByRole('button', { name: 'Utiliser ce code' }).click();
	await expect(phone.getByText('Ce code n’est pas valable : il est faux, ou il a déjà servi.')).toBeVisible();
	await phone.getByLabel('Code de secours').fill('pas un code');
	await phone.getByRole('button', { name: 'Utiliser ce code' }).click();
	await expect(phone.getByText('Ce code n’est pas valable : il est faux, ou il a déjà servi.')).toBeVisible();

	// A good one, typed the way a person writes it down (lower case, spaces), adds a passkey to the account.
	await phone.getByLabel('Code de secours').fill(codes[3].toLowerCase().replaceAll('-', ' '));
	await phone.getByRole('button', { name: 'Utiliser ce code' }).click();
	await expect(phone).toHaveURL(/\/join\/[A-Za-z0-9_-]{16,64}$/);
	await expect(phone.getByRole('heading', { level: 1 })).toHaveText(
		`Ajouter une passkey au compte « ${name} »`
	);
	await phone.getByRole('button', { name: 'Ajouter une passkey sur cet appareil' }).click();
	await expect(phone).toHaveURL(/\/account$/);
	await expect(phone.locator('.keys li')).toHaveCount(2);
	await expect(phone.getByText('Codes de secours encore valables : 7 sur 8.')).toBeVisible();

	// The same code does not work twice.
	const third = await browser.newContext();
	await offlineBasemap(third);
	await forwardedProto(third);
	const again = await third.newPage();
	await again.goto('/recover');
	await again.getByLabel('Code de secours').fill(codes[3]);
	await again.getByRole('button', { name: 'Utiliser ce code' }).click();
	await expect(again.getByText('Ce code n’est pas valable : il est faux, ou il a déjà servi.')).toBeVisible();
	await third.close();
	await other.close();
});

test('without an account: sign-in page, invalid invitation, links, and no cross-site call', async ({
	page,
	request
}) => {
	await page.goto('/account');
	await expect(page).toHaveURL(/\/login$/);
	// This server is open: the one door signs in or opens an account, and keeps a way back for a lost passkey.
	await expect(
		page.getByRole('heading', { level: 1, name: 'Se connecter ou créer un compte' })
	).toBeVisible();
	await expect(page.getByRole('button', { name: 'Recevoir un code' })).toBeVisible();
	await expect(page.getByRole('button', { name: 'Se connecter avec une passkey' })).toBeVisible();
	await expect(page.getByRole('link', { name: 'Utiliser un code de secours' })).toBeVisible();
	await expect(page.getByRole('link', { name: 'Compte', exact: true })).toBeVisible();

	await page.goto('/join/AAAAAAAAAAAAAAAAAAAAAAAA');
	await expect(page.getByText('Cette invitation n’est plus valable')).toBeVisible();

	await page.goto('/privacy');
	await expect(page.getByRole('heading', { level: 1, name: 'Confidentialité' })).toBeVisible();
	await expect(page.getByText(/Pas de mot de passe, pas d'adresse IP dans la base/)).toBeVisible();
	await expect(page.getByText(/Le site ne demande rien d'autre à Google/)).toBeVisible();
	// The accounts are copied outside the server, encrypted: the page names where, in its two places and languages. Its
	// contact and the one of the about page are an address that somebody without any account can write to.
	const contact = 'vigie@auxfilsdesidees.fr'; // vie-privee-ok
	for (const [lang, copy] of [
		['en', /encrypted copy.*Google Drive/],
		['fr', /copie chiffrée.*Google Drive/]
	] as const) {
		await page.goto(`/privacy?lang=${lang}`);
		await expect(page.getByText(copy)).toHaveCount(2);
		for (const path of ['/privacy', '/about']) {
			await page.goto(`${path}?lang=${lang}`);
			await expect(page.getByRole('link', { name: contact })).toHaveAttribute('href', `mailto:${contact}`);
		}
	}

	const crossSite = await request.post('/account/passkey/login-options', {
		data: {},
		headers: { origin: 'https://example.org' }
	});
	expect(crossSite.status()).toBe(403);
	// ORIGIN is the site's address, whatever the proxy's headers say: a wrong scheme there does not lock visitors out.
	const wrongScheme = await request.post('/account/passkey/login-options', {
		data: {},
		headers: { origin: SITE, 'x-forwarded-proto': 'https' }
	});
	expect(wrongScheme.status()).toBe(200);
	expect((await request.get('/account/export.json')).status()).toBe(401);
});

test('the account page fits a phone', async ({ page }) => {
	await page.setViewportSize({ width: 412, height: 915 });
	await authenticator(page);
	await createAccount(page, unique('Alix'));
	const overflow = await page.evaluate(
		() => document.documentElement.scrollWidth - document.documentElement.clientWidth
	);
	expect(overflow).toBeLessThanOrEqual(0);
	await expect(page.getByRole('button', { name: 'Ajouter une passkey sur cet appareil' })).toBeVisible();
});

test('zones: a place from near me, a country, a drawn zone; checked, exported, deleted', async ({ page }) => {
	await authenticator(page);
	const name = unique('Lou');
	await createAccount(page, name);

	// A place and a radius, from "near me" (Corte, 25 km).
	await page.goto('/near#42.306,9.15,25');
	await page.getByRole('link', { name: 'Surveiller cet endroit (25 km) dans mon compte' }).click();
	await expect(page).toHaveURL(/\/account\/zones\/new#42\.306,9\.15,25$/);
	await expect(page.getByText('Endroit choisi : 42.306, 9.150')).toBeVisible();
	await page.getByLabel('Nom de la zone').fill('Corte');
	await page.getByLabel('Niveau le plus bas').selectOption('ORANGE');
	await page.getByRole('button', { name: 'Enregistrer la zone' }).click();
	await expect(page).toHaveURL(/\/account#zones$/);
	// The account keeps the centre to 0.01° (about 1 km, migration 022), not the point chosen.
	await expect(page.locator('.zones li').filter({ hasText: 'Corte' })).toContainText(
		'25 km autour de 42.310, 9.150'
	);
	await expect(page.locator('.zones li').filter({ hasText: 'Corte' })).toContainText('Orange et plus');

	// A country, from its page.
	await page.goto('/country/fr');
	await page.getByRole('link', { name: 'Surveiller ce pays dans mon compte' }).click();
	await expect(page.getByLabel('Nom de la zone')).toHaveValue('France');
	await page.getByRole('button', { name: 'Enregistrer la zone' }).click();
	await expect(page.locator('.zones li').filter({ hasText: 'Pays : France' })).toBeVisible();

	// A drawn zone: clicks on the map, framed on Corte. A zone that crosses itself is refused.
	async function draw(points: [number, number][]) {
		await page.goto('/account');
		await page.goto('/account/zones/new#42.306,9.15,25');
		await page.getByRole('button', { name: 'Une zone dessinée' }).click();
		await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
		const canvas = page.locator('.maplibregl-canvas');
		const box = (await canvas.boundingBox())!;
		for (const [x, y] of points) await canvas.click({ position: { x: box.width * x, y: box.height * y } });
		await expect(page.getByText(`${points.length} coins`)).toBeVisible();
	}
	await draw([
		[0.3, 0.3],
		[0.7, 0.7],
		[0.7, 0.3],
		[0.3, 0.7]
	]);
	await page.getByLabel('Nom de la zone').fill('Croisée');
	await page.getByRole('button', { name: 'Enregistrer la zone' }).click();
	await expect(page.getByText('La zone dessinée se croise elle-même')).toBeVisible();

	await draw([
		[0.3, 0.3],
		[0.7, 0.3],
		[0.5, 0.7]
	]);
	await page.getByLabel('Nom de la zone').fill('Triangle');
	await page.getByRole('button', { name: 'Enregistrer la zone' }).click();
	const triangle = page.locator('.zones li').filter({ hasText: 'Triangle' });
	// Kept as the cells of 0.01° it covers: described by its surface, not by its corners.
	await expect(triangle).toContainText(/Zone dessinée, [\d\s\u202f,]+ km²/);
	await triangle.getByRole('link', { name: 'Voir' }).click();
	await expect(page.getByRole('heading', { level: 1, name: 'Triangle' })).toBeVisible();

	// The circle is a real surface: about π × 25² km².
	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [circle] = await sql`
			select ST_Area(z.geom) / 1e6 as km2 from zones z join users u on u.id = z.user_id
			where u.name = ${name} and z.kind = 'circle'`;
		expect(Number(circle.km2)).toBeGreaterThan(Math.PI * 625 * 0.98);
		expect(Number(circle.km2)).toBeLessThan(Math.PI * 625 * 1.02);

		const exported = await (await page.request.get('/account/export.json')).json();
		expect(exported.zones.map((z: { name: string }) => z.name).sort()).toEqual([
			'Corte',
			'France',
			'Triangle'
		]);

		await page.goto('/account');
		await page
			.locator('.zones li')
			.filter({ hasText: 'France' })
			.getByRole('button', { name: 'Supprimer' })
			.click();
		await expect(page.getByText('Zone supprimée.')).toBeVisible();
		await expect(page.locator('.zones li')).toHaveCount(2);

		// Deleting the account deletes its zones.
		const [user] = await sql`select id from users where name = ${name}`;
		await page.getByLabel('Je veux supprimer mon compte').check();
		await page.getByRole('button', { name: 'Supprimer le compte' }).click();
		await expect(page).toHaveURL(/\/login\?deleted=1$/);
		const [{ n }] = await sql`select count(*)::int as n from zones where user_id = ${user.id}`;
		expect(n).toBe(0);
	} finally {
		await sql.end();
	}
});

// MapLibre held back until the drawn zone is chosen, as on a slow phone: the map still opens on the place of the
// address, and a zone drawn there is not refused as too large. The site's service worker serves its own files
// from its cache, out of reach of page.route: it is blocked here. The page asks for MapLibre once it is running
// (its buttons answer); its load event may wait for the held stylesheet, so it is not waited for.
test.describe(() => {
	test.use({ serviceWorkers: 'block' });
	test('zones: a drawn zone chosen before the map has loaded is drawn on the place of the address', async ({
		page
	}) => {
		await authenticator(page);
		await createAccount(page, unique('Noa'));
		const MAPLIBRE_CSS = '**/maplibre-gl.*.css';
		let release = () => {};
		const held = new Promise<void>((resolve) => (release = resolve));
		await page.route(MAPLIBRE_CSS, (route) => held.then(() => route.fallback()));
		const asked = page.waitForRequest(MAPLIBRE_CSS);
		await page.goto('/account/zones/new#42.306,9.15,25', { waitUntil: 'commit' });
		await asked;
		await page.getByRole('button', { name: 'Une zone dessinée' }).click();
		await expect(page.getByRole('button', { name: 'Une zone dessinée' })).toHaveAttribute(
			'aria-pressed',
			'true'
		);
		release();
		await expect(page.locator('.wrap[data-ready]')).toBeVisible({ timeout: 15_000 });
		const canvas = page.locator('.maplibregl-canvas');
		const box = (await canvas.boundingBox())!;
		for (const [x, y] of [
			[0.3, 0.3],
			[0.7, 0.3],
			[0.5, 0.7]
		])
			await canvas.click({ position: { x: box.width * x, y: box.height * y } });
		await expect(page.getByText('3 coins')).toBeVisible();
		await page.getByLabel('Nom de la zone').fill('Triangle');
		await page.getByRole('button', { name: 'Enregistrer la zone' }).click();
		await expect(page.locator('.zones li').filter({ hasText: 'Triangle' })).toContainText(
			/Zone dessinée, [\d\s\u202f,]+ km²/
		);
	});
});

test('a place of the account keeps its profile, and near me offers it once signed in', async ({
	page,
	request
}) => {
	await authenticator(page);
	const name = unique('Noa');
	await createAccount(page, name);

	// From near me with a profile: the new zone takes it.
	await page.goto('/near#43.483,-1.559,50,surf');
	await page.getByRole('link', { name: 'Surveiller cet endroit (50 km) dans mon compte' }).click();
	await expect(page).toHaveURL(/\/account\/zones\/new#43\.483,-1\.559,50,surf$/);
	await expect(page.getByLabel(/^Profil, pour l’ordre des cartes/)).toHaveValue('surf');
	await page.getByLabel('Nom de la zone').fill('Côte');
	await page.getByRole('button', { name: 'Enregistrer la zone' }).click();
	await expect(page).toHaveURL(/\/account#zones$/);
	const zone = page.locator('.zones li').filter({ hasText: 'Côte' });
	await expect(zone).toContainText('profil Surf');
	// The account keeps its centre to 0.01° (migration 022).
	await expect(zone.getByRole('link', { name: 'Voir' })).toHaveAttribute('href', '/near#43.48,-1.56,50,surf');

	// Near me lists it under the account; a new profile chosen there is kept in the account.
	await page.goto('/near');
	const places = page.getByRole('navigation', { name: 'Mes lieux' });
	await expect(places.getByText('Mon compte')).toBeVisible();
	await places.getByRole('link', { name: 'Côte' }).click();
	await expect(page).toHaveURL(/#43\.48,-1\.56,50,surf$/);
	await expect(page.getByRole('heading', { level: 1, name: 'Côte' })).toBeVisible();
	await expect(page.getByText(/Ce lieu est une zone de votre compte/)).toBeVisible();
	await expect(page.getByRole('link', { name: /Surveiller cet endroit/ })).toHaveCount(0);
	await expect(page.getByRole('button', { name: 'Suivre ce lieu' })).toHaveCount(0);
	const saved = page.waitForResponse(
		(r) => r.url().endsWith('/account/places.json') && r.request().method() === 'POST'
	);
	await openSettings(page);
	await page.getByLabel('Profil').selectOption('sky');
	expect((await saved).status()).toBe(200);
	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [row] = await sql`
			select z.profile from zones z join users u on u.id = z.user_id where u.name = ${name}`;
		expect(row.profile).toBe('sky');
	} finally {
		await sql.end();
	}

	// The answer is private; without a session it is an empty list, not an error.
	const mine = await page.request.get('/account/places.json');
	expect(mine.headers()['cache-control']).toBe('private, no-store');
	expect((await mine.json()).places).toMatchObject([{ name: 'Côte', radiusKm: 50, profile: 'sky' }]);
	const anonymous = await request.get(`${SITE}/account/places.json`);
	expect(anonymous.status()).toBe(200);
	expect(await anonymous.json()).toEqual({ signedIn: false, places: [], kept: [] });
	expect(
		(await request.post(`${SITE}/account/places.json`, { data: { id: 'x', profile: null } })).status()
	).toBe(401);
});

/** A device as a browser would give it to the site, its push service being e2e/mock-push.mjs. */
function device(label: string) {
	const ecdh = createECDH('prime256v1');
	ecdh.generateKeys();
	const auth = randomBytes(16).toString('base64url');
	const endpoint = `${PUSH}/push/${label}-${randomBytes(4).toString('hex')}`;
	return {
		ecdh,
		auth,
		endpoint,
		subscription: { endpoint, keys: { p256dh: ecdh.getPublicKey('base64url'), auth } }
	};
}

type Received = { path: string; headers: Record<string, string>; body: string };

async function received(page: Page, endpoint: string): Promise<Received[]> {
	const all = (await (await page.request.get(`${PUSH}/received`)).json()) as Received[];
	return all.filter((r) => `${PUSH}${r.path}` === endpoint);
}

function decrypt(dev: ReturnType<typeof device>, r: Received) {
	const plain = ece.decrypt(Buffer.from(r.body, 'base64'), {
		version: 'aes128gcm',
		privateKey: dev.ecdh,
		authSecret: dev.auth
	});
	return JSON.parse(plain.toString('utf-8')) as { title: string; body: string; url: string; tag: string };
}

test('notifications: a device, a test, the alerts of a zone, quiet hours, history', async ({ page }) => {
	await authenticator(page);
	const name = unique('Noa');
	await createAccount(page, name);
	const push = (body: unknown, origin = SITE) =>
		page.request.post('/account/push', { data: body, headers: { origin, ...PROXY } });

	// A zone: France, red only (one red warning in the recorded answers).
	await page.goto('/country/fr');
	await page.getByRole('link', { name: 'Surveiller ce pays dans mon compte' }).click();
	await page.getByLabel('Niveau le plus bas').selectOption('RED');
	await page.getByRole('button', { name: 'Enregistrer la zone' }).click();
	await expect(page.locator('.zones li').filter({ hasText: 'Pays : France' })).toBeVisible();

	// Only the site's own pages, and only a known push service (or the test's).
	expect((await push({ action: 'status', endpoint: PUSH }, 'https://elsewhere.example')).status()).toBe(403);
	const stranger = device('x');
	stranger.subscription.endpoint = 'https://example.com/push/1';
	expect((await push({ action: 'subscribe', subscription: stranger.subscription })).status()).toBe(400);

	// A device: listed by its service only, and a test notification reaches it, encrypted for it.
	const phone = device('phone');
	const subscribed = await push({
		action: 'subscribe',
		subscription: phone.subscription,
		timeZone: 'Europe/Paris'
	});
	expect(subscribed.ok()).toBe(true);
	await page.goto('/account');
	await expect(page.locator('#notifications .keys li')).toHaveCount(1);
	await expect(page.locator('#notifications .keys li')).toContainText('Par 127.0.0.1, ajouté le');
	expect(await (await push({ action: 'test', endpoint: phone.endpoint })).json()).toEqual({
		sent: 1,
		failed: 0
	});
	const [first] = await received(page, phone.endpoint);
	expect(first.headers.ttl).toBe('86400');
	expect(first.headers.urgency).toBe('high');
	expect(first.headers['content-encoding']).toBe('aes128gcm');
	expect(first.headers.authorization).toMatch(/^vapid t=.+, k=.+/);
	expect(decrypt(phone, first)).toEqual({
		title: 'Vigie · notification d’essai',
		body: 'Les alertes de vos zones arriveront comme celle-ci.',
		url: '/account',
		tag: 'test'
	});

	// A device that unsubscribed (410) is forgotten.
	const old = device('gone');
	await push({ action: 'subscribe', subscription: old.subscription });
	expect(await (await push({ action: 'test', endpoint: old.endpoint })).json()).toEqual({
		sent: 0,
		failed: 1
	});

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [user] = await sql`select id from users where name = ${name}`;
		const devices = await sql`select endpoint from push_subscriptions where user_id = ${user.id}`;
		expect(devices.map((d) => d.endpoint)).toEqual([phone.endpoint]);

		// The first comparison of the zone is its baseline: what is in force is kept, not sent.
		const baselineDone = async () =>
			(await sql`select baseline_done from zones where user_id = ${user.id}`)[0]?.baseline_done;
		await expect.poll(baselineDone, { timeout: 20_000 }).toBe(true);
		const baseline = await sql`select outcome, level from zone_alerts where user_id = ${user.id}`;
		expect(baseline.length).toBeGreaterThan(0);
		expect(baseline.every((a) => a.outcome === 'baseline' && a.level === 'RED')).toBe(true);
		expect(await received(page, phone.endpoint)).toHaveLength(1);
		await page.goto('/account');
		await expect(page.locator('.history li').first()).toContainText('déjà en cours à la création de la zone');

		// An alert the zone was not told about yet (here, by forgetting the baseline) is sent once.
		await sql`delete from zone_alerts where user_id = ${user.id}`;
		const count = async () => (await received(page, phone.endpoint)).length;
		await expect.poll(count, { timeout: 20_000 }).toBe(1 + baseline.length);
		const alert = decrypt(phone, (await received(page, phone.endpoint))[1]);
		expect(alert.title).toMatch(/^Rouge · /);
		expect(alert.body).toBe('Vigilance officielle · France');
		expect(alert.url).toMatch(/^\//);
		const outcomes = async () =>
			(await sql`select outcome from zone_alerts where user_id = ${user.id}`).map((a) => a.outcome);
		await expect.poll(outcomes).toEqual(baseline.map(() => 'sent'));
		await page.goto('/account');
		await expect(page.locator('.history li').first()).toContainText('envoyée');

		// Not twice: the next runs find nothing new.
		await page.waitForTimeout(6_000);
		expect(await count()).toBe(1 + baseline.length);

		// Quiet hours, then the export, then removing the device.
		await page.getByLabel('Heures calmes : de 22 h à 7 h, seulement les alertes rouges').check();
		await page.getByRole('button', { name: 'Enregistrer', exact: true }).click();
		await expect(page.getByText('Enregistré.')).toBeVisible();
		const [settings] = await sql`select quiet_hours, time_zone from users where id = ${user.id}`;
		expect({ ...settings }).toEqual({ quiet_hours: true, time_zone: 'Europe/Paris' });

		const exported = await (await page.request.get('/account/export.json')).json();
		expect(exported.notification_devices).toHaveLength(1);
		expect(exported.zone_alerts).toHaveLength(baseline.length);

		// The history forgets an alert after 30 days, but not one still in force: it would be told again.
		await sql`update zone_alerts set matched_at = now() - interval '40 days' where user_id = ${user.id}`;
		await sql`
			insert into zone_alerts (user_id, zone_id, alert_key, kind, level, title, url, outcome, matched_at)
			select user_id, zone_id, 'w:FR:ended', kind, level, title, url, outcome, matched_at
			from zone_alerts where user_id = ${user.id} limit 1`;
		const keys = async () =>
			(await sql`select alert_key from zone_alerts where user_id = ${user.id}`).map((a) => a.alert_key);
		await expect.poll(async () => (await keys()).includes('w:FR:ended'), { timeout: 20_000 }).toBe(false);
		expect(await keys()).toHaveLength(baseline.length);
		expect(await count()).toBe(1 + baseline.length);

		await page.locator('#notifications .keys li').getByRole('button', { name: 'Retirer' }).click();
		await expect(page.getByText('Aucun appareil pour l’instant.')).toBeVisible();
	} finally {
		await sql.end();
	}
});

test('the Android app: a device by its token, a test through FCM, forgotten when gone', async ({ page }) => {
	await authenticator(page);
	const name = unique('Lou');
	await createAccount(page, name);
	const push = (body: unknown) =>
		page.request.post('/account/push', { data: body, headers: { origin: SITE, ...PROXY } });
	const token = `e2e:APA91b${randomBytes(48).toString('base64url')}`;

	expect((await push({ action: 'register', token: 'not a token' })).status()).toBe(400);
	expect((await push({ action: 'register', token, timeZone: 'Europe/Paris' })).ok()).toBe(true);
	expect(await (await push({ action: 'status', token })).json()).toEqual({ id: expect.any(String) });
	await page.goto('/account');
	await expect(page.locator('#notifications .keys li')).toContainText('Appli Android, ajoutée le');

	// The test notification goes to FCM: shown by Android, its page in data, on the channel of the other alerts.
	expect(await (await push({ action: 'test', token })).json()).toEqual({ sent: 1, failed: 0 });
	const all = (await (await page.request.get(`${PUSH}/received`)).json()) as Received[];
	const mine = all.filter((r) => r.path === `/fcm/${token}`);
	expect(mine).toHaveLength(1);
	expect(mine[0].headers.authorization).toBe('Bearer mock-access-token');
	const { message } = JSON.parse(Buffer.from(mine[0].body, 'base64').toString('utf-8'));
	expect(message).toEqual({
		token,
		notification: {
			title: 'Vigie · notification d’essai',
			body: 'Les alertes de vos zones arriveront comme celle-ci.'
		},
		data: { url: '/account', tag: 'test' },
		android: {
			ttl: '86400s',
			priority: 'HIGH',
			collapse_key: 'test',
			notification: { tag: 'test', channel_id: 'vigie-alerts' }
		}
	});

	// A token FCM no longer knows (404, UNREGISTERED) is forgotten; the other device stays.
	const old = `gone:APA91b${randomBytes(48).toString('base64url')}`;
	await push({ action: 'register', token: old });
	expect(await (await push({ action: 'test', token: old })).json()).toEqual({ sent: 0, failed: 1 });
	expect(await (await push({ action: 'status', token: old })).json()).toEqual({ id: null });

	const exported = await (await page.request.get('/account/export.json')).json();
	expect(exported.notification_devices.map((d: { fcm_token: string }) => d.fcm_token)).toEqual([token]);

	// An account has 10 tests an hour, whatever the device: two are used above.
	for (let i = 0; i < 8; i++) expect((await push({ action: 'test', token })).status()).toBe(200);
	expect((await push({ action: 'test', token })).status()).toBe(429);

	expect((await push({ action: 'unsubscribe', token })).ok()).toBe(true);
	await page.goto('/account');
	await expect(page.getByText('Aucun appareil pour l’instant.')).toBeVisible();
});

test('"My page" on a screen: a private link is made and shown once, opens the page without a sign-in, and is revoked', async ({
	page,
	browser
}) => {
	await authenticator(page);
	const name = unique('Lou');
	await createAccount(page, name);
	await page.goto('/me');

	// Made from the section of the page; the address is shown once, with this site's origin.
	await page.locator('#links summary').click();
	await page.getByLabel('Nom du lien, pour le reconnaître').fill('Salon');
	await page.getByRole('button', { name: 'Faire un lien' }).click();
	const field = page.getByLabel('Adresse de l’écran');
	await expect(field).toBeVisible();
	const address = await field.inputValue();
	expect(address).toMatch(new RegExp(`^${SITE}/tv/p/[A-Za-z0-9_-]{32}$`));
	await expect(page.getByText('Il ne sera plus affiché')).toBeVisible();
	const secret = address.split('/').pop()!;

	// Gone with the next load: the list names the link, never the address.
	await page.reload();
	await page.locator('#links summary').click();
	await expect(field).toHaveCount(0);
	await expect(page.locator('#links li strong')).toHaveText('Salon');
	await expect(page.locator('#links li')).toContainText('Jamais ouvert');
	expect(await page.content()).not.toContain(secret);

	// Whoever holds the address sees the page with no account and no cookie, and not the name of the account.
	const anonymous = await browser.newContext();
	await offlineBasemap(anonymous);
	try {
		const open = await anonymous.request.get(address);
		expect(open.status()).toBe(200);
		expect(await open.text()).not.toContain(name);
	} finally {
		await anonymous.close();
	}
	await page.reload();
	await page.locator('#links summary').click();
	await expect(page.locator('#links li')).toContainText('Dernière ouverture');
	await expect(page.locator('#links li')).not.toContainText('Jamais ouvert');

	// Revoked after a question; the same address then answers like any other 404.
	await page.getByRole('button', { name: 'Révoquer Salon' }).click();
	await expect(page.getByText('Révoquer « Salon » ?')).toBeVisible();
	await page.getByRole('button', { name: 'Non, garder' }).click();
	await expect(page.locator('#links li strong')).toHaveText('Salon');
	await page.getByRole('button', { name: 'Révoquer Salon' }).click();
	await page.getByRole('button', { name: 'Oui, révoquer' }).click();
	await expect(page.getByText('Aucun lien actif.')).toBeVisible();
	await expect(page.getByText('Lien révoqué.')).toBeVisible();
	const gone = await page.request.get(address);
	expect(gone.status()).toBe(404);
});

// The bells of the Android app, without an account (/account/app/device): a device registers with its places and
// gets a secret, a test reaches it through FCM (e2e/mock-push.mjs), an alert in force at one of its places is kept as
// the baseline and then told once, the device changes its places with its secret, and it is forgotten when it asks or
// when FCM no longer knows it. The red warning of the recorded answers is over Haute-Corse: the place is Corte. In this
// file, so that it runs one at a time with the other specs that write to the test database.
const corte = { name: 'Corte', lat: 42.3061, lon: 9.1503, radiusKm: 10, minLevel: 'RED' };
const lorient = { name: 'Lorient', lat: 47.7483, lon: -3.3702, minLevel: 'RED' };
type FcmMessage = {
	token: string;
	notification: { title: string; body: string };
	data: { url: string; tag: string; place?: string };
	android: { notification: { tag: string; channel_id: string } };
};

async function messages(request: APIRequestContext, token: string): Promise<FcmMessage[]> {
	const all = (await (await request.get(`${PUSH}/received`)).json()) as Received[];
	return all
		.filter((r) => r.path === `/fcm/${token}`)
		.map((r) => JSON.parse(Buffer.from(r.body, 'base64').toString('utf-8')).message as FcmMessage);
}

test('the app without an account: a device, its places, a test, an alert told once, then forgotten', async ({
	request
}) => {
	const device = '/account/app/device';
	const token = `app:APA91b${randomBytes(48).toString('base64url')}`;
	// The app always says it sends JSON, a body or not: SvelteKit refuses a write without a type from elsewhere.
	const auth = (secret: string) => ({
		...PROXY,
		'content-type': 'application/json',
		authorization: `Bearer ${secret}`
	});

	// Only a registration token and places the server can keep.
	expect((await request.post(device, { data: { token: 'not a token' }, headers: PROXY })).status()).toBe(400);
	const many = Array.from({ length: 11 }, (_, i) => ({ ...lorient, lat: 40 + i }));
	expect((await request.post(device, { data: { token, places: many }, headers: PROXY })).status()).toBe(400);

	const registered = await request.post(device, {
		data: { token, lang: 'fr', timeZone: 'Europe/Paris', places: [corte, lorient] },
		headers: PROXY
	});
	expect(registered.status()).toBe(201);
	expect(registered.headers()['cache-control']).toContain('no-store');
	const { secret } = (await registered.json()) as { secret: string };
	expect(secret).toMatch(/^[A-Za-z0-9_-]{43}$/);

	// Nothing changes without the secret.
	expect((await request.put(device, { data: { token, places: [] }, headers: PROXY })).status()).toBe(401);
	expect(
		(await request.put(device, { data: { token, places: [] }, headers: auth('x'.repeat(43)) })).status()
	).toBe(401);

	// The test notification: shown by Android, on the channel of the other alerts.
	const tested = await request.post(`${device}/test`, { headers: auth(secret) });
	expect(await tested.json()).toEqual({ sent: 1, failed: 0 });
	const [first] = await messages(request, token);
	expect(first.notification).toEqual({
		title: 'Vigie · notification d’essai',
		body: 'Les alertes de vos lieux arriveront comme celle-ci.'
	});
	expect(first.data).toEqual({ url: '/', tag: 'test' });
	expect(first.android.notification.channel_id).toBe('vigie-alerts');

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [{ id }] = await sql`select id from app_devices where fcm_token = ${token}`;
		const places =
			await sql`select name, lat, lon, radius_km from zones where device_id = ${id} order by name`;
		// The points are kept to about 1 km.
		expect(places.map((p) => ({ ...p }))).toEqual([
			{ name: 'Corte', lat: 42.31, lon: 9.15, radius_km: 10 },
			{ name: 'Lorient', lat: 47.75, lon: -3.37, radius_km: 10 }
		]);

		// The first comparison is the baseline: the red warning over Corte is kept, not sent.
		const baselined = async () =>
			(await sql`select bool_and(baseline_done) as done from zones where device_id = ${id}`)[0].done;
		await expect.poll(baselined, { timeout: 20_000 }).toBe(true);
		const baseline = await sql`
			select a.outcome, a.level, z.name from zone_alerts a join zones z on z.id = a.zone_id
			where a.device_id = ${id}`;
		expect(baseline.length).toBeGreaterThan(0);
		expect(baseline.every((a) => a.outcome === 'baseline' && a.level === 'RED' && a.name === 'Corte')).toBe(
			true
		);
		expect(await messages(request, token)).toHaveLength(1);

		// An alert the place was not told about yet (here, by forgetting the baseline) is sent once, red.
		await sql`delete from zone_alerts where device_id = ${id}`;
		const count = async () => (await messages(request, token)).length;
		await expect.poll(count, { timeout: 20_000 }).toBe(1 + baseline.length);
		const alert = (await messages(request, token))[1];
		expect(alert.notification.title).toMatch(/^Rouge · /);
		expect(alert.notification.body).toBe('Vigilance officielle · Corte');
		expect(alert.data.url).toMatch(/^\//);
		expect(alert.data.tag).toMatch(/^w:FR:/);
		// The place it fell in, for the app to open its warnings.
		expect(alert.data.place).toBe('42.31,9.15');
		expect(alert.android.notification.channel_id).toBe('vigie-red');
		const outcomes = async () =>
			(await sql`select outcome from zone_alerts where device_id = ${id}`).map((a) => a.outcome);
		await expect.poll(outcomes).toEqual(baseline.map(() => 'sent'));

		// Not twice: the next runs find nothing new.
		await new Promise((resolve) => setTimeout(resolve, 6_000));
		expect(await count()).toBe(1 + baseline.length);

		// Corte taken away: its zone and what it was told go, Lorient stays.
		const changed = await request.put(device, {
			data: { token, lang: 'fr', places: [lorient] },
			headers: auth(secret)
		});
		expect(await changed.json()).toEqual({ ok: true });
		expect((await sql`select name from zones where device_id = ${id}`).map((z) => z.name)).toEqual([
			'Lorient'
		]);
		expect(await sql`select 1 from zone_alerts where device_id = ${id}`).toHaveLength(0);

		// Forgotten when it asks: its secret no longer works. Without a type, the write is refused as a form would be.
		const untyped = { ...PROXY, authorization: `Bearer ${secret}` };
		expect((await request.delete(device, { headers: untyped })).status()).toBe(403);
		expect((await request.delete(device, { headers: auth(secret) })).status()).toBe(200);
		expect(await sql`select 1 from app_devices where id = ${id}`).toHaveLength(0);
		expect((await request.delete(device, { headers: auth(secret) })).status()).toBe(401);

		// A token FCM no longer knows (404, UNREGISTERED) is forgotten with its device.
		const gone = `gone:APA91b${randomBytes(48).toString('base64url')}`;
		const goneSecret = (
			(await (
				await request.post(device, { data: { token: gone, places: [lorient] }, headers: PROXY })
			).json()) as { secret: string }
		).secret;
		expect(await (await request.post(`${device}/test`, { headers: auth(goneSecret) })).json()).toEqual({
			sent: 0,
			failed: 1
		});
		expect(await sql`select 1 from app_devices where fcm_token = ${gone}`).toHaveLength(0);
		expect(
			(await request.put(device, { data: { token: gone, places: [] }, headers: auth(goneSecret) })).status()
		).toBe(401);
	} finally {
		await sql.end();
	}
});

test('transient FCM 503 recovers on retry without deleting the device or duplicating alerts', async ({
	request
}) => {
	const device = '/account/app/device';
	const token = `flaky503-${randomBytes(48).toString('base64url')}`;
	const auth = (secret: string) => ({
		...PROXY,
		'content-type': 'application/json',
		authorization: `Bearer ${secret}`
	});

	const registered = await request.post(device, {
		data: { token, lang: 'fr', timeZone: 'Europe/Paris', places: [corte] },
		headers: PROXY
	});
	expect(registered.status()).toBe(201);
	const { secret } = (await registered.json()) as { secret: string };

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [{ id }] = await sql`select id from app_devices where fcm_token = ${token}`;
		const baselined = async () =>
			(await sql`select bool_and(baseline_done) as done from zones where device_id = ${id}`)[0].done;
		await expect.poll(baselined, { timeout: 20_000 }).toBe(true);

		const baseline = await sql`select id from zone_alerts where device_id = ${id}`;
		expect(baseline.length).toBeGreaterThan(0);

		// Trigger a live notification: first FCM attempt gets 503 Retry-After: 1, next retry gets 200.
		await sql`delete from zone_alerts where device_id = ${id}`;
		const count = async () => (await messages(request, token)).length;
		await expect.poll(count, { timeout: 25_000 }).toBe(baseline.length);

		const outcomes = async () =>
			(await sql`select outcome from zone_alerts where device_id = ${id}`).map((a) => a.outcome);
		await expect.poll(outcomes).toEqual(baseline.map(() => 'sent'));

		const [dev] = await sql<{ failures: number }[]>`select failures from app_devices where id = ${id}`;
		expect(dev.failures).toBe(0);

		const [del] = await sql<{ status: string; attempts: number }[]>`
			select status, attempts from notification_deliveries where device_id = ${id}`;
		expect(del.status).toBe('sent');
		expect(del.attempts).toBe(2);

		// No duplicate send on subsequent cycles.
		await new Promise((resolve) => setTimeout(resolve, 6_000));
		expect(await count()).toBe(baseline.length);

		expect((await request.delete(device, { headers: auth(secret) })).status()).toBe(200);
	} finally {
		await sql.end();
	}
});

// The rain soon of the app (/account/app/alerts, rainAlerts.ts): a device puts the rule on its places, the loop reads
// e2e/mock-api.mjs's `/v1/rain/soon` (Lorient: a shower of 2 mm/h or more in 10 to 15 minutes, light rain before it; Corte: unknown; Brest: dry) every 5 seconds here.
// A new rule does not tell the rain already in sight; after 40 dry minutes (written in the rules, as if the places had been
// read dry that long) Lorient's shower is told once through FCM (e2e/mock-push.mjs), never Corte's unknown, and not again for
// the same shower. The device is given a time zone where it is day, so that the quiet hours of the night do not hold the
// shower back.
test('the app’s rain soon: told once through FCM, never on an unknown place, paused, gone with its rules', async ({
	request
}) => {
	test.setTimeout(90_000);
	const device = '/account/app/device';
	const alerts = '/account/app/alerts';
	const token = `rain:APA91b${randomBytes(48).toString('base64url')}`;
	const brest = { name: 'Brest', lat: 48.3904, lon: -4.4861, minLevel: 'RED' };
	const hourIn = (timeZone: string) =>
		Number(
			new Intl.DateTimeFormat('en-GB', { hour: '2-digit', hourCycle: 'h23', timeZone }).format(new Date())
		);
	const timeZone = [
		'Europe/Paris',
		'America/New_York',
		'Asia/Tokyo',
		'Pacific/Auckland',
		'Asia/Kolkata'
	].find((z) => hourIn(z) >= 8 && hourIn(z) <= 20)!;
	const auth = (secret: string) => ({
		...PROXY,
		'content-type': 'application/json',
		authorization: `Bearer ${secret}`
	});
	const registered = await request.post(device, {
		data: { token, lang: 'fr', timeZone, places: [corte, lorient, brest] },
		headers: PROXY
	});
	const { secret } = (await registered.json()) as { secret: string };
	type Rules = {
		rules: { place: { name: string }; leadMinutes: number; state: string }[];
		history: unknown[];
	};
	const view = async () => (await (await request.get(alerts, { headers: auth(secret) })).json()) as Rules;

	// Nothing without the secret; no rule at first.
	expect((await request.get(alerts, { headers: PROXY })).status()).toBe(401);
	expect(await view()).toEqual({ rules: [], history: [] });
	// Only the rain soon, and only on the device's own places.
	const put = (rules: unknown[]) => request.put(alerts, { data: { rules }, headers: auth(secret) });
	expect((await put([{ kind: 'rain_soon', lat: 45.76, lon: 4.84 }])).status()).toBe(400);
	expect((await put([{ kind: 'snow', lat: lorient.lat, lon: lorient.lon }])).status()).toBe(400);
	const set = await put([corte, lorient, brest].map((p) => ({ kind: 'rain_soon', lat: p.lat, lon: p.lon })));
	expect(set.status()).toBe(200);
	expect(set.headers()['cache-control']).toContain('no-store');
	expect(((await set.json()) as Rules).rules.map((r) => [r.place.name, r.leadMinutes, r.state])).toEqual([
		['Brest', 15, 'waiting'],
		['Corte', 15, 'waiting'],
		['Lorient', 15, 'waiting']
	]);

	// The first readings: Corte paused (unknown, never dry), the others on; the rain in sight at Lorient is not news yet.
	const states = async () => (await view()).rules.map((r) => `${r.place.name}:${r.state}`);
	await expect.poll(states, { timeout: 30_000 }).toEqual(['Brest:on', 'Corte:paused', 'Lorient:on']);
	type RainMessage = FcmMessage & { data: { kind?: string; at?: string } };
	const rain = async () =>
		((await messages(request, token)) as RainMessage[]).filter((m) => m.data.tag === 'rain-soon');
	expect(await rain()).toHaveLength(0);

	const sql = postgres(DATABASE_URL, { max: 1 });
	try {
		const [{ id }] = await sql`select id from app_devices where fcm_token = ${token}`;
		const dryForAWhile = () =>
			sql`update alert_rules set dry_since = now() - interval '40 minutes', read_at = now() where device_id = ${id}`;
		await dryForAWhile();
		await expect.poll(async () => (await rain()).length, { timeout: 30_000 }).toBe(1);
		const [told] = await rain();
		expect(told.notification.title).toMatch(/^Pluie dans 1[0-5] min · Lorient$/);
		expect(told.notification.body).toMatch(
			/^Modérée, (de \d+\sh(\s\d\d)? à \d+\sh(\s\d\d)? environ|à partir de \d+\sh(\s\d\d)?)\.$/
		);
		expect(told.data).toMatchObject({ url: '/', tag: 'rain-soon', place: '47.75,-3.37', kind: 'rain_soon' });
		expect(told.data.at).toMatch(/^\d{10}$/);
		expect(told.android.notification.channel_id).toBe('vigie-alerts');

		// The same shower is not told again, even after another dry spell written in the rules; Corte's unknown never is.
		await dryForAWhile();
		await new Promise((resolve) => setTimeout(resolve, 11_000));
		expect(await rain()).toHaveLength(1);
		const after = await view();
		expect(after.history).toMatchObject([{ kind: 'rain_soon', place: 'Lorient', outcome: 'sent' }]);
		expect(after.rules.find((r) => r.place.name === 'Corte')?.state).toBe('paused');
		const [corteRule] = await sql`
			select r.dry_since from alert_rules r join zones z on z.id = r.zone_id
			where r.device_id = ${id} and z.name = 'Corte'`;
		expect(corteRule.dry_since).toBeNull();

		// No rule: nothing kept. Then the device goes.
		expect(await (await put([])).json()).toEqual({ rules: [], history: [] });
		expect(await sql`select 1 from alert_events where device_id = ${id}`).toHaveLength(0);
		expect((await request.delete(device, { headers: auth(secret) })).status()).toBe(200);
	} finally {
		await sql.end();
	}
});

// The alerts on spots and ski areas of the app (/account/app/alerts, spotAlerts.ts): a device puts a slot on a spot and the fresh
// snow on two ski areas, the loop reads e2e/mock-api.mjs's `/v1/ski/snowfall` (Cauterets: 22 cm in 48 hours; Tignes: unknown) and
// the recorded verdicts of the spots every 5 seconds here. The snow of Cauterets is told once through FCM, never Tignes'; the
// verdicts, recorded weeks ago, are too old to tell a slot: that rule is paused. The device is given a time zone where it is
// day, so that the quiet hours of the night do not hold the snow back.
test('the app’s spots and ski areas: the snow told once through FCM, a slot paused on old verdicts, gone with its rules', async ({
	request
}) => {
	test.setTimeout(90_000);
	const device = '/account/app/device';
	const alerts = '/account/app/alerts';
	const token = `spots:APA91b${randomBytes(48).toString('base64url')}`;
	const hourIn = (timeZone: string) =>
		Number(
			new Intl.DateTimeFormat('en-GB', { hour: '2-digit', hourCycle: 'h23', timeZone }).format(new Date())
		);
	const timeZone = [
		'Europe/Paris',
		'America/New_York',
		'Asia/Tokyo',
		'Pacific/Auckland',
		'Asia/Kolkata'
	].find((z) => hourIn(z) >= 8 && hourIn(z) <= 20)!;
	const auth = (secret: string) => ({
		...PROXY,
		'content-type': 'application/json',
		authorization: `Bearer ${secret}`
	});
	const registered = await request.post(device, {
		data: { token, lang: 'fr', timeZone, places: [lorient] },
		headers: PROXY
	});
	const { secret } = (await registered.json()) as { secret: string };
	type Rules = {
		rules: {
			kind: string;
			place: { name: string };
			target: string;
			state: string;
			thresholdCm: number | null;
		}[];
		history: { kind: string; place: string; amount: number | null; outcome: string }[];
	};
	const view = async () => (await (await request.get(alerts, { headers: auth(secret) })).json()) as Rules;
	const put = (rules: unknown[]) => request.put(alerts, { data: { rules }, headers: auth(secret) });

	const spot = {
		id: 'soorts-hossegor-plage-sud-point-d-or',
		name: "Plage Sud (Point d'Or)",
		lat: 43.6601,
		lon: -1.4448
	};
	const cauterets = { id: 'ski-cauterets-e610', name: 'Cauterets', lat: 42.8825, lon: -0.1644 };
	const tignes = {
		id: 'ski-tignes-val-d-isere-7747',
		name: "Tignes - Val d'Isère",
		lat: 45.458,
		lon: 6.9188
	};
	// A spot or an area is named by the API's id; an unknown activity or threshold is refused.
	expect((await put([{ kind: 'activity_slot', target: spot, activity: 'ski' }])).status()).toBe(400);
	expect((await put([{ kind: 'fresh_snow', target: cauterets, thresholdCm: 12 }])).status()).toBe(400);
	expect((await put([{ kind: 'fresh_snow', target: { ...cauterets, id: 'Cauterets !' } }])).status()).toBe(
		400
	);
	const set = await put([
		{ kind: 'activity_slot', target: spot, activity: 'boat', evening: true, morning: false },
		{ kind: 'fresh_snow', target: cauterets },
		{ kind: 'fresh_snow', target: tignes, thresholdCm: 10 }
	]);
	expect(set.status()).toBe(200);
	expect(
		((await set.json()) as Rules).rules.map((r) => [r.kind, r.place.name, r.target, r.state, r.thresholdCm])
	).toEqual([
		['fresh_snow', 'Cauterets', cauterets.id, 'waiting', 15],
		['activity_slot', spot.name, spot.id, 'waiting', null],
		['fresh_snow', tignes.name, tignes.id, 'waiting', 10]
	]);

	// The first readings: Cauterets on, Tignes paused (an hour missing), the slot paused (verdicts too old).
	const states = async () => (await view()).rules.map((r) => `${r.place.name}:${r.state}`);
	await expect
		.poll(states, { timeout: 30_000 })
		.toEqual(['Cauterets:on', `${spot.name}:paused`, `${tignes.name}:paused`]);
	type SpotMessage = FcmMessage & { data: { kind?: string; target?: string; at?: string } };
	const snow = async () =>
		((await messages(request, token)) as SpotMessage[]).filter((m) => m.data.tag === 'fresh-snow');
	await expect.poll(async () => (await snow()).length, { timeout: 30_000 }).toBe(1);
	const [told] = await snow();
	expect(told.notification.title).toBe('22 cm de neige fraîche · Cauterets');
	expect(told.notification.body).toMatch(/^D'ici .+, en haut du domaine \(2\u202f420 m\)\.$/);
	expect(told.data).toMatchObject({ url: '/', tag: 'fresh-snow', kind: 'fresh_snow', target: cauterets.id });
	expect(told.data.at).toMatch(/^\d{10}$/);
	expect(told.android.notification.channel_id).toBe('vigie-alerts');

	// The same snowfall is not told again; no slot is ever told from old verdicts.
	await new Promise((resolve) => setTimeout(resolve, 11_000));
	expect(await snow()).toHaveLength(1);
	expect(
		((await messages(request, token)) as SpotMessage[]).filter((m) => m.data.tag === 'activity-slot')
	).toHaveLength(0);
	expect((await view()).history).toMatchObject([
		{ kind: 'fresh_snow', place: 'Cauterets', amount: 22, outcome: 'sent' }
	]);

	// No rule: nothing kept. Then the device goes.
	expect(await (await put([])).json()).toEqual({ rules: [], history: [] });
	expect((await request.delete(device, { headers: auth(secret) })).status()).toBe(200);
});

// The gusts and the hail soon of the app (/account/app/alerts, gustAlerts.ts): a device puts the gusts on its three places and the
// hail on one, the loop reads e2e/mock-api.mjs's `/v1/gusts-hail/soon` (Lorient: gusts of 86 km/h in about 2 hours and small hail
// in about 1 hour; Corte: unknown; Brest: calm) every 5 seconds here. Lorient's gusts and hail are told once, in one notification
// through FCM (e2e/mock-push.mjs), never Corte's unknown. The device is given a time zone where it is day, so that the quiet hours
// of the night do not hold them back.
test('the app’s gusts and hail soon: told once through FCM, never on an unknown place, gone with its rules', async ({
	request
}) => {
	test.setTimeout(90_000);
	const device = '/account/app/device';
	const alerts = '/account/app/alerts';
	const token = `gusts:APA91b${randomBytes(48).toString('base64url')}`;
	const brest = { name: 'Brest', lat: 48.3904, lon: -4.4861, minLevel: 'RED' };
	const hourIn = (timeZone: string) =>
		Number(
			new Intl.DateTimeFormat('en-GB', { hour: '2-digit', hourCycle: 'h23', timeZone }).format(new Date())
		);
	const timeZone = [
		'Europe/Paris',
		'America/New_York',
		'Asia/Tokyo',
		'Pacific/Auckland',
		'Asia/Kolkata'
	].find((z) => hourIn(z) >= 8 && hourIn(z) <= 20)!;
	const auth = (secret: string) => ({
		...PROXY,
		'content-type': 'application/json',
		authorization: `Bearer ${secret}`
	});
	const registered = await request.post(device, {
		data: { token, lang: 'fr', timeZone, places: [corte, lorient, brest] },
		headers: PROXY
	});
	const { secret } = (await registered.json()) as { secret: string };
	type Rules = {
		rules: { kind: string; place: { name: string }; thresholdKmh: number | null; state: string }[];
		history: { kind: string; place: string; amount: number | null; outcome: string }[];
	};
	const view = async () => (await (await request.get(alerts, { headers: auth(secret) })).json()) as Rules;
	const put = (rules: unknown[]) => request.put(alerts, { data: { rules }, headers: auth(secret) });

	// Only the thresholds offered, and only on the device's own places.
	expect(
		(await put([{ kind: 'gusts_soon', lat: lorient.lat, lon: lorient.lon, thresholdKmh: 75 }])).status()
	).toBe(400);
	expect((await put([{ kind: 'hail_soon', lat: 45.76, lon: 4.84 }])).status()).toBe(400);
	const set = await put([
		...[corte, lorient, brest].map((p) => ({ kind: 'gusts_soon', lat: p.lat, lon: p.lon })),
		{ kind: 'hail_soon', lat: lorient.lat, lon: lorient.lon }
	]);
	expect(set.status()).toBe(200);
	expect(
		((await set.json()) as Rules).rules.map((r) => [r.kind, r.place.name, r.thresholdKmh, r.state])
	).toEqual([
		['gusts_soon', 'Brest', 70, 'waiting'],
		['gusts_soon', 'Corte', 70, 'waiting'],
		['gusts_soon', 'Lorient', 70, 'waiting'],
		['hail_soon', 'Lorient', null, 'waiting']
	]);

	// The first readings: Corte paused (unknown, never calm), the others on; Lorient's gusts and hail told together.
	const states = async () => (await view()).rules.map((r) => `${r.kind}:${r.place.name}:${r.state}`);
	await expect
		.poll(states, { timeout: 30_000 })
		.toEqual([
			'gusts_soon:Brest:on',
			'gusts_soon:Corte:paused',
			'gusts_soon:Lorient:on',
			'hail_soon:Lorient:on'
		]);
	type GustMessage = FcmMessage & { data: { kind?: string; at?: string } };
	const told = async () =>
		((await messages(request, token)) as GustMessage[]).filter((m) => m.data.tag === 'gust-hail-soon');
	await expect.poll(async () => (await told()).length, { timeout: 30_000 }).toBe(1);
	const [message] = await told();
	const clock = String.raw`\d+\sh(\s\d\d)?`;
	expect(message.notification.title).toBe('Rafales et grêle · Lorient');
	expect(message.notification.body).toMatch(
		new RegExp(String.raw`^Lorient\s: grêle possible vers ${clock} et rafales à 86 km/h vers ${clock}\.$`)
	);
	expect(message.data).toMatchObject({
		url: '/',
		tag: 'gust-hail-soon',
		place: '47.75,-3.37',
		kind: 'hail_soon'
	});
	expect(message.data.at).toMatch(/^\d{10}$/);
	expect(message.android.notification.channel_id).toBe('vigie-alerts');

	// The same episodes are not told again; Corte's unknown never is.
	await new Promise((resolve) => setTimeout(resolve, 11_000));
	expect(await told()).toHaveLength(1);
	const after = await view();
	expect([...after.history].sort((a, b) => a.kind.localeCompare(b.kind))).toMatchObject([
		{ kind: 'gusts_soon', place: 'Lorient', amount: 86, outcome: 'sent' },
		{ kind: 'hail_soon', place: 'Lorient', amount: 9.5, outcome: 'sent' }
	]);
	expect(after.rules.find((r) => r.place.name === 'Corte')?.state).toBe('paused');

	// No rule: nothing kept. Then the device goes.
	expect(await (await put([])).json()).toEqual({ rules: [], history: [] });
	expect((await request.delete(device, { headers: auth(secret) })).status()).toBe(200);
});

// The aurora visible of the app (/account/app/alerts, auroraAlerts.ts): a device puts the aurora on Abisko, the loop reads
// e2e/mock-api.mjs's `/v1/sky/aurora` there (a night that begins now, its best hour in three hours: 32 %, possible, clouds
// known) every 5 seconds here. It is told once, through FCM (e2e/mock-push.mjs); the device is given a time zone where it is
// day, so that the quiet hours of the night do not hold it back.
test('the app’s aurora visible: told once a night through FCM, gone with its rule', async ({ request }) => {
	test.setTimeout(90_000);
	const device = '/account/app/device';
	const alerts = '/account/app/alerts';
	const token = `aurora:APA91b${randomBytes(48).toString('base64url')}`;
	const abisko = { name: 'Abisko', lat: 68.35, lon: 18.83, minLevel: 'RED' };
	const hourIn = (timeZone: string) =>
		Number(
			new Intl.DateTimeFormat('en-GB', { hour: '2-digit', hourCycle: 'h23', timeZone }).format(new Date())
		);
	const timeZone = [
		'Europe/Paris',
		'America/New_York',
		'Asia/Tokyo',
		'Pacific/Auckland',
		'Asia/Kolkata'
	].find((z) => hourIn(z) >= 8 && hourIn(z) <= 20)!;
	const auth = (secret: string) => ({
		...PROXY,
		'content-type': 'application/json',
		authorization: `Bearer ${secret}`
	});
	const registered = await request.post(device, {
		data: { token, lang: 'fr', timeZone, places: [abisko] },
		headers: PROXY
	});
	const { secret } = (await registered.json()) as { secret: string };
	type Rules = {
		rules: { kind: string; place: { name: string }; auroraLevel: string | null; state: string }[];
		history: { kind: string; place: string; amount: number | null; outcome: string }[];
	};
	const view = async () => (await (await request.get(alerts, { headers: auth(secret) })).json()) as Rules;
	const put = (rules: unknown[]) => request.put(alerts, { data: { rules }, headers: auth(secret) });

	// Only the levels offered.
	expect(
		(
			await put([{ kind: 'aurora_visible', lat: abisko.lat, lon: abisko.lon, auroraLevel: 'unlikely' }])
		).status()
	).toBe(400);
	const set = await put([{ kind: 'aurora_visible', lat: abisko.lat, lon: abisko.lon }]);
	expect(set.status()).toBe(200);
	expect(
		((await set.json()) as Rules).rules.map((r) => [r.kind, r.place.name, r.auroraLevel, r.state])
	).toEqual([['aurora_visible', 'Abisko', 'possible', 'waiting']]);

	await expect
		.poll(async () => (await view()).rules.map((r) => r.state), { timeout: 30_000 })
		.toEqual(['on']);
	type AuroraMessage = FcmMessage & { data: { kind?: string; at?: string } };
	const told = async () =>
		((await messages(request, token)) as AuroraMessage[]).filter((m) => m.data.tag === 'aurora-visible');
	await expect.poll(async () => (await told()).length, { timeout: 30_000 }).toBe(1);
	const [message] = await told();
	const clock = String.raw`\d+\sh(\s\d\d)?`;
	expect(message.notification.title).toBe('Aurores possibles cette nuit · Abisko');
	expect(message.notification.body).toMatch(
		new RegExp(String.raw`^De ${clock} à ${clock}, 32\s% de chances, ciel en partie dégagé\.$`)
	);
	expect(message.data).toMatchObject({
		url: '/sky',
		tag: 'aurora-visible',
		place: '68.35,18.83',
		kind: 'aurora_visible'
	});
	expect(message.data.at).toMatch(/^\d{10}$/);
	expect(message.android.notification.channel_id).toBe('vigie-alerts');

	// The same night is not told again.
	await new Promise((resolve) => setTimeout(resolve, 11_000));
	expect(await told()).toHaveLength(1);
	expect((await view()).history).toMatchObject([
		{ kind: 'aurora_visible', place: 'Abisko', amount: 32, outcome: 'sent' }
	]);

	// No rule: nothing kept. Then the device goes.
	expect(await (await put([])).json()).toEqual({ rules: [], history: [] });
	expect((await request.delete(device, { headers: auth(secret) })).status()).toBe(200);
});

// Android app sign-in (Lot 4): Digital Asset Links (`/.well-known/assetlinks.json`), sign-in config, e-mail code
// sign-in opening an Android session, subscription gift code redemption from the app, FCM token registration + test,
// visibility in "Connected devices" on /account, and remote revocation from the site.
test('the Android app signs in to an account, redeems a gift code, syncs FCM, and can be signed out remotely', async ({
	page,
	request
}) => {
	// Digital Asset Links published at /.well-known/assetlinks.json without redirect.
	const links = await request.get('/.well-known/assetlinks.json', { headers: PROXY });
	expect(links.status()).toBe(200);
	expect(links.headers()['content-type']).toContain('application/json');
	expect(await links.json()).toEqual([
		{
			relation: ['delegate_permission/common.get_login_creds'],
			target: {
				namespace: 'android_app',
				package_name: 'fr.auxfilsdesidees.vigie',
				sha256_cert_fingerprints: [
					'01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF'
				]
			}
		}
	]);

	// Sign-in config exposes non-secret capabilities.
	const cfgRes = await request.get('/account/app/auth/config', { headers: PROXY });
	expect(cfgRes.status()).toBe(200);
	expect(await cfgRes.json()).toEqual({
		googleClientId: 'vigie-e2e.apps.googleusercontent.com',
		passkey: true,
		email: true,
		signup: 'open'
	});

	// Create an account with an e-mail via invitation (consumes 0 open-signup IP budget), then sign into it from the app.
	await authenticator(page);
	const name = unique('Lou');
	const email = `app-${randomBytes(4).toString('hex')}@example.test`;
	await createAccount(page, name);
	const emailSection = page.locator('#email');
	await emailSection.getByLabel('Adresse à ajouter').fill(email);
	await emailSection.getByRole('button', { name: 'Recevoir un code' }).click();
	await emailSection.getByLabel('Code à 6 chiffres reçu par e-mail').fill(await codeSentTo(email));
	await emailSection.getByRole('button', { name: 'Valider l’adresse' }).click();
	await expect(emailSection.getByText('Adresse enregistrée.')).toBeVisible();

	// App requests an e-mail code and verifies it to open a real Android session.
	const started = await request.post('/account/app/auth/email/start', {
		data: { email, lang: 'fr' },
		headers: PROXY
	});
	expect(started.status()).toBe(200);
	const { id } = (await started.json()) as { id: string; email: string };
	const code = await codeSentTo(email);
	const verified = await request.post('/account/app/auth/email/verify', {
		data: { id, code, label: 'Pixel 6 Pro', lang: 'fr' },
		headers: PROXY
	});
	expect(verified.status()).toBe(200);
	expect(verified.headers()['cache-control']).toContain('no-store');
	const { token: sessionToken, account: signedAccount } = (await verified.json()) as {
		token: string;
		created: boolean;
		account: {
			name: string;
			email: string;
			subscription: { plan: string; daysLeft: number | null };
			zones: unknown[];
		};
	};
	expect(sessionToken).toMatch(/^[A-Za-z0-9_-]{43}$/);
	expect(signedAccount.name).toBe(name);
	expect(signedAccount.email).toBe(email);
	expect(signedAccount.subscription.plan).toBe('free');

	const auth = {
		...PROXY,
		'content-type': 'application/json',
		authorization: `Bearer ${sessionToken}`
	};

	// Unauthenticated access to /account/app/account is refused.
	expect((await request.get('/account/app/account', { headers: PROXY })).status()).toBe(401);

	// Redeem a gift subscription code from the app.
	const giftCode = execFileSync(process.execPath, ['scripts/subscription.mjs', '--code', '30d'], {
		env: { ...process.env, DATABASE_URL },
		encoding: 'utf-8'
	})
		.trim()
		.split('\n')[0]
		.trim();
	const redeemed = await request.post('/account/app/account/code', {
		data: { code: giftCode },
		headers: auth
	});
	expect(redeemed.status()).toBe(200);
	const redeemedBody = (await redeemed.json()) as {
		account: { subscription: { plan: string; daysLeft: number } };
	};
	expect(redeemedBody.account.subscription.plan).toBe('member');
	expect(redeemedBody.account.subscription.daysLeft).toBe(30);

	// Register FCM token and send a test notification through FCM.
	const fcmToken = `app:APA91b${randomBytes(48).toString('base64url')}`;
	expect((await request.put('/account/app/account', { data: { token: fcmToken }, headers: auth })).ok()).toBe(
		true
	);
	const tested = await request.post('/account/app/account/test', {
		data: { token: fcmToken },
		headers: auth
	});
	expect(await tested.json()).toEqual({ sent: 1, failed: 0 });
	const [testNotif] = await messages(request, fcmToken);
	expect(testNotif.notification.body).toBe('Les alertes de vos zones arriveront comme celle-ci.');

	// The account's 10 tests an hour are shared: one is used above, four more from the app, five from the account page.
	const fromApp = () =>
		request.post('/account/app/account/test', { data: { token: fcmToken }, headers: auth });
	const fromPage = () =>
		page.request.post('/account/push', {
			data: { action: 'test', token: fcmToken },
			headers: { origin: SITE, ...PROXY }
		});
	for (let i = 0; i < 4; i++) expect((await fromApp()).status()).toBe(200);
	for (let i = 0; i < 5; i++) expect((await fromPage()).status()).toBe(200);
	expect((await fromPage()).status()).toBe(429);
	expect((await fromApp()).status()).toBe(429);

	// Passkey options are served for Android Credential Manager.
	const pkOpts = await request.post('/account/app/auth/passkey/options', { data: {}, headers: PROXY });
	expect(pkOpts.status()).toBe(200);
	const pkBody = (await pkOpts.json()) as { id: string; options: { challenge: string; rpId: string } };
	expect(pkBody.options.challenge).toBeTruthy();
	expect(pkBody.options.rpId).toBe('localhost');

	// The Android session appears in "Connected devices" on /account and can be revoked remotely.
	await page.goto('/account');
	const sessionsSection = page.locator('#sessions');
	await expect(sessionsSection).toContainText('Appli Android');
	await expect(sessionsSection).toContainText('Pixel 6 Pro');

	// Shared places (Lot 5): Android app merges its local places into the account, they appear on /me/places,
	// and deleting one from the app removes it from the account too.
	const mergedRes = await request.post('/account/app/places', {
		data: {
			places: [
				{ name: 'Brest', lat: 48.39, lon: -4.486, radiusKm: 25 },
				{ name: 'Brest doublon', lat: 48.391, lon: -4.487, radiusKm: 25 },
				{ name: 'Biarritz', lat: 43.483, lon: -1.558, radiusKm: 25 }
			]
		},
		headers: auth
	});
	expect(mergedRes.status()).toBe(200);
	const mergedBody = (await mergedRes.json()) as {
		added: number;
		skippedFull: number;
		places: { id: string; name: string }[];
	};
	expect(mergedBody.added).toBe(2);
	expect(mergedBody.skippedFull).toBe(0);
	expect(mergedBody.places.map((p) => p.name)).toEqual(['Brest', 'Biarritz']);

	await page.goto('/me/places');
	await expect(page.getByText('Brest')).toBeVisible();
	await expect(page.getByText('Biarritz')).toBeVisible();

	const delPlace = await request.delete('/account/app/places', {
		data: { lat: 43.483, lon: -1.558 },
		headers: auth
	});
	expect(delPlace.status()).toBe(200);
	const afterDel = (await delPlace.json()) as { places: { name: string }[] };
	expect(afterDel.places.map((p) => p.name)).toEqual(['Brest']);

	await page.goto('/account');
	await sessionsSection.getByRole('button', { name: 'Déconnecter', exact: true }).click();
	await expect(sessionsSection.getByText('Appareil déconnecté.')).toBeVisible();

	// Immediately revoked on the server: 401 on the app token.
	expect((await request.get('/account/app/account', { headers: auth })).status()).toBe(401);
});

test('my subscription: free plan, gift code redemption, history, and remote session sign-out', async ({
	browser,
	page
}) => {
	await authenticator(page);
	const name = unique('Sasha');
	await createAccount(page, name);

	// Subscription section shows free plan, free-period notice and planned limits.
	const sub = page.locator('#subscription');
	await expect(sub).toContainText('Gratuit');
	await expect(sub).toContainText('Gratuité en cours');
	await expect(sub).toContainText('Lieux météo : 1');
	await expect(sub).toContainText('Plages suivies : 2');
	await expect(sub).toContainText('Domaines skiables : 2');

	// Invalid gift code is refused.
	await sub.getByLabel('Code offert').fill('AAAA-BBBB-CCCC');
	await sub.getByRole('button', { name: 'Utiliser ce code' }).click();
	await expect(sub.getByText('Ce code n’est pas valable')).toBeVisible();

	// A real gift code made by scripts/subscription.mjs opens the Member plan and records history.
	const codeOut = execFileSync(
		process.execPath,
		['scripts/subscription.mjs', '--code', '30d', '--uses', '2'],
		{
			env: { ...process.env, DATABASE_URL },
			encoding: 'utf-8'
		}
	);
	const giftCode = codeOut.trim().split('\n')[0].trim();
	expect(giftCode).toMatch(/^[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}$/);

	await sub.getByLabel('Code offert').fill(giftCode.toLowerCase());
	await sub.getByRole('button', { name: 'Utiliser ce code' }).click();
	await expect(sub.getByText('Code activé : offre Membre')).toBeVisible();
	await expect(sub.locator('.sub-plan')).toHaveText('Membre');
	await expect(sub).toContainText('30 jours restants');
	await expect(sub).toContainText('Sans limite de lieux, plages ni domaines skiables.');
	await expect(sub.locator('.sub-history li')).toHaveCount(1);
	await expect(sub.locator('.sub-history li').first()).toContainText('Abonnement ouvert');

	// Reusing the same code on the same account is refused with 'used'.
	await sub.getByLabel('Code offert').fill(giftCode);
	await sub.getByRole('button', { name: 'Utiliser ce code' }).click();
	await expect(sub.getByText('Ce compte a déjà utilisé ce code.')).toBeVisible();

	// Connected devices: opening a second browser context creates a second session that can be signed out remotely.
	const sessionsSection = page.locator('#sessions');
	await expect(sessionsSection.locator('.sessions li')).toHaveCount(1);
	await expect(sessionsSection.locator('.sessions li').first()).toContainText('cet appareil');

	const sql = postgres(DATABASE_URL, { max: 1 });
	const [owner] = await sql<{ id: string }[]>`select id from users where name = ${name}`;
	await sql.end();

	const secondContext = await browser.newContext();
	await offlineBasemap(secondContext);
	try {
		await forwardedProto(secondContext);
		const secondPage = await secondContext.newPage();
		await authenticator(secondPage);
		await secondPage.goto(invite('--recover', owner.id, 'second browser'));
		await secondPage.getByRole('button', { name: 'Ajouter une passkey sur cet appareil' }).click();
		await expect(secondPage).toHaveURL(/\/account$/);

		await page.goto('/account');
		await expect(sessionsSection.locator('.sessions li')).toHaveCount(2);
		await expect(
			sessionsSection.getByRole('button', { name: 'Déconnecter les autres appareils' })
		).toBeVisible();

		// Revoking the other session kicks out the second browser immediately.
		await sessionsSection.getByRole('button', { name: 'Déconnecter', exact: true }).click();
		await expect(sessionsSection.getByText('Appareil déconnecté.')).toBeVisible();
		await expect(sessionsSection.locator('.sessions li')).toHaveCount(1);

		await secondPage.goto('/account');
		await expect(secondPage).toHaveURL(/\/login$/);
	} finally {
		await secondContext.close();
	}
});

test('a point held on the map is kept in the account, then drawn with a star', async ({ page }) => {
	await authenticator(page);
	const name = unique('Pointe');
	await createAccount(page, name);
	await page.goto('/?lang=fr');
	await page.waitForFunction(() => (window as unknown as { vigieMap?: unknown }).vigieMap != null, null, {
		timeout: 20_000
	});
	type Handle = { jumpTo(o: object): void; project(at: [number, number]): { x: number; y: number } };
	await page.evaluate(() =>
		(window as unknown as { vigieMap: Handle }).vigieMap.jumpTo({ center: [5.724, 45.188], zoom: 11 })
	);
	await page.waitForTimeout(800);
	const box = (await page.locator('.mapwrap').boundingBox())!;
	const p = await page.evaluate(() =>
		(window as unknown as { vigieMap: Handle }).vigieMap.project([5.724, 45.188])
	);
	// A spot of the map itself, not Grenoble's pill (a pill's own right click is the browser's).
	const spot = await page.evaluate(
		([x, y]) => {
			for (let r = 0; r <= 120; r += 12)
				for (let a = 0; a < 360; a += r ? 30 : 360) {
					const px = x + r * Math.cos((a * Math.PI) / 180);
					const py = y + r * Math.sin((a * Math.PI) / 180);
					if (document.elementFromPoint(px, py)?.classList.contains('maplibregl-canvas'))
						return { x: px, y: py };
				}
			throw new Error('no bare spot of the map');
		},
		[box.x + p.x, box.y + p.y]
	);
	await page.mouse.click(spot.x, spot.y, { button: 'right' });
	const sheet = page.getByTestId('hold-sheet');
	await sheet.getByLabel('Nom').fill('Bastille');
	await sheet.getByRole('button', { name: 'Garder dans mon compte' }).click();
	await expect(sheet.getByRole('status')).toHaveText('Gardé dans votre compte.');
	// In the account, not in this browser.
	expect(await page.evaluate(() => localStorage.getItem('vigie-places'))).toBeNull();
	// A place of "My page", which the account's pages read at about 1 km.
	const body = (await (await page.request.get('/account/places.json')).json()) as {
		kept: { name: string; lat: number; lon: number }[];
	};
	const kept = body.kept.find((k) => k.name === 'Bastille');
	expect(kept).toBeTruthy();
	expect(Math.abs(kept!.lat - 45.188)).toBeLessThan(0.06);
	// Held again (under its pill, which is its own, closely enough to be the same spot: 50 m), it is not offered to the account twice.
	await sheet.getByRole('button', { name: 'Fermer' }).click();
	await page.evaluate(
		([lon, lat]) =>
			(window as unknown as { vigieMap: Handle }).vigieMap.jumpTo({ center: [lon, lat], zoom: 17 }),
		[kept!.lon, kept!.lat]
	);
	await page.waitForTimeout(800);
	const dot = await page.evaluate(
		([lon, lat]) => (window as unknown as { vigieMap: Handle }).vigieMap.project([lon, lat]),
		[kept!.lon, kept!.lat]
	);
	await page.mouse.click(box.x + dot.x, box.y + dot.y + 60, { button: 'right' });
	await expect(sheet.getByRole('status')).toHaveText('Ce point est déjà dans votre compte.');
	await expect(sheet.getByRole('button', { name: 'Garder dans mon compte' })).toHaveCount(0);
	await sheet.getByRole('button', { name: 'Fermer' }).click();
	// Opened from its pill, it is read at about 1 km.
	const fine = page.waitForRequest((r) => r.url().includes('/data/point.json') && r.url().includes('fine=1'));
	await page.locator('[data-testid="town-pill"][data-town="Bastille"]').click();
	await page.getByTestId('town-card').getByRole('link', { name: 'Toute la page du lieu' }).click();
	await fine;
	await page.goto('/me');
	await expect(page.getByText('Bastille').first()).toBeVisible();
});

/** Creates an account, then shows a route from an imported trace, in the panel that has the form to save it. */
async function importRoute(page: Page) {
	await authenticator(page);
	await createAccount(page, unique('Trajet'));
	// The form needs no map, only the page that runs and knows the account, which this answer tells it.
	const known = page.waitForResponse((r) => r.url().endsWith('/account/places.json'));
	await page.goto('/?lang=fr');
	await known;
	await page.getByTestId('quick-route').click();
	const gpx = `<?xml version="1.0"?><gpx version="1.1"><trk><trkseg>
		<trkpt lat="48.8566" lon="2.3522"><ele>35</ele></trkpt>
		<trkpt lat="48.8750" lon="2.4100"><ele>65</ele></trkpt>
	</trkseg></trk></gpx>`;
	await page.getByTestId('route-import-file').setInputFiles({
		name: 'loop.gpx',
		mimeType: 'application/gpx+xml',
		buffer: Buffer.from(gpx, 'utf-8')
	});
	// The weather of the route, once there, folds the stops and moves the form: after that the page stays still.
	await expect(page.getByTestId('route-toggle-inputs')).toHaveAttribute('aria-expanded', 'false');
}

test('a route saved under a name of spaces only takes its title, a typed name is kept', async ({ page }) => {
	await importRoute(page);
	const title = (await page.getByTestId('route-summary-bar').locator('.summary-name').textContent())?.trim();
	expect(title).toBeTruthy();
	const names = page.getByTestId('route-saved-list').locator('.saved-item strong');
	await page.getByTestId('route-save-name').fill('   ');
	await page.getByTestId('route-save-btn').click();
	await expect(names).toHaveText([title!]);
	await page.getByTestId('route-save-name').fill(' Boucle ');
	await page.getByTestId('route-save-btn').click();
	await expect(names).toHaveCount(2);
	await expect(names.filter({ hasText: /^Boucle$/ })).toHaveCount(1);
});

test('a route left with one stop says what is missing, its save button greyed', async ({ page }) => {
	await importRoute(page);
	const save = page.getByTestId('route-save-btn');
	const lacks = page.getByTestId('route-save-lacks');
	await page.getByTestId('route-toggle-inputs').click();
	await page.getByTestId('route-add-stop').click();
	await expect(save).toBeEnabled();
	await expect(lacks).toHaveCount(0);

	// The start goes, the empty stop takes its place: only the destination is left.
	await page.getByRole('button', { name: 'Retirer l’étape' }).first().click();
	await expect(page.getByTestId('route-wp-input-0')).toHaveValue('');
	await expect(save).toBeDisabled();
	await expect(lacks).toHaveText('Pour enregistrer ce trajet, choisissez son départ et son arrivée.');

	await page.getByTestId('route-wp-input-0').fill('10 rue de Rivoli');
	await page.getByTestId('route-geocode-0').click();
	await page.getByTestId('route-wp-results-0').getByRole('button').first().click();
	await expect(lacks).toHaveCount(0);
	await save.click();
	await expect(page.getByTestId('route-saved-list').locator('.saved-item')).toHaveCount(1);
});

test('a route whose stops changed is saved only once computed again, with its new path', async ({ page }) => {
	await importRoute(page);
	const save = page.getByTestId('route-save-btn');
	const outdated = page.getByTestId('route-save-outdated');
	await expect(save).toBeEnabled();
	await page.getByTestId('route-toggle-inputs').click();
	await page.getByTestId('route-swap').click();
	await expect(save).toBeDisabled();
	await expect(outdated).toHaveText(
		'Les étapes ne sont plus celles de la trace importée. Pour enregistrer cette trace, importez-la à nouveau : recalculer le trajet la remplacerait.'
	);

	await page.getByTestId('route-compute').click();
	await expect(page.getByTestId('route-toggle-inputs')).toHaveAttribute('aria-expanded', 'false');
	await expect(outdated).toHaveCount(0);
	await save.click();
	await expect(page.getByTestId('route-saved-list').locator('.saved-item')).toHaveCount(1);
	// The alerts read the path and its samples, not the stops: they start where the route now starts.
	const { routes } = (await (await page.request.get('/me/routes')).json()) as {
		routes: {
			waypoints: { lat: number; lon: number }[];
			samples: { lat: number; lon: number }[];
			geomCoords: [number, number][];
		}[];
	};
	const start = { lat: 48.875, lon: 2.41 };
	expect(routes[0].waypoints[0]).toMatchObject(start);
	expect(routes[0].samples[0]).toMatchObject(start);
	expect(routes[0].geomCoords[0]).toEqual([start.lon, start.lat]);
});
