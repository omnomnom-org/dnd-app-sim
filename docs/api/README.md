# REST API design

Contract: [`openapi.yaml`](openapi.yaml) (OpenAPI 3.1, validated). This page holds the conventions the
schema cannot express and the reasoning behind them. Everything marked **proposed** is a default to
confirm, not a measured value.

## CLI to REST mapping

The REST service replaces the `sim/src/cli` entry point of `Zr0AM/dnd-app`. The menu, prompt and
argv code is dropped; the pure parts survive as request DTOs and application ports.

| CLI (`npm run sim`) | REST | Notes |
| --- | --- | --- |
| `optimize` / `run` | `POST /api/v1/simulate/optimize` (202 + job) | `RunConfig` minus `outDir` |
| `eval` | `POST /api/v1/simulate/eval` | explicit genome replaces the per-seed random genome plus gear overrides |
| `campaign` (one build) | `POST /api/v1/simulate/campaign` | |
| `campaign` (saved report) | `POST /api/v1/reports/{id}/campaign` (202 + job) | overwrites the report, as the CLI did |
| `rescore` | `POST /api/v1/reports/{id}/rescore` | pure; `save` opt-in |
| `browse` | `GET /api/v1/content/*` | classes, roles, scenarios, plus monsters, weapons, armors, maps, party templates |
| `--help`, `prompt.ts`, `flows.ts`, `main.ts` | dropped | OpenAPI and Swagger UI replace them |
| (none) | `POST /api/v1/simulate/encounter` | new capability |

Flag validation in `cli/config.ts` (`applyFlags`) becomes Bean Validation plus a small semantic
validator; the error messages there are the source for the `Problem.errors` text.

## Determinism, seeds and common random numbers

- A request with the same body (including `seed`) returns the same result. If `seed` is omitted the
  server draws one and echoes it, so any run can be reproduced.
- `seed` is an unsigned 32-bit integer (the TypeScript RNG is 32-bit). Values outside the range are
  rejected rather than silently wrapped.
- Per-run seeds derive from `(seed, scenarioKey, runIndex)`. `scenarioKey` identifies the enemies and
  map, never the party or genome. This preserves the TypeScript property that two builds in one
  scenario face identical enemy rolls (paired comparison, far fewer samples for a given confidence).
- Parity target with the TypeScript sim is **statistical equivalence**, not identical event logs, so
  the RNG algorithm need not match `mulberry32`/`xmur3`. Determinism within Java and label-addressed
  streams are required. (This was the target when the contract was written. The port went further: the
  generator, the streams and the dice match the TypeScript ones exactly and are still tested against them. Nothing
  else is compared with the TypeScript sim any more; see [../porting.md](../porting.md#what-pins-the-engine).)
- `runKey` (and so `reportId`) is a stable hash of the config in the Java implementation. It is not
  equal to the TypeScript `runKey` for the same config.

## Jobs and progress

`optimize` and report campaign annotation are always jobs. States: `queued`, `running`, `succeeded`,
`failed`, `cancelled`. Progress for NSGA-II is `initial-population` (1 step), then `generation`
(`completed` of `generations`), then `campaign` when requested. The TypeScript `runNsga2` has no
progress callback (cli.md lists it as a later nicety); the Java domain adds a listener port.

Cancellation is cooperative at generation boundaries. Jobs are held in memory in v1 (a restart loses
queued and running jobs; finished work lives in the report store). Persisting jobs is out of scope
until the D1 report store lands.

## Reports

- `GET /reports/{id}` returns the TypeScript `RunReport` (version 1) field for field. Additions are
  optional and additive: per-entry `ci` (the evaluator already computes win-rate, damage and
  HP-retained intervals but the TypeScript report drops them; the D1 `SimResult` design wants them) and
  top-level `engine`, which every report made from rules version 1 on carries (see "Comparing two results"
  below). Readers must ignore unknown fields.
- `reportId` is the `runKey`. Re-running an identical config overwrites, as `sim/out/<runKey>.json`
  did. Whether to keep versions instead is an open question (below).
- `describeGenome` no longer emits the `L?` placeholder noted in status.md; descriptions include the
  level.
- Weighting stays post hoc. Raw objectives and per-objective bounds are stored so clients and the
  `rescore` endpoint reweight without re-simulating (the contract `ui-integration.md` relies on).

## Encounter endpoint

- The engine only needs a list of combatants, a grid and a round cap, so the request is a plain party
  and enemy list. Reference-party composition (R6/R4/R3 and role-slot substitution in
  `scenario/party.ts`) is data the client can read from `GET /content/party-templates` and compose;
  the encounter endpoint does not duplicate it.
- Party members are `build` (a genome) or `filler` (a frozen role build). A member may name its own
  `level` and then is [put together by a person](#a-party-that-somebody-put-together). Enemies are monster slugs
  with counts, a library `scenarioId`, or a [`challenge`](#a-fight-by-its-size): exactly one of the three. A library scenario is built for the request's level
  and, for a party, for the number of party members: `GET /content/scenarios?level=&partySize=` lists the
  ids with their monsters, XP and budget (`partySize` 1 to 6, 4 unless given). The ids are
  `<solo|party>-l<level>-<shape>-<difficulty>`, and which difficulties there are
  [goes by the level](../scenarios.md#which-difficulties-make-a-library). An id that a library had and has no longer
  is `422 retired-scenario`: those of the hand-written libraries (`horde`, `boss-young-dragon`, `l3-pair-goblins`,
  ...), the party ids of level 5 at Moderate that went with library version 3, and those that went with version 4: the
  party ids of levels 11 and 17 at Moderate and the solo ids of level 17 at Easy.
  [../scenarios.md](../scenarios.md#the-retired-scenarios-for-a-client-that-wants-one-back) lists their
  monsters for a client that wants to send them as `enemies`.
- `MemberStats.survivalRate` counts a member that is not dead, so one at 0 Hit Points survived;
  `standingRate` counts a member that is conscious at the end.
- Placement uses the map's deployment cells in order. `open-field` and `corridor-chokepoint` have one
  party start (`heroStart`) and six enemy cells; `party-field` (22x14) has six party and 30 enemy
  cells. Over-capacity is `422 over-capacity`. Single-hero requests default to `open-field`, larger
  parties to `party-field`.
- Monsters with no usable attack (4 of 342 SRD monsters: the seahorse, the shrieker fungus and two vampire
  forms) are rejected with `422 monster-has-no-attacks` rather than
  producing a fight where they idle. **Proposed**; the alternative is to allow them.
- Not every stat block is played in full. `GET /content/monsters` returns each monster's `creatureType`,
  `attacksPerTurn` and `fidelity`: a tier (`full`, `partial`, `minimal`) and the rows of the stat block the
  engine does not play. A client should show the tier wherever it shows a result against that monster. See
  [../monster-fidelity.md](../monster-fidelity.md).
- A regenerating monster logs a `heal` event with itself as source and target at the start of its turn.
- A `concentrationBroken` event says that a creature's concentration ended before its spell did: it failed the
  save against damage, started another spell that needs concentration, or dropped to 0 Hit Points, died or became
  Incapacitated. Everything it sustained ended with it. A spell that runs out by itself logs nothing.
- A creature that gains or loses a condition logs a `condition` event: `target`, `condition`, `source` (whose effect it
  is), `cause` and `applied`. When it is gained the cause is the name of the attack, action, spell or feature; when it
  is lost, `ended`, `saved`, `stood-up`, `escaped`, `let-go`, `damage` or `woken`. Whoever adds and removes the
  conditions of these events has the ones the creature has; a creature at 0 Hit Points is Unconscious without one
  (`down` says so). Limits that are no condition (a slowed Speed, no Reactions) log nothing. For an attack made on a
  creature's own turn and for an `ability` the conditions follow the event; for a `spell`, an `opportunity` attack and a
  `legendary` attack they come before it, as `down` and `death` do.
- A creature that fails its save against a `Hypnotic Pattern` gains `charmed` and `incapacitated` (since rules version
  23; before, `incapacitated` alone), and loses both together.
- A held creature that spends its action to break free logs an `ability` event named `Escape` with 0 `targets` and 0
  `damage`; if it comes off, `condition` events with the cause `escaped` follow.
- A rogue that takes Steady Aim logs an `ability` event of that name at the cost `bonus-action`, with 0 `targets` and 0
  `damage`; the attack it aimed for follows.
- **A monster casts the spells of its stat block** (since rules version 18, as what the next point says) and logs a
  `spell` event for each cast, as a hero does: no `attack` for its attack rolls and no `ability` for its saving throws.
  Paid for with a legendary action, between the turns of others, the event has a `cost` of `legendary`; else it has no
  `cost`.
- A creature that a `Command` was given loses its next turn: a `condition` event says that it is Prone, with the spell
  as its cause, and a `controlDenied` event that the turn is gone, in the place of its `turn` event. One that a `Fear`
  drives away logs a `dash` and a `move` right after its `turn` event, whatever plays it.
- **A creature that is banished** (a gold dragon's `Banish`, since rules version 18) is away from the fight until the
  dragon's next turn, and nobody can reach it. The `condition` event of its Incapacitated, with the option as its cause,
  says that it is gone, and the one that ends it that it is back: on its cell, or on the nearest free one, and then a
  `move` with `costFt` 0 follows.
- A creature that casts Hunter's Mark or Hex logs a `spell` event and then `marked`; one that moves its mark to another
  creature logs `marked` alone.
- When Haste ends on a creature, whatever ended it, a `condition` event says that the creature is Incapacitated, with the
  spell as its cause. The turn it loses has no `turn` event, and no `controlDenied` either, which names opponents only.
- A monster that uses an action that forces saving throws (a breath weapon, a roar) logs one `ability` event for
  the use: its cost, how many conscious creatures had to save and the damage to all of them together, which is 0 for an
  action that deals none. There is no
  event for a single saving throw yet. **Since rules version 9 such a use may be a part of a Multiattack:** the event then
  stands among the `attack` events of the same turn, in the stat block's order, still at the cost `action`, and there may
  be more than one of them in a turn. `attacksPerTurn` does not count a part that is always such a use. While a Recharge
  action is spent, the monster logs a `recharge` event with its d6 at the start of each of its turns, before the `turn` event.
- Four more things a creature's stat block gives it log an `ability` event since rules version 7. **What happens at its
  death** (`Death Burst`, cost `none`) comes after its `death`, with the saving creatures and the damage as for any save
  action, and nothing is logged when nobody is near enough. **A parry** (`Parry`, `Riposte`, cost `reaction`) comes before
  the event of the attack it turned into a miss; the counterattack of a riposte is in its `targets` and `damage`. **A
  `Legendary Resistance`** (cost `none`, 0 and 0) says that a saving throw that failed succeeds instead.
- **What a hero does about a hit** (since rules version 15, as the next two) comes before the event of the attack, like a parry. `Uncanny Dodge` and `Deflect Attacks` are `ability` events
  of the creature that was hit, at the cost `reaction`, with 0 `targets` and 0 `damage`; the `damage` of the attack that follows is what was left of
  it, and may be 0 though it hit (`hit` says so for an `attack` and an `opportunity`; a `legendary` event has no `hit`, so that a hit for 0 and a miss
  look alike there). **Shield is a `spell` event** (the level of its slot, 1 unless a higher one is used since rules version 26,
  1 in `targets`, no damage) **that comes on another creature's turn, or on the caster's
  own when it walks out of a reach**, and the attack after it is a miss. The five points of Armor Class it goes on having until its next turn have no event of their own.
- **A failed save that is rolled again** logs an `ability` event named `Indomitable` or `Disciplined Survivor` at the
  cost `none`, 0 and 0. What came of it is in what follows, as for every save. Since rules version 20 that may be a death
  save: the `deathSave` that follows then holds the new roll, and the first is not in the log. When a bard
  has the save rolled again (since rules version 19) the event is `Countercharm` at the cost `reaction`, and its
  `source` is the bard. It comes before one of the other two, if that is needed as well.
- **A monk that takes a condition off itself** (since rules version 19) logs `Self-Restoration` (`ability`, cost `none`,
  0 and 0) at the end of its turn, and `condition` events with the cause `ended` follow. A barbarian's Rage that ends a
  fright or a charm has no event but these last. **A creature that walks into a paladin's aura with a fright, or out of
  it,** logs no `condition` event: it has the condition all the time, without its effects inside. So it is with the
  `charmed` and `incapacitated` of a `Hypnotic Pattern`.
- **A barbarian that would drop** while it rages logs `Relentless Rage` (`ability`, cost `none`, 0 and 0). If the save comes off a `heal` with
  itself as source and target follows, and no `down`: what it was hit with took all of its Hit Points but one, and the `heal` is the rise from that
  to twice its level. If not, `down` follows. All of them stand in the log where `down` would. The per-member `avgHealingDone` counts that `heal` as any other; the optimizer's `support` does not.
- A monster's `Charge`, `Rampage` and `Teleport` (since rules version 9) log an `ability` event of that name at the cost
  `bonus-action` (one `Teleport` costs `action`), with 0 `targets` and 0 `damage`. A teleport's `move`, and the `move` and the
  `attack` of a rampage, follow it. A charge adds half the creature's Speed, for the xorn all of it, to
  the movement of that turn: the walk after it, all its `move` events together, may cost up to one and a half times the Speed (the
  xorn: twice), and after a `Charge` and a `dash` up to two and a half times (the xorn: three times). A Recharge that such a move
  spends is rolled for with `recharge` events as any other.
- **Longer effects** (since rules version 12). A creature that wakes a sleeping ally logs an `ability` event named
  `Wake` at the cost `action`, with 0 `targets` and 0 `damage`; the `condition` events with the cause `woken` follow.
  **Damage that goes on** (a poison, an infernal wound) is an `ability` event at the start of the turn of the creature
  that bears it: the `source` is whoever caused it, the name that of the attack or action it came with, the cost `none`,
  1 in `targets`, and `damage` and `taken` as for any other damage; a wound that costs Hit Points without damage has
  those the creature lost in both. It follows what it caused (`down`, `death`, `deathSave`), and for a creature that
  lies at 0 Hit Points it is 0 and 0, as for an area. What a monster's spell still does at the end of the next turn of
  whom it hit (`Acid Arrow`, `Vitriolic Sphere`) is logged the same way, at the end of that turn. **An aura that a turn
  starts in** (`Stench`, `Fear Aura`, `Vile Appearance`) logs one such event for each creature that saves against it,
  with 0 `damage`. **A push or a pull** is a `move` of the creature that is moved, with `costFt` 0 and its whole path;
  it comes before the conditions of the same sentence, and nobody strikes at the creature on its way.
- A monster dies when it drops to 0 Hit Points (rules version 7): `down` and `death` come together, and no `deathSave` of
  a monster is ever logged. A hero still rolls.
- An area that deals damage (a spell with an area, a breath, an emanation) also hurts the opponents that lie in it at
  0 Hit Points. They fail a Strength or Dexterity save without rolling and roll any other; the damage is a failed
  death save, and death when it equals their Hit Point maximum. They are **not** in the `targets` of the `spell` or
  `ability` event and what they take is in neither its `damage` nor its `taken`. What happened to them is
  in their own events: a `deathSave` with `cause: damage`, and a `death` if it killed.
- **An area catches whoever stands in it, on either side** (since rules version 21). Those of its user's own side, and the user itself where a sphere
  covers it, make the same saves and take the same as opponents do. They are **not** in the `targets`, the `damage` or the `taken` of the
  `spell` or `ability` event: an event of the kind `caughtFriends` just before it has the `source`, the name of the area in `what`, how many
  `friends` had to save, those at 0 Hit Points included, and their `damage` and `taken`. What became of each is in its own events (`condition`, `down`, `death`,
  `deathSave`, `concentrationBroken`). An area that catches opponents alone has no such event, and its log is what it was. A `Death Burst` or an aura that
  reaches nobody but its own side has the `caughtFriends` event alone, and what a poison or a spell of its own side costs a creature later is one as well, with 1 in `friends`.
- A `deathSave` event is a death save rolled at the start of a turn spent at 0 Hit Points, or one failed without a roll
  because the creature took damage there: the latter has `cause: damage` and a `d20` of 0, and there is one for each
  failure the damage cost. To count a creature's failures from a log, a rolled 1 is two and every other `deathSave` that
  is not a success is one; the count starts again when the creature gets up (a rolled 20) and whenever it falls anew
  (`down`). The `cause` member is new with rules version 3 and absent on a rolled save, so a reader that does not know
  it still reads every event it knew. `bonus` (since rules version 20) is what was added to the `d20` when something was
  (a Bless, a paladin's aura, a monk's proficiency, a fighter's level on a new roll); `success` counts it in, but a
  rolled 1 stays two failures and a rolled 20 brings the creature back whatever it is. One case where the count runs
  ahead: damage at 0 Hit Points that equals the creature's Hit Point maximum kills it outright, and is logged with one
  `deathSave` of `cause: damage` before the `death` although the engine did not count that failure (the creature died of
  the damage, not of a third failure). So a `death` after fewer than three counted failures is damage of the maximum,
  and the count is one ahead only for a creature that is dead.
- A gap with the section `on-fail` names a save action that is played and does something more on a failed save that is
  not (a push, a curse); one with the section `on-hit` says the same of an attack. A gap with the section `spell` is a
  spell that the monster lists and never casts here, while it casts others of its list; one that casts none of them has the
  gap `action` / `Spellcasting` instead.
- `includeLog` returns one run's `CombatEvent[]`, selected by `logRun`. There are 23 event kinds: 18 mirror
  `sim/src/combat/encounter.ts`, and `ability` (a creature used a named ability that is neither an attack nor a spell,
  such as a breath weapon, a Charge or Steady Aim), `caughtFriends` (its area has caught its own side), `recharge` (it rolled to get such an action back), `dash` (it
  spent its action on the Dash action, for extra movement equal to its Speed that turn) and `condition` are this
  service's own. A `dash` comes before the `move` it pays for, which may then cost up to twice the creature's Speed
  (more after a `Charge`, see above), and no `attack` by that creature follows on that turn; a Bonus Action may (a `spell`, an `ability`). One with the
  `cost` `bonus-action` (since rules version 17: a monk's or a rogue's) left the action, and attacks follow. The shared
  policy takes the Dash seldom: only when the walk ends where no opponent can walk up and strike (see
  [monster-fidelity.md](../monster-fidelity.md#one-creature-to-a-cell-and-how-creatures-move)). A `move` carries the
  `path` it walked, from `from` to `to`: a walk that an opportunity attack interrupts is logged as one `move` for each
  stretch, with the `opportunity` between them, a creature put back off an occupied cell as one more `move` of cost 0,
  and a teleport as a `move` whose path is its two cells. The TypeScript log has no `path`. In Java the events are
  domain records in a sealed interface; the `kind` discriminator is added by a Jackson mixin in the web adapter so
  `domain` stays free of Jackson (enforced by ArchUnit).
- **`damage` and `taken`.** Every event with a `damage` (`attack`, `opportunity`, `spell`, `ability`, `caughtFriends`, `legendary`) has a `taken`
  beside it: `damage` is what was dealt after the target's defenses, and `taken` (new with rules version 11) the Hit Points the target
  lost by it, temporary ones included. 30 damage to a creature that has 4 Hit Points is a `damage` of 30 and a `taken` of 4.
- **What the optimizer scores is what was taken.** The `offense` objective, and with it `avgDamageDealt` of a report's builds, sums the
  hero's `taken` since rules version 11: 30 damage to a creature that has 4 Hit Points counts 4. The `support` objective is Hit Points as
  well: those the hero restored, and `avgBuffTaken`, those that attacks took away which would have missed without its buff or which its
  Haste gave. A hero's own attack that its own buff turned into a hit counts in both, in `offense` as its attack and in `support` as its
  buff. `avgBuffAssists` still counts the attacks its buffs touched, and is no part of the objective any more. `efficiency` is unchanged.
- Per-member `avgDamageDealt` counts the `damage` of `attack`, `opportunity`, `spell`, `legendary` and `ability` events. The
  TypeScript hero counters omit `legendary`, which undercounts bosses. What an area did to its user's own side (`caughtFriends`) is in no statistic, and
  neither is a turn that a friend lost by it.

### A party that somebody put together

A member that names its `level`, 1 to 20, is a character of that level, so one party can mix levels. The request's
`level` is then needed only for members that name none, and with a `scenarioId` (3, 5, 11 or 17: it picks the library,
and members may differ from it). Every other request is answered as it was.

```json
{"party": [
  {"type": "build", "level": 5, "name": "Brakka", "role": "tank",
   "genome": {"classSlug": "fighter", "weaponName": "Longsword", "shield": true}},
  {"type": "build", "level": 4, "name": "Pip", "genome": {"classSlug": "rogue"}},
  {"type": "build", "level": 5, "abilityScores": {"str": 10, "dex": 14, "con": 13, "int": 12, "wis": 11, "cha": 8},
   "genome": {"classSlug": "fighter"}},
  {"type": "filler", "level": 6, "role": "healer"}],
 "enemies": [{"monsterSlug": "troll", "count": 2}], "runs": 200, "seed": 7}
```

**What is given is played as given, or the request is refused.** Nothing of a hero is drawn at random. A field that is
left out comes, in this order, from the build of the `role`, from the standard build of the class, and for armor from
the [armor rule](../hero-builds.md#the-armor-a-hero-wears) at the hero's own scores. A filled value yields to a named
one: a role's shield gives way to a named two-handed weapon.

| Field of a build with `level` | What it does |
| --- | --- |
| `genome` | the class, and any of its gear and style. A field the rules would change is `422 gear-does-not-fit`; a caster and a monk take no gear field (`422 gear-not-used`) |
| `name` | shown in the answer. It is not an id, goes into no seed or report, and changes no die |
| `role` | picks scores and gear that are not given. Feats, items and species are not chosen by it yet |
| `species` | one of the nine species, with its option where it has one ([chosen species](#chosen-species)). Left out: none, and no traits |
| `abilityScores` | the six scores on the sheet at this level, each 1 to 30, with nothing added. Not beside `genome.abilityAssignment` or `baseScores` |
| `baseScores` | the six scores the hero was created with, rolled or bought with points, each 3 to 18; the rest is added to them ([rolled scores](#rolled-scores)) |

The roles a class offers (another is `422 role-not-offered`). Roles joined by `=` are played by one build:

| Class | Roles |
| --- | --- |
| fighter, barbarian | tank, sustained-dps |
| paladin | tank = buffer, burst |
| ranger | sustained-dps, tank |
| rogue | burst, sustained-dps |
| monk | burst = controller |
| cleric, druid | healer |
| bard | buffer = healer = controller |
| wizard | controller = burst |
| sorcerer | burst = controller |
| warlock | sustained-dps = controller |

**The answer** says what was played. A member that named a level has `level`, and a build among them has `hero` instead
of `genome`: subclass (from level 3), scores, gear, Fighting Style, Hit Points, Armor Class, Speed and spells, with

- `from`: per field `user`, `role` or `standard`;
- `notes` (`{field, code, text}`): `settled` (a Champion of fighter 7 or higher has every style that helps, whichever
  was named), `unusual` (a score above 20 below level 19, or armor too heavy for the Strength), `role-incomplete`,
  `role-same-hero` and `mage-armor` (Mage Armor was cast before the fight and is in the Armor Class, for one level 1
  slot);
- `fidelity`: how much of the hero the simulator plays. `tier` (`full`, `partial`, `minimal`) and `text`, one line for
  a person to read, say what of the class features and of what was chosen is missing
  ([hero-fidelity.md](../hero-fidelity.md)). `entries` is what is not played, or not wholly: the class features, and for
  a hero whose spells were chosen an entry for them as a whole and one for each spell.

#### Rolled scores

A person who rolled their ability scores, or bought them with points, gives the six numbers they had before anything was
added:

```json
{"type": "build", "level": 5, "baseScores": {"str": 9, "dex": 16, "con": 14, "int": 11, "wis": 12, "cha": 7},
 "genome": {"classSlug": "fighter", "weaponName": "Rapier"}}
```

- They take the place of the standard array. The background, the increases and feats of the levels and the features of
  level 20 are added as for the array ([how](../hero-builds.md#ability-scores)), and `hero.abilityScores` in the answer
  shows what they became. `hero.from.abilityScores` is `user`.
- The role and the standard build still give the gear that is not named, whatever the scores are. Name a weapon that suits
  them: a fighter with a high Dexterity and a low Strength would otherwise fight with the standard Greatsword.
- All six are needed, whole numbers from 3 to 18, which is what three dice can give. A missing one (`required`) or one
  out of range (`out-of-range`) is `400 invalid-request`, with its path, such as `party[0].baseScores.str`. `null` counts
  as left out.
- One set of scores is taken: beside `abilityScores` or `genome.abilityAssignment` it is `422 two-ability-scores`.
  Without `level` it is `422 level-required`, and on a `filler` `422 unknown-field`.

**Refused, never dropped.** A member of this endpoint, its `genome`, its `abilityScores` and its `baseScores` hold no
field the service does not read: `422 unknown-field`, also on a member without `level`. The names `classes`,
`subclass`, `effects`, `equipment` and `notPlayed` are kept for what is not built yet and are `422 not-built-yet` with
the field's path (`null` and `[]` count as left out). `eval`, `campaign` and `optimize` refuse the same names in the
same way (`optimize` has a `classes` field of its own) and go on ignoring every other unknown field, as this endpoint
does outside its members. They refuse `species`, `spells`, `background`, `feats` and `items` too, and so does a
`genome`.

### Chosen species

A build with `level` may carry `species`:

```json
{"type": "build", "level": 5, "genome": {"classSlug": "fighter"},
 "species": {"species": "goliath", "option": "giant-ancestry-fires-burn"}}
```

```json
{"type": "build", "level": 5, "genome": {"classSlug": "cleric"}, "species": {"species": "human"},
 "feats": [{"feat": "alert", "from": "species"}]}
```

- `species` is one of `dragonborn`, `dwarf`, `elf`, `gnome`, `goliath`, `halfling`, `human`, `orc` and `tiefling`.
  `option` is the ancestry of a dragonborn, the lineage of an elf or a gnome, the giant ancestry of a goliath or the
  legacy of a tiefling; it is needed for these five and left out for the others. No size and no ability is asked for.
- A high elf may name `cantrip`, one of the Wizard spell list, which they have in place of Prestidigitation. The list
  names them in `cantrips` of that option, each with what a fight plays of it for the class. One that is not played is
  accepted. Anybody else who names one, and a name that is no wizard cantrip, is refused with `species-cantrip`.
- A hero who casts a spell by their species (Hellish Rebuke, False Life or a high elf's Misty Step) counts as a
  Spellcaster for attunement, whatever their class.
- A human may name one Origin feat, with `from: "species"`: the one Versatile gives. Without it the human is played
  without it.
- The traits that are always on are played, and some of those that ask for a decision in a fight. Which these are, by
  what rule they are used, and why the others are not played, is in [species.md](../species.md).
- `GET /api/v1/content/species?class=fighter&level=5` lists the nine species with their options and, for a hero of this
  class and level, the grade and text of every trait, a trait of a higher level with its `fromLevel`. An option with a
  Speed of its own says it in `speedFt`.
- The answer's `hero.species` holds what was named, `maxHp` and `speedFt` count it, and `hero.fidelity` has one entry
  for each trait the hero has at its level (`of: trait`), also for one that does nothing in a fight.
- What cannot be read is refused with `422`, with the other faults of the party: `unknown-species`,
  `species-option-missing`, `species-option-unknown`, `species-cantrip`, and for a feat from a species
  `feat-not-for-slot` and `slot-taken`. A request without `species` is answered as it was. `eval`, `campaign`, `optimize` and fillers refuse it
  with `422 not-built-yet`.

### Chosen spells

A build with `level` may carry `spells`, one entry a class (`class` may be left out while the hero has one):

```json
{"type": "build", "level": 5, "genome": {"classSlug": "wizard"},
 "spells": [{"cantrips": ["fire-bolt"], "prepared": ["fireball", "shield", "mage-armor", "scorching-ray"]}]}
```

- `cantrips`, `prepared` (level 1 and higher), for a College of Lore bard from level 6 `magicalDiscoveries` and for a
  warlock from level 11 `mysticArcanum` (at most one spell of each level from 6 to 9 that the warlock has, each cast once
  without a slot) each stand by itself. A named list is the whole list and is not topped up, `[]` means none, a list left out is the
  standard one (a warlock's standard arcana too, beside other named lists).
- `GET /api/v1/content/spells?class=wizard&level=5` lists what a request may name (slug, level, class lists, which of
  the four lists it may stand in, grade and text), how many, and the standard lists. The grade is that of a hero of this
  class and level: a bard's Mage Armor is `no-effect`, because a bard wears armor.
- The answer's `hero.spells` holds the lists as they stand, `alwaysPrepared`, `allowed` and `from`, and
  `hero.fidelity` says of the whole and of each spell how much is played (`full`, `partial`, `not-played`,
  `no-effect`). A spell the simulator does not play may be named; it takes its place and is not cast.
- What cannot be played as it stands is refused with `422`, every fault of the party at once (at most 10), each with
  its path. A value of the wrong type is `400 malformed-json`, a list too long `400 invalid-request`.

What picking changes, and what is left out of it, is in [hero-builds.md](../hero-builds.md#picking-spells).

### Chosen feats and background

A build with `level` may carry `background` and `feats`:

```json
{"type": "build", "level": 5, "genome": {"classSlug": "fighter"},
 "background": {"slug": "soldier", "raise": ["str", "str", "con"]},
 "feats": [
  {"feat": "alert", "from": "other"},
  {"feat": "ability-score-improvement", "from": "class", "level": 4, "choices": {"raise": ["str", "con"]}}]}
```

- `background.slug` is one of `acolyte`, `criminal`, `sage` and `soldier`, and its feat comes with it. `raise` names
  three of its abilities, one of them twice and another once, or each once. It takes the place of the +2 and +1 that the
  rules pick.
- A feat says where the hero has it: `class` (with the `level` of the class that gives it), `background` (only to say
  what is chosen of the background's feat), `species` (the feat of a human's Versatile) or `other`. A feat of the class
  that is not named is the one the rules pick.
  A feat from `other` fills no place, and the answer notes that it is unexplained.
- `choices` holds what a feat leaves open: `raise` (the scores it raises), `swap` (`auto` or `never`, Alert only) and
  `list` (`cleric`, `druid` or `wizard`, Magic Initiate only).
- With `abilityScores` the scores are final, so `raise` is only read, for the background and for a feat alike.
- `GET /api/v1/content/feats?class=fighter&level=5` lists every feat and background: whether a feat fits a hero of this
  class and level, what it needs, what it raises, what may be chosen of it, and its grade and text. The list cannot know
  a hero's gear or scores; where they decide, the text or `needs` says so.
- The answer's `hero.feats` holds the feats the hero has, `hero.background` the background, and `hero.fidelity` says of
  each feat from the background, from `other` or named for the class how much is played. A feat the simulator does not
  play may be named; the hero has its raise and nothing else.
- What cannot be played as it stands is refused with `422`: every fault of the backgrounds and feats of the party at
  once, and with them what is wrong with the gear of its heroes (at most 10 in all), each with its path. A value of the
  wrong type is `400 malformed-json`, a list too long or a text over 40 characters `400 invalid-request`. The codes are
  in [api/openapi.yaml](openapi.yaml).

Naming a feat or a background changes the scores a hero has, and with them other things a fight reads. How the rules
spend what was not named is in [hero-builds.md](../hero-builds.md#picking-feats). A request without `background` and
`feats` is answered as it was.

### Chosen items

A build with `level` may carry `items`, at most 20:

```json
{"type": "build", "level": 11, "genome": {"classSlug": "ranger"},
 "items": [
  {"item": "weapon-2", "choices": {"on": "second"}},
  {"item": "cloak-of-protection"},
  {"item": "belt-of-giant-strength-hill"}]}
```

- `item` is a slug of `GET /api/v1/content/items`. An item of several kinds is named by the kind (`weapon-1`, not
  `weapon`). What is named is worn or held, and attuned where the item asks for it: there is no `attuned` and no
  `quantity`. A hero is attuned to three items at most (a Thief from level 13 to four). What only a Spellcaster may
  attune to goes to a hero of a class that casts, or with a feat that gives a spell, such as Magic Initiate. The list
  does not know a hero's feats, so it says `fits: false` of such an item for a class that casts nothing.
- `choices.on` says which weapon a magic weapon is, `main` (the default) or `second`. `choices.base` says whether Elven
  Chain is a `Chain Shirt` or `Chain Mail`; left out, it is the better one that does not slow the hero.
- A magic shield is a shield: it puts one on the hero's arm, a cleric's or a druid's too.
- With `abilityScores`, give the scores without the belt, gauntlets, headband or amulet: the item sets its score on
  top. The +2 of a manual or a tome is taken to be in the scores already.
- `GET /api/v1/content/items?class=fighter&level=5` lists all 258 magic items of the SRD: whether a hero of this class
  and level may have one and if not why, where it is worn, its grade and text, its kinds and what may be chosen of it.
  `q` searches the name. Those that are played come first. The list cannot know a hero's gear or scores; where they
  decide, the text names the condition. It does not know the hero's species either: where one opens the attunement of an
  item, `alsoFor` names it, and the items that open it too. That a spell of a species makes a Spellcaster is said in
  the refusal, not here.
- The answer's `hero.items` holds what was named, `hero.attacks` what the hero attacks with (`weapon`, `toHit`,
  `damage`), `hero.fidelity` says of each item how much is played, and `hero.notes` says where an item is not worn
  (`item-not-worn-instead`) or changed the armor (`armor-changed`). An item that is not played may be named; it keeps
  its place on the body and does nothing.
- What cannot be had is refused with `422`, every fault of items, backgrounds, feats and gear of the party at once (at
  most 10 in all), each with its path (`party[0].items[1].item`). The codes are in [openapi.yaml](openapi.yaml).

Which items are played, and what a creature knows of a magic weapon, is in [hero-builds.md](../hero-builds.md#picking-items)
and [monster-fidelity.md](../monster-fidelity.md#what-a-creature-knows-of-a-weapon). A request without `items` is
answered as it was.

### A fight by its size

`challenge` names how big the fight is, and the server picks the monsters. It is the third way beside `enemies` and
`scenarioId`.

```json
{"party": [
  {"type": "build", "level": 5, "genome": {"classSlug": "fighter"}},
  {"type": "build", "level": 5, "genome": {"classSlug": "rogue"}},
  {"type": "build", "level": 5, "genome": {"classSlug": "cleric"}},
  {"type": "build", "level": 5, "genome": {"classSlug": "wizard"}}],
 "challenge": {"difficulty": "moderate", "percent": 25, "shape": "mixed"}, "runs": 200, "seed": 7}
```

| Field | What it does |
| --- | --- |
| `difficulty` | `low`, `moderate` (the default) or `high`: the XP budget per character of the 2024 rules, each member at its own level, summed. A filler counts as a character |
| `cr` | a Challenge Rating instead: its XP is the budget. One that no monster to pick has (18, 25 to 29, 0) is `400` with the list |
| `xp` | the budget itself, 11 or more |
| `percent` | -75 to 200: that much more XP than the budget, or less. Not with `cr` |
| `shape` | `single`, `pack`, `swarm` or `mixed`. Left out: `single` with `cr`, else `mixed`, or `pack` or `single` where no mixed group fits. A named shape is never exchanged |
| `variant` | 0 to 99: another choice among monsters of equal XP. Where only one monster fits, it may change nothing |

At most one of `difficulty`, `cr` and `xp`. `percent`, `xp` and `variant` are whole numbers (`25.0` is one) and `cr` is
a number: a fraction where none belongs, or a text, is `400` with the field. The monsters are picked by the rule that builds the
[scenario libraries](../scenarios.md), from every monster the simulator plays fairly (210 of 342) and not only from the
libraries' roster. They never have more XP than the budget with its `percent`, and often less: XP comes in steps, so a
percentage may change nothing (`sameAsUnchanged`). Where nothing fits at all, or nothing of a named shape, the request is
`422 no-fitting-monsters` and says the budget. More monsters than a named map holds are `422 over-capacity`.

The answer to such a request has `challenge`: `budget` (before `percent`), `xp` (what the monsters have), `shape` (the
one played), `percent`, `reachedPercent` (`xp` against `budget`: 20 is 20 % more, -4 is 4 % less), `sameAsUnchanged` and
`enemies` (`{monsterSlug, name, cr, count}`). Sent again as `enemies` with the same party, map and seed, they give the
same fight. That is also the way to keep a fight: what a challenge picks may change when the monsters or the rule do,
and `engine` does not say so.

**Every answer says how big its fight is**, whichever way the enemies were named: `difficulty` has `xp`, the party's
`budget` (`low`, `moderate`, `high`), a `rating` (`easy`, `low`, `moderate`, `high`, `above-high`: the lowest budget that
holds the XP; `easy`, at most half of Low, is the simulator's own), `crOfOneMonster` (the highest Challenge Rating whose
XP is not above the fight's) and `warnings`, for what the rules say to look out for: more than two creatures for each
member, and a Challenge Rating above the lowest member's level. The budgets measure XP and nothing else; they are no
statement about how likely the party is to win, which is what `winRate` is for.

### The story of the fight

`"story": true` adds `story` to the answer: how the fights ended, how many rounds they took, what became of every
turn, who did what to whom and with what, how the Hit Points went, who came before which monsters and what each opened
with, and what happened in which round, counted over all runs, and one fight to look at for each ending. It changes
nothing else of the answer and nothing of the fights.

```json
{"party": [{"type": "build", "level": 3, "genome": {"classSlug": "fighter"}},
           {"type": "build", "level": 3, "genome": {"classSlug": "cleric"}}],
 "enemies": [{"monsterSlug": "ogre", "count": 2}], "runs": 50, "seed": 1, "story": true}
```

answers, among the rest, `"winRate": {"point": 0.4, ...}`, `"avgRounds": 7.96` and

```json
"story": {
  "ladder": [9, 9, 2, 0, 30, 0],
  "rounds": {"sum": 398, "min": 2, "max": 18},
  "endedIn": {"won": {"6": 1, "7": 6, "8": 5, "9": 3, "10": 3, "11": 1, "12": 1},
              "lost": {"2": 1, "3": 3, "4": 1, "5": 3, "6": 4, "7": 4, "8": 6, "10": 3, "11": 2, "14": 1, "16": 1,
                       "18": 1},
              "undecided": {}},
  "nodes": {
    "hero": {"came": 387, "acted": 335, "attacked": 303, "helpedOnly": 0, "helped": 0, "other": 32, "lost": 0,
             "down": 39, "dead": 13, "struckBack": 87, "wentDownFights": 37, "firstDownRoundSum": 204,
             "downBeforeFirstTurnFights": 0, "broughtDown": 39, "fallen": 59, "hpLost": 2181,
             "firstTurn": [9, 9, 2, 0, 30, 0]},
    "hero-2": {"came": 383, "acted": 277, "attacked": 275, "helpedOnly": 2, "helped": 40, "other": 0, "lost": 0,
               "down": 92, "dead": 14, "struckBack": 24, "wentDownFights": 36, "firstDownRoundSum": 175,
               "downBeforeFirstTurnFights": 0, "broughtDown": 17, "fallen": 40, "hpLost": 1063,
               "firstTurn": [9, 9, 2, 0, 30, 0]},
    "ogre": {"came": 761, "acted": 563, "attacked": 563, "helpedOnly": 0, "helped": 0, "other": 0, "lost": 0,
             "down": 0, "dead": 198, "struckBack": 145, "wentDownFights": 36, "firstDownRoundSum": 139,
             "downBeforeFirstTurnFights": 0, "broughtDown": 99, "fallen": 56, "hpLost": 5172,
             "firstTurn": [9, 9, 2, 0, 30, 0]}
  },
  "links": [
    {"from": "hero", "to": "hero", "damage": 0, "toZero": 0, "kills": 0, "healing": 666, "raised": 1, "turnsTaken": 0},
    {"from": "hero", "to": "ogre", "damage": 3110, "toZero": 39, "kills": 39, "healing": 0, "raised": 0, "turnsTaken": 0},
    {"from": "hero-2", "to": "hero", "damage": 0, "toZero": 0, "kills": 0, "healing": 346, "raised": 23, "turnsTaken": 0},
    {"from": "hero-2", "to": "hero-2", "damage": 0, "toZero": 0, "kills": 0, "healing": 159, "raised": 4, "turnsTaken": 0},
    {"from": "hero-2", "to": "ogre", "damage": 2062, "toZero": 17, "kills": 17, "healing": 0, "raised": 0, "turnsTaken": 0},
    {"from": "ogre", "to": "hero", "damage": 2181, "toZero": 59, "kills": 0, "healing": 0, "raised": 0, "turnsTaken": 0},
    {"from": "ogre", "to": "hero-2", "damage": 1063, "toZero": 40, "kills": 0, "healing": 0, "raised": 0, "turnsTaken": 0}
  ],
  "deeds": [
    {"by": "hero", "name": "Action Surge", "uses": 50, "damage": 0, "big": true},
    {"by": "hero", "name": "Greatsword", "uses": 347, "damage": 3029, "big": false},
    {"by": "hero", "name": "Javelin", "uses": 18, "damage": 81, "big": false},
    {"by": "hero", "name": "Second Wind", "uses": 83, "damage": 0, "big": true},
    {"by": "hero-2", "name": "Cure Wounds", "uses": 2, "damage": 0, "big": true},
    {"by": "hero-2", "name": "Guiding Bolt", "uses": 153, "damage": 1718, "big": true},
    {"by": "hero-2", "name": "Healing Word", "uses": 54, "damage": 0, "big": true},
    {"by": "hero-2", "name": "Mace", "uses": 102, "damage": 284, "big": false},
    {"by": "hero-2", "name": "Sacred Flame", "uses": 20, "damage": 60, "big": false},
    {"by": "ogre", "name": "Greatclub", "uses": 463, "damage": 2895, "big": false},
    {"by": "ogre", "name": "Javelin", "uses": 100, "damage": 349, "big": false}
  ],
  "hp": {
    "hpMax": {"party": 52, "monsters": 136},
    "won": {"fights": 20,
            "party": [1040, 980, 811, 711, 778, 748, 657, 600, 579, 560, 527, 527, 527],
            "monsters": [2720, 2419, 1671, 1329, 1013, 704, 419, 232, 107, 57, 25, 2, 0]},
    "lost": {"fights": 30,
             "party": [1560, 1280, 1031, 712, 524, 434, 332, 239, 158, 102, 89, 39, 34],
             "monsters": [4080, 3727, 2848, 2517, 2329, 2176, 2001, 1882, 1775, 1726, 1691, 1676, 1666]},
    "undecided": {"fights": 0, "party": [], "monsters": []}
  },
  "facts": [
    {"kind": "open", "a": "ogre", "b": "Javelin", "n": [9, 9, 2, 0, 30, 0]},
    {"kind": "open", "a": "hero-2", "b": "Guiding Bolt", "n": [9, 9, 2, 0, 29, 0]},
    {"kind": "landed", "a": "hero-2", "b": "Guiding Bolt", "n": [8, 6, 2, 0, 17, 0]},
    {"kind": "before", "a": "hero", "b": "ogre", "n": [8, 6, 1, 0, 17, 0]},
    {"kind": "before", "a": "hero-2", "b": "ogre", "n": [5, 5, 1, 0, 12, 0]},
    {"kind": "open", "a": "hero", "b": "Javelin", "n": [1, 3, 1, 0, 13, 0]},
    {"kind": "landed", "a": "ogre", "b": "Javelin", "n": [0, 1, 2, 0, 14, 0]},
    {"kind": "landed", "a": "hero", "b": "Javelin", "n": [1, 3, 1, 0, 8, 0]},
    {"kind": "open", "a": "hero-2", "b": "Sacred Flame", "n": [0, 0, 0, 0, 1, 0]},
    {"kind": "landed", "a": "hero-2", "b": "Sacred Flame", "n": [0, 0, 0, 0, 1, 0]}
  ],
  "course": [
    {"what": "bigDeed", "who": "hero-2", "deed": "Guiding Bolt", "round": 1, "fights": 49},
    {"what": "firstTurn", "who": "hero", "deed": null, "round": 1, "fights": 23},
    {"what": "firstTurn", "who": "hero-2", "deed": null, "round": 1, "fights": 16},
    {"what": "firstTurn", "who": "ogre", "deed": null, "round": 1, "fights": 11},
    {"what": "wentDown", "who": "hero-2", "deed": null, "round": 1, "fights": 3},
    ...
  ],
  "examples": [
    {"step": 0, "seed": 1, "run": 40, "rounds": 7},
    {"step": 1, "seed": 1, "run": 16, "rounds": 9},
    {"step": 2, "seed": 1, "run": 14, "rounds": 12},
    {"step": 4, "seed": 1, "run": 18, "rounds": 7}
  ]
}
```

(`course` has 70 rows here; the first five are shown.)

**Nodes.** Every member of the party has a node under its `id`; the monsters of one kind share a node under their slug.
So with `story` a member's `id` may not be the slug of a monster in the fight (`422 duplicate-id`).

**The ladder.** Its six steps, best for the party first, are: won with every hero above 0 Hit Points; won with somebody
at 0 and nobody dead; won with somebody dead; not over when the round cap was reached; lost with at least one hero alive,
at 0 Hit Points; lost with every hero dead. A fight in which both sides are beaten at once is a lost one.

**Adding up.** Every number is a sum over the fights, except `rounds.min`, `rounds.max` and `hp.hpMax`. The stories of
several requests for one matchup therefore add up field by field, taking the smaller `min`, the larger `max` and
`hpMax` as it is; `links` add up by `from` and `to`, `deeds` by `by` and `name` (`big` if it is in either), and each
course of `hp` entry by entry, the shorter array continued with its last value (an empty one with 0). `facts` add up by
`kind`, `a` and `b`, entry by entry of `n`, and `course` by `what`, `who`, `deed` and `round` (see below for what a
missing row means); `examples` do not add up: each request has its own. A share is a number divided by what it is a share
of, for example `attacked / came`.

**Turns.** `came` counts every time the order reached the creature while the fight went on, and each such turn is one of
six kinds, which sum to it:

| Kind | The turn |
|---|---|
| `attacked` | It did at least one thing aimed at an opponent, whether that hit, missed or was saved against. |
| `helpedOnly` | It healed or helped a companion and aimed nothing at an opponent. |
| `other` | Anything else it did: a move, a Dash, trying to get out of a hold, something for itself alone. |
| `lost` | A condition, or a command, denied it. |
| `down` | The creature was at 0 Hit Points, or fell before it could act. |
| `dead` | The creature was dead. |

The first three are the turns `acted`. `helped` counts the turns acted that helped a companion, whatever else they did.

- What a spell is aimed at decides, not its name. Hunter's Mark, Hex and moving either to a new target are aimed at an
  opponent. Bardic Inspiration is not played by the simulator.
- Help is healing a companion, a spell or ability that gives a companion something, and waking one. Healing oneself is
  not.
- What is done outside one's own turn (Reactions, Opportunity Attacks, Legendary Actions) makes no turn and changes
  none. Its damage, and whom it brings down, still count.

**The other numbers.**

- `struckBack`: turns, all of them in `attacked`, in which the creature took Hit Points from an opponent that had taken
  some from it since its own previous turn. A hit that Temporary Hit Points took whole counts for neither.
- `broughtDown`: opponents that the creature's damage brought from above 0 to 0 Hit Points, or killed outright. Killing
  a hero who already lies at 0 is not counted. `fallen`: how often the creature (or one of its kind) went from above 0 to
  0 or to death, by whatever, a companion's area included. A creature that dies of failed death saving throws is nobody's
  kill and does not fall a second time.
- `hpLost`: Hit Points really lost, after resistance and without what Temporary Hit Points took.
- `wentDownFights`, `firstDownRoundSum`, `downBeforeFirstTurnFights`: fights in which the creature (or the first of its
  kind) was brought to 0 Hit Points or killed, the rounds in which that first happened, summed, and the fights in which
  it happened before the creature had acted once.
- `firstTurn`: `ladder` again, counting only the fights in which the creature, or one of its kind, had a turn to act in.

**Links** say what one node did to another: one entry for each pair with a number above 0. `from` and `to` are the same
for what a creature does to itself (regeneration, standing up on a death saving throw), and a link between two of one
side is friendly fire or help.

- `damage`: Hit Points really taken, counted as `hpLost` is, at once or later. The links into a node add up to its
  `hpLost`.
- `toZero`, `kills`: how often the damage brought one of `to` from above 0 to 0 Hit Points or killed it outright, and how
  often it killed one. A creature killed from above 0 counts in both. A death by a failed death saving throw is on no
  link.
- `healing`, `raised`: Hit Points regained, and how often that brought one of `to` up from 0.
- `turnsTaken`: turns `to` lost to a condition or a command of `from`. A turn that several hold down is one lost turn and
  goes to the foe whose hold is the oldest: a hold of the creature's own side is passed over, also when a foe holds it too,
  and a hold that is renewed counts as new. A turn that only its own side holds down is on no link, and neither is the turn
  lost after Haste, so the links into a node add up to at most its `lost`.

**Deeds** say what a node used, under the name of the spell, the weapon or the action. The `damage` of a node's deeds
adds up to that of its links.

- `uses`: one per casting, per attack roll with a weapon and per use of an action, on the creature's turn or outside it
  (Reactions, Opportunity Attacks, Legendary Actions). Healing is a use with damage 0. An aura is used by nobody: it has
  0 uses and the damage it does.
- `damage` comes to the deed when it comes later too: a spell that burns on, ground that hurts. Extra dice of a hit, a
  mark's among them, go with the weapon. Divine Smite has its own name and the share of what the target lost that its
  dice are of the hit's, after the target's defenses, rounded down.
- `big`: a spell cast with a slot, or a free casting of a leveled spell; or an ability that is no plain attack with a
  weapon (a breath, Lay on Hands, Rage, Wild Shape). Cantrips, weapon attacks, a Dash and the like are not.
- Damage that no deed has a name for would stand under `Other damage`.

**Hit Points.** `hp` gives, for the fights won, lost and undecided, the Hit Points each side had left, summed over those
fights: first at the start, then at the end of round 1, 2 and so on, round 12 at most. A fight that is over keeps what it
ended with, and the arrays end with the longest of the fights. A creature at 0 has 0, and Temporary Hit Points are not
counted. `hpMax` is each side's maximum in one fight, the same in every fight of a request, so the share of the maximum
left after round `n` is `party[n] / (fights * hpMax.party)`.

**Facts** say what was seen in a fight, and in how many fights of each step of the ladder: `n` has the six entries of
`ladder`, and a fight counts once in a fact. They say what was seen together, not what caused it. `a` is a node.

Only `before` is fixed when the fight starts. An opening is chosen when the creature's turn comes and depends on what has
happened by then (a wizard may well cast something else once a friend's spell holds the monsters), so `open` says what
was done, not what made the difference between the fights. Read `landed` and `caught2` only as a share of the fights in
which the node opened with that deed; they also depend on who still stands then.

| `kind` | `b` | It was so in a fight if | A share of |
|---|---|---|---|
| `before` | a kind of monster | The turn of hero `a` came before the first turn of any of kind `b`. Initiative fixes the order before anything is done, so it holds when the fight is over before either turn, or when one of the two cannot use it. | all fights: `n / ladder` |
| `open` | a deed | `a` opened with `b`: the first deed aimed at an opponent in the first turn that `a` could act in (of a kind of monster: the first such turn of any of them). | the fights in which `a` acted: `n / nodes[a].firstTurn` |
| `landed` | a deed | That opening took Hit Points from an opponent, or put a condition or a hindrance on one that took hold. | `n` of the `open` with the same `a` and `b` |
| `caught2` | a deed | It did so to two opponents or more. | `n` of the same `open` |

A deed here is one casting, one attack roll with a weapon or one use of an action: the second attack of an Extra Attack
is not part of the opening, the swing that goes on by Cleave is. Help, deeds on oneself, marks (Hunter's Mark, Hex),
Reactions, Opportunity Attacks and Legendary Actions are never an opening, and a first turn without another deed has none.

A hit that takes no Hit Points, because it is deflected, because Temporary Hit Points take all of it or because its target
has none left, has taken none from anybody; what a miss still takes (Graze) is taken. What only gives the attacker
Advantage on its own next attack roll against the target (Studied Attacks, Vex) is no hindrance. What a deed leaves
behind to act later (ground, a push onto it) does not make it land.

The list has at most 400 facts, those that held in the most fights: one that is missing held in no fight, unless the list
is full.

**Course** says what happened in which round, and in how many `fights`; a fight counts once for a row and a round.
`who` is a node and `deed` a name, each `null` where the row has none. Each row is counted on its own and belongs to no
single fight: there need be no fight with all of the most frequent ones, and to tell of one fight there are `examples`.
Rounds are 1 to 12, and 0 is before the first, where False Life is cast.

| `what` | It happened in the round that |
|---|---|
| `firstTurn` | `who` had the first turn of the fight that anybody could act in. |
| `downBeforeFirstTurn` | A hero `who` went down who had not yet had a turn to act in. |
| `wentDown` | A hero `who` was brought from above 0 Hit Points to 0, or killed outright, by damage. |
| `killed` | A hero `who` died. |
| `broughtBackUp` | A hero `who` got up from 0 Hit Points. |
| `lostTurn` | `who` lost a turn to a condition, a command or the end of Haste. |
| `oneBroughtDown` | One of the monsters `who` was brought down. |
| `lastBroughtDown` | The last one standing of the monsters `who` was brought down. |
| `bigDeed` | `who` used `deed`, one that is `big`, on its turn or outside it. What costs nothing, like an aura, is no use. |
| `hurtAllStanding` | One use of the monsters' `deed` took Hit Points from every hero that was above 0 when it began, two at least. |
| `ended` | The fight ended. |

Only rounds 1 to 12 are told, and only rows that were so in at least one fight in twenty of the request's `runs`, rounded
down and never less than one (2 of 50, 7 of 150, 15 of 300): 400 rows at most, those of the most fights, sorted by round
and then by `fights`. A row that an answer does not have is therefore not 0 there: where answers are added up, only a row
that all of them have is exact.

**Examples** name one fight for each step on which fights ended, the one nearest to the middle of that step: the sum of
its distances from the step's medians in rounds (as a share of that median, never of less than 1), in the share of Hit
Points the party had left and in the share the monsters had left is the smallest; of several, the first. `run` is the
fight's index among the `runs`, from 0. The same request with `includeLog` true and `logRun` set to `run` returns its
log, and `storyFights` tells it round by round.

### Fights round by round

`storyFights` tells up to three single fights turn by turn: those that `story.examples` names, or any other run of a
request. Each pick is a `seed` and a `run`, and is played again as the request with that `seed` would play it, so it
is the fight that was counted there, also where parts of the party are drawn from the seed. It does not need `story` or
`includeLog`, and changes nothing else of the answer. To fetch the example of step 4 above, send the same party and
enemies again with

```json
{"party": [{"type": "build", "level": 3, "genome": {"classSlug": "fighter"}},
           {"type": "build", "level": 3, "genome": {"classSlug": "cleric"}}],
 "enemies": [{"monsterSlug": "ogre", "count": 2}], "runs": 1, "storyFights": [{"seed": 1, "run": 18}]}
```

which answers, among the rest (the first round; six more follow),

```json
"storyFights": [{
  "seed": 1, "run": 18, "winner": "enemy", "roundCount": 7, "ending": 4,
  "order": ["enemy-1", "hero", "hero-2", "enemy-0"],
  "creatures": {
    "enemy-1": {"name": "Ogre", "node": "ogre", "side": "enemy"},
    "hero": {"name": "fighter hero", "node": "hero", "side": "party"},
    "hero-2": {"name": "cleric hero", "node": "hero-2", "side": "party"},
    "enemy-0": {"name": "Ogre", "node": "ogre", "side": "enemy"}
  },
  "maxHp": {"enemy-1": 68, "hero": 28, "hero-2": 24, "enemy-0": 68},
  "rounds": [
    {"round": 1,
     "turns": [
       {"id": "enemy-1", "kind": "attacked", "deeds": [
         {"by": "enemy-1", "name": "Javelin", "used": true, "outOfTurn": false, "hits": [{"on": "hero-2", "taken": 12, "toZero": false, "kill": false}], "healed": [], "conditions": []}]},
       {"id": "hero", "kind": "attacked", "deeds": [
         {"by": "hero", "name": "Javelin", "used": true, "outOfTurn": false, "hits": [{"on": "enemy-1", "taken": 6, "toZero": false, "kill": false}], "healed": [], "conditions": []}]},
       {"id": "hero-2", "kind": "attacked", "deeds": [
         {"by": "hero-2", "name": "Guiding Bolt", "used": true, "outOfTurn": false, "hits": [{"on": "enemy-1", "taken": 20, "toZero": false, "kill": false}], "healed": [], "conditions": []}]},
       {"id": "enemy-0", "kind": "attacked", "deeds": [
         {"by": "enemy-0", "name": "Javelin", "used": true, "outOfTurn": false, "hits": [{"on": "hero-2", "taken": 0, "toZero": false, "kill": false, "missed": true}], "healed": [], "conditions": []}]}
     ],
     "hpAtEnd": {"enemy-1": 42, "hero": 28, "hero-2": 12, "enemy-0": 68},
     "stateAtEnd": {"enemy-1": "up", "hero": "up", "hero-2": "up", "enemy-0": "up"}},
    ...
  ]
}]
```

and in round 3 the turn in which the cleric goes down:

```json
{"id": "enemy-0", "kind": "attacked", "deeds": [
  {"by": "enemy-0", "name": "Greatclub", "used": true, "outOfTurn": false, "hits": [{"on": "hero-2", "taken": 12, "toZero": true, "kill": false}], "healed": [], "conditions": []}]}
```

Creatures are named by their ids throughout, not by their kinds: a party member by its own and the monsters as
`enemy-0`, `enemy-1` and so on. `creatures` gives each a `name` to show, its `side` and its `node`, the key it has in
`story.nodes`. The `kind` of a turn says which count of `story.nodes` it is in (`attacked`, `helpedOnly`, `other`,
`lost`, `down` or `dead`); a turn that the end of the fight forestalled is not listed. `ending` is the step of
`story.ladder`.

- A **deed** is one use of something: one attack roll with a weapon, one casting, one use of an ability, or one thing
  that comes about by itself. Two attacks of an Extra Attack are two deeds. `hits` has one entry for each roll and each
  lot of damage. Moving is no deed.
- `used` tells the two apart. It is true where somebody did something: an attack, a casting, an action, a Reaction. It
  is false for what only comes about, which is not to be told as something that was used: `Regeneration`, a natural 20
  on a `Death Saving Throw`, the Hit Points of a `Relentless Rage`, an aura, lasting damage, a condition that a hold
  puts on later (a commanded creature falls prone), and damage that a creature takes in as Hit Points (`Absorption`).
- `name` is always one to show. `Other damage` and `Other healing` are left for what nothing names.
- `outOfTurn` marks what is not a deed of the turn it is listed in: a Reaction, a Legendary Action, an aura, anything of
  somebody else. Lasting damage belongs to its source and is listed in the turn in which it fell.
- `taken` counts the Hit Points really lost, and `hpAtEnd` is without Temporary Hit Points. A hit is listed with `taken`
  0 where Temporary Hit Points took all of it; where the target takes that kind of damage in (`Absorption` follows,
  unless it has all its Hit Points); and where the target is at 0 Hit Points already, and then `failedSaves` says how
  many death saving throws it failed by it. One that does nothing to a creature immune to it is not listed, nor one of
  which a Reaction took all.
- A creature dies of a hit (`kill`) or of a death saving throw it rolls, and then its turn has `died`. The order of the
  `hits` within one deed says nothing.
- `missed` and `saved` are there only when true. `saved` with a `taken` above 0 is a success for half.
- A `lost` turn says in `lostTo` by whom and, where there is a name for it, with what. `by` may be of the creature's
  own side: the turn lost as a Haste ends names the caster and `Haste`. `story.links` counts only the holds of the other
  side. There is no `lostTo` where nobody's hold can be named.

A deed here is not always a use as `story.deeds` counts it. The further attack of Cleave is a second hit of its
attack's deed. The damage of a Divine Smite is in the weapon's deed, beside a deed `Divine Smite` without hits; a
Riposte likewise is the attack back beside a deed `Riposte`. The sums of damage, healing, lost turns and kinds of turn
over all fights of a request are those of `story.links` and `story.nodes`.

## Genome input

`GenomeInput` requires only `classSlug`. The CLI filled the rest from a seeded random genome and then
called `repair`; the API keeps that behavior and echoes the effective `Genome` so callers see what ran.
Illegal combinations are repaired, not rejected, matching the optimizer, which relies on repair as its
legality validator: a shield with a two-handed weapon, a barbarian in armor, armor or a shield the class
is not trained for (a rogue in chain mail gets studded leather), a weapon the class is not proficient
with (a rogue's longbow becomes a shortbow), a fighting style on a class without the feature or one that
does nothing for the build (it becomes `defense`; `two-weapon` always does, since no build fights with two
weapons yet). See [../hero-builds.md](../hero-builds.md). A member that names its `level` is not repaired: see
[above](#a-party-that-somebody-put-together).

`abilityAssignment` gives the scores a hero starts from. The hero that fights has a background (+2 and
+1) and an Ability Score Improvement for every feat level of its class up to the request's level on top,
and a report's or an evaluation's `description` shows those scores.

**Results made before the hero-builds change are not comparable with results made after it**: every hero
number moved. A report of that time says nothing about the rules that made it (`version` is the format's
version) and has no `engine`; it is stored under the key of its request, so asking again replaces it.

## Comparing two results

Every result (an encounter, an evaluation, a day, a report) names what made it:
`engine: {name, rulesVersion, libraryVersion}`. `GET /content/engine` gives the running service's. The
rules version is raised with any change after which the same fight or build can come out differently, the
library version when any scenario of a library changes. Neither number means "better", only "different".

1. Both results must have `engine`. A result without one was made before versions existed and is
   comparable with nothing.
2. `rulesVersion` must be equal.
3. `libraryVersion` must be equal, unless both results are encounters given by `enemies` (no library
   scenario was played).
4. Otherwise do not compare: fetch `GET /content/engine` and make again whichever result is not current.

A stored report keeps the `engine` that made it. `POST /reports/{id}/rescore` works on any report (it
re-weights stored numbers and keeps the report's `engine`, or its absence). `POST /reports/{id}/campaign`
answers `409 report-outdated` for a report whose `engine` is absent or differs from the running one: it
would play the report's builds under today's rules against today's library and write those days beside
metrics from other rules. Run the optimization again; the same request gives the same report id.

`ScenarioInfo.difficulty` has two values beside the three of the 2024 rules, both the simulator's own: `easy`, the step
for a lone hero, half the XP of Low, and `above-high`, 1.25 x the XP of High, for parties of one to five at levels 5 and 11. See [../scenarios.md](../scenarios.md).

## Limits (proposed, `sim.limits.*`)

| Limit | Default | Why |
| --- | --- | --- |
| `encounter.runs` | 2000 | keeps the synchronous call to a few seconds; each pick of `storyFights` counts as a run |
| `eval.runsPerScenario` | 200 | |
| `optimize.populationSize` | 128 | `thorough` preset is 64 |
| `optimize.generations` | 100 | `thorough` preset is 24 |
| `optimize.evalRuns` | 64 | `thorough` preset is 20 |
| queued jobs | 8 | beyond this, `429` with `Retry-After` |
| `encounter-seconds` | 120 | one encounter request holds a worker no longer; past it `422 too-expensive`, never fewer runs than asked |
| request body of `/api/v1/simulate/**` | 64 KB | fixed; above it `413 payload-too-large`, also for a body sent in chunks |

The time is counted from when a worker starts the request, not while it waits for one, and is looked at between runs.

The executor is a bounded, core-sized pool separate from request threads (simulation is CPU-bound, so
virtual threads would not help). Both limits above and the pool size are configuration.

## Errors

RFC 9457 `application/problem+json`. Stable `code` values include `unknown-monster`,
`monster-has-no-attacks`, `over-capacity`, `unsupported-context` (party-context optimize), `unknown-role`,
`invalid-seed`, `unknown-field`, `not-built-yet`, `level-required`, `two-ability-scores`, `gear-does-not-fit`,
`gear-not-used`, `role-not-offered`, `no-fitting-monsters`, `too-expensive`, `payload-too-large`, for a species
`unknown-species`, `species-option-missing`, `species-option-unknown`, `species-cantrip`, and for chosen spells
`unknown-spell`, `spell-not-on-list`, `wrong-spell-level`, `spell-level-too-high`, `too-many-spells`, `duplicate-spell`,
`discoveries-not-available`, `class-has-no-spells`, `class-not-of-hero`, `duplicate-class`. `errors[]` carries field-level
validation detail; there a `code` may be `invalid-challenge` (more than one of `cr`, `difficulty` and `xp`, or `percent` with
`cr`) or `unknown-challenge-rating`. `400` is malformed input, `422` well-formed but invalid, `409` cancelling a finished job, `413` a body too
large, `429` queue full.

## Security

The service is **closed by default**.

- **API keys**: every request except `/actuator/health` and `/actuator/info` needs a key, sent as `X-API-Key: <key>` or
  `Authorization: Bearer <key>`. Keys come from `SIM_API_KEYS` (comma separated, so a key can be rotated by listing the
  new one beside the old). They are held as SHA-256 digests, compared in constant time, and never logged or echoed. A
  missing or wrong key is `401` with `WWW-Authenticate: Bearer`.
- **Fail closed**: with the default `sim.security.mode=api-key` and no key configured, startup fails. Authentication is
  switched off only by the `local` profile (or an explicit `sim.security.mode=none`), which logs a warning; never expose
  such an instance beyond localhost.
- **Rate limiting**: per client (the key, or the remote address when authentication is off), a token bucket holds one
  minute of budget and refills continuously. Ordinary requests default to 600 per minute and the expensive endpoints
  (every `POST simulate/*` and a report's `campaign`, marked `@Expensive` in the controllers) to 60 per minute.
  Refusals are `429 rate-limited` with `Retry-After`. The limit is applied after routing, so the endpoint that runs
  decides the budget; path decorations such as `;matrix=params` cannot move a simulation onto the cheaper budget. At most
  `sim.rate-limit.max-clients` (10,000) clients are tracked: past it, clients silent for `idle-timeout` (10 minutes) are
  forgotten first, then the least recently seen, down to 90% of the cap, so memory stays bounded and cleanup is
  amortized. Buckets are in memory and per instance, so behind N instances each enforces its own budget. Requests
  refused for a bad key never reach the limiter. Behind a reverse proxy set `server.forward-headers-strategy` so the
  remote address is the client's, not the proxy's.
- **Work limits** (`sim.limits.*`): a request that asks for too much is `422 limit-exceeded` before anything is queued.
  Besides the per-field ceilings (runs, days, population, generations, evaluation runs) an optimization is bounded by
  `optimize-max-fights`, an upper bound on the fights it can simulate (population x (generations + 1) x evaluation runs x
  scenarios; repeated genomes are cached, so real work is usually far less). Defaulted values count: an `eval` without
  `runs` is checked at its default runs per scenario (16 solo; 12 party, and 24 at level 17, whose party
  libraries have half the scenarios).
- **Not provided**: per-key authorization (all keys are equal), user identity, TLS (terminate it at the proxy) and
  request signing. Swagger UI is off outside the `local` profile because a browser cannot send the key header; the
  OpenAPI document is generated at `/v3/api-docs` behind the key.

## Settings

Everything below can be set in `application.yaml`, by profile, or by environment variable (Spring's relaxed binding:
`sim.jobs.campaign-days` is `SIM_JOBS_CAMPAIGNDAYS`). Defaults in parentheses.

| Setting | What it controls |
| --- | --- |
| `sim.executor.threads` (cores), `queue-capacity` (64), `busy-retry-after` (5s) | the simulation pool and its `429 busy` |
| `sim.jobs.retained-finished` (200) | finished jobs kept for polling |
| `sim.jobs.campaign-days` (12) | days for an optimization's campaign pass and the default for report annotation |
| `sim.jobs.expose-error-detail` (false) | whether a failed job shows its exception message |
| `sim.limits.*` | per-request work ceilings (above) |
| `sim.security.mode` (api-key), `api-keys` (`SIM_API_KEYS`) | authentication (above) |
| `sim.rate-limit.enabled` (true), `requests-per-minute` (600), `simulations-per-minute` (60), `max-clients` (10000), `idle-timeout` (10m) | rate limiting (above) |
| `sim.report-store.*`, `sim.d1.*` | where reports are kept |

## Performance

Measured on 4 cores in the development container after JIT warm-up, one thread, as an order of magnitude and not a
promise: about 14,000 solo fights per second (a level-3 evaluation of 1,000 fights takes about 70 ms), a standard
level-3 optimization (population 32, 12 generations, 12 runs) about 0.6 s, a thorough level-11 one (population 64, 24
generations, 20 runs) about 1 s, and catalog loading at startup about 0.5 s. The largest request the defaults allow
(about 2 million fights) is therefore minutes at most. Because a single optimization is this fast, evaluation inside a run
stays single-threaded; parallelism comes from running several jobs on the executor, which also keeps results independent
of thread timing.

Those figures are from October 2026, when there were fewer rules, and have not been taken again. In December 2026 one round of
a party fight took about 0.12 ms at levels 3 and 5, 0.14 ms at level 11 and 0.16 ms at level 17 (one thread, the best of 13
passes on four cores that did other work as well), and the standard level-3 optimization about 1 s. Most of a round goes into
the choice of whom to attack and with what, and into walks. So a question that is asked for every attack that is weighed or
for every step that is taken is answered at once when there is nothing to it, and in a loop rather than a stream; and what an
attack is worth is worked out once in a choice and passed on.

## Implementation notes (Phase 10)

- **Status codes**: `400` covers anything the schema forbids (types, bounds, enums, `exactly one of enemies, scenarioId or challenge`,
  a build without a genome); `422` covers well-formed requests that cannot be honored. The 422 `code` values in use are
  `unsupported-level`, `unknown-monster`, `monster-has-no-attacks`, `over-capacity`, `unknown-scenario`,
  `retired-scenario` (an id that a library had and has no longer), `unknown-map`,
  `map-mismatch`, `no-fitting-monsters`, `duplicate-id`, `reserved-id` (a party id starting with `enemy-`), `invalid-log-run`, `unknown-weapon`, `unknown-armor`, `invalid-ability-assignment`
  and `unknown-role`; `409 report-outdated` is described under "Comparing two results". The 400 codes are `invalid-request` (with `errors[]`) and `malformed-json`. Spring's own client errors keep
  their status as problems: `404 not-found`, `405 method-not-allowed` (with `Allow`), `415 unsupported-media-type`,
  `406 not-acceptable`; only genuinely unexpected failures are `500 internal-error`, with details kept in the log.
- **`seed` on `eval`** only completes an under-specified genome (as the CLI's per-seed random genome did). The
  evaluator's own seeds depend on the scenario and run index alone (common random numbers), so the numbers for a fully
  specified genome do not depend on `seed`. The effective genome is echoed; sending it back reproduces the result.
- **`seed` on `campaign`** completes the genome and also chooses the simulated days: fight `i` of day `d` is seeded from
  `(day, seed, d, i)`. The same seed reproduces a result; different seeds sample different days.
- **`shortRestHealFrac` on `campaign` is deprecated and does nothing** since rules version 11. It is still accepted, and refused
  outside 0 to 1, so a client that sends it goes on as before. It was the share of its maximum that every short rest gave the hero back;
  now the hero spends [Hit Dice](../scenarios.md#the-adventuring-day).
- **Encounter seeding**: run `i` uses `(seed, map + enemy slugs, i)`, never the party, so two parties facing the same
  enemies under one seed get identical enemy rolls.
- **Armor**: a `GenomeInput` that names armor its class may wear keeps it. One that names none, or armor its class is
  not trained for, gets the best armor its class is trained for, its level can pay for and it is strong enough for;
  armor is never drawn from `seed`. See [../hero-builds.md](../hero-builds.md#the-armor-a-hero-wears).
- **Fighting style**: from level 7 a fighter has every style that does something for its build (the Champion's
  second style), so its genome is echoed with `defense` whichever style was sent. The hero is the same.
- **Null policy**: `Genome.armorName` is always present (null means unarmored); `fightingStyle`, `MemberStats.genome`,
  `EvalResponse.ci` and the optional scenario fields are omitted when unset.
- **Contract check**: `OpenApiConformanceTest` validates real responses (all 23 event kinds, all content lists,
  problem bodies) against `openapi.yaml`, so the document and the service cannot drift unnoticed. The fights it runs
  include a young red dragon, a nalfeshnee, a lich and a pirate captain with mephits, so `ability` is seen with each of its
  costs (`action`, `bonus-action`, `legendary`, `reaction`, `none`) and `recharge` with a roll that failed and one that did not.
- **Jobs** (`optimize`, `reports/{id}/campaign`) run on the bounded simulation executor; a full queue is `429` with
  `Retry-After`. Cancelling a queued job is immediate; a running job stops at the next generation boundary and reports
  `cancelled` once it has. Cancelling a finished job is `409 job-finished`. Jobs are in memory (a restart loses them);
  the most recent finished jobs are remembered (`sim.jobs.retained-finished`, 200). An optimization with
  `campaign: true` annotates with `sim.jobs.campaign-days` (12) days seeded from the run's seed. A failed job's
  `error.detail` is generic unless `sim.jobs.expose-error-detail` is on; the exception is always in the service log.
- **Report campaign seed**: `POST /reports/{id}/campaign` seeds the days from `seed` (drawn and echoed on the job when
  omitted); every build in the report faces the same days. `days` defaults to `sim.jobs.campaign-days`.
- **Paging cursors** are opaque; one the service did not issue is `400 invalid-request` (`errors[0].code`
  `invalid-cursor`).
- **Reports** are stored by run key. A report's `config` is the effective request (level, role, classes, resolved `ga`
  numbers, campaign, seed), so the same request yields the same key and overwrites. The key hashes the config's JSON, so
  it is stable but not equal to the TypeScript key.
- **Report stores**: `filesystem` (default; `<runKey>.json`, written atomically, in `sim.report-store.directory`) or `d1`
  (table `sim_report`, created on first use, over Cloudflare's HTTP query API with the token from `CF_API_TOKEN`; asking
  for `d1` without all of `CF_ACCOUNT_ID`, `CF_D1_DATABASE_ID`, `CF_API_TOKEN` fails at startup). The D1 table is this
  service's own; mapping reports into the app's planned `SimRun`/`SimResult` tables is a separate integration.
- **Rescore** takes exactly one of `role` and `weights` (`400` otherwise); unknown role or objective names are `422`.
- **Deferred to hardening**: configurable `sim.limits.*` (the schema maxima are enforced as 400s today), authentication
  and rate limiting.

## Open questions

1. **Report versioning**: overwrite by `runKey` (CLI behavior, current draft) or keep immutable versions
   so a campaign annotation does not replace the one-shot result? The D1 `SimRun` design suggests runs are
   immutable with an engine/content hash.
2. **Rejecting no-attack monsters** (above).
3. **Hosting and auth**, which also decide whether the D1 report store is the default in deployed
   environments.
4. **Client-side generation**: should the Angular app generate its client from `openapi.yaml`?
