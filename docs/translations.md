# The other languages of the site

French and English are written with the code: every text has both, in the same pull request. German, Spanish, Italian and
Dutch are translated from the English text, and stay hidden until the server opens them.

## How a translation is found

As in gettext, the English text is the key. `src/lib/i18n/de.js` holds pairs:

```js
export default {
	'Light rain': 'Leichter Regen',
	'{n} warning(s) nearby': '{n} [Warnung|Warnungen] in der Nähe',
	'ski.pistes.difficulty.intermediate ¦ Red': 'Rot'
};
```

- A text without a translation, or whose English changed since, is said in English. So a pull request that adds or changes a
  text writes French and English only and waits for nobody; the translations follow in a pull request of their own.
- `{names}` stay as they are: the code fills them.
- `[one|many]` gives both forms of a word that follows a count (`{n}` or `{count}`).
- `<key> ¦ <English text>` translates a text at one place only, where the same English word needs another one. The key is the
  one of the dictionary, or the name of the property in a table of the code.

The same pairs serve the dictionary (`t`), the `{ fr, en }` tables of the code (`inLang(lang, TABLE)`) and the English
sentences of the API (`phrase(lang, sentence)`). The dates, the figures, the compass and the spaces before `%` and `:` come
from `src/lib/langRules.ts`.

A browser downloads English and its own language, nothing more; a French or an English reader downloads nothing of the others,
and the service worker keeps them at their first use only.

## Checking them

```
npm run translations                     # what each language lacks, and what is broken
npm run translations -- --lang de        # the texts German lacks
npm run translations -- --json out.json  # every text to translate, with its French and where it is
```

A missing translation is never an error. A lost or invented `{name}`, a badly written plural and an empty text are: the tests
of the scripts refuse them. The script also lists the texts built in the code (`` `${n} km from here` ``), which no
translation can reach.

## What waits for approval

Some texts are not translated until the owner of the site approves their words (`HELD` in `scripts/translations.mjs`): the names
and the levels of the official warnings, the sentences that limit what a forecast may be used for, and what the site says of
personal data. The ones approved are listed by their English text in `scripts/approved-texts.json`, with a digest of their words in each language; any other is said in English, and
the check refuses its translation. A text whose English changes leaves the list and waits again. The pages About, Privacy and Testers are
written whole in French and English: the readers of another language have the English one. The text of an official warning is
never translated: it is shown as its issuer wrote it.

## What the reader sees

A translated language is never imposed. A browser that reads one gets the page in French or in English, with an offer in its own
language over it (`LangOffer.svelte`); the answer, yes or no, is kept in the cookie of the language. The choice is in the header
and in the menu of every page. Under each page, a line says that the text was translated with an AI and where to report an error, and
that official warnings keep the text of their issuer. The pages written in French and English only say so above their English text.

Search engines are told the address of each page in each language (`src/lib/seo.ts`): the bare address is the French one,
`?lang=xx` the others. While only French and English are open, each page keeps one address.

## Opening a language

`VIGIE_EXTRA_LANGS=de,es` in the server's environment (`docs/configuration.md`). Without it nothing of these languages can be
seen, `?lang=de` included. Before that, `npm run translations -- --complete de,es` must pass: it fails when one of these languages
lacks a text, where the ordinary check lets a missing one be said in English.

## Adding a language

Its code in `OTHER_LANGS` and `LANG_NAMES` (`src/lib/i18n.ts`), its rules in `src/lib/langRules.ts`, its file in `src/lib/i18n/`, its
code in `scripts/translations.mjs` and in `src/lib/swCache.ts`, and a migration that lets the database keep it (as
`024_more_languages.sql`). The type checker and the tests name the places forgotten.
