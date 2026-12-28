import { beachOf } from '#lib/scene/beaches.js';
import type { PageLoad } from './$types';

/** The drawing of the beach comes with the page of the few that have one: the other places load none of its code. */
export const load: PageLoad = async ({ data }) => {
	const beach = beachOf(data.place.id);
	// A page left open over a new version of the site may not find it any more: it goes without.
	const scene = beach && (await import('#lib/components/BeachScene.svelte').catch(() => null));
	return { ...data, drawing: beach && scene ? { beach, Scene: scene.default } : null };
};
