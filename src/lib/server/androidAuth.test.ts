import { describe, expect, it } from 'vitest';
import {
	ANDROID_DEFAULT_PACKAGE,
	assetLinksDocument,
	cleanDeviceLabel,
	fingerprintToOrigin,
	parseAndroidPackage,
	parseApkFingerprints
} from './androidAuth';

const SAMPLE_HEX =
	'01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF';

describe('androidAuth helpers', () => {
	it('normalizes, deduplicates and filters SHA-256 certificate fingerprints', () => {
		const raw = ` ${SAMPLE_HEX.toLowerCase()} , not-a-hash, ${SAMPLE_HEX.replace(/:/g, '')} `;
		expect(parseApkFingerprints(raw)).toEqual([SAMPLE_HEX]);
		expect(parseApkFingerprints('')).toEqual([]);
		expect(parseApkFingerprints(undefined)).toEqual([]);
	});

	it('derives the Android WebAuthn apk-key-hash origin in unpadded base64url', () => {
		const origin = fingerprintToOrigin(SAMPLE_HEX);
		const expected = Buffer.from(SAMPLE_HEX.replace(/:/g, ''), 'hex').toString('base64url');
		expect(origin).toBe(`android:apk-key-hash:${expected}`);
		expect(origin).not.toContain('=');
	});

	it('builds a valid Digital Asset Links document for passkey sharing', () => {
		expect(assetLinksDocument('fr.auxfilsdesidees.vigie', [SAMPLE_HEX])).toEqual([
			{
				relation: ['delegate_permission/common.get_login_creds'],
				target: {
					namespace: 'android_app',
					package_name: 'fr.auxfilsdesidees.vigie',
					sha256_cert_fingerprints: [SAMPLE_HEX]
				}
			}
		]);
	});

	it('validates Android package names and cleans device labels', () => {
		expect(parseAndroidPackage('fr.auxfilsdesidees.vigie.bench')).toBe('fr.auxfilsdesidees.vigie.bench');
		expect(parseAndroidPackage('invalid')).toBe(ANDROID_DEFAULT_PACKAGE);
		expect(cleanDeviceLabel('  Google   Pixel 6 Pro \n ')).toBe('Google Pixel 6 Pro');
		expect(cleanDeviceLabel('   ')).toBeNull();
		expect(cleanDeviceLabel('x'.repeat(120))?.length).toBe(80);
	});
});
