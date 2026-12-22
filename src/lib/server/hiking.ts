import { VIGIE_HIKING } from '$app/env/private';

/**
 * Whether this server shows the hiking mode of a route on foot (`VIGIE_HIKING=1`, docs/configuration.md): off unless it is set, so
 * that `main` can go online before the mode is wanted there. Off, a route on foot is what it was without it.
 */
export const hikingEnabled = (): boolean => VIGIE_HIKING === '1';
