import { beachOf } from '#lib/scene/beaches.js';
import type { BeachOfKind } from '#lib/scene/beachKinds.js';
import type { PageLoad } from './$types';

/** The drawing comes with the page of a beach, its own or a made-up one: the other places load none of its code. */
export const load: PageLoad = async ({ data }) => {
	const { id, lat, lon } = data.place;
	const beach = beachOf(id) ?? (data.kind && ({ kind: data.kind, lat, lon } satisfies BeachOfKind));
	// A page left open over a new version of the site may not find it any more: it goes without.
	const scene = beach && (await import('#lib/components/BeachScene.svelte').catch(() => null));
	return { ...data, drawing: beach && scene ? { beach, Scene: scene.default } : null };
};
