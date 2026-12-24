#!/usr/bin/env bash
# Prepares a fresh Linux machine for this repository: a cloud session of Claude Code (Ubuntu 24.04) or a container.
# Run it again at will: what is installed and has not changed since is skipped.
#
#   bash scripts/cloud-setup.sh            the pinned packages (npm ci)
#   bash scripts/cloud-setup.sh e2e        also Playwright's Chromium, for npm run test:e2e (not the specs of the map: behind
#                                          a proxy playwright.config.ts keeps them from OpenFreeMap. The CI runs them)
#   bash scripts/cloud-setup.sh android    also the Android SDK, for android/gradlew (a JDK 17 or newer must be there)
#
# It reaches the npm registry; `e2e` also cdn.playwright.dev and Ubuntu's archive, `android` also dl.google.com. A cloud
# environment must name cdn.playwright.dev and dl.google.com in its allowed domains: they are not in the default list.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

case "${1:-}" in
  "" | e2e | android) ;;
  *) echo "usage: bash scripts/cloud-setup.sh [e2e | android]" >&2; exit 2 ;;
esac

if ! node -e 'const [major, minor] = process.versions.node.split(".").map(Number); process.exit(major > 22 || (major === 22 && minor >= 17) ? 0 : 1)'; then
  echo "Node.js 22.17 or newer is needed (a cloud session has 24 too: PATH=/opt/node24/bin:\$PATH)" >&2
  exit 1
fi

# npm ci empties node_modules, so the mark of a finished install goes with it.
stamp=node_modules/.cloud-setup
wanted=$(cat package.json package-lock.json scripts/patch-postgres.mjs scripts/cloud-setup.sh | sha256sum)
if [ "$(cat "$stamp" 2>/dev/null)" = "$wanted" ]; then
  echo "node_modules: nothing to do"
else
  npm ci --no-audit --no-fund
  echo "$wanted" >"$stamp"
fi

if [ "${1:-}" = e2e ]; then
  npx playwright install --with-deps chromium
fi

if [ "${1:-}" = android ]; then
  sdk="${ANDROID_HOME:-$HOME/android-sdk}"
  manager="$sdk/cmdline-tools/latest/bin/sdkmanager"
  if [ ! -x "$manager" ]; then
    # Google's command-line tools 24.0, with the checksum its repository publishes (repository2-3.xml).
    if ! command -v unzip >/dev/null; then
      sudo=""
      [ "$(id -u)" = 0 ] || sudo=sudo
      $sudo apt-get update -q
      $sudo apt-get install -qy unzip
    fi
    archive=$(mktemp)
    curl -fsSL -o "$archive" https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip
    echo "004febf4fc1c08a429c3a8bb9811ce5b48c69652  $archive" | sha1sum --check --quiet
    mkdir -p "$sdk/cmdline-tools"
    rm -rf "$sdk/cmdline-tools/latest" "$sdk/cmdline-tools/cmdline-tools"
    unzip -q "$archive" -d "$sdk/cmdline-tools"
    mv "$sdk/cmdline-tools/cmdline-tools" "$sdk/cmdline-tools/latest"
    rm -f "$archive"
  fi
  # The platform and build tools of android/README.md.
  if [ ! -f "$sdk/platforms/android-37.0/package.xml" ] || [ ! -f "$sdk/build-tools/36.0.0/package.xml" ]; then
    (yes || true) | "$manager" --licenses >/dev/null
    "$manager" --install "platforms;android-37.0" "build-tools;36.0.0"
  fi
  # Only the line of the SDK: this file may hold others (android/README.md).
  others=$(grep -v '^sdk\.dir=' android/local.properties 2>/dev/null || true)
  printf '%s\n' ${others:+"$others"} "sdk.dir=$sdk" >android/local.properties
  echo "Android SDK: $sdk (android/local.properties points at it)"
fi
