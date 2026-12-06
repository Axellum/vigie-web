// Android app sign-in helpers: Digital Asset Links (`/.well-known/assetlinks.json`), WebAuthn origins
// (`android:apk-key-hash:<base64url>`), and device label normalization. Pure module (no environment reads) so unit
// tests can exercise every format without touching process env.

export const ANDROID_DEFAULT_PACKAGE = 'fr.auxfilsdesidees.vigie';
const PACKAGE_SHAPE = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$/;
const HEX64 = /^[0-9A-F]{64}$/;

/** Parses a comma- or whitespace-separated list of SHA-256 certificate fingerprints into normalized `AA:BB:...` form. */
export function parseApkFingerprints(raw: unknown): string[] {
	if (typeof raw !== 'string' || !raw.trim()) return [];
	const seen = new Set<string>();
	const out: string[] = [];
	for (const part of raw.split(/[\s,;]+/)) {
		const hex = part.replace(/:/g, '').trim().toUpperCase();
		if (!HEX64.test(hex)) continue;
		const colon = hex.match(/.{2}/g)!.join(':');
		if (!seen.has(colon)) {
			seen.add(colon);
			out.push(colon);
		}
	}
	return out;
}

/** Normalizes an Android package name, falling back to Vigie's package when unset or malformed. */
export function parseAndroidPackage(raw: unknown): string {
	const value = typeof raw === 'string' ? raw.trim() : '';
	return PACKAGE_SHAPE.test(value) ? value : ANDROID_DEFAULT_PACKAGE;
}

/** Turns a normalized `AA:BB:...` SHA-256 fingerprint into the WebAuthn origin Android Credential Manager sends. */
export function fingerprintToOrigin(colonHex: string): string {
	const bytes = Buffer.from(colonHex.replace(/:/g, ''), 'hex');
	return `android:apk-key-hash:${bytes.toString('base64url')}`;
}

/** The `/.well-known/assetlinks.json` payload that lets the Android app share passkeys with this site. */
export function assetLinksDocument(packageName: string, fingerprints: readonly string[]) {
	return [
		{
			relation: ['delegate_permission/common.get_login_creds'],
			target: {
				namespace: 'android_app',
				package_name: packageName,
				sha256_cert_fingerprints: [...fingerprints]
			}
		}
	];
}

/** Short optional device label kept on an Android session (e.g. phone model), capped at 80 characters. */
export function cleanDeviceLabel(value: unknown): string | null {
	if (typeof value !== 'string') return null;
	const cleaned = value.replace(/\s+/g, ' ').trim().slice(0, 80);
	return cleaned.length > 0 ? cleaned : null;
}
