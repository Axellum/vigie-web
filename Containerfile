# Vigie Web image: the SvelteKit Node server, run as the unprivileged "node" user.
#   podman build -t vigie-web -f Containerfile .
#   podman run --rm -p 3000:3000 -e VIGIE_API_URL=http://vigie-api:8080 vigie-web
FROM docker.io/library/node:22-slim AS build
WORKDIR /app
COPY package.json package-lock.json ./
# npm ci runs it (postinstall): it corrects the PostgreSQL driver.
COPY scripts/patch-postgres.mjs ./scripts/
RUN npm ci --no-audit --no-fund
COPY . .
# The packages the image keeps: the build stops if the driver among them is not the corrected one.
RUN npm run build && npm prune --omit=dev --no-audit --no-fund && node scripts/patch-postgres.mjs --check

FROM docker.io/library/node:22-slim
LABEL org.opencontainers.image.title="Vigie Web" \
      org.opencontainers.image.description="Website for the Vigie API. A personal project, shared in case it helps." \
      org.opencontainers.image.source="https://github.com/Axellum/vigie-web" \
      org.opencontainers.image.licenses="AGPL-3.0-or-later AND MIT AND OFL-1.1 AND CC-BY-4.0"
WORKDIR /app
ENV NODE_ENV=production PORT=3000 HOST=0.0.0.0
# The code; MIT for the copy of the Home Assistant card. The fonts (OFL) and the places (CC BY) keep their own licences.
COPY --from=build /app/LICENSE ./
COPY --from=build /app/LICENSES ./LICENSES
COPY --from=build /app/package.json ./
COPY --from=build /app/node_modules ./node_modules
COPY --from=build /app/build ./build
# The places of the search by name (GeoNames), read by the server on the first search.
COPY --from=build /app/data ./data
# Creates the invitations of the accounts: podman exec vigie-web node scripts/invite.mjs "note".
COPY --from=build /app/scripts/invite.mjs ./scripts/invite.mjs
# The rain soon on a zone, until the app sets it itself: podman exec vigie-web node scripts/rain-alerts.mjs --list.
COPY --from=build /app/scripts/rain-alerts.mjs ./scripts/rain-alerts.mjs
COPY --from=build /app/scripts/subscription.mjs ./scripts/subscription.mjs
# How many phones use the Android app, a day: podman exec vigie-web node scripts/usage.mjs.
COPY --from=build /app/scripts/usage.mjs ./scripts/usage.mjs
USER node
EXPOSE 3000
CMD ["node", "build"]
