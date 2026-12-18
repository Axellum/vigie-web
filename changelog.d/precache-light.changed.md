- A lighter first visit: the site's service worker no longer downloads at its install the Home Assistant card of the
  widgets, the WOFF fallbacks of the fonts and the detailed borders of the countries (about 0.5 MB brotli of 1.6 MB). It keeps
  each of them once a page asks for it, so that a place or a widget opened once opens again without a network; a part a page
  imports on demand later is kept the same way, not at install.
