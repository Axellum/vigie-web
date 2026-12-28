// The server speaks every language at once: a page, a television screen or a notification may be in any. It holds all the
// dictionaries from its start (src/hooks.server.ts imports this first), as the unit tests do (vite.config.ts); a browser
// loads only what its page needs (src/lib/i18n.ts).
import { holdDictionaries } from '../i18n.js';
import fr from '../i18n/fr.js';
import en from '../i18n/en.js';
import de from '../i18n/de.js';
import es from '../i18n/es.js';
import it from '../i18n/it.js';
import nl from '../i18n/nl.js';

holdDictionaries({ fr, en }, { de, es, it, nl });
