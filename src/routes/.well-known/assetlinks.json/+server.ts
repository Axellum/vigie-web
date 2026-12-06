import { error, json } from '@sveltejs/kit';
import { assetLinksDocument } from '#lib/server/androidAuth.js';
import { androidFingerprints, androidPackage } from '#lib/server/androidAuthEnv.js';
import type { RequestHandler } from './$types';

// Digital Asset Links for Android Credential Manager: lets the Android app share passkeys with this site.
// Returns 404 when no APK signing fingerprint is configured (VIGIE_ANDROID_APK_SHA256).
export const GET: RequestHandler = () => {
	const prints = androidFingerprints();
	if (prints.length === 0) error(404, 'Android app links are not configured on this server');
	return json(assetLinksDocument(androidPackage(), prints), {
		headers: { 'cache-control': 'public, max-age=3600' }
	});
};
