import { generateKeyPairSync } from 'node:crypto';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { defineConfig, devices } from '@playwright/test';
import webpush from 'web-push';

// The built site (npm run build) runs against e2e/mock-api.mjs: no network, recorded answers only. Its
// accounts use a PostgreSQL in memory (e2e/test-db.mjs). The site is reached as "localhost": a passkey needs
// a host name, not an IP address. Its notifications go to e2e/mock-push.mjs, signed with keys made for the run:
// the VAPID pair for Web Push, and a service account for Firebase Cloud Messaging (the mock is FCM too).
const API_PORT = 18181;
const PUSH_PORT = 18282;
const SITE_PORT = 4174;
const DB_PORT = 15433;
const SITE = `http://localhost:${SITE_PORT}`;
const DATABASE_URL = `postgres://postgres@127.0.0.1:${DB_PORT}/postgres`;
const VAPID = webpush.generateVAPIDKeys();
// The codes sent by e-mail are written here, one JSON file a message (e2e/accounts.spec.ts reads them back).
const OUTBOX = join(tmpdir(), 'vigie-e2e-outbox');
const FCM_ACCOUNT = join(mkdtempSync(join(tmpdir(), 'vigie-e2e-')), 'fcm-service-account.json');
writeFileSync(
	FCM_ACCOUNT,
	JSON.stringify({
		type: 'service_account',
		project_id: 'vigie-e2e',
		client_email: 'push@vigie-e2e.iam.gserviceaccount.com',
		private_key: generateKeyPairSync('rsa', { modulusLength: 2048 })
			.privateKey.export({ type: 'pkcs8', format: 'pem' })
			.toString(),
		token_uri: `http://127.0.0.1:${PUSH_PORT}/token`
	})
);

export default defineConfig({
	testDir: 'e2e',
	timeout: 30_000,
	retries: process.env.CI ? 1 : 0,
	// On a developer PC several sessions often run at once: four browsers at most
	// leave the rest of the machine usable. GitHub Actions keeps Playwright's default.
	// A --workers flag on the command line still wins over this.
	workers: process.env.GITHUB_ACTIONS ? undefined : 4,
	reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
	use: {
		baseURL: SITE,
		locale: 'fr-FR',
		timezoneId: 'Europe/Paris',
		// The browsers reach no host but localhost, 127.0.0.1 (where the stand-in of Google answers) and OpenFreeMap: the tests
		// touch no other server (rule 7 of AGENTS.md), and a request that would leave fails on every run instead of on those where
		// a server outside answers badly (e2e/offline.spec.ts). The base map comes from the recordings, but for OpenFreeMap's
		// tiles below zoom 9 and its glyphs (e2e/basemap-tiles.ts says why); recording new ones needs the network.
		launchOptions: {
			args: process.env.VIGIE_E2E_RECORD_BASEMAP
				? []
				: [
						'--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE localhost, EXCLUDE 127.0.0.1, EXCLUDE tiles.openfreemap.org'
					]
		}
	},
	projects: [
		{
			name: 'desktop',
			use: { ...devices['Desktop Chrome'] },
			testIgnore: /(accounts|tv-private|test-db|shutdown)\.spec/
		},
		{
			name: 'mobile',
			use: { ...devices['Pixel 7'] },
			testIgnore: /(accounts|tv-private|test-db|shutdown)\.spec/
		},
		// The test database runs one PostgreSQL session for all its connections, which it hands to one connection at a
		// time (e2e/pglite-batches.mjs): the specs that write to it (the accounts, and the private link of a page, which
		// seeds its own accounts) run in one browser; test-db.spec.ts checks that database server, on its own ports, and
		// shutdown.spec.ts stops a site of its own, with its own database.
		{
			name: 'accounts',
			use: { ...devices['Desktop Chrome'] },
			testMatch: /(accounts|tv-private|test-db|shutdown)\.spec/
		}
	],
	webServer: [
		{
			command: 'node e2e/test-db.mjs',
			port: DB_PORT,
			env: { TEST_DB_PORT: String(DB_PORT) },
			reuseExistingServer: !process.env.CI
		},
		{
			command: 'node e2e/mock-api.mjs',
			url: `http://127.0.0.1:${API_PORT}/v1/health`,
			env: { MOCK_API_PORT: String(API_PORT) },
			reuseExistingServer: !process.env.CI
		},
		{
			command: 'node e2e/mock-push.mjs',
			url: `http://127.0.0.1:${PUSH_PORT}/`,
			env: { MOCK_PUSH_PORT: String(PUSH_PORT) },
			reuseExistingServer: !process.env.CI
		},
		{
			command: 'node build',
			url: `${SITE}/sources`,
			env: {
				PORT: String(SITE_PORT),
				HOST: '127.0.0.1',
				PROTOCOL_HEADER: 'x-forwarded-proto',
				ORIGIN: SITE,
				DATABASE_URL,
				DATABASE_POOL_MAX: '1',
				VIGIE_API_URL: `http://127.0.0.1:${API_PORT}`,
				// The IGN is not reached: the stand-in of the API answers its completion service.
				VIGIE_IGN_COMPLETION: `http://127.0.0.1:${API_PORT}/geocodage/completion`,
				VIGIE_IGN_ROUTING_URL: `http://127.0.0.1:${API_PORT}/ign/itineraire`,
				VIGIE_IGN_ALTI_URL: `http://127.0.0.1:${API_PORT}/ign/alti`,
				VIGIE_IGN_GEOCODE_URL: `http://127.0.0.1:${API_PORT}/ign/geocode`,
				VIGIE_HIKING: '1',
				VIGIE_LIGHTNING: '1',
				VIGIE_DEV_PAGES: '1',
				VIGIE_RATE_LIMIT_PER_MINUTE: '100000',
				// Every browser of the tests is one address, which a share of the day stops before its last quarter.
				VIGIE_POINT_LOOKUPS_PER_DAY: '1000',
				VIGIE_VAPID_PUBLIC_KEY: VAPID.publicKey,
				VIGIE_VAPID_PRIVATE_KEY: VAPID.privateKey,
				VIGIE_VAPID_SUBJECT: 'mailto:vigie@example.org',
				VIGIE_PUSH_EXTRA_HOSTS: `127.0.0.1:${PUSH_PORT}`,
				VIGIE_FCM_SERVICE_ACCOUNT: FCM_ACCOUNT,
				VIGIE_FCM_BASE_URL: `http://127.0.0.1:${PUSH_PORT}`,
				VIGIE_MATCH_INTERVAL_S: '5',
				VIGIE_RAIN_INTERVAL_S: '5',
				VIGIE_SPOT_ALERTS_INTERVAL_S: '5',
				VIGIE_GUST_ALERTS_INTERVAL_S: '5',
				VIGIE_AURORA_ALERTS_INTERVAL_S: '5',
				// Sign-up is open here, with ceilings no test reaches: the limits are checked against a real schema in
				// src/lib/server/signup.db.test.ts, not by making the end-to-end run wait for them.
				VIGIE_SIGNUP: 'open',
				VIGIE_MAX_ACCOUNTS: '100000',
				VIGIE_SIGNUPS_PER_DAY: '100000',
				// Sign-in by a code (into the outbox, nothing sent) and with Google (e2e/mock-push.mjs stands in for it).
				// An address may open 3 accounts a day by them: the tests open fewer.
				VIGIE_MAIL_FROM: 'Vigie <vigie@example.org>',
				VIGIE_MAIL_OUTBOX: OUTBOX,
				VIGIE_GOOGLE_CLIENT_ID: 'vigie-e2e.apps.googleusercontent.com',
				VIGIE_GOOGLE_CLIENT_SECRET: 'e2e-secret',
				VIGIE_GOOGLE_BASE_URL: `http://127.0.0.1:${PUSH_PORT}/google`,
				VIGIE_ANDROID_APK_SHA256:
					'01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF'
			},
			reuseExistingServer: !process.env.CI
		}
	]
});
