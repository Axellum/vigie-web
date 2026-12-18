// The server speaks both languages at once: a page, a television screen or a notification may be in either. It holds both
// dictionaries from its start (src/hooks.server.ts imports this first), as the unit tests do (vite.config.ts); a browser
// loads only the one of its page (src/lib/i18n.ts).
import { holdDictionaries } from '../i18n.js';
import fr from '../i18n/fr.js';
import en from '../i18n/en.js';

holdDictionaries({ fr, en });
