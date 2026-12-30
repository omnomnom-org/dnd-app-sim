# dnd-app-sim Worker

Cloudflare Worker that fronts the `sim-service` container, scaffolded from
[`cloudflare/templates/containers-template`](https://github.com/cloudflare/templates/tree/main/containers-template).
It proxies `/api/v1/*` and `/actuator/health` to a single Durable Object-managed container built from the repository-root
`Dockerfile`. The named entrypoint `PartyPage` (`src/party-page.ts`) is the
[Party Builder page's way in](../README.md#the-party-builder-pages-entrance). See the [repository README](../README.md#deployment-cloudflare-containers) for setup and secrets.

```bash
npm ci
npm test              # unit tests; no Docker
npm run typecheck
npx wrangler deploy   # needs Docker, builds and pushes the image
npm run cf-typegen    # after changing wrangler.jsonc
```
