// The page the service worker answers when neither the network nor a copy has the one asked for (src/service-worker/index.ts): it
// says there is no network, offers to try again, and leads to the views of the site this browser kept, in the dock where the
// visitor left them. Made here, in one piece, so that it is there from the worker's install without a request more. It holds
// no warning, no weather and no place: a kept page says itself that it is a copy.
import type { Lang } from './i18n';
import type { OfflineWords } from './offlineWords';
import { VIEWS, type ViewId } from './siteNav';
import { VIEW_ICONS } from './viewIcons';

export type { OfflineWords };

export interface OfflinePage {
	lang: Lang;
	words: OfflineWords;
	/** The views of the site that have a copy to show. */
	views: readonly ViewId[];
	/** Whether the page the visitor comes from has a copy to show, and is not one of the views. */
	back: boolean;
	/** Whether the device says it has a network: it is then the site that does not answer. */
	online: boolean;
	/** The files of the site kept at install, among which the fonts are found. */
	assets: readonly string[];
}

/** The colours of the site this page uses, light and dark: those of src/app.css, compared by the test. */
export const COLOURS = {
	light: {
		bg: '#e9eef1',
		ink: '#12222c',
		muted: '#566873',
		accent: '#0a7350',
		'island-bg-strong': 'rgba(250, 252, 254, 0.84)',
		'island-border-outer': 'rgba(24, 48, 66, 0.16)',
		'island-ink': '#1f2421',
		'island-accent-ink': '#ffffff'
	},
	dark: {
		bg: '#0c151b',
		ink: '#e2e9ed',
		muted: '#8b9ea9',
		accent: '#3ddc97',
		'island-bg-strong': 'rgba(14, 24, 33, 0.84)',
		'island-border-outer': 'rgba(126, 192, 230, 0.22)',
		'island-ink': '#e8eef2',
		'island-accent-ink': '#0b161e'
	}
} as const;

const vars = (colours: Record<string, string>) =>
	Object.entries(colours)
		.map(([name, value]) => `--${name}:${value}`)
		.join(';');

const escape = (text: string) => text.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

/** A font of the site from its kept file; nothing if the build no longer has it: the next family of the list is used. */
function font(assets: readonly string[], family: string, file: string, weight: number): string {
	const path = assets.find((p) => p.endsWith('.woff2') && p.includes(`/${file}-latin-${weight}-normal`));
	return path
		? `@font-face{font-family:'${family}';font-weight:${weight};font-display:swap;src:url('${path}') format('woff2')}`
		: '';
}

const style = (assets: readonly string[]) => `
${font(assets, 'IBM Plex Sans', 'ibm-plex-sans', 400)}
${font(assets, 'IBM Plex Sans', 'ibm-plex-sans', 600)}
${font(assets, 'Barlow Semi Condensed', 'barlow-semi-condensed', 600)}
${font(assets, 'Barlow Semi Condensed', 'barlow-semi-condensed', 700)}
:root{${vars(COLOURS.light)};color-scheme:light}
@media (prefers-color-scheme:dark){:root:not([data-theme='light']){${vars(COLOURS.dark)};color-scheme:dark}}
:root[data-theme='dark']{${vars(COLOURS.dark)};color-scheme:dark}
*{box-sizing:border-box}
body{margin:0;min-height:100vh;min-height:100dvh;display:flex;flex-direction:column;background:var(--bg);color:var(--ink);font:16px/1.5 'IBM Plex Sans','Segoe UI',Roboto,Helvetica,Arial,sans-serif}
main{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;padding:32px 24px;text-align:center}
main svg{color:var(--muted)}
h1{margin:18px 0 6px;font:700 30px/1.15 'Barlow Semi Condensed','Arial Narrow','Roboto Condensed',sans-serif}
p{margin:0;color:var(--muted);max-width:30em}
button{font:inherit;cursor:pointer;border:0;border-radius:999px;min-height:48px;padding:10px 24px}
.retry{margin-top:26px;font-weight:600;background:var(--accent);color:var(--island-accent-ink)}
.back{margin-top:6px;background:none;color:var(--accent)}
:focus-visible{outline:2px solid var(--accent);outline-offset:2px}
nav{display:flex;gap:4px;width:fit-content;max-width:calc(100% - 16px);margin:8px auto max(10px,env(safe-area-inset-bottom,0px));padding:6px;border:1px solid var(--island-border-outer);border-radius:999px;background:var(--island-bg-strong)}
nav>*{display:inline-flex;align-items:center;justify-content:center;gap:8px;min-height:42px;padding:0 16px;border-radius:999px;color:var(--island-ink);text-decoration:none;white-space:nowrap;font:600 16px/1.2 'Barlow Semi Condensed','Arial Narrow','Roboto Condensed',sans-serif;letter-spacing:.02em}
nav a:hover{background:var(--bg)}
nav span{opacity:.38}
@media (max-width:640px){nav{width:calc(100% - 16px);padding:5px}nav>*{flex:1 1 0;min-width:0;flex-direction:column;gap:2px;min-height:52px;padding:4px 2px;font-size:12px;letter-spacing:-.01em}}
`;

// The theme first, as src/app.html does. The page opens again by itself once the network has been back for a second: one
// that comes and goes would undo the visitor's own tap. A view keeps the place that
// is in the address, which only the page sees. Whether there is a kept page before is settled at
// the first opening and stays with the entry in the browser's history: opened again, neither the visitor's origin nor the
// length of the history tells it any more.
const THEME = `try{var t=localStorage.getItem('vigie-theme');if(t==='light'||t==='dark')document.documentElement.dataset.theme=t}catch(e){}`;
const SCRIPT = `
document.querySelector('.retry').onclick=function(){location.reload()};
addEventListener('online',function(){setTimeout(function(){if(navigator.onLine)location.reload()},1000)});
var back=document.querySelector('.back'),state=history.state||{};
if(state.vigieBack===undefined){state=Object.assign({},state,{vigieBack:history.length>1&&!back.hidden});history.replaceState(state,'')}
back.hidden=!state.vigieBack;back.onclick=function(){history.back()};
if(/^#-?\\d/.test(location.hash))document.querySelectorAll('nav a').forEach(function(a){a.hash=location.hash});
`;

const icon = (drawing: string, size: number, width: number) =>
	`<svg viewBox="0 0 24 24" width="${size}" height="${size}" fill="none" stroke="currentColor" stroke-width="${width}" aria-hidden="true">${drawing}</svg>`;
/** The waves of a wireless network, struck out. */
const NO_NETWORK =
	'<path d="M2.5 9.2A14 14 0 0 1 5.2 7.2M10.5 5.1a14 14 0 0 1 11 4.1M5.8 12.8a9.2 9.2 0 0 1 2.9-1.9M14.6 10.6a9.2 9.2 0 0 1 3.6 2.2M9.1 16.3a4.5 4.5 0 0 1 3.4-1.2M4 3.5l16 17" stroke-linecap="round"/><circle cx="12" cy="19.4" r=".7" fill="currentColor"/>';

/** The page itself. `nonce` lets its two scripts run, and nothing else. */
export function offlineHtml(page: OfflinePage, nonce: string): string {
	const { lang, words } = page;
	const title = escape(page.online ? words.unreachable : words.title);
	// The dock as the visitor knows it: every view in its place, those without a copy greyed and not links. None kept: no dock.
	const dock = page.views.length
		? `<nav aria-label="Vigie">${VIEWS.map(({ id, href }) => {
				const inside = `${icon(VIEW_ICONS[id], 18, 1.9)}${escape(words[id])}`;
				return page.views.includes(id)
					? `<a href="${href}">${inside}</a>`
					: `<span aria-disabled="true">${inside}</span>`;
			}).join('')}</nav>`
		: '';
	return `<!doctype html>
<html lang="${lang}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="color-scheme" content="light dark">
<title>${title} · Vigie</title>
<link rel="icon" href="/favicon.svg" type="image/svg+xml">
<script nonce="${nonce}">${THEME}</script>
<style>${style(page.assets)}</style>
</head>
<body>
<main data-testid="offline-page">
${icon(NO_NETWORK, 64, 1.5)}
<h1>${title}</h1>
<p>${escape(words.detail)}</p>
<button class="retry" type="button">${escape(words.retry)}</button>
<button class="back" type="button"${page.back ? '' : ' hidden'}>${escape(words.back)}</button>
</main>
${dock}
<script nonce="${nonce}">${SCRIPT}</script>
</body>
</html>`;
}

/** The answer of the worker: a failure (503), so that nothing takes it for the page asked for, and never kept. */
export function offlineResponse(page: OfflinePage): Response {
	const nonce = crypto.randomUUID().replace(/-/g, '');
	return new Response(offlineHtml(page, nonce), {
		status: 503,
		headers: {
			'content-type': 'text/html; charset=utf-8',
			'content-language': page.lang,
			'cache-control': 'no-store',
			'content-security-policy': `default-src 'none'; script-src 'nonce-${nonce}'; style-src 'unsafe-inline'; font-src 'self'; img-src 'self'; base-uri 'none'; form-action 'none'`
		}
	});
}
