# Porting notes: dnd-app `sim/` -> dnd-app-sim

Source of truth: `Zr0AM/dnd-app`, directory `sim/`, pinned at commit
`8db9df32179604057009203c9effa5bc91c9dd6f` (merge of PR #73). Upstream changes after this SHA are not
tracked automatically; diff `sim/` and `docs/sim/` against it before each phase.

## Decisions

- REST replaces the CLI. `prompt*.ts`, `flows.ts`, `main.ts` are dropped; `config.ts` becomes request DTOs
  with Bean Validation; `engine.ts` becomes an application-layer port; `report-io.ts` becomes a `ReportStore`
  port (filesystem first, D1 later).
- `POST /api/v1/simulate/encounter` is new (not in the TypeScript sim).
- Parity target is statistical equivalence, not bit-exact. Determinism within Java (same seed, same output)
  and label-addressed RNG streams (common random numbers) are still required. (This was the target set when the port
  began. In the event the port matched the TypeScript engine event for event; what is compared with it today is in
  [What pins the engine](#what-pins-the-engine).)
- Hexagonal layout: `domain` (pure Java) / `application` (use cases, ports) / `adapter.in.web` / `adapter.out`, with
  Spring wiring in `config`. Each layer is a Gradle module (`sim-domain`, `sim-application`, `sim-content`,
  `sim-json`, `sim-reports`, `sim-service`; see the README), so the build itself keeps Spring and Jackson out of the core. Each layer is split into feature subpackages; `ArchitectureTest` keeps the layers
  pointing inward and the subpackages of `domain`, `application` and `adapter.in.web` free of cycles.
- Every collaborator is a Spring bean declared in `config` (the simulation thread pool, the clock, job settings and
  limits, the report store and its D1 client and HTTP client, the access filter, rate limiter and interceptor);
  `@ConditionalOnProperty` picks the report store and switches rate limiting. Only controllers and the problem handler
  are component-scanned; `domain` and `application` stay annotation-free and constructible by hand in tests.
- Simulation runs on a bounded, core-sized executor, not virtual threads (CPU-bound).
- Reference data is loaded once at startup into an immutable catalog; no JPA, no `@Cacheable`.
- Reports persist to Cloudflare D1 via its HTTP query API (no JDBC driver exists). `sim.d1.*` holds the
  settings; credentials come from `CF_ACCOUNT_ID`, `CF_D1_DATABASE_ID`, `CF_API_TOKEN` and are never committed.
  The service itself runs on a JVM host, not on D1/Workers. `application-local.yaml` (profile `local`) uses the
  filesystem report store and needs no credentials.
- Seed SQL is copied from `dnd-app/docs/db` by a sync script (Phase 3), not a submodule.
- Monsters are the one place the service deliberately departs from the TypeScript engine. The service compiles them
  with `MonsterCompiler.compile`, which plays Multiattacks, legendary options that are an attack or force a saving
  throw, actions that force a saving throw (breath weapons, with their areas, Recharge and uses a day), alone or as a
  part of a Multiattack, charges, rampages and teleports, creature types, condition immunities and Regeneration, and
  grades how complete each monster is. A second compiler that reproduced the TypeScript engine's monsters was kept
  while tests compared fights with that engine, and went with those comparisons (see [What pins the
  engine](#what-pins-the-engine)). What the service's monsters needed has no TypeScript counterpart:
  `domain.grid.Area`, `combat.SaveAction` and `combat.SpecialMove` with their resolvers, `ai.SaveActionTactics` and
  `ai.SpecialMoveTactics`, and the `ability` and `recharge` events. See [monster-fidelity.md](monster-fidelity.md).
- Heroes depart from the TypeScript engine as well, on the build side. A TypeScript hero kept the standard array at
  every level, could keep armor its class cannot wear and was always proficient with its weapon; its bard cast Bless
  and Haste from level 3 and its warlock had nothing to spend a Pact Magic slot on. Here a hero has a background and
  Ability Score Improvements, gear its class may use, armor that follows from its class, scores and level (it is no
  longer a gene), the class numbers the seed states and a spell package from its class's list and its subclass's
  text, and the reference party's fillers are assembled the way evolved builds are (`content.build.ClassKit`). What
  has no TypeScript counterpart: `AbilityProgression`, `ArmorChoice`, `ClassKit`, `ClassTraining`, `MageArmor`, the
  `Feature` hook for Great Weapon Fighting. See [hero-builds.md](hero-builds.md).

## Port map

| TypeScript (`sim/src/`) | Java (`org.omnomnom.dnd.sim`) |
| --- | --- |
| `rng`, `dice`, `core`, `grid` | `domain.rng`, `domain.dice`, `domain.core`, `domain.grid` |
| `combat` (`actor`=`Combatant`, attack, damage, conditions, feature, encounter) | `domain.combat`; events in `domain.combat.event` |
| `combat/spell` | `domain.combat.spell` |
| `ai/policy` | `domain.ai` |
| `content/ids` and the raw catalog records | `domain.content` (the `ContentSource` port) |
| `content/monster`, `content/multiattack` | `domain.content.monster` |
| `content/character`, `content/caster`, `content/spells`, `content/fillers` | `domain.content.build` |
| `content/martial-features` | `domain.content.feature` |
| `content/load-db` | `adapter.out.content` seed catalog behind the `ContentSource` port |
| `scenario` | `domain.scenario` |
| `opt/genome`, `opt/catalog` | `domain.opt.genome` |
| `opt/evaluate`, `opt/party-evaluate`, `opt/stats`, `opt/anchor` | `domain.opt.evaluation` |
| `opt/nsga2` (`ga` dropped) | `domain.opt.search` |
| `opt/reports`, `opt/roles` | `domain.opt.report` |
| `opt/campaign` | `domain.opt.campaign` |
| `cli/config` | `adapter.in.web.*` request records and validation |
| `cli/engine` | `application.{encounter,evaluation,job,content}` use cases |
| `cli/report-io` | `application.report.ReportStore` port; `adapter.out.report` filesystem and D1 stores |
| `cli/prompt*`, `cli/flows`, `cli/main` | dropped |

## Stacked PR plan

Each PR targets the previous PR's branch; merge bottom-up.

| PR | Branch | Content |
| --- | --- | --- |
| 1 | `claude/stoic-turing-gwooy9` | Phase 0: scaffold, hexagonal layout, D1 and local config |
| 2 | `claude/phase-1-contracts` | Phase 1: [REST contract](api/openapi.yaml), [API conventions](api/README.md), [engine inventory](discovery/engine-inventory.md) |
| 3 | `claude/phase-2-foundations` | `rng`, `dice`, `core`, `grid` |
| 4 | `claude/phase-3-combat` | `Combatant`, attack/damage/conditions/spell resolvers |
| 5 | `claude/phase-4-encounter` | `Encounter` loop, `CombatEvent`, event sinks, cross-language scenario parity |
| 6 | `claude/phase-5-ai` | tactical AI (`policy.ts`) |
| 7 | `claude/phase-6-content` | seed data + sync script, `ContentSource` port, SQLite adapter, monster compiler, multiattack data |
| 8 | `claude/phase-7-builds` | character and caster compilers, spell catalog, class features, fillers |
| 9 | `claude/phase-8-scenarios-eval` | scenario library, maps, reference-party harness, `Stats`, solo and party evaluators (take a hero factory; the genome and catalog arrive with the optimizer) |
| 10 | `claude/phase-9-optimizer` | genome and catalog, NSGA-II (with progress and cancel hooks), reports, role presets, adventuring-day campaign, anchor |
| 11 | `claude/phase-10-rest` | startup catalogs, bounded executor, encounter, eval and campaign use cases, content endpoints, problem+json errors, OpenAPI conformance test |
| 12 | `claude/phase-10b-jobs-reports` | optimize and report-campaign jobs, report store port with filesystem and D1 adapters, report endpoints |
| 13 | `claude/phase-11-hardening` | operator limits, API-key authentication, per-client rate limiting, graceful shutdown, executor metric, profiling notes |

## What pins the engine

The port is complete. While it was being made, tests compared this engine with the TypeScript one on shared inputs:
fights event for event, evaluators and optimizer runs number for number, compiled monsters hash for hash. That showed
the port faithful. It also meant that no rule could be fixed, because the TypeScript engine has rules that are wrong
or missing and any fix broke the comparison. The comparisons are therefore split in two.

- **Golden tests** hold the fights, the evaluators, the optimizer, the compiled monsters and the seed tables to this
  engine's own recorded behaviour. The golden files were first recorded while the engine matched the TypeScript one,
  and were identical in content to the TypeScript answers they replaced. They were recorded again when the monsters
  in them became the service's own (below), and are recorded again whenever the engine is meant to behave
  differently.
- **Reference tests** still compare with the TypeScript sim the ported algorithms that must never drift: the random
  number generator, the labelled streams and the dice. They are the only tests that compare with the TypeScript
  reference.

The inputs are those the comparisons with the TypeScript engine used. They live in
`sim-domain/src/test/resources/reference/`, next to `rng.json`, the one file of TypeScript answers still read.

Every monster in a golden file is compiled by `MonsterCompiler.compile`, as the service compiles it. Until the
comparisons with the TypeScript engine were retired, tests ran on monsters compiled the way that engine compiled them
("legacy mode": ten hand-written Multiattacks, melee attacks only, no save actions). That compiler is gone, and so is
the reason new behaviour had to be switched on by data only the service's monsters carried.

### Golden tests

| Test | Inputs | Golden file | Compared |
| --- | --- | --- | --- |
| `EncounterGoldenTest` | `scenarios.json` | `golden/encounters.json` | 9 hand-written fights, event for event (887 events, all 18 kinds the TypeScript engine has, `dash`, `condition` and `caughtFriends`), and every final state |
| `SweepGoldenTest` | `sweep.json.gz` | `golden/sweep.json` | 360 generated fights (14,998 events): rounds, winner, number of events and a SHA-256 of each fight |
| `BuildSweepGoldenTest` | `build-sweep.json.gz` | `golden/build-sweep.json` | 220 chosen fights of content-built combatants (11,538 events, all 23 kinds), the same way; every hero is a legal character |
| `EvaluatorGoldenTest` | `eval-input.json` | `golden/eval.json` | the solo and party evaluators for 48 heroes, one of each class at each checkpoint level: every metric, interval and run count |
| `OptimizerGoldenTest` | `opt-input.json` | `golden/opt.json` | 90 chains of genome operators, 192 builds through the solo evaluator, the NSGA-II sort and crowding cores on 6 sets of points, six NSGA-II runs with their reports, the adventuring day for the 192 builds, the anchor |
| `SheetGoldenTest` | none: the reference builds | `golden/sheets.json` | the sheets of the 12 reference heroes at every level from 1 to 20: Hit Points, Armor Class, speed, scores and saves, attacks, pools with what a rest gives back, features with their numbers, slots and spells, and the Beast form |
| `LibraryGoldenTest` | none: the rule | `golden/libraries.json` | the budget table, the roster with each monster's kind, the three maps as they are laid out (size, terrain, start cells), and every scenario of the solo and party libraries at the four checkpoint levels for parties of one to six, with the day's fights ([scenarios.md](scenarios.md)) |
| `SqliteContentSourceTest` (the monster tests) | the seeds | `golden/monsters.json` in `sim-content` | all 342 compiled monster templates by SHA-256 of every field of a template except the parameters of its traits (of a trait the engine plays, only the id), three of them in full |
| `SqliteContentSourceTest` (the seed tables) | the seeds | `golden/content.json` in `sim-content` | every weapon (38) and armor (13) of the seed with the Strength it asks for, the 12 classes with their feat levels, training and feature levels, class progression (the Martial Arts die and the uses of Wild Shape included) and spell slots for every class at levels 1-19, experience points by challenge rating |
| `StandardBuildsTest` | none: the code that builds heroes | [`docs/api/standard-builds.json`](api/standard-builds.json) (no stamp) | the standard build and the role builds of the 12 classes at level 20: scores, weapons, shield, armor, style, and what each casts. The web page keeps a copy of the file |

- **Hand-written fights**: spells, stateful test features and 9 scenarios. Five exercise the engine through a small
  scripted "plan" interpreter (melee with resistances and crits; casters with control, buffs, healing and aura; a
  legendary boss with death saves and Lay on Hands; terrain with opportunity attacks, Hunter's Mark and Quickened
  Spell; concentration under heavy hits). Four put the **real tactical AI** in charge. A mismatch prints the first
  differing event. No combatant of these fights or of the generated sweep is a monster: all are stat blocks written
  out in the input. The input gives a boss a number of legendary actions and nothing else (two hand-written bosses,
  and the bosses of 88 fights of the sweep). The test harness turns that into one legendary option, an attack with
  the boss's strongest weapon from where it stands, so these bosses go through the same legendary rule as a compiled
  monster.
- **Generated sweep**: small seeded fights with varied levels, spell loadouts, slot counts, wounds, positions, grid
  sizes and starting conditions, all AI-driven. The AI is a pure function of state, so hundreds of varied states probe
  its decision boundaries far better than a few set pieces.
- **Build sweep**: fights whose combatants are *recipes* built through the content layer: a hero (a genome and a level, built by
  `Genomes.build` as the optimizer and the service build one), a filler of the reference party or a monster of the seed. They go
  through the seed data, the class kits and compilers, every class feature (rage, reckless attack, sneak attack, divine smite,
  martial arts, stunning strike, Dark One's Blessing, Hunter's Mark, aura, Colossus Slayer), the spell catalog, the six reference
  fillers and compiled SRD monsters, driven by the tactical AI. A changed AC, hit-point total, slot count or feature rider anywhere
  diverges a fight. The monsters bring Multiattack routines, legendary options, save actions and Recharge rolls into these fights
  (262 `ability`, 135 `recharge` and 152 `legendary` events of theirs), and since rules version 18 they cast: 37 spells of nine kinds in 17 of the fights, 28 of them with a legendary action. The heroes log 131 uses of Steady Aim, 66 Shields and 125 `ability` events of what they do about a hit, a failed save
  or a fall, and one of the 57 Dashes is made for a Bonus Action. Neither Countercharm nor Self-Restoration is logged in this recording; their own tests hold them. A druid takes
  no form in them: a fight is cut off after four rounds, and until then it has a slot left. The evaluators and the optimizer play
  its form. **Every hero is a legal character as it is written**: the 395 heroes are genomes drawn by `Genomes.randomGenome`, and
  `BuildSweepGoldenTest` asserts that each equals its own repair. (Until the scenarios package the sweep held recipes compiled as
  written that no table would allow, a rogue in chain mail and a level 3 bard with Bless among them.) The monsters of a fight are
  drawn from every monster of the seed with an attack whose XP lies between a quarter of one character's Low budget and the High
  budget of four characters of the fight's level; monsters the engine plays only in part are in that pool on purpose.
- **Evaluators**: the heroes are one build of each of the 12 classes at levels 3, 5, 11 and 17 (the first build of
  its class and level in the optimizer input), each a genome built by `Genomes.build` and its own repair, in the party
  slot of its class's role, run through the real catalog, scenario libraries and reference parties.
- **Optimizer**: 90 chained random, mutate, mutate and crossover steps, genome for genome (the same labelled
  streams, the same draw order); four builds of each of the 12 classes at the 4 checkpoint levels (192 genomes,
  each drawn for its class and legal as written) through `Genomes.build` and the solo evaluator; the NSGA-II sort and
  crowding cores on tied synthetic points; six full NSGA-II runs with every individual's genome, objectives, rank
  and crowding, then their reports, role rescoring and campaign annotation; the adventuring day, eight days each, for
  all 192 builds; and the anchor.
- **What the optimizer runs and days hold.** A run that ends with one build, or days nobody clears, hold the
  optimizer to very little, and which seeds give varied outcomes depends on the scenario library, on the heroes and
  on how the engine plays a fight. Seeds picked by hand had to be picked again with every such change (three times).
  They are now chosen by rule: each of six *slots* is recorded under the smallest seed from 1 to 64 that fulfils the
  slot's condition. Four slots are short runs that must end with four builds, two of them on the front, and three
  ranks: a random population sorted (levels 3 and 17, no generation) and the first selection of survivors (levels 5
  and 11, one generation). Measuring 40 seeds a slot showed that **a run of several generations ends with every build
  on one front whatever the library**: the selection keeps the front. So the two long slots (level 3, four
  generations, four classes; level 5, six generations) are recorded for the breeding chain and asked only to end with
  four builds. Under rules version 23 they are 1 but for two: the short run at level 3 and the long
  run at level 5 take 2, for under 1 they do not meet their conditions.
  The short runs end on 8, 5, 5 and 8 ranks. Of the 48 builds
  a level, 5, 18, 29 and 8 clear the day on some of their eight days at levels 3, 5, 11 and 17. `OptimizerGoldenTest`
  checks all of this on the recorded file (four runs on three fronts, two long runs with four builds, at every level
  a build that clears a day and one that never does). When a run no longer holds what it should, it names the task
  that chooses another seed. When a level's builds all clear the day or none does there is nothing to choose again,
  the day cases being every build of the input: that is a finding about the day, and
  [scenarios.md](scenarios.md#when-the-day-tells-nobody-apart) says what to do with it. What a
  report entry carries and how much a short rest heals also have unit tests that depend on no fight (`ReportsTest`
  on a population made by hand, `CampaignTest`, `HitDiceTest`).
- **Seed tables**: what the content source reads from the seed, which is the source of truth for content. A synced
  seed that changes a weapon, a class or a slot table changes this file, and is recorded and explained like any other
  change. A flat-damage weapon (the Blowgun) has no dice in the seed and is recorded with none: it deals only the
  ability modifier, as it did in the TypeScript engine.
- Because RNG streams are addressed by combatant, spell and target labels, any change to a rule, a label or an AI
  decision shows up as a difference. Nothing is compared with a tolerance: a number must equal the recorded number
  (0.0 and -0.0 count as equal, and a whole number is the same written with or without a fraction). The engine
  computes fractions with operations that give the same result on every machine.

### Recording the golden files

```bash
./gradlew recordGoldenFiles                                            # both modules
./gradlew :sim-domain:recordGoldenFiles --args='--fight sweep-042'     # one fight's full log, nothing recorded
```

`GoldenFileRecorder` (one in the test sources of `sim-domain`, one in those of `sim-content`) runs the engine on the
inputs and writes the golden files. It builds each file with the code the test compares with, and the same engine
always writes the same bytes.

Every golden file of `sim-domain` carries a **stamp**: the rules version and the library version it was recorded
under, and a digest of what the input it was recorded from holds (`libraries.json` and `sheets.json` have no input). The digest is of
the parsed input written in one fixed form, so white space, a newline at the end or the order of an object's members
change nothing, and a gzipped input is read unpacked. The golden tests compare the stamp, so a constant raised
without recording fails. And the recorder refuses to write, naming the file and the constant to raise, when

- `libraries.json` would change and `LibraryVersion.CURRENT` is not higher than the stamp's (a monster of the roster
  whose fidelity tier alone changed stands in the scenarios it stood in: that asks for a higher rules version); or
- another file would change while its input and the library version are those of its stamp and
  `RulesVersion.CURRENT` is not higher than the stamp's: the same input under the same libraries gave another outcome,
  so the rules changed; or
- a file would change that has no stamp on disk: nothing says what it was recorded under. A golden file is recorded
  for the first time when no file of its name exists.

It writes every file or none. Changed libraries change the evaluations and optimizer runs that play them, so when
`libraries.json` is refused that is the one refusal reported: raise the library version and the outcome files are
written with it. A file that changes together with its input, or with the library version, needs no higher rules
version: whether the rules changed as well is then for the author to say.

**The guard stops mistakes, not intent.** Whoever deletes a golden file, edits a stamp or changes a value of an
input can record what they like; the diff of the pull request shows it, and the review is where that is caught. The files of `sim-content` (`monsters.json`,
`content.json`) are not under this guard; a re-recorded one raises the rules version by the rule of
[CONTRIBUTING.md](../CONTRIBUTING.md), and the reviewer checks it.

**A re-recorded golden file is a behaviour change.** Record again only when the engine is meant to behave
differently, commit the files with the change, and explain in the pull request what changed in them and why. A
golden test that fails for a change that was not meant to alter behaviour has found a bug: fix the code, do not
record.

When a sweep test fails it names the fights that differ and leaves the full log of each, as the engine plays it now,
in `sim-domain/build/golden/<name>.json`. To see what a fight was before a change, keep that file, check out the
commit before the change and run the recorder with `--fight <name>`: it writes the same file from that commit's
engine. Then compare the two.

### Reference tests

| Test | Fixture | Compared |
| --- | --- | --- |
| `ReferenceParityTest` | `rng.json` | seed hashing, the generator and the labelled streams, bit for bit |
| `DiceTest` (the reference sequences) | `rng.json` | d20 rolls plain, with Advantage and with Disadvantage, and 8d6+2 |

Nothing else is compared with the TypeScript engine. `OptimizerDetailsTest` pins four run keys as values written in
the test; they are what the TypeScript `runKey` gave for the same text when the port was made.

### Where the inputs come from

The inputs are in `sim-domain/src/test/resources/reference/`. They come from three places:

```bash
./gradlew :sim-domain:chooseGoldenInputs   # opt-input.json, eval-input.json, build-sweep.json.gz: characters and optimizer runs
python3 tools/reference/gen-scenarios.py   # scenarios.json, sweep.json.gz: fights between stat blocks written out
export DND_APP_DIR=/path/to/dnd-app
RUN="node --experimental-transform-types --import ./tools/reference/register-ts.mjs"
$RUN tools/reference/gen-rng.mts           # rng.json: seeds, streams, d20 and dice rolls (the TypeScript answers)
```

**`chooseGoldenInputs`** (`GoldenInputs` in the test sources) needs nothing but this repository. Every hero it
writes is drawn with `Genomes.randomGenome`, so it is a legal character as written. Where an input has to make the
engine show something (an optimizer run that ends on three fronts, a sweep that logs all 23 kinds of event with at
least 50 `legendary`, 50 `recharge` and 100 `ability` events), it takes the smallest seed that does and fails, naming
what it looked for, if none does. The same engine always chooses the same inputs, and **the committed files are held
to the generator**: `GoldenInputsTest` generates all three again (about three seconds) and compares what they hold,
as `MonsterMechanicsFreshnessTest` does for the mechanics file, so an input cannot be edited by hand. **Run the task
when that test says the generator chooses otherwise now** (a change to the engine or the libraries gave an optimizer
slot or the sweep another smallest seed) **or a golden test says its inputs no longer hold what they should, and not
otherwise.** An input that changes hands the recorder a reason for every changed outcome of its own file; the guard
on the rules version then speaks through the golden files whose inputs stayed, which a changed fight moves as well.

`gen-scenarios.py` is deterministic (fixed seed, timestamp-free gzip) and needs no TypeScript. It gives every
creature a cell of its own that is not a wall, since the engine refuses a fight that starts otherwise: a creature
drawn onto a wall or a taken cell is shifted to the free cell beside it without drawing a random number (11 fights
of the sweep); a different Python minor version may draw different `random` sequences, in which case the inputs
change. An input that changes is a reason to record the golden files again, and is explained in the pull request
like any other re-recording.

`gen-rng.mts` runs the original TypeScript (Node 22 with `--experimental-transform-types`, no install needed) from a
checkout of `Zr0AM/dnd-app` at the baseline SHA. `--experimental-transform-types` (not just strip) is needed because
the class-feature sources use TypeScript parameter properties. `register-ts.mjs` is a tiny resolve hook: the upstream
sources use extensionless imports (bundler-style), which Node's ESM loader cannot follow on its own.

The scripts that wrote TypeScript answers the golden files replaced (`gen-encounters.mts`, `gen-eval.mts`,
`gen-content.mts`) are gone with those answers. `gen-opt.mts`, which drew the optimizer input with the TypeScript
optimizer, is gone too: nobody could run it without that application, so its output was being edited by hand.

The seeds are copied, not rebuilt: `scripts/sync-seeds.sh` pins the upstream commit in
`sim-content/src/main/resources/db/SOURCE`.

### Mutation checking the harness

The harness is only as good as the changes it can detect, so each engine/AI port was mutation-tested: introduce a
plausible bug (flip a comparison, change a constant, drop a branch), confirm a test that compares with the TypeScript
engine fails, restore. The figures below were measured then, on the comparisons with the TypeScript engine. Those
comparisons are the golden tests now. For the hand-written fights and the generated sweep the inputs and the
combatants are what they were, so the figures carry over. For the build sweep, the evaluators and the optimizer
neither the inputs nor the monsters are what they were (the monsters are the service's, and the scenarios package
chose all three inputs again and built the libraries they are played on), so the old catch rates were not measured on
what is pinned today. Two samples have been taken on the golden tests since: of 24 hand-made engine mutants 23 were caught, 21 of
them by a golden test, and the one that survived (how a short rest rounded, before the hero had Hit Dice) got a unit test; of 14 optimizer
mutants 13 are caught, and the survivor is the equivalent mutant of the day-clear test named under Phase 9 below.
For the AI, 33 of 37 mutants are caught. The 4 survivors are *equivalent mutants*, changes that cannot alter behavior with the
real catalog: the `max(1, rangeFt/5)` clamp in `approach` (the shortest upstream spell range is 5 ft), the
`isConscious` filter in heal-target selection (dying allies are returned earlier, so it is redundant), the
buff-cast result check (the cast cannot fail once slot, range and action are validated), and the quickened-cantrip
range pre-check (the engine's `castSpell` re-validates range with no side effects).

Phase 7 (content builds) was mutation-checked by a **sample** only: a seeded random subset of mutants of
`CharacterCompiler` (about 20 of 75 tried before the run was cut short; the full run at about 20 s per mutant was too
slow). It exposed real unit-test gaps (plain unarmored AC, the hit-point floor, class gating of Sneak Attack, Divine
Smite and Aura of Protection, the level boundaries for Aura, Focus Points, Stunning Strike and Reckless Attack, Rage's
short-rest recharge), now covered in `CharacterCompilerTest`. The tie in `weaponAbility` (STR and DEX modifiers equal)
is an equivalent mutant. `CasterCompiler`, the feature classes and `SpellCatalog` were **not** mutation-sampled; they
are covered by the build sweep and unit tests only. Finishing that is tracked for the hardening phase.

Phase 8 (scenarios, party harness, evaluators) was mutation-sampled on all nine files (about 10 mutants each): 21
survivors exposed unpinned deployment cells and map sizes, the default run counts, the empty-result and one-run edge
cases, the allies-alive fraction and the objective signs, all now covered by `MapsTest`, `EvaluatorTest` and
`ScenarioTest`. Two survivors are equivalent mutants: the sample-standard-deviation form `(v-m)*(v+m)` sums to the same
value as `(v-m)^2` whenever `m` is the mean, and the Wilson upper clamp at `p = 1` differs only by rounding.

Deliberate differences in the optimizer port:

- `opt/ga.ts` (the scalar GA) is **not ported**: NSGA-II supersedes it and the API exposes no GA.
- `describeGenome` prints the level (`L3 fighter ...`) where upstream prints a literal `L?` placeholder.
- Reports are plain records; the run key hashes a canonical JSON string the caller supplies, so a key matches upstream
  only when the config text is identical (`OptimizerDetailsTest` pins four keys the TypeScript `runKey` produced). The API contract does not promise
  equal keys across implementations.
- NSGA-II gains a progress listener and a cancellation check at generation boundaries, which the job service uses.
- Evaluation inside a run is single-threaded and cached by genome key; parallelism belongs to the job layer (one run per
  executor thread), because results must not depend on thread timing.

Phase 9 (optimizer) was mutation-sampled on seven files (14 mutants each): 28 survivors. The real gaps (default
options and campaign constants, the default leaderboard size, run-key serialization of lists, nested maps and strings,
the catalog's subclass and caster-package data, the pinned role weights, the zero-day and one-day campaign edges, the
benchmark genome) are covered by `OptimizerDetailsTest`; run keys are pinned to values produced by the TypeScript
`runKey`. Equivalent mutants: `<` to `<=` on a continuous random draw in crossover, and the `i > 0` short rest before
the first fight (a fresh hero is already at full HP and resources). Not killable with real content: `||` for `&&` in
the day-clear test, because a solo party win with an unconscious hero cannot happen and the 50-round cap draw is
vanishingly rare.

Phase 10 (application layer and web adapter) was mutation-sampled on eight files (about 12 mutants each): 18 survivors.
The real gaps (the average-rounds accumulator, the exact-capacity boundary, cursor paging across neighbouring slugs,
inclusive challenge-rating bounds, per-member and fixed enemy counts, weapon property names, executor interruption and
daemon workers, request defaults, and the problem `type` and `code`) are covered by `ContentServiceTest`,
`SimulationExecutorTest` and `SimulateApiTest`. Field-error codes for parameter problems now name the constraint
(`Min`, `ValidLevel`) rather than leaking the controller method. The 10b files (jobs, stores, report endpoints) have not
been mutation-sampled.

Phase 11 (limits, access control) and the Phase 10b files were mutation-sampled (about 12 mutants each) on `RateLimiter`,
`SimLimits`, `JobService`, `ReportService` and `AccessFilter`; the filesystem and D1 stores, the D1 client and
`AccessConfig` were sampled afterwards (see the PR). Real survivors (rate-limiter cleanup boundaries, job retention,
campaign progress totals, weight validation, the problem body of 401/429) are covered. Equivalent mutants: the job
start check when a cancel was requested (the cancel flag stops the work at once anyway), cancelling a queued task with
interruption (a queued task is not running), the transient initial campaign progress value, and the key digest slice
that only names a rate-limit bucket.

### Adversarial review fixes

A whole-codebase adversarial review (after Phase 11) found ten defects, all fixed on the PR that introduced them and
merged up the stack: Spring's own 404/405/415 returned as 500; a party id `enemy-0` colliding with an enemy (now `422
reserved-id`); malformed paging cursors returning 500 (now `400 invalid-cursor`); same-millisecond reports skipped by
filesystem paging; failed jobs leaking exception text (now generic unless `sim.jobs.expose-error-detail`); the report
campaign `seed` being ignored (it now seeds the days, as do the single-build campaign seed and an optimization's own
seed); the simulation rate limit bypassable with `;matrix` path parameters (the limit now runs after routing and is
decided by the endpoint); the rate limiter's client table growing without bound (now capped, with amortized cleanup);
`eval` defaults escaping `eval-runs-per-scenario`; and the limiter reading the clock twice per timestamp.

## Port progress

| Area | Status |
| --- | --- |
| `rng`, `dice`, `core`, `grid` | done (Phase 2) |
| `combat`: `Combatant`, attack/damage/conditions/spell types, `Feature` interface | done (Phase 3) |
| `combat`: `Encounter` loop, `CombatEvent`, casting and weapon resolution | done (Phase 4) |
| `ai` (tactical policy) | done (Phase 5) |
| `content`: seed data, `ContentSource` + SQLite adapter, monster compiler | done (Phase 6) |
| `content`: character/caster compilers, spell catalog, class features, fillers | done (Phase 7) |
| `scenario` (maps, library, party harness), `opt/stats`, solo and party evaluators | done (Phase 8) |
| `opt`: genome, catalog, NSGA-II, reports, role presets, campaign, anchor | done (Phase 9) |
| `application` use cases and REST: encounter, eval, campaign, content, errors | done (Phase 10) |
| jobs (optimize, report campaign), report endpoints, report stores (filesystem, Cloudflare D1) | done (Phase 10b) |
| hardening: operator limits, API-key authentication, rate limiting, profiling | done (Phase 11) |

Beyond the port: monster fidelity, fix pass, phase 1 (attack routines, legendary attacks, creature types, condition
immunities, Regeneration, the generated mechanics file, fidelity tiers on the API) and phase 2 (actions that force a
saving throw for damage, area shapes on the grid, Recharge and uses a day, legendary save options, the turn policy's
choice between a save action and attacks, the `ability` and `recharge` events) are done, and of phase 3 what a hit
and a failed save do beyond damage (conditions with a source and an ending, holds and escapes, the `condition` event;
rules version 5), the traits and reactions many stat blocks share, with monsters that die at 0 Hit Points (rules version
7), save actions inside a Multiattack, charges, rampages and teleports (rules version 9), and effects in two stages,
what a charge adds to a hit, pushes and pulls, damage that goes on and the auras a turn starts in (rules version 12); see
[monster-fidelity.md](monster-fidelity.md) for the rest of phases 3 and 4. The first package of
hero correctness (ability scores,
armor and its legality, class numbers, legal spell packages, the fillers) is done; see
[hero-builds.md](hero-builds.md) for what it covers and what is left. Movement is done as far as walking goes: a
move is a walk cell by cell planned on the grid, creatures do not share cells, opportunity attacks are made where a
reach is left, and the turn policy goes round reaches, takes a strike only when it can afford it, attacks an
opponent it can get at, and takes the Dash action where the walk ends out of reach of every opponent (the `dash`
event; rules version 2). How the policy moves, what was measured of the Dash and what the policy does not do is in
[monster-fidelity.md](monster-fidelity.md#one-creature-to-a-cell-and-how-creatures-move). The policy's movement and
the Dash were checked with 91 hand-made mutants against their unit tests alone, no golden file: 81 are caught, and
the 10 left only ask the planner a question whose answer is known, lay the ground out once more or less than
needed, or change a line that no caller reaches or that cannot matter for any weapon or spell there is.

Tests still waiting on later ports: the "casting in the engine" block of `spell.spec.ts` and the `buff`, `control`
and `metamagic` specs use the spell catalog and/or the tactical AI. The golden scenarios already cover the same
mechanics (control, buffs, Quickened Spell); they were recorded while the engine matched the TypeScript one.
