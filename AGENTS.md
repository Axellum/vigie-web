# AGENTS.md

Guide for AI coding agents (and humans in a hurry) working on Vigie Web.

## What this is

A SvelteKit site (Node adapter) that shows the data of one Vigie API instance
([`Axellum/vigie-api`](https://github.com/Axellum/vigie-api)) on maps and pages. The site never calls a
data provider: the API does, once for everybody. Read [`README.md`](README.md) and
[`docs/architecture.md`](docs/architecture.md) first.

## Commands

```
npm ci                      # install the pinned dependencies, and correct the PostgreSQL driver (scripts/patch-postgres.mjs)
npm run dev                 # dev server (VIGIE_API_URL must point to an API)
npm run check               # svelte-check (types)
npm run format:check        # prettier
npm test                    # unit tests (vitest), no network
npm run build               # Node server in build/
npm run test:e2e            # Playwright against the build and a mock API that replays recorded answers
npm run changelog:check     # the fragments of changelog.d/ are valid (CI runs it); node --test scripts/*.test.mjs tests the script
```

Use PowerShell 5.1-compatible commands when you give a command to the owner (no `&&`).

## Rules

1. **Never fabricate data.** A value the API did not give is unknown: it is left out with its words, or
   said in words ("no data"), never shown as a dash. No default number, no guessed level, no invented place.
2. **Official warnings keep the issuer's words.** Headline, description and instruction are shown as the
   API returns them, in the language the issuer wrote. Never translate, shorten or reword them; the site's
   own labels (level, phenomenon) are marked as derived.
3. **Credit every source, in one place.** The page `/sources` names every source: who, what, where, how
   often, with the credit the API gives it and its licence (`src/lib/server/sources.ts`). Every other page has the
   same single small link to it (`SourcesAccess.svelte`) and no other credit, except where a licence asks for one
   beside the data (`creditsBeside` in `src/lib/credits.ts`): Open-Meteo (a link), MeteoAlarm, Copernicus Marine,
   the avalanche bulletins of the Alps, and the base map (shown 5 seconds, then folded behind its "i"). An official
   warning keeps its source with it; the map's window lists the credits of what it shows; a television screen and a
   widget, which cannot follow a link, keep theirs. A new source is added to `/sources` in the same pull request, after
   reading where its licence wants the credit. The date of the data stays beside them. What Vigie's
   forecasts are not for (they replace no official warning, no navigation) is said once, in the box of
   `/about#conditions`, linked from the foot of every page and the bar of the map: no reminder of it elsewhere. A
   sentence a source asks for, and advice for a danger at hand (avalanche, eclipse, bathing), stay where they are.
4. **Sober by design.** The site reads the API only from its server, through the cache of
   `src/lib/server/vigie.ts` (one request per key in flight, a TTL per kind of data). Public pages and
   `/data/*` answers carry `Cache-Control` so that a proxy can serve them. The number of requests to the
   API must not grow with the number of visitors.
5. **No secret in the repository.** Settings are environment variables (`docs/configuration.md`).
6. **Privacy.** No third-party script, font or tracker: fonts are bundled, the only third-party hosts are
   those of the map's images: the base map (OpenFreeMap) and the IGN's layers of France, relief, aerial photo
   and BD TOPO details (`data.geopf.fr`). The server, not the browser, asks the IGN's completion service for the place
   search: it sends the text searched, nothing about the visitor. "Continue with Google" is a link to
   Google's page and back (OAuth with PKCE), with no script of Google's on the site.
   No cookie except the language choice, for an account its session, and for the 10 minutes of a sign-in with
   Google the one that holds its state (`vigie-google`). Never log a session token, an invitation code or a code
   sent by e-mail; store them as SHA-256 only. A position the visitor gives stays in their browser unless
   they save it in an account: the "near me" page does its matching there, and sends only the position
   rounded to the API's weather grid (about 5 km), for the weather and the name of the place. Never log it with the visitor's address
   (the API logs its own requests, which come from the site's container).
7. **Tests never touch the network.** Unit tests use recorded API answers from `e2e/fixtures/`; the
   end-to-end tests run against `e2e/mock-api.mjs`, which replays them. One exception, OpenFreeMap: the browsers of the
   end-to-end tests still read its tiles below zoom 9 and its glyphs, and the site's server its style, because the towns'
   pills are the places those tiles name and recording them would weigh about 90 MB (`e2e/basemap-tiles.ts`); the browsers
   reach no other server (`playwright.config.ts`).
8. **Everything in the repository is in English** (code, comments, commits). The site itself speaks
   French and English (`src/lib/i18n/fr.js` and `en.js`, read by `src/lib/i18n.ts`); a new text gets both. A page
   downloads the dictionary of its language only. The other languages (`de.js`, `es.js`, `it.js`, `nl.js`) are translated from
   the English text and never hold up a change: a text without its translation is said in English
   (`docs/translations.md`). For them to be reached, a text is a whole sentence with `{placeholders}` in the dictionary or in
   a `{ fr, en }` table read by `inLang`, never one put together with `${…}`.
9. **Public-facing text stays modest**: a personal project, made with AI, shared in case it helps; no
   promise, no marketing word, no detail of a private network or machine.
10. **Git**: work on a branch, one commit per topic, stage files one by one, open a pull request against
    `main`; never push to `main`.
11. **Changelog by fragments**: do not edit [`CHANGELOG.md`](CHANGELOG.md) in a pull request (two of them added a line at the
    same place and conflicted every time). For a visible change add one file to [`changelog.d/`](changelog.d/README.md),
    `<slug>.<added|changed|fixed|...>.md`, holding the bullet. CI runs `npm run changelog:check` and fails a pull request
    that edits `CHANGELOG.md`; a `release/` or `assemble/` branch puts the fragments in with
    `node scripts/changelog.mjs --write [--release X.Y.Z]`.
12. **CI: `main` runs everything, a pull request skips only what it cannot touch.** On `main` one complete run goes at a time
    and a single one waits: a newer merge replaces the one that waits, never the one in progress, so a commit of `main` may have
    no run of its own but the latest always gets one (a new push to a pull request cancels that pull request's run). A **draft**
    runs the types, the format, the unit tests and the build only; the end-to-end tests, the images and Android start when it is
    marked ready, and until then their required checks are missing, never green (`scripts/ci-workflows.test.mjs`). The
    end-to-end tests run in four parts side by side (Playwright's `--shard`, the jobs `End-to-end tests, part i of 4`); the
    required check `Types, format, unit and end-to-end tests` is the job that waits for them and for the unit job, so its
    name does not change. A pull request whose every change is under `android/`, `docs/` or `changelog.d/`, or a Markdown
    file outside `src/`, `static/` and `e2e/`, skips the end-to-end steps ([`scripts/ci-scope.mjs`](scripts/ci-scope.mjs)):
    neither the built site nor its end-to-end tests read those paths. The types, the format, the unit tests and the build
    always run. No `paths:` filter on the workflow: a required check that never starts blocks the merge. Before adding a
    path to the skipped ones, check that no test reads it; never skip or weaken a test to save time.

## Testing on a Windows machine with several sessions

- **vitest and the build fail under a path that contains `.claude`** (Rolldown: "Tsconfig not found"). Run them from a
  worktree outside any dot folder (`git worktree add ../_tests/<name> -b <branch> origin/main`, then `npm ci`), not from
  `.claude/worktrees/`.
- **The end-to-end tests use fixed ports** (site 4174, mock API 18181, mock push 18282, test database 15433), and
  `playwright.config.ts` reuses a server that already answers on them when `CI` is not set: another session's server would be
  used silently. Check that the four ports are free before `npm run test:e2e`
  (`Get-NetTCPConnection -LocalPort 4174,18181,18282,15433 -State Listen` in PowerShell; on this machine it has missed
  listening ports, so also try to open each one from another process) and run one end-to-end suite at a time.
