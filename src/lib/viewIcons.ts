// The icons of the views of the site (24 × 24, drawn with a stroke): in the dock of the pages, and in the page the service worker
// answers without a network, which has no component.
import type { ViewId } from './siteNav';

export const VIEW_ICONS: Readonly<Record<ViewId, string>> = {
	home: '<path d="M4 4h7v7H4zM13 4h7v4h-7zM13 10h7v10h-7zM4 13h7v7H4z" stroke-linejoin="round"/>',
	map: '<path d="M3 6.5 9 4l6 2.5L21 4v13.5L15 20l-6-2.5L3 20Z" stroke-linejoin="round"/><path d="M9 4v13.5M15 6.5V20"/>',
	sea: '<path d="M3 9c3-2 6 2 9 0s6 2 9 0M3 14c3-2 6 2 9 0s6 2 9 0M3 19c3-2 6 2 9 0s6 2 9 0" stroke-linecap="round"/>',
	mountain:
		'<path d="M2.5 19.5 9 8l3.6 6.2L15 10.5l6.5 9Z" stroke-linejoin="round"/><path d="m7.2 11.2 1.8 1.3 1.6-1.4" stroke-linejoin="round" stroke-linecap="round"/>',
	place:
		'<path d="M12 21s-6.5-6.1-6.5-11a6.5 6.5 0 0 1 13 0c0 4.9-6.5 11-6.5 11Z" stroke-linejoin="round"/><circle cx="12" cy="10" r="2.4"/>'
};
