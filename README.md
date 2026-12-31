# dnd-app-sim

Spring Boot port of the `sim/` build-optimization simulator from `Zr0AM/dnd-app`.
See [docs/porting.md](docs/porting.md) for decisions, the baseline SHA and the port map.

```bash
./gradlew build                                              # compile + test + coverage report
SIM_API_KEYS=$(openssl rand -hex 24) ./gradlew bootRun       # http://localhost:8080/actuator/health
```

The service is closed by default: it needs at least one API key in `SIM_API_KEYS` (see
[docs/api/README.md](docs/api/README.md#security)) and refuses to start without one. The `local` profile below turns
authentication off for development.

Requires JDK 21.

## Modules

| Module | Holds | Depends on |
| --- | --- | --- |
| `sim-domain` | the engine, content compilers and optimizer (`domain.*`); plain Java | nothing |
| `sim-application` | use cases and ports (`application.*`) | `sim-domain`, SLF4J |
| `sim-content` | the SQLite seed catalog (`adapter.out.content`) and the seed SQL | `sim-domain` |
| `sim-json` | Jackson mapping for domain and application types (`adapter.json`) | `sim-application`, Jackson |
| `sim-reports` | filesystem and Cloudflare D1 report stores (`adapter.out.report`) | `sim-application`, Jackson |
| `sim-service` | the Spring Boot app: REST, security, configuration | all of the above |

Gradle stops a module from compiling against one it does not declare, and `ArchitectureTest` (in `sim-service`) checks
the package rules inside each module. Shared settings live in `buildSrc`, versions in `gradle/libs.versions.toml`.
Library modules publish test fixtures for one another (`TestJson`, `GoldenFile`, `TestReports`, `TestMapper`). `./gradlew build`
also writes a coverage report across every module to `sim-service/build/reports/jacoco/testCodeCoverageReport`.

## Local development

```bash
./gradlew bootRun --args='--spring.profiles.active=local'
```

The `local` profile (`sim-service/src/main/resources/application-local.yaml`) stores reports on disk under `out/reports`
and needs no Cloudflare credentials. To try the D1 adapter, set `CF_ACCOUNT_ID`, `CF_D1_DATABASE_ID` and
`CF_API_TOKEN` and enable it as described in that file; use a scratch D1 database, not production.

## Seed data

The service reads the SRD reference data (monsters, classes, equipment, spell slots) from SQL bundled in
`sim-content/src/main/resources/db`, copied from `Zr0AM/dnd-app` by `scripts/sync-seeds.sh` (which records the upstream commit and
checksums in `db/SOURCE`). It is loaded into an in-memory SQLite database at startup (about half a second), read once
into immutable catalogs, and then closed. See [NOTICE](NOTICE) for the SRD attribution.

```bash
DND_APP_DIR=/path/to/dnd-app scripts/sync-seeds.sh
```

A sync that changes a weapon, a class table or a monster changes the golden files in `sim-content` and usually those of
the fights in `sim-domain`: raise `RulesVersion.CURRENT`, record them again (`./gradlew recordGoldenFiles`) and say in
the pull request what moved (see [docs/porting.md](docs/porting.md#what-pins-the-engine)). A sync that moves a roster
monster's challenge rating or fidelity changes the scenario libraries as well: see
[docs/scenarios.md](docs/scenarios.md#versions).

### Monster mechanics

The seed holds each monster action as a row of prose. How a monster uses them (its Multiattack, its legendary actions,
where a breath weapon lands and what a successful save does, Regeneration) is transcribed from that prose into
`sim-content/src/main/resources/mechanics/monster-mechanics.json` by a generator, never parsed while the service runs.
Regenerate and commit the file after syncing the seeds or changing the generator or its hand-authored overrides; a test
fails if the committed file is stale.

```bash
./gradlew :sim-content:generateMonsterMechanics
```

Not every stat block is played in full. Each monster carries a fidelity tier and a list of what is missing, returned by
`GET /api/v1/content/monsters`. See [docs/monster-fidelity.md](docs/monster-fidelity.md) for what is modelled, the
assumptions made and the plan for the rest. Heroes are not played in full either: the answer for a hero says which of
its class features are missing, see [docs/hero-fidelity.md](docs/hero-fidelity.md). A person may give a hero one of the
nine species; which traits are played is in [docs/species.md](docs/species.md).

### Scenarios

The fights a hero is judged by are not written by hand. A rule sizes every encounter from the 2024 XP budget of the
level, a roster of the monsters the engine plays, and four shapes of encounter; a test holds the libraries against
measurement, and every result names the rules version and the library version that made it. See
[docs/scenarios.md](docs/scenarios.md) for the rule, what the libraries measure today, what stays weak and what to do
when a change moves them.

### Hero builds

A hero is built from the seed's rules: a background and an Ability Score Improvement at every level its class grants
a feat, shields and weapons its class is proficient with, the best armor it is trained for, can afford at its level
and is strong enough for, the fighting styles and class numbers the seed states, and for a caster a package of spells
from its class's list or its subclass's text. The optimizer's builds and the reference party's fillers are assembled
the same way. See [docs/hero-builds.md](docs/hero-builds.md) for the rules, what makes a build legal and the known
gaps (no feats beyond Ability Score Improvement unless a person picks them, no magic items unless a person names them,
no fighting with two weapons, armor budgets that are the simulator's assumption). Stored reports made before that work are not comparable with those made after it.

What a hero then does with its turn (whom it heals and how it gets there, when it heals or buffs itself, which spells a
turn allows, where its attacks go when their target drops, when a rogue takes aim and whom a mark goes on) is in [docs/hero-play.md](docs/hero-play.md), with where each rule comes from and what the
turn policy deliberately does not do.

## Deployment (Cloudflare Containers)

The service runs as a Cloudflare Container behind the Worker in `worker/` (scaffolded from
`cloudflare/templates/containers-template`). The repository-root `Dockerfile` builds the `sim-service` boot jar and runs
it on a JRE 21 with the `prod` profile (`application-prod.yaml`): reports in D1, API keys required, rate limiting on, and
an executor sized to the instance's vCPUs. The Worker proxies `/api/v1/*` and `/actuator/health` to one named container
instance (jobs and rate-limit buckets are in memory) and returns `404` for everything else. A second, private way in
serves [the Party Builder page](#the-party-builder-pages-entrance). Instance size, the idle
timeout before the container sleeps and the readiness wait are constants in `worker/src/index.ts`; Durable
Object-managed containers do not take them from `wrangler.jsonc`. Keep `INSTANCE` and `sim.executor.threads` in step.

`.github/workflows/build.yml` runs `./gradlew build`, the Worker tests and the SonarQube analysis, once, on pull
requests and on pushes to `main`. On `main` it also tags the release and deploys, once the build and the tests pass; a
failed SonarQube gate turns the run red but does not stop the deploy. The deploy uses the D1 database named by
`CF_D1_DATABASE_ID` (or finds or creates `dnd-app-sim` if that is unset), runs `wrangler deploy` with the Worker secrets
`CF_ACCOUNT_ID`, `CF_D1_DATABASE_ID`, `CF_API_TOKEN` and `SIM_API_KEYS`, then runs `worker/scripts/smoke-test.sh` against
the deployed `workers.dev` URL (health, a keyed encounter, and an optimize report saved to D1 and read back). It reads:

- `production` environment secret `CF_API_TOKEN`: Workers Scripts, Containers, Durable Objects and D1 Edit. Wrangler
  deploys with it and the container reuses it for D1.
- `production` environment secrets `CF_ACCESS_CLIENT_ID` and `CF_ACCESS_CLIENT_SECRET`: a Cloudflare Access service token,
  allowed by a Service Auth policy on the `workers.dev` application, that the smoke test uses to get past Access.
- `production` environment variables `CF_ACCOUNT_ID` and, optionally, `CF_D1_DATABASE_ID`.
- Repository secret `SIM_API_KEYS`: comma-separated API keys clients send as `X-API-Key` or `Authorization: Bearer`.

A deploy with a new image restarts a running container once, before the first request after it goes in: a container takes
its image at its start only, and one that is asked something every 20 minutes would never fall asleep and would go on with
the old program. What it was doing is lost: a fight being played (`502`) or an optimize job.

The `sim_report` table is created on first use. To deploy by hand from `worker/` instead:

```bash
npm ci
npx wrangler d1 create dnd-app-sim                       # prints the database ID
npx wrangler secret put CF_ACCOUNT_ID
npx wrangler secret put CF_D1_DATABASE_ID                # the ID from d1 create
npx wrangler secret put CF_API_TOKEN                     # a token with D1 Edit on the account
npx wrangler secret put SIM_API_KEYS                     # comma-separated keys
npx wrangler deploy                                      # builds and pushes the image, deploys the Worker
SIM_API_KEY=<key> scripts/smoke-test.sh https://dnd-app-sim.<subdomain>.workers.dev
```

### The Party Builder page's entrance

The Party Builder page of [`dnd-app`](https://github.com/omnomnom-org/dnd-app) lets its visitors play fights without an API key.
It reaches the simulator through `PartyPage` (`worker/src/party-page.ts`), a named entrypoint of this Worker: it has no
address of its own, only a Worker or Pages project of the same Cloudflare account that binds it (`service =
"dnd-app-sim"`, `entrypoint = "PartyPage"`) can call it.

- It lets through `POST /api/v1/simulate/encounter` and `GET /api/v1/content/{monsters,weapons,armors,spells,feats,items}`, nothing else.
  A fight's body may be 64 KB (65,536 bytes) at most; a larger one is answered `413`.
- The caller names the visitor in `X-Visitor-Key` with a hash of the address, never the address itself: exactly 64
  lower-case hex characters (a SHA-256), anything else is answered `400`. Each visitor gets
  12 fights and 60 list reads a minute (`ratelimits` in `worker/wrangler.jsonc`). Cloudflare counts these per location and
  roughly: a brake, not a limit on the bill.
- At most 2 of the page's fights run at once, over all visitors; a third is told `busy`. A fight keeps its place until the
  container has answered, also when the visitor has gone, but no longer than 150 seconds from being handed to the
  container: then it is answered `502` and a later answer is thrown away. The fight itself is not stopped by this. A list
  read is given 30 seconds.
- The caller's headers are dropped. The request goes on with a key derived from the first entry of `SIM_API_KEYS`, which
  the container is started with beside the owner's keys. There is no further secret, and the caller never holds a key. All
  visitors together share the per-key limits of the service; the owner's keys keep their own.

**Shutting it off:** set `PARTY_PAGE` in `worker/wrangler.jsonc` to `off` (any value but `on`) and merge to `main`. Every
call is then answered `503` with `code: "closed"`, and the container is not touched. The variable can also be changed in
the Cloudflare dashboard, which acts at once but only until the next deploy puts the file's value back. Do this first:
rolling back the page is not enough, because earlier Pages deployments may stay reachable and keep their binding. Do not
remove `PartyPage` itself while `dnd-app` binds it; its deploys are expected to fail then.

**Rotating keys:** the page's key follows the first key, so there is nothing else to change. A running container keeps the
keys it was started with, so the Worker remembers a hash of them and restarts the container once, before the first request
after they changed. That request waits for the start, and what the container held in memory (jobs, rate-limit counts) is
lost. A container that has not stopped after 30 seconds is waited for no longer: the request is answered `503` with
`code: "restarting"`, and the next one tries again. Code from before a deploy can still answer for a moment, with the old
keys. Changing the repository secret `SIM_API_KEYS` takes effect with the next deploy.

**Rolling the Worker back** to a version from before this entrance: that version starts the container without the page's
key and does not record it. Let the container fall asleep (20 minutes without requests) before deploying forward again,
or the page is told `restarting` for as long as it stays awake, and the container keeps the keys that version gave it.
