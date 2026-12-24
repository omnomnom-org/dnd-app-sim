# Monster fidelity

How much of each SRD stat block the engine plays, how that is recorded, and the plan for closing the gaps.

The TypeScript engine this service was ported from reads only the attack rows of a stat block. A monster made its
strongest attack once a turn, unless one of ten hand-written overrides gave it more. Everything else (the other 178
Multiattacks, legendary actions, breath weapons, traits, creature types, condition immunities) was dropped without a
trace, so results against most monsters understated them and nothing said so.

The work is a fix pass plus four phases. **The fix pass and phase 1 are done** and described here. Phases 2 to 4 are
planned in [What is left](#what-is-left).

## Decisions

Taken by the project owner on 2026-12-23:

1. **The transcribed stat-block data lives in this repository**, as a generated file in `sim-content`. It has one
   consumer, so it is not a set of new tables in the seed shared with `dnd-app` and `dnd-db-rest`.
2. **The young red dragon matches the SRD.** The reference engine gave it three legendary actions a round as a boosted
   boss; its stat block has none, and the service now plays the stat block.
3. **The TypeScript-parity tests stay for now**, running against a legacy mode that reproduces the reference engine's
   monsters. A later plan should retire them (see [Legacy mode](#legacy-mode)).

## What the engine plays now

| Mechanic | Before | Now |
| --- | --- | --- |
| Multiattack | 10 monsters, by hand, repeating one attack | All 188 monsters with one, as the named attacks in order, with the choices and swaps the text allows |
| Attacks that can be made in reach or at range | Melee only | Both; the monster uses whichever it can from where it stands |
| Legendary actions | 1 monster (wrongly); a free attack with no movement | 27 monsters: the options that are an attack, with the move or teleport the option allows |
| Creature type | Not read | Read; a spell limited to a type (Hold Person) takes hold only of that type |
| Condition immunities | Loaded, then dropped | Enforced for every source of a condition; the AI does not spend a spell on an immune target |
| Damage that is a plain number ("1 Piercing damage") | Left out, so 17 beasts could not attack | Restored (22 attacks) |
| Damage dealt only under a condition ("if the attack roll had Advantage") | Added to every hit | Left out of the hit and listed as a gap (31 attacks) |
| Regeneration | Missing | Played for the troll, troll limb, oni and shield guardian |

Details that matter when reading results:

- **Choosing a routine.** A monster closes in for the routine that deals the most if it can reach a target for it.
  It then plays whichever routine deals the most from where it stands, each attack with the strongest option it can
  use. A turn stops early if the target drops, as before.
- **Swaps.** "It can replace one attack with a Tail attack" widens the weakest attack of the routine, or the attack
  the text names. The monster then takes the stronger of the two.
- **Legendary actions.** After another creature's turn a boss that can act spends one legendary action on its best
  attack option against the nearest opponent. "Moves up to half its Speed" is real movement, capped by its speed and
  provoking opportunity attacks unless the text says otherwise. Options that are not attacks are listed as gaps.
- **Regeneration** heals at the start of each of the creature's turns, including turns it loses to a condition. A
  troll's stops for its next turn after it takes Acid or Fire damage. It works only while the creature stands: see
  [Assumptions](#assumptions).
- **Goblins got weaker.** Their extra 1d4 needs Advantage on the attack roll, which the engine does not grant them,
  so a hit averages 5.5 where the reference engine dealt 8.

## How complete a monster is

`MonsterCompiler.compile` turns the seed rows and the transcription into a `MonsterTemplate`. Every row of the stat
block ends up in exactly one of three places:

- **played**: an attack, a part of a routine, a legendary attack option, Regeneration;
- **set aside**: it has no bearing on a fight in this simulator (see [Assumptions](#assumptions));
- **a gap**: it matters and the engine does not play it. Gaps are kept on the template by section and name.

`MonsterFidelityCoverageTest` checks this for all 1,392 rows of the 341 stat blocks, so nothing is dropped silently.

Each template is graded from its gaps:

| Tier | Meaning | Monsters |
| --- | --- | --- |
| `full` | Nothing that matters in a fight is missing. | 58 |
| `partial` | Every action is played. What is missing is passive or secondary: traits, bonus actions, reactions, legendary options that are not attacks, what a hit does beyond damage. | 140 |
| `minimal` | At least one action is not played (a breath weapon, Spellcasting, a Recharge attack, part of its Multiattack), or the monster cannot attack at all. Fights understate it. | 143 |

Gap sections are `action`, `multiattack`, `bonus-action`, `reaction`, `legendary-action`, `trait` and `on-hit` (what
the named attack does on a hit beyond its damage, such as knocking Prone).

`GET /api/v1/content/monsters` returns `creatureType`, `attacksPerTurn` and `fidelity { tier, gaps[] }` for each
monster, so a client can badge a monster and list what is missing. 337 of the 341 monsters can attack; the four that
cannot (seahorse, shrieker fungus, vampire bat form, vampire mist form) are still rejected as enemies.

The counts above are a ratchet in `MonsterFidelityCoverageTest`: modelling more moves monsters up, and the numbers are
updated when that happens. A move in the other direction means something that was played no longer is.

## The mechanics file

The seed tables hold each action as one row. How often a monster attacks, with what, and what its legendary actions do
are sentences in those rows. They are transcribed ahead of time into
`sim-content/src/main/resources/mechanics/monster-mechanics.json`, one monster per line. Nothing is parsed while the
service runs.

```bash
./gradlew :sim-content:generateMonsterMechanics
```

`MonsterMechanicsGenerator` (in the `sim-content` test sources) reads the bundled seeds, applies a small grammar to
each Multiattack and attack text, and merges the hand-authored
`sim-content/src/test/resources/mechanics/monster-mechanics-overrides.json`. Run it and commit the result after
changing the generator, the overrides or the seeds. `MonsterMechanicsFileTest` fails if the committed file is not what
the generator produces, and the service refuses to start if a seed monster has no entry.

The generator stops on text it cannot read; it never guesses. The grammar reads 177 of the 188 Multiattacks. The rest
come from the overrides: the hydra ("as many Bite attacks as it has heads", taken as five) and the fifteen
lycanthrope forms, which share one Multiattack text although each form has only some of the attacks.

For each monster the file holds, where they apply:

| Property | Holds |
| --- | --- |
| `multiattack` | The alternatives ("three Rend attacks", "or two Rock attacks"), each a list of steps, and the swaps allowed |
| `legendary` | Uses a round and each option: the attacks it may make and any move or teleport first |
| `flatDamage` | Plain-number damage the seed's damage table leaves out |
| `conditionalDamage` | Which of the seed's damage rows a hit deals only under a condition |
| `limitedUse` | Attacks that are not at will ("Recharge 5-6") |
| `riders` | What each attack does on a hit beyond damage, as short labels |
| `regeneration` | Hit Points a turn, and the damage types that stop it |
| `traits`, `actions`, `bonusActions`, `reactions` | Every other row, with a kind: `non-combat`, `save`, `spell`, `regeneration` or `other` |

## Assumptions

These are choices, not facts from the SRD. Each is visible in the overrides file or the code named.

- **The arena.** Fights happen in an open, dry, lit arena out of direct sunlight, where every creature starts in view
  and the fight ends when one side is down. The `nonCombat` lists in the overrides file name the rows this sets aside
  (breathing, climbing and burrowing, senses, sunlight weaknesses, what happens between fights) with a reason for each
  group. Anything not listed there counts as a gap.
- **Three legendary actions a round. Not verified.** The seed column for legendary uses is empty for all 341
  monsters, so the overrides file sets a default of three (`legendaryUses.default`), the usual figure in the 2024 stat
  blocks. It should be checked against the SRD text for each of the 32 monsters with legendary actions and corrected
  in `legendaryUses.bySlug`.
- **A creature at 0 Hit Points is out of the fight.** The stat block has a dropped troll rise again at the start of
  its turn unless it was burned. The simulator's heroes do not know to burn a downed troll, so playing that rule
  would make trolls far harder than they are at a table. The troll's Regeneration is therefore played while it
  stands, and a dropped troll stays down (`RegenerationFeature`).
- **Initiative.** The seed's initiative-bonus column is also empty; monsters roll with their Dexterity modifier.
- **Averages.** The damage audit compares dice means (2d6+4 is 11.0), not the rounded-down integers the stat blocks
  print.

## Legacy mode

`MonsterCompiler.compileLegacy` and `MonsterCatalog.loadLegacy` reproduce the reference engine's monsters exactly:
the ten hand-written Multiattack overrides (including the young red dragon's three legendary actions), melee-only
attacks, every damage row on every hit, and no creature type, immunities, routines, Regeneration or grading. Every
new engine behaviour is switched on by data that only the service's templates carry, so a legacy template fights as it
always did.

The tests that compare this engine with the TypeScript one event for event run on legacy templates. They still guard
dice, the random-number streams, movement, spells, class features and the optimizer. The service itself
(`ContentCatalogs.load`) never uses legacy mode.

Retiring it needs a plan of its own. The parity fixtures are the only thing pinning much of the character logic, so
they need a replacement first, most likely fixtures recorded from this engine. After that `compileLegacy`,
`loadLegacy`, `MonsterMultiattack` and `MonsterOverrides` can be deleted.

## How it is checked

- `MonsterDamageAuditTest` puts each of the 337 monsters that can attack next to a target that cannot fall, lets the
  service's own policy play a round, and compares the attacks made with the turn the stat block prints. The stat
  block's side is worked out in the test from the seed rows and the transcription, without the compiler. It also
  checks that every legendary creature in reach spends a legendary action. This is the test that would have caught
  the hezrou attacking once instead of three times.
- `MonsterFidelityCoverageTest`: the row accounting and the tier ratchet described above, and spot checks of known
  monsters.
- `MonsterMechanicsFileTest`, `MonsterMechanicsGeneratorTest`, `MultiattackGrammarTest`: the file, the generator and
  the grammar.
- `MonsterMechanicsCompilerTest`, `AttackRoutinePolicyTest`, `LegendaryActionsTest`, `CreatureTypeAndImmunityTest`,
  `StatusEffectsImmunityTest`, `RegenerationTest`: the behaviour in the engine.

## What changed in the numbers

Summed over all 341 monsters, the damage of one round in which every attack hits, at dice means:

| | On its turn | Legendary actions | Total |
| --- | --- | --- | --- |
| Reference engine | 4,860 | 105 | 4,965 |
| Now | 8,792 | 1,808 | 10,600 |

Win rates of the frozen reference builds against the scenario library, reference monsters against the service's
(200 runs a solo scenario; 100 runs a scenario for the four-member reference party). Rows that moved by less than 0.10
are left out.

| Level | Hero | Scenario | Reference | Now |
| --- | --- | --- | --- | --- |
| 3 | tank | `l3-pair-goblins` | 0.50 | 0.68 |
| 3 | sustained-dps | `l3-mixed-hobgoblin` | 0.03 | 0.13 |
| 5 | tank | `l3-pair-goblins` | 0.82 | 0.94 |
| 5 | tank | `l3-mixed-hobgoblin` | 0.20 | 0.47 |
| 5 | sustained-dps | `l3-mixed-hobgoblin` | 0.52 | 0.79 |
| 11 | sustained-dps | `l11-single-troll` | 0.44 | 0.01 |
| 11 | tank | four-member party, both scenarios | 0.61 | 0.83 |
| 11 | sustained-dps | four-member party, both scenarios | 0.82 | 0.92 |
| 17 | sustained-dps | `l17-single-hezrou` | 0.94 | 0.02 |

The level-3 fights with goblins are easier (the conditional damage), the lone troll and hezrou are much harder
(Regeneration, three attacks), and the level-11 party boss is easier (the young red dragon lost three legendary
actions a round). Most level-11 and level-17 solo scenarios were already close to unwinnable for these builds and
still are. **Stored reports from before this change are not comparable with new ones.**

## What is left

| Phase | Adds |
| --- | --- |
| 2. Save damage and areas | Actions that force a saving throw (136 action rows); cone, line, emanation and sphere templates; Recharge and per-day limits |
| 3. Conditions and defences | What hits do beyond damage (156 attacks: Prone, Grappled, Poisoned and others); Legendary Resistance and Magic Resistance; Pack Tactics; the rest of the traits |
| 4. Spellcasting | The spells that Multiattacks and legendary actions name, then the Spellcasting actions (57 rows) |

Work these phases bring with them:

- **Re-tune the scenario library** and regenerate stored reports. Reports should carry an engine and content version
  first, so old and new ones cannot be mixed up.
- **New event kinds** for the combat log (ability use, recharge, saving throw, condition applied) and the OpenAPI
  contract.
- **Monster AI** that chooses between its routine and a special ability.
- **Check the legendary uses** against the SRD and fill in the initiative bonuses.
- **Retire legacy mode**, as above.

Out of scope for all four phases: flight, creature size, friendly fire, lair actions and summoned creatures. After
phase 4 roughly a third of the monsters will still have a feature of their own that nothing above covers (swallowing,
curses, banishment), which is why the API reports a tier and a list of gaps rather than a pass or fail.
