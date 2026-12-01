import { redirect } from '@sveltejs/kit';
import type { RequestHandler } from './$types';

// An account without an invitation is opened from the sign-in page, by e-mail or Google (the old form of a name and a
// passkey is gone): the address of before leads there. An invitation keeps its own page, /join/<code>.
export const GET: RequestHandler = () => redirect(308, '/login');
