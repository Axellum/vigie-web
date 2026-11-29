- Service worker: the files of the base map (tiles, glyphs, sprites, relief) are kept from one visit, and one version of
  the site, to the next; `/data/*` answers from its copy while its own `Cache-Control` allows it, then from the network;
  pages and data are kept per language, so that a page seen offline is never in the language the visit has left; a new
  version takes over at once without breaking a page left open; the browser starts a page's request while the worker
  starts (navigation preload).
