import { redirect } from '@sveltejs/kit';
import type { RequestHandler } from './$types';

// The French spelling of /testers, as it is written in the French posts that ask for testers: one page, one address.
export const GET: RequestHandler = () => redirect(301, '/testers');
