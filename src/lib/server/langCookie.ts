// The language of the visit is a cookie the page can read too (so that a static page can follow it). It is set by
// `?lang=xx` on any address, and by the settings of an account.
import type { Cookies } from '@sveltejs/kit';
import type { Lang } from '#lib/i18n.js';
import { LANG_COOKIE, LANG_COOKIE_S } from '#lib/langCookieName.js';

export function setLangCookie(cookies: Cookies, lang: Lang, secure: boolean): void {
	cookies.set(LANG_COOKIE, lang, {
		path: '/',
		maxAge: LANG_COOKIE_S,
		httpOnly: false,
		sameSite: 'lax',
		secure
	});
}
