---
name: cloud-change
description: "Carry one change of vigie-web (the site or the Android app) from the branch to the merged pull request in a cloud session of Claude Code (CLAUDE_CODE_REMOTE is true), where the owner's own skills, notes and machines are absent. To use there before the first edit. Not on the owner's computer, which has its own recipe."
---

# One change, from a cloud session

[`AGENTS.md`](../../../AGENTS.md) holds the rules. This page is only what differs on a cloud machine: 4 processors, 16 GB, no
notes of the owner, no phone, and `gh pr` and `gh issue` refused (they ask GraphQL): use the GitHub tools of the session, or
`gh api`.

1. **Look first.** `gh api 'repos/Axellum/vigie-web/pulls?state=open&per_page=50' --jq '.[] | "\(.number) \(.head.ref) \(.title)"'`.
   If an open pull request already does it, or edits the same files, say so and stop.
2. **Branch** from `origin/main` (keep the branch the session gave you, if any). One topic. A second topic is a second pull request.
3. **Change and test.**
   - The site: `npm run check`, `npm run format:check`, `npm test`, `npm run test:scripts`, `npm run build`,
     `node scripts/changelog.mjs --check --base origin/main`.
   - A page without a map: `bash scripts/cloud-setup.sh e2e`, then the specs that cover it
     (`CI=1 npm run test:e2e -- e2e/<name>.spec.ts`), and a capture at 375 and 1280 px that you look at.
   - A page with a map: its specs fail behind the proxy of a cloud session (`.wrap[data-ready]` never comes, or the console holds
     errors). `playwright.config.ts` lets the browser resolve OpenFreeMap and this machine only, so not the proxy. Do not open that
     rule: the CI runs these specs. Say in the pull request that you did not see the map.
   - `android/`: `bash scripts/cloud-setup.sh android`, then
     `LC_ALL=C.UTF-8 ./gradlew --console=plain testDebugUnitTest assembleDebug` in `android/` (some tests have accents in their name).
     If Gradle or `sdkmanager` finds no way out, give Java the proxy of `$HTTPS_PROXY`:
     `JAVA_TOOL_OPTIONS="-Dhttps.proxyHost=<host> -Dhttps.proxyPort=<port>"`.
     If the SDK cannot be reached, the workflow `Android` of the pull request builds and tests it.
4. **Commit** your changes, files staged one by one, and undo the rest, until `git status --short` is empty: a file that is not
   committed is not in the diff.
   Then **read your own diff** (`git fetch origin`, `git diff origin/main...HEAD`) for what must not be public: a key, the place
   where somebody lives, an address or a path of a private machine.
5. **Pull request** against `main`: what changes, why, what was run and its result, what was not checked. A visible change comes with
   what was looked at, and how.
6. **Review.** Give the whole diff and the claim of the pull request, not your opinion of it, to a subagent that did not write the
   change. It looks for a wrong result, a test that would pass without the change, a missing language, a private detail. Fix, then
   write the verdict in a comment.
7. **Merge** once the required checks are green on the head commit (`Types, format, unit and end-to-end tests`,
   `Container image builds and serves`, `Caddy of the rented server builds and accepts its Caddyfile`, `Gitleaks, full history`, and
   `Android app, unit tests and debug build` when `android/` changed:
   `gh api repos/Axellum/vigie-web/commits/<sha>/check-runs --jq '.check_runs[] | "\(.name): \(.conclusion)"'`) and the review leaves
   nothing to fix: `gh api -X PUT repos/Axellum/vigie-web/pulls/<n>/merge -f merge_method=squash -f sha=<sha>`.
   Leave it open when the owner asked to look first, or has to choose how something looks.
8. **Last message**, in French: the pull request, what was run, what was not checked, and that nothing is deployed.
