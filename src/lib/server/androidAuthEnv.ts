// Android app sign-in settings read once from the environment (docs/configuration.md).
import { VIGIE_ANDROID_APK_SHA256, VIGIE_ANDROID_PACKAGE } from '$app/env/private';
import { fingerprintToOrigin, parseAndroidPackage, parseApkFingerprints } from './androidAuth';

let pkg: string | null = null;
let fingerprints: string[] | null = null;
let origins: string[] | null = null;

export function androidPackage(): string {
	pkg ??= parseAndroidPackage(VIGIE_ANDROID_PACKAGE);
	return pkg;
}

/** SHA-256 certificate fingerprints configured for the Android app (upload key, Play App Signing, debug). */
export function androidFingerprints(): readonly string[] {
	fingerprints ??= parseApkFingerprints(VIGIE_ANDROID_APK_SHA256);
	return fingerprints;
}

/** WebAuthn origins (`android:apk-key-hash:<base64url>`) accepted alongside the site's origin for Android passkeys. */
export function androidOrigins(): readonly string[] {
	origins ??= androidFingerprints().map(fingerprintToOrigin);
	return origins;
}
