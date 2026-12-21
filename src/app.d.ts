import type { Lang } from '#lib/i18n.js';

declare global {
	namespace App {
		interface PageState {
			searchedPlace?: { hash: string; label: string };
		}
		interface Locals {
			lang: Lang;
		}
		interface PageData {
			lang: Lang;
			/** A page made from a copy the site could not read again says so through the layout (`src/lib/server/pageCopy.ts`). */
			copy?: import('#lib/server/pageCopy.js').PageCopy;
		}
	}
}

export {};
