import { json } from '@sveltejs/kit';
import { GMAPS_MAX_INPUT_CHARS, GmapsParseError, parseGmapsInput } from '#lib/server/gmapsParse.js';
import type { RequestHandler } from './$types';

const NO_STORE = { 'cache-control': 'private, no-store', 'x-robots-tag': 'noindex, nofollow' };

export const POST: RequestHandler = async ({ request }) => {
	const body = (await request.json().catch(() => null)) as Record<string, unknown> | null;
	const input = body && typeof body.input === 'string' ? body.input : '';
	if (!input.trim() || input.length > GMAPS_MAX_INPUT_CHARS) {
		return json({ error: 'invalid_input' }, { status: 400, headers: NO_STORE });
	}

	try {
		const parsed = await parseGmapsInput(input);
		return json(parsed, { headers: NO_STORE });
	} catch (err) {
		if (err instanceof GmapsParseError) {
			return json({ error: err.code }, { status: err.status, headers: NO_STORE });
		}
		throw err;
	}
};
