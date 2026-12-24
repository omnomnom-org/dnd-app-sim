# Scenarios: how encounters are sized and what the libraries measure

A hero is judged by the fights it is put into. This page says where those fights come from, what they are worth as a
test, how that is checked, and what to do when a change to the engine moves it.

- The rule and the libraries: `domain.scenario` (`XpBudget`, `MonsterRoster`, `EncounterRule`, `ScenarioLibrary`,
  `PartyScenarios`).
- Every scenario of every library and every map as it is laid out, as recorded:
  `sim-domain/src/test/resources/golden/libraries.json`.
- The check against measurement: `ScenarioBandsTest`. The tables below: `./gradlew :sim-domain:scenarioCensus`.

## The rule

Three things are fixed and written down once: a budget table, a roster of monsters, and what each shape of encounter
is. Everything else is computed: **the shape gives the head-count, the budget gives the challenge rating, the roster
gives the monster.** No scenario is typed by hand and none is adjusted by hand. The rule never looks at the outcome of
a fight.

### The budget

`XpBudget` holds the 2024 "XP Budget per Character" for levels 1 to 20. The budget of an encounter is the figure of
the level and difficulty times the party size (1 for a lone hero). The XP of a monster is that of its challenge
rating in the seed.

| Level | `easy` | Low | Moderate | High | | Level | `easy` | Low | Moderate | High |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | 25 | 50 | 75 | 100 | | **11** | **950** | **1,900** | **2,900** | **4,100** |
| 2 | 50 | 100 | 150 | 200 | | 12 | 1,100 | 2,200 | 3,700 | 4,700 |
| **3** | **75** | **150** | **225** | **400** | | 13 | 1,300 | 2,600 | 4,200 | 5,400 |
| 4 | 125 | 250 | 375 | 500 | | 14 | 1,450 | 2,900 | 4,900 | 6,200 |
| **5** | **250** | **500** | **750** | **1,100** | | 15 | 1,650 | 3,300 | 5,400 | 7,800 |
| 6 | 300 | 600 | 1,000 | 1,400 | | 16 | 1,900 | 3,800 | 6,100 | 9,800 |
| 7 | 375 | 750 | 1,300 | 1,700 | | **17** | **2,250** | **4,500** | **7,200** | **11,700** |
| 8 | 500 | 1,000 | 1,700 | 2,100 | | 18 | 2,500 | 5,000 | 8,700 | 14,200 |
| 9 | 650 | 1,300 | 2,000 | 2,600 | | 19 | 2,750 | 5,500 | 10,700 | 17,200 |
| 10 | 800 | 1,600 | 2,300 | 3,100 | | 20 | 3,200 | 6,400 | 13,200 | 22,000 |

**The table is a stated assumption.** The seed declares the table `EncounterXpBudget` and has no rows for it (a test
holds that: the day a synced seed has them it fails and says to read them from the seed and delete this table), and
the figures were written from memory of the 2024 Dungeon Master's Guide. **Seven cells were checked** against public
write-ups of the 2024 rules on 2026-12-23 and agree: level 3 Low 150 and Moderate 225; level 5 Moderate 750 and
High 1,100; level 11 High 4,100; level 17 High 11,700; level 20 High 22,000 (the two High figures of levels 11 and 17
are quoted there for a party of four, as 16,400 and 46,800). **Not checked against any source:** level 3 High, level 5 Low, levels 11 and 17
Low and Moderate, and every row no library uses (all levels but 3, 5, 11 and 17). One wrong row shifts a whole level,
so the rest should be checked against the book.

**`easy` is the simulator's own step, not a 2024 difficulty:** half of Low, rounded down. It exists for the lone hero
only, who is one character with one turn a round and loses most fights the book sizes for a party member.

### The roster

`MonsterRoster` is an ordered list of 59 monsters (21 of fidelity `full`, the others `partial`).
It says which monsters the benchmark's world holds; it carries no counts and no difficulty.

| Challenge rating | XP (seed) | Monsters, in roster order (kind; fidelity) |
|---|---|---|
| 1/8 | 25 | `goblin-minion` (ranged; partial), `bandit` (ranged; full), `guard` (ranged; full) |
| 1/4 | 50 | `goblin-warrior` (ranged; partial), `skeleton` (ranged; full), `wolf` (melee; partial), `grimlock` (melee; full) |
| 1/2 | 100 | `hobgoblin-warrior` (ranged; partial), `gnoll-warrior` (ranged; partial), `black-bear` (melee; full), `scout` (ranged; full), `worg` (melee; partial) |
| 1 | 200 | `bugbear-warrior` (ranged; partial), `dire-wolf` (melee; partial), `brown-bear` (melee; partial), `tiger` (melee; partial) |
| 2 | 450 | `ogre` (ranged; full), `berserker` (melee; partial), `bandit-captain` (ranged; partial), `polar-bear` (melee; full), `black-dragon-wyrmling` (area; full) |
| 3 | 700 | `owlbear` (melee; full), `winter-wolf` (area; partial), `knight` (ranged; partial), `manticore` (ranged; full), `hell-hound` (area; partial) |
| 4 | 1,100 | `ettin` (melee; partial), `guard-captain` (ranged; full), `red-dragon-wyrmling` (area; full), `wereboar-human` (ranged; full) |
| 5 | 1,800 | `troll` (melee; partial), `hill-giant` (ranged; partial), `werebear-human` (ranged; full), `earth-elemental` (ranged; partial), `triceratops` (melee; partial) |
| 6 | 2,300 | `wyvern` (melee; partial), `young-white-dragon` (area; full), `mammoth` (melee; partial), `medusa` (ranged; partial) |
| 7 | 2,900 | `stone-giant` (ranged; partial), `young-black-dragon` (area; full), `shield-guardian` (melee; full), `giant-ape` (area; partial) |
| 8 | 3,900 | `hezrou` (melee; partial), `tyrannosaurus-rex` (melee; partial), `frost-giant` (ranged; partial), `young-green-dragon` (area; full), `hydra` (melee; partial) |
| 9 | 5,000 | `fire-giant` (ranged; partial), `young-blue-dragon` (area; full), `bone-devil` (melee; partial) |
| 10 | 5,900 | `young-red-dragon` (area; full), `stone-golem` (ranged; partial) |
| 11 | 7,200 | `remorhaz` (melee; partial) |
| 13 | 10,000 | `adult-white-dragon` (area; partial; legendary) |
| 15 | 13,000 | `purple-worm` (melee; partial) |
| 16 | 15,000 | `iron-golem` (area; partial) |
| 19 | 22,000 | `balor` (melee; partial) |
| 20 | 25,000 | `ancient-white-dragon` (area; partial; legendary) |

- **Eligibility is checked when the libraries are built**, and a monster that fails stops the service from starting:
  fidelity `full` or `partial`, never `minimal` (see [monster-fidelity.md](monster-fidelity.md)); at least one attack;
  a walking speed of 30 ft or more (the engine reads the walking speed only, so a creature that flies or swims would
  be understated); a challenge rating with an XP row in the seed.
- **A monster's kind is read from its stat block, not typed:** `area` if it has an action that forces a save, else
  `ranged` if one of its attacks has a range, else `melee`. A monster with legendary actions is `legendary`.
- **The order is part of the rule:** it breaks ties. By challenge rating, and within a rating as listed.
- **The roster is never edited to move a win rate.** It changes when a monster's fidelity changes (one that becomes
  `minimal` must leave; one that becomes playable may be appended at the end of its rating), and such a change raises
  the library version.
- Ratings 12, 14, 17 and 18 have no eligible monster today. The rule takes the next rating down.

### Shapes: the head-count

`n` is the party size. A lone hero has its own counts.

| Shape | Lone hero | Party of `n` | Kind wanted, in order of preference | Legendary allowed | Solo map |
|---|---|---|---|---|---|
| `single` | 1 monster | not used | melee, ranged, area | yes | `open-field` |
| `pack` | 2 or 3 equals | `n` to `floor(1.5 n)` equals | solo: ranged, melee, area; party: melee, ranged, area | no | `corridor-chokepoint` |
| `swarm` | 4 or 5 equals | `2 n` to `3 n` equals | solo: melee, ranged, area; party: ranged, melee, area | no | `open-field` |
| `mixed` | 1 leader and 2 or 3 lesser | 1 leader and `n` to `floor(1.5 n)` lesser | leader: area, ranged, melee; the others: as `pack` | the leader only | `corridor-chokepoint` |

Every party scenario is on `party-field`. A plan that does not fit its map is refused when the library is built; it is
never cut.

### Choosing the monsters

Given a budget, a range of counts, the kinds wanted, a rotation, whether a legendary monster is allowed and
(for the followers of a leader) an XP ceiling:

1. The candidates are every pair of an XP value of the roster and a count in the range whose product is within the
   budget. An XP value counts only if the roster has a monster of it that is allowed and, with a ceiling, it is below
   the ceiling.
2. The pair that spends the most XP wins; of two that spend the same, the one with the bigger monster.
3. Of the allowed roster monsters of that XP, those of the first wanted kind that has any are taken, in roster order,
   and of them the one at index `rotation mod their number`. The rotation is a fixed number of the difficulty: low 0,
   moderate 1, high 2, easy 3. So two difficulties of one shape meet different monsters where the roster has a choice,
   and adding a difficulty changes no other scenario.
4. No candidate: no encounter.

A `mixed` encounter chooses its leader with half the budget, so the leader takes at most half, and its followers with
what the leader left and the leader's XP as the ceiling, so they are always lesser. The leader is placed first. The
leader depends on the budget, so a party of three and a party of six may meet different leaders in the scenario of
the same id.

An encounter becomes a scenario only with **an honest label**: it must spend more XP than the budget of the
difficulty one step down for the same party (`moderate` more than Low, `high` more than Moderate, `low` more than
`easy`; `easy` has no floor). Where the challenge ratings are too coarse to spend more, the scenario is left out
rather than labelled above what it is. That is why level 3 has two `easy` scenarios and not four, and why a party of
one has four or five party scenarios and not six.

**No library holds two encounters of the same monsters, and no check is needed for it.** Two difficulties of one
shape that take the same monsters spend the same XP; that XP is within the lower difficulty's budget, which is at
most the budget one step below the higher difficulty, so the higher label is not honest and the encounter is left
out. Two shapes never take the same monsters: their counts differ (one; two or three; four or five; a leader with
lesser followers; and for a party `n` to `1.5 n` against `2 n` to `3 n`). The contract of the rule had a second check
against such twins; it could never decide anything and was removed. `EncounterRuleTest` holds the property for
every level from 1 to 20, a lone hero and parties of one to six, every set of difficulties, and two rosters.

A scenario's id is `<kind>-l<level>-<shape>-<difficulty>`: `solo-l5-single-low`, `party-l11-mixed-high`. The ids of
the hand-written libraries before this rule (`horde`, `boss-young-dragon`, `l3-pair-goblins` and sixteen more) name
nothing any more; the API answers them with `422 retired-scenario`.

### Which difficulties make a library

| Library | Shapes | Difficulties | Why, from the measurements |
|---|---|---|---|
| Solo | `single`, `pack`, `swarm`, `mixed` | `easy`, `low`, `moderate` | At High the twelve class builds won 0.04, 0.15, 0.03 and 0.04 of their fights on average at levels 3, 5, 11 and 17 when the sets were fixed: nothing to tell apart. Without `easy`, too many builds never win a fight at all (below) |
| Party | `pack`, `swarm`, `mixed` | `moderate`, `high` | At Low the spread won 0.88, 0.98, 0.93 and 0.90 on average: little to tell apart, and the book calls Low a fight the party wins |

The two sets are two constants (`ScenarioLibrary.DIFFICULTIES`, `PartyScenarios.DIFFICULTIES`), the same for every
level. They are the one knob of the libraries (see "When a band fails"). A library is built **for the level asked and
no other**, and a party library for the party size asked: `ScenarioLibrary.load(monsters, xpByCr, level)` gives 10,
10, 12 and 12 scenarios at levels 3, 5, 11 and 17; `PartyScenarios.load(monsters, xpByCr, partySize, level)` gives six
for a party of two to six and four or five for a party of one.

### The adventuring day

Ten or twelve fights in a row is no day, so the day is defined on its own: **one fight of each solo shape, in the
order single, pack, swarm, mixed, each at the lowest difficulty at which the level's library has that shape**, with a
short rest before every fight but the first. That is four fights at each of the four levels
(`MartialCatalog.dayScenarios()`): the four `easy` scenarios at levels 5, 11 and 17, and at level 3
`solo-l3-single-easy`, `solo-l3-pack-easy`, `solo-l3-swarm-low` and `solo-l3-mixed-low`. How much a short rest heals
and what Rage, Wild Shape and spell slots do across a day are not settled by this page.

## What is measured

- **Win rate.** Solo: the hero's side won and the hero is conscious. Party: the party won.
- **Allies alive** is the share of the hero's allies that are not dead when the fight ends; an ally at 0 Hit Points
  counts. **Allies standing** is the share that are conscious. A party that wins with everybody but one on the floor
  has allies alive near 1 and allies standing near 0, so the two are reported side by side.
- **Rounds** is the real mean length of a fight. (`avgRoundsEffective`, which counts a lost fight as 50 rounds, is the
  optimizer's objective and is reported beside it.)

**The spread** the libraries are measured with is in the test sources: `ReferenceBuilds`, one sensible build of each
of the twelve classes. Solo, each of them plays every scenario. In a party, the reference party (six fillers; in
tables "reference party") and each of the twelve builds in the party slot of its role play every scenario in each of
the three party templates (`R6`, `R4`, `R3`: six, four and three members). A hero's *library mean* is its mean win
rate over the scenarios it played.

## What the libraries measure today

Rules version 4, library version 2; 400 runs a solo scenario and 200 a party
scenario, with the evaluators' own seeds. These tables are the output of `./gradlew :sim-domain:scenarioCensus`,
unedited; the same engine prints them again to the digit. A *dead cell* is a scenario (for a party: a scenario of one
template) that every hero of the spread wins at least 0.95 of, or every hero at most 0.05 of: it tells no two heroes
apart.

| Level | Library | Mean win rate | Weakest hero | Strongest hero | Span | Heroes inside 0.05 to 0.95 | Dead cells |
|---|---|---|---|---|---|---|---|
| 3 | solo | 0.59 | 0.27 rogue | 0.85 paladin | 0.58 | 12 of 12 | 0 of 10 |
| 3 | party, three templates pooled | 0.67 | 0.58 rogue | 0.77 paladin | 0.19 | 13 of 13 | 3 of 18 |
| 3 | party R6 | 0.66 | 0.58 fighter | 0.76 paladin | 0.17 | 13 of 13 | 1 of 6 |
| 3 | party R4 | 0.66 | 0.52 fighter | 0.82 bard | 0.31 | 13 of 13 | 1 of 6 |
| 3 | party R3 | 0.70 | 0.45 rogue | 0.84 paladin | 0.40 | 13 of 13 | 1 of 6 |
| 5 | solo | 0.61 | 0.17 rogue | 0.89 sorcerer | 0.72 | 12 of 12 | 0 of 10 |
| 5 | party, three templates pooled | 0.85 | 0.71 rogue | 0.93 warlock | 0.22 | 13 of 13 | 6 of 18 |
| 5 | party R6 | 0.95 | 0.92 fighter | 0.99 warlock | 0.07 | 3 of 13 | 5 of 6 |
| 5 | party R4 | 0.83 | 0.69 fighter | 0.96 warlock | 0.28 | 12 of 13 | 1 of 6 |
| 5 | party R3 | 0.75 | 0.37 rogue | 0.89 paladin | 0.52 | 13 of 13 | 0 of 6 |
| 11 | solo | 0.54 | 0.05 rogue | 0.84 sorcerer | 0.79 | 12 of 12 | 0 of 12 |
| 11 | party, three templates pooled | 0.73 | 0.59 rogue | 0.86 warlock | 0.27 | 13 of 13 | 2 of 18 |
| 11 | party R6 | 0.79 | 0.68 barbarian | 0.88 warlock | 0.20 | 13 of 13 | 2 of 6 |
| 11 | party R4 | 0.73 | 0.54 barbarian | 0.89 warlock | 0.36 | 13 of 13 | 0 of 6 |
| 11 | party R3 | 0.67 | 0.21 rogue | 0.81 druid | 0.60 | 13 of 13 | 0 of 6 |
| 17 | solo | 0.43 | 0.00 rogue | 0.63 sorcerer | 0.63 | 11 of 12 | 0 of 12 |
| 17 | party, three templates pooled | 0.50 | 0.36 sorcerer | 0.63 warlock | 0.27 | 13 of 13 | 3 of 18 |
| 17 | party R6 | 0.57 | 0.43 sorcerer | 0.69 warlock | 0.26 | 13 of 13 | 2 of 6 |
| 17 | party R4 | 0.52 | 0.31 sorcerer | 0.71 warlock | 0.39 | 13 of 13 | 0 of 6 |
| 17 | party R3 | 0.41 | 0.27 rogue | 0.52 druid | 0.25 | 13 of 13 | 1 of 6 |

### Level 3, solo

| Scenario | Monsters | XP of budget | Mean win rate | Weakest build | Strongest build | Mean rounds |
|---|---|---|---|---|---|---|
| solo-l3-single-easy | 1 grimlock | 50 of 75 | 0.98 | 0.89 rogue | 1.00 barbarian | 1.9 |
| solo-l3-single-low | 1 black-bear | 100 of 150 | 0.92 | 0.66 rogue | 1.00 barbarian | 2.7 |
| solo-l3-single-moderate | 1 brown-bear | 200 of 225 | 0.82 | 0.37 rogue | 1.00 barbarian | 3.0 |
| solo-l3-pack-easy | 3 goblin-minion | 75 of 75 | 0.89 | 0.56 rogue | 1.00 paladin | 4.0 |
| solo-l3-pack-low | 3 goblin-warrior | 150 of 150 | 0.59 | 0.10 rogue | 0.91 paladin | 4.5 |
| solo-l3-pack-moderate | 2 gnoll-warrior | 200 of 225 | 0.36 | 0.03 rogue | 0.87 paladin | 5.9 |
| solo-l3-swarm-low | 5 goblin-minion | 125 of 150 | 0.42 | 0.02 rogue | 0.85 paladin | 4.7 |
| solo-l3-swarm-moderate | 4 grimlock | 200 of 225 | 0.17 | 0.00 rogue | 0.42 sorcerer | 3.4 |
| solo-l3-mixed-low | 1 goblin-warrior, 3 goblin-minion | 125 of 150 | 0.54 | 0.06 rogue | 0.89 warlock | 4.3 |
| solo-l3-mixed-moderate | 1 gnoll-warrior, 2 skeleton | 200 of 225 | 0.21 | 0.01 rogue | 0.70 paladin | 4.6 |

### Level 3, party

| Party | Scenario | Monsters | XP of budget | Reference party | Mean of the spread | Weakest hero | Strongest hero | Mean rounds | Allies alive | Allies standing |
|---|---|---|---|---|---|---|---|---|---|---|
| R6 | party-l3-pack-moderate | 6 brown-bear | 1200 of 1350 | 1.00 | 1.00 | 1.00 reference party | 1.00 reference party | 3.7 | 1.00 | 1.00 |
| R6 | party-l3-pack-high | 9 tiger | 1800 of 2400 | 0.93 | 0.92 | 0.85 fighter | 0.96 sorcerer | 7.4 | 0.98 | 0.87 |
| R6 | party-l3-swarm-moderate | 13 gnoll-warrior | 1300 of 1350 | 0.54 | 0.49 | 0.29 fighter | 0.68 paladin | 12.0 | 0.85 | 0.35 |
| R6 | party-l3-swarm-high | 12 bugbear-warrior | 2400 of 2400 | 0.16 | 0.15 | 0.06 fighter | 0.25 paladin | 8.2 | 0.90 | 0.11 |
| R6 | party-l3-mixed-moderate | 1 black-dragon-wyrmling, 9 worg | 1350 of 1350 | 0.93 | 0.92 | 0.88 warlock | 0.97 paladin | 7.2 | 0.97 | 0.87 |
| R6 | party-l3-mixed-high | 1 red-dragon-wyrmling, 6 tiger | 2300 of 2400 | 0.52 | 0.49 | 0.24 warlock | 0.73 paladin | 8.2 | 0.91 | 0.41 |
| R4 | party-l3-pack-moderate | 4 brown-bear | 800 of 900 | 1.00 | 1.00 | 1.00 reference party | 1.00 reference party | 3.6 | 1.00 | 0.99 |
| R4 | party-l3-pack-high | 6 tiger | 1200 of 1600 | 0.80 | 0.82 | 0.67 fighter | 0.92 bard | 7.2 | 0.97 | 0.74 |
| R4 | party-l3-swarm-moderate | 9 gnoll-warrior | 900 of 900 | 0.35 | 0.41 | 0.12 fighter | 0.76 bard | 10.8 | 0.88 | 0.30 |
| R4 | party-l3-swarm-high | 8 bugbear-warrior | 1600 of 1600 | 0.14 | 0.20 | 0.05 barbarian | 0.47 bard | 7.9 | 0.92 | 0.15 |
| R4 | party-l3-mixed-moderate | 1 black-dragon-wyrmling, 4 worg | 850 of 900 | 0.90 | 0.89 | 0.82 fighter | 0.96 ranger | 5.8 | 0.97 | 0.83 |
| R4 | party-l3-mixed-high | 1 winter-wolf, 4 tiger | 1500 of 1600 | 0.55 | 0.62 | 0.43 fighter | 0.84 bard | 7.6 | 0.93 | 0.53 |
| R3 | party-l3-pack-moderate | 3 brown-bear | 600 of 675 | 1.00 | 1.00 | 1.00 reference party | 1.00 reference party | 3.6 | 1.00 | 1.00 |
| R3 | party-l3-pack-high | 4 tiger | 800 of 1200 | 0.90 | 0.89 | 0.68 rogue | 0.98 barbarian | 7.4 | 0.98 | 0.85 |
| R3 | party-l3-swarm-moderate | 6 gnoll-warrior | 600 of 675 | 0.82 | 0.65 | 0.20 monk | 0.91 paladin | 11.2 | 0.91 | 0.55 |
| R3 | party-l3-swarm-high | 6 bugbear-warrior | 1200 of 1200 | 0.29 | 0.20 | 0.01 rogue | 0.46 paladin | 8.5 | 0.94 | 0.16 |
| R3 | party-l3-mixed-moderate | 1 bugbear-warrior, 4 worg | 600 of 675 | 0.96 | 0.85 | 0.53 rogue | 0.98 paladin | 8.1 | 0.97 | 0.80 |
| R3 | party-l3-mixed-high | 1 black-dragon-wyrmling, 3 tiger | 1050 of 1200 | 0.67 | 0.61 | 0.25 rogue | 0.77 sorcerer | 7.5 | 0.96 | 0.54 |

### Level 3, each hero's library mean

| Hero | Solo | Party, pooled | R6 | R4 | R3 |
|---|---|---|---|---|---|
| reference party |  | 0.69 | 0.68 | 0.62 | 0.77 |
| fighter | 0.51 | 0.58 | 0.58 | 0.52 | 0.65 |
| barbarian | 0.73 | 0.68 | 0.66 | 0.61 | 0.77 |
| rogue | 0.27 | 0.58 | 0.66 | 0.63 | 0.45 |
| ranger | 0.56 | 0.68 | 0.65 | 0.73 | 0.67 |
| paladin | 0.85 | 0.77 | 0.76 | 0.71 | 0.84 |
| monk | 0.47 | 0.61 | 0.67 | 0.65 | 0.52 |
| wizard | 0.60 | 0.68 | 0.66 | 0.62 | 0.77 |
| cleric | 0.62 | 0.68 | 0.65 | 0.62 | 0.77 |
| bard | 0.38 | 0.72 | 0.65 | 0.82 | 0.68 |
| sorcerer | 0.70 | 0.74 | 0.70 | 0.68 | 0.82 |
| warlock | 0.70 | 0.63 | 0.59 | 0.70 | 0.62 |
| druid | 0.71 | 0.71 | 0.70 | 0.65 | 0.79 |

### Level 5, solo

| Scenario | Monsters | XP of budget | Mean win rate | Weakest build | Strongest build | Mean rounds |
|---|---|---|---|---|---|---|
| solo-l5-single-easy | 1 dire-wolf | 200 of 250 | 0.99 | 0.94 rogue | 1.00 fighter | 2.3 |
| solo-l5-single-low | 1 berserker | 450 of 500 | 0.90 | 0.28 rogue | 1.00 barbarian | 5.6 |
| solo-l5-single-moderate | 1 owlbear | 700 of 750 | 0.48 | 0.00 rogue | 0.93 barbarian | 3.2 |
| solo-l5-pack-easy | 2 hobgoblin-warrior | 200 of 250 | 0.82 | 0.41 rogue | 1.00 sorcerer | 3.4 |
| solo-l5-pack-low | 2 bugbear-warrior | 400 of 500 | 0.79 | 0.07 rogue | 1.00 barbarian | 4.7 |
| solo-l5-pack-moderate | 3 bugbear-warrior | 600 of 750 | 0.41 | 0.00 rogue | 0.87 paladin | 4.6 |
| solo-l5-swarm-easy | 5 grimlock | 250 of 250 | 0.57 | 0.00 rogue | 1.00 sorcerer | 4.3 |
| solo-l5-swarm-low | 5 black-bear | 500 of 500 | 0.36 | 0.00 rogue | 0.97 sorcerer | 4.2 |
| solo-l5-mixed-easy | 1 hobgoblin-warrior, 3 skeleton | 250 of 250 | 0.53 | 0.01 rogue | 0.88 paladin | 4.0 |
| solo-l5-mixed-low | 1 bugbear-warrior, 3 hobgoblin-warrior | 500 of 500 | 0.24 | 0.00 rogue | 0.65 paladin | 3.5 |

### Level 5, party

| Party | Scenario | Monsters | XP of budget | Reference party | Mean of the spread | Weakest hero | Strongest hero | Mean rounds | Allies alive | Allies standing |
|---|---|---|---|---|---|---|---|---|---|---|
| R6 | party-l5-pack-moderate | 6 owlbear | 4200 of 4500 | 1.00 | 1.00 | 1.00 reference party | 1.00 reference party | 5.9 | 1.00 | 1.00 |
| R6 | party-l5-pack-high | 6 ettin | 6600 of 6600 | 0.99 | 0.98 | 0.96 fighter | 1.00 cleric | 5.7 | 0.99 | 0.96 |
| R6 | party-l5-swarm-moderate | 18 bugbear-warrior | 3600 of 4500 | 1.00 | 1.00 | 0.99 barbarian | 1.00 reference party | 7.0 | 1.00 | 0.99 |
| R6 | party-l5-swarm-high | 14 ogre | 6300 of 6600 | 0.76 | 0.77 | 0.59 barbarian | 0.93 warlock | 9.8 | 0.98 | 0.75 |
| R6 | party-l5-mixed-moderate | 1 werebear-human, 6 polar-bear | 4500 of 4500 | 1.00 | 1.00 | 1.00 fighter | 1.00 reference party | 5.9 | 1.00 | 1.00 |
| R6 | party-l5-mixed-high | 1 young-black-dragon, 8 berserker | 6500 of 6600 | 0.97 | 0.98 | 0.96 bard | 1.00 monk | 9.0 | 0.99 | 0.96 |
| R4 | party-l5-pack-moderate | 4 owlbear | 2800 of 3000 | 0.99 | 0.99 | 0.96 fighter | 1.00 bard | 5.9 | 1.00 | 0.97 |
| R4 | party-l5-pack-high | 4 ettin | 4400 of 4400 | 0.79 | 0.88 | 0.72 fighter | 0.99 ranger | 5.6 | 0.98 | 0.83 |
| R4 | party-l5-swarm-moderate | 12 bugbear-warrior | 2400 of 3000 | 0.99 | 0.97 | 0.89 barbarian | 1.00 bard | 6.3 | 0.99 | 0.95 |
| R4 | party-l5-swarm-high | 9 ogre | 4050 of 4400 | 0.25 | 0.38 | 0.10 fighter | 0.83 warlock | 7.0 | 0.96 | 0.34 |
| R4 | party-l5-mixed-moderate | 1 red-dragon-wyrmling, 4 polar-bear | 2900 of 3000 | 0.96 | 0.96 | 0.93 fighter | 1.00 bard | 6.7 | 0.99 | 0.94 |
| R4 | party-l5-mixed-high | 1 earth-elemental, 5 berserker | 4050 of 4400 | 0.75 | 0.81 | 0.52 fighter | 0.98 warlock | 8.7 | 0.96 | 0.77 |
| R3 | party-l5-pack-moderate | 3 owlbear | 2100 of 2250 | 1.00 | 0.98 | 0.84 rogue | 1.00 reference party | 5.9 | 1.00 | 0.96 |
| R3 | party-l5-pack-high | 3 ettin | 3300 of 3300 | 0.89 | 0.84 | 0.53 rogue | 0.98 barbarian | 6.2 | 0.99 | 0.81 |
| R3 | party-l5-swarm-moderate | 9 bugbear-warrior | 1800 of 2250 | 0.99 | 0.83 | 0.17 rogue | 1.00 paladin | 8.0 | 0.99 | 0.82 |
| R3 | party-l5-swarm-high | 7 ogre | 3150 of 3300 | 0.47 | 0.35 | 0.01 rogue | 0.62 paladin | 7.5 | 0.98 | 0.32 |
| R3 | party-l5-mixed-moderate | 1 red-dragon-wyrmling, 4 brown-bear | 1900 of 2250 | 0.94 | 0.91 | 0.58 rogue | 1.00 warlock | 6.8 | 1.00 | 0.90 |
| R3 | party-l5-mixed-high | 1 red-dragon-wyrmling, 3 owlbear | 3200 of 3300 | 0.59 | 0.59 | 0.10 rogue | 0.85 warlock | 10.0 | 0.97 | 0.54 |

### Level 5, each hero's library mean

| Hero | Solo | Party, pooled | R6 | R4 | R3 |
|---|---|---|---|---|---|
| reference party |  | 0.85 | 0.95 | 0.79 | 0.81 |
| fighter | 0.57 | 0.78 | 0.92 | 0.69 | 0.73 |
| barbarian | 0.68 | 0.83 | 0.92 | 0.76 | 0.81 |
| rogue | 0.17 | 0.71 | 0.96 | 0.82 | 0.37 |
| ranger | 0.67 | 0.86 | 0.96 | 0.91 | 0.71 |
| paladin | 0.88 | 0.90 | 0.97 | 0.84 | 0.89 |
| monk | 0.56 | 0.78 | 0.95 | 0.84 | 0.55 |
| wizard | 0.66 | 0.86 | 0.96 | 0.81 | 0.80 |
| cleric | 0.52 | 0.86 | 0.96 | 0.81 | 0.81 |
| bard | 0.37 | 0.90 | 0.96 | 0.93 | 0.80 |
| sorcerer | 0.89 | 0.88 | 0.96 | 0.85 | 0.85 |
| warlock | 0.74 | 0.93 | 0.99 | 0.96 | 0.85 |
| druid | 0.61 | 0.85 | 0.96 | 0.80 | 0.79 |

### Level 11, solo

| Scenario | Monsters | XP of budget | Mean win rate | Weakest build | Strongest build | Mean rounds |
|---|---|---|---|---|---|---|
| solo-l11-single-easy | 1 owlbear | 700 of 950 | 0.90 | 0.32 rogue | 1.00 fighter | 3.2 |
| solo-l11-single-low | 1 troll | 1800 of 1900 | 0.47 | 0.00 rogue | 1.00 sorcerer | 6.0 |
| solo-l11-single-moderate | 1 shield-guardian | 2900 of 2900 | 0.20 | 0.00 rogue | 0.72 sorcerer | 6.0 |
| solo-l11-pack-easy | 2 bandit-captain | 900 of 950 | 0.84 | 0.04 rogue | 1.00 barbarian | 5.2 |
| solo-l11-pack-low | 2 knight | 1400 of 1900 | 0.63 | 0.02 rogue | 0.98 paladin | 5.5 |
| solo-l11-pack-moderate | 2 wereboar-human | 2200 of 2900 | 0.30 | 0.00 rogue | 0.82 paladin | 5.6 |
| solo-l11-swarm-easy | 4 dire-wolf | 800 of 950 | 0.92 | 0.20 rogue | 1.00 fighter | 5.7 |
| solo-l11-swarm-low | 4 berserker | 1800 of 1900 | 0.66 | 0.00 rogue | 1.00 sorcerer | 9.7 |
| solo-l11-swarm-moderate | 4 owlbear | 2800 of 2900 | 0.09 | 0.00 barbarian | 0.79 sorcerer | 3.6 |
| solo-l11-mixed-easy | 1 black-dragon-wyrmling, 2 bugbear-warrior | 850 of 950 | 0.86 | 0.07 rogue | 1.00 sorcerer | 5.4 |
| solo-l11-mixed-low | 1 winter-wolf, 2 ogre | 1600 of 1900 | 0.60 | 0.00 rogue | 1.00 sorcerer | 6.7 |
| solo-l11-mixed-moderate | 1 red-dragon-wyrmling, 2 manticore | 2500 of 2900 | 0.05 | 0.00 rogue | 0.28 paladin | 4.0 |

### Level 11, party

| Party | Scenario | Monsters | XP of budget | Reference party | Mean of the spread | Weakest hero | Strongest hero | Mean rounds | Allies alive | Allies standing |
|---|---|---|---|---|---|---|---|---|---|---|
| R6 | party-l11-pack-moderate | 6 shield-guardian | 17400 of 17400 | 1.00 | 1.00 | 0.99 barbarian | 1.00 rogue | 6.3 | 1.00 | 0.99 |
| R6 | party-l11-pack-high | 6 hydra | 23400 of 24600 | 0.79 | 0.81 | 0.56 barbarian | 0.98 warlock | 7.7 | 0.96 | 0.74 |
| R6 | party-l11-swarm-moderate | 15 wereboar-human | 16500 of 17400 | 0.96 | 0.94 | 0.79 barbarian | 1.00 paladin | 12.2 | 0.99 | 0.93 |
| R6 | party-l11-swarm-high | 13 earth-elemental | 23400 of 24600 | 0.51 | 0.56 | 0.39 barbarian | 0.85 warlock | 15.8 | 0.94 | 0.51 |
| R6 | party-l11-mixed-moderate | 1 remorhaz, 9 ettin | 17100 of 17400 | 0.99 | 1.00 | 0.99 reference party | 1.00 barbarian | 6.7 | 1.00 | 0.99 |
| R6 | party-l11-mixed-high | 1 adult-white-dragon, 8 troll | 24400 of 24600 | 0.43 | 0.43 | 0.35 fighter | 0.54 monk | 9.2 | 0.90 | 0.36 |
| R4 | party-l11-pack-moderate | 4 shield-guardian | 11600 of 11600 | 1.00 | 0.99 | 0.91 barbarian | 1.00 rogue | 6.1 | 0.99 | 0.95 |
| R4 | party-l11-pack-high | 4 hydra | 15600 of 16400 | 0.54 | 0.67 | 0.38 fighter | 0.96 warlock | 6.8 | 0.97 | 0.55 |
| R4 | party-l11-swarm-moderate | 10 wereboar-human | 11000 of 11600 | 0.82 | 0.79 | 0.38 barbarian | 0.95 warlock | 9.5 | 0.98 | 0.76 |
| R4 | party-l11-swarm-high | 9 earth-elemental | 16200 of 16400 | 0.13 | 0.18 | 0.02 sorcerer | 0.51 warlock | 8.4 | 0.96 | 0.15 |
| R4 | party-l11-mixed-moderate | 1 young-blue-dragon, 6 ettin | 11600 of 11600 | 0.79 | 0.82 | 0.69 barbarian | 0.96 warlock | 6.7 | 0.97 | 0.73 |
| R4 | party-l11-mixed-high | 1 remorhaz, 4 wyvern | 16400 of 16400 | 0.95 | 0.95 | 0.80 barbarian | 1.00 bard | 11.7 | 0.99 | 0.93 |
| R3 | party-l11-pack-moderate | 3 shield-guardian | 8700 of 8700 | 0.99 | 0.96 | 0.70 rogue | 1.00 cleric | 8.1 | 0.99 | 0.95 |
| R3 | party-l11-pack-high | 3 hydra | 11700 of 12300 | 0.65 | 0.59 | 0.15 rogue | 0.90 sorcerer | 8.2 | 0.99 | 0.54 |
| R3 | party-l11-swarm-moderate | 7 wereboar-human | 7700 of 8700 | 0.95 | 0.75 | 0.08 rogue | 0.99 druid | 9.8 | 0.99 | 0.74 |
| R3 | party-l11-swarm-high | 6 earth-elemental | 10800 of 12300 | 0.53 | 0.37 | 0.00 rogue | 0.65 druid | 10.1 | 0.97 | 0.34 |
| R3 | party-l11-mixed-moderate | 1 young-green-dragon, 4 ettin | 8300 of 8700 | 0.97 | 0.85 | 0.29 rogue | 1.00 sorcerer | 6.9 | 1.00 | 0.83 |
| R3 | party-l11-mixed-high | 1 young-red-dragon, 3 troll | 11300 of 12300 | 0.56 | 0.49 | 0.02 rogue | 0.93 warlock | 12.9 | 0.97 | 0.47 |

### Level 11, each hero's library mean

| Hero | Solo | Party, pooled | R6 | R4 | R3 |
|---|---|---|---|---|---|
| reference party |  | 0.75 | 0.78 | 0.70 | 0.77 |
| fighter | 0.72 | 0.67 | 0.71 | 0.60 | 0.71 |
| barbarian | 0.59 | 0.64 | 0.68 | 0.54 | 0.69 |
| rogue | 0.05 | 0.59 | 0.81 | 0.76 | 0.21 |
| ranger | 0.50 | 0.66 | 0.78 | 0.79 | 0.39 |
| paladin | 0.74 | 0.76 | 0.81 | 0.70 | 0.78 |
| monk | 0.69 | 0.71 | 0.86 | 0.80 | 0.48 |
| wizard | 0.59 | 0.75 | 0.79 | 0.68 | 0.78 |
| cleric | 0.47 | 0.77 | 0.80 | 0.70 | 0.81 |
| bard | 0.23 | 0.77 | 0.78 | 0.84 | 0.69 |
| sorcerer | 0.84 | 0.77 | 0.76 | 0.74 | 0.80 |
| warlock | 0.54 | 0.86 | 0.88 | 0.89 | 0.80 |
| druid | 0.56 | 0.80 | 0.83 | 0.77 | 0.81 |

### Level 17, solo

| Scenario | Monsters | XP of budget | Mean win rate | Weakest build | Strongest build | Mean rounds |
|---|---|---|---|---|---|---|
| solo-l17-single-easy | 1 triceratops | 1800 of 2250 | 0.86 | 0.00 rogue | 1.00 fighter | 4.2 |
| solo-l17-single-low | 1 hezrou | 3900 of 4500 | 0.61 | 0.00 rogue | 0.99 paladin | 6.3 |
| solo-l17-single-moderate | 1 remorhaz | 7200 of 7200 | 0.48 | 0.00 rogue | 0.98 barbarian | 7.4 |
| solo-l17-pack-easy | 2 wereboar-human | 2200 of 2250 | 0.84 | 0.00 rogue | 1.00 sorcerer | 6.7 |
| solo-l17-pack-low | 2 hill-giant | 3600 of 4500 | 0.56 | 0.00 rogue | 1.00 sorcerer | 5.6 |
| solo-l17-pack-moderate | 3 medusa | 6900 of 7200 | 0.03 | 0.00 fighter | 0.26 sorcerer | 3.9 |
| solo-l17-swarm-easy | 5 polar-bear | 2250 of 2250 | 0.59 | 0.00 rogue | 1.00 sorcerer | 6.7 |
| solo-l17-swarm-low | 4 ettin | 4400 of 4500 | 0.27 | 0.00 barbarian | 1.00 sorcerer | 4.5 |
| solo-l17-swarm-moderate | 4 triceratops | 7200 of 7200 | 0.06 | 0.00 fighter | 0.59 sorcerer | 4.1 |
| solo-l17-mixed-easy | 1 red-dragon-wyrmling, 2 bandit-captain | 2000 of 2250 | 0.60 | 0.00 rogue | 1.00 barbarian | 8.2 |
| solo-l17-mixed-low | 1 hill-giant, 2 guard-captain | 4000 of 4500 | 0.24 | 0.00 rogue | 0.87 sorcerer | 5.2 |
| solo-l17-mixed-moderate | 1 giant-ape, 2 werebear-human | 6500 of 7200 | 0.03 | 0.00 fighter | 0.23 sorcerer | 4.1 |

### Level 17, party

| Party | Scenario | Monsters | XP of budget | Reference party | Mean of the spread | Weakest hero | Strongest hero | Mean rounds | Allies alive | Allies standing |
|---|---|---|---|---|---|---|---|---|---|---|
| R6 | party-l17-pack-moderate | 6 remorhaz | 43200 of 43200 | 1.00 | 1.00 | 1.00 sorcerer | 1.00 reference party | 12.9 | 1.00 | 1.00 |
| R6 | party-l17-pack-high | 9 remorhaz | 64800 of 70200 | 0.95 | 0.89 | 0.34 sorcerer | 0.99 paladin | 19.8 | 0.97 | 0.87 |
| R6 | party-l17-swarm-moderate | 18 medusa | 41400 of 43200 | 0.41 | 0.49 | 0.17 barbarian | 0.84 warlock | 10.7 | 0.95 | 0.46 |
| R6 | party-l17-swarm-high | 18 frost-giant | 70200 of 70200 | 0.09 | 0.12 | 0.00 sorcerer | 0.39 warlock | 6.4 | 0.98 | 0.10 |
| R6 | party-l17-mixed-moderate | 1 iron-golem, 7 tyrannosaurus-rex | 42300 of 43200 | 0.91 | 0.89 | 0.86 fighter | 0.95 paladin | 12.0 | 0.95 | 0.84 |
| R6 | party-l17-mixed-high | 1 ancient-white-dragon, 9 bone-devil | 70000 of 70200 | 0.00 | 0.00 | 0.00 reference party | 0.02 warlock | 7.2 | 0.84 | 0.00 |
| R4 | party-l17-pack-moderate | 4 remorhaz | 28800 of 28800 | 1.00 | 0.97 | 0.56 sorcerer | 1.00 reference party | 13.9 | 0.99 | 0.96 |
| R4 | party-l17-pack-high | 6 remorhaz | 43200 of 46800 | 0.69 | 0.68 | 0.00 sorcerer | 0.94 bard | 21.1 | 0.92 | 0.62 |
| R4 | party-l17-swarm-moderate | 12 medusa | 27600 of 28800 | 0.27 | 0.35 | 0.06 barbarian | 0.70 warlock | 8.3 | 0.97 | 0.32 |
| R4 | party-l17-swarm-high | 12 frost-giant | 46800 of 46800 | 0.01 | 0.04 | 0.00 fighter | 0.22 warlock | 3.9 | 0.99 | 0.03 |
| R4 | party-l17-mixed-moderate | 1 purple-worm, 4 tyrannosaurus-rex | 28600 of 28800 | 0.94 | 0.95 | 0.82 sorcerer | 0.99 monk | 8.8 | 0.99 | 0.89 |
| R4 | party-l17-mixed-high | 1 balor, 4 stone-golem | 45600 of 46800 | 0.10 | 0.15 | 0.02 barbarian | 0.39 warlock | 7.3 | 0.95 | 0.13 |
| R3 | party-l17-pack-moderate | 3 remorhaz | 21600 of 21600 | 1.00 | 0.96 | 0.55 sorcerer | 1.00 reference party | 14.0 | 0.99 | 0.95 |
| R3 | party-l17-pack-high | 4 remorhaz | 28800 of 35100 | 0.81 | 0.79 | 0.02 sorcerer | 1.00 warlock | 19.5 | 0.96 | 0.75 |
| R3 | party-l17-swarm-moderate | 9 medusa | 20700 of 21600 | 0.63 | 0.34 | 0.00 rogue | 0.68 druid | 8.6 | 0.98 | 0.31 |
| R3 | party-l17-swarm-high | 9 frost-giant | 35100 of 35100 | 0.03 | 0.01 | 0.00 rogue | 0.05 druid | 3.3 | 1.00 | 0.01 |
| R3 | party-l17-mixed-moderate | 1 adult-white-dragon, 4 shield-guardian | 21600 of 21600 | 0.39 | 0.30 | 0.00 rogue | 0.77 sorcerer | 7.5 | 0.98 | 0.24 |
| R3 | party-l17-mixed-high | 1 iron-golem, 4 bone-devil | 35000 of 35100 | 0.00 | 0.04 | 0.00 reference party | 0.41 warlock | 9.0 | 0.98 | 0.04 |

### Level 17, each hero's library mean

| Hero | Solo | Party, pooled | R6 | R4 | R3 |
|---|---|---|---|---|---|
| reference party |  | 0.51 | 0.56 | 0.50 | 0.48 |
| fighter | 0.53 | 0.47 | 0.52 | 0.47 | 0.43 |
| barbarian | 0.52 | 0.42 | 0.49 | 0.41 | 0.37 |
| rogue | 0.00 | 0.47 | 0.59 | 0.55 | 0.27 |
| ranger | 0.39 | 0.49 | 0.57 | 0.56 | 0.32 |
| paladin | 0.54 | 0.52 | 0.60 | 0.51 | 0.47 |
| monk | 0.58 | 0.51 | 0.61 | 0.59 | 0.33 |
| wizard | 0.42 | 0.51 | 0.57 | 0.49 | 0.47 |
| cleric | 0.39 | 0.51 | 0.57 | 0.50 | 0.47 |
| bard | 0.10 | 0.52 | 0.58 | 0.63 | 0.36 |
| sorcerer | 0.63 | 0.36 | 0.43 | 0.31 | 0.33 |
| warlock | 0.55 | 0.63 | 0.69 | 0.71 | 0.49 |
| druid | 0.52 | 0.55 | 0.59 | 0.55 | 0.52 |

### The day

16 days a build, the default short rest.

| Level | The day's fights | Builds that clear a day | Day win rate of each build |
|---|---|---|---|
| 3 | solo-l3-single-easy, solo-l3-pack-easy, solo-l3-swarm-low, solo-l3-mixed-low | 5 of 12 | fighter 0.00, barbarian 0.44, rogue 0.00, ranger 0.00, paladin 0.19, monk 0.00, wizard 0.06, cleric 0.00, bard 0.00, sorcerer 0.06, warlock 0.69, druid 0.00 |
| 5 | solo-l5-single-easy, solo-l5-pack-easy, solo-l5-swarm-easy, solo-l5-mixed-easy | 6 of 12 | fighter 0.06, barbarian 0.19, rogue 0.00, ranger 0.19, paladin 0.50, monk 0.00, wizard 0.00, cleric 0.00, bard 0.06, sorcerer 0.00, warlock 0.44, druid 0.00 |
| 11 | solo-l11-single-easy, solo-l11-pack-easy, solo-l11-swarm-easy, solo-l11-mixed-easy | 11 of 12 | fighter 1.00, barbarian 1.00, rogue 0.00, ranger 1.00, paladin 0.94, monk 0.88, wizard 0.69, cleric 0.06, bard 0.13, sorcerer 1.00, warlock 1.00, druid 0.81 |
| 17 | solo-l17-single-easy, solo-l17-pack-easy, solo-l17-swarm-easy, solo-l17-mixed-easy | 5 of 12 | fighter 0.63, barbarian 0.19, rogue 0.00, ranger 0.00, paladin 0.06, monk 0.63, wizard 0.00, cleric 0.00, bard 0.00, sorcerer 0.00, warlock 0.88, druid 0.00 |

### Against the libraries before the rule

The hand-written libraries, measured on the same engine (the movement walk package, before this one) with the same
spread:

| Level | Solo, mean (weakest to strongest build) | Solo builds inside 0.05 to 0.95 | Party R6 / R4 / R3, mean | Random builds that never win a solo fight, of 300 |
|---|---|---|---|---|
| 3 | 0.48 (0.07 to 0.77), 5 scenarios | 12 of 12 | 0.01 / 0.07 / 0.05 | 24 |
| 5 | 0.88 (0.47 to 1.00), the level 3 list again | 5 of 12 | 0.98 / 0.96 / 0.74 | 6 (and 17 that never lose) |
| 11 | 0.41 (0.00 to 0.95), 4 scenarios | 10 of 12 | 1.00 / 0.97 / 0.93 | 132 |
| 17 | 0.56 (0.00 to 0.92), 4 scenarios | 11 of 12 | 1.00 / 0.90 / 0.68 | 121 |

A party of level 3 lost nearly everything, parties of levels 5 and 11 won nearly everything, level 5 heroes played
the level 3 list, and at levels 11 and 17 four random builds in ten never won a fight, so the optimizer had nothing to
climb. On the libraries of the rule, measured on that same engine, 1, 5, 34 and 43 of 300 random builds never win a
solo fight.

### The retired scenarios, for a client that wants one back

`POST /simulate/encounter` has always taken `enemies` as well as a `scenarioId`. The hand-written fights can still be
played that way; the map is `open-field` unless said, and for a party `party-field`:

| Retired id | Enemies |
|---|---|
| `l3-pair-goblins` | 2 `goblin-warrior` |
| `l3-single-bugbear` | 1 `bugbear-warrior` |
| `l3-swarm-minions` | 5 `goblin-minion` |
| `l3-mixed-hobgoblin` | 1 `hobgoblin-warrior`, 2 `goblin-warrior` (`corridor-chokepoint`) |
| `l3-choke-gnolls` | 2 `gnoll-warrior` (`corridor-chokepoint`) |
| `l11-single-troll` | 1 `troll` |
| `l11-pack-owlbears` | 2 `owlbear` |
| `l11-swarm-wolves` | 3 `winter-wolf` (`corridor-chokepoint`) |
| `l11-mixed-troll-wolf` | 1 `troll`, 1 `winter-wolf` (`corridor-chokepoint`) |
| `l17-single-hezrou` | 1 `hezrou` |
| `l17-elite-trex` | 1 `tyrannosaurus-rex` |
| `l17-pack-trolls` | 2 `troll` |
| `l17-mixed-troll-owlbear` | 1 `troll`, 1 `owlbear` (`corridor-chokepoint`) |
| `horde` | 5 `goblin-warrior` a party member |
| `mixed` | 2 `bugbear-warrior` and 2 `goblin-warrior` a party member |
| `boss-young-dragon` | 1 `young-red-dragon`, 2 `winter-wolf` |
| `troll-pack` | 1 `troll` a party member |
| `boss-adult-dragon` | 1 `adult-red-dragon`, 2 `troll` |
| `giant-pack` | 1 `fire-giant`, and 1 `troll` a party member |

The encounter endpoint seeds a fight from the request's seed, its map and its enemies, never from a scenario id.

## The bands

`ScenarioBandsTest` plays the spread on the libraries with 16 runs a solo scenario and
8 a party scenario (15,936 fights, about 17 seconds) and asserts:

| Band | Solo, each level | Party, each level, the three templates pooled |
|---|---|---|
| Mean win rate of the spread over the library | 0.30 to 0.70 | 0.35 to 0.85 |
| Strongest minus weakest hero (library mean) | at least 0.40 | at least 0.10 |
| Heroes with a library mean strictly between 0.05 and 0.95 | at least 10 of 12 | all 13 |
| Dead cells | at most 1 | at most 6 of 18 |
| Variety, checked on the plans | a melee and a ranged monster at every level, an area monster from level 11; all four shapes | a melee and a ranged monster at every level in every template, and an area monster in all of them but one (below); all three shapes |

What the test measures inside them, at its own run counts:

| Level | Library | Mean win rate | Weakest hero | Strongest hero | Span | Heroes inside 0.05 to 0.95 | Dead cells |
|---|---|---|---|---|---|---|---|
| 3 | solo | 0.59 | 0.28 rogue | 0.85 paladin | 0.57 | 12 of 12 | 0 of 10 |
| 3 | party, three templates pooled | 0.69 | 0.58 rogue | 0.83 paladin | 0.25 | 13 of 13 | 3 of 18 |
| 5 | solo | 0.59 | 0.19 rogue | 0.88 paladin | 0.69 | 12 of 12 | 0 of 10 |
| 5 | party, three templates pooled | 0.83 | 0.73 rogue | 0.90 warlock | 0.17 | 13 of 13 | 5 of 18 |
| 11 | solo | 0.55 | 0.08 rogue | 0.85 sorcerer | 0.77 | 12 of 12 | 0 of 12 |
| 11 | party, three templates pooled | 0.72 | 0.55 rogue | 0.88 warlock | 0.33 | 13 of 13 | 2 of 18 |
| 17 | solo | 0.44 | 0.00 rogue | 0.62 sorcerer | 0.62 | 11 of 12 | 0 of 12 |
| 17 | party, three templates pooled | 0.48 | 0.35 sorcerer | 0.60 warlock | 0.25 | 13 of 13 | 2 of 18 |

The nearest to a limit is **the level 5 party library**, on two counts: a mean of 0.83 against a ceiling of 0.85, and
5 dead cells of the 6 allowed, at the test's eight runs; **0.846 and 6 of 6 at the 200 runs of the tables above.** It
stood at 0.76 before healers reached the allies they heal (rules version 3) and at 0.82 before a caster kept what it
holds (rules version 4), and a party of six now wins five of its six level 5 fights at 0.95 or more whoever the hero
is, and at 0.98 or more as a mean over the heroes. The next change that makes a party of level 5 stronger should
expect this band to be the first to speak, and the one knob does not help it: the owner of the project decides then.
Next is the level 17 solo library, where the rogue wins nothing and the bard 0.10, so 11 of 12 builds are inside where
10 are asked. The level 17 party library, which was the nearest until rules version 4 (5 dead cells, 6 at 200 runs),
has 2 (3 at 200 runs). At eight runs a cell that every hero wins about one time in twenty is dead or not by chance. The
test is deterministic: it cannot flicker, and it fails only when a change moved a fight.

### When a band fails

1. Run `./gradlew :sim-domain:scenarioCensus -PsoloRuns=16 -PpartyRuns=8` and read which level and kind left its band;
   run it without the two properties for the tables of this page.
2. **The only knob is the set of difficulties of that kind of library, for all levels at once.** Solo
   `{easy, low, moderate}` may become `{easy, low}`, `{low, moderate}` or `{low, moderate, high}`; party
   `{moderate, high}` may become `{low, moderate, high}` or `{high}`. Take the first that puts every level inside every
   band, raise `LibraryVersion.CURRENT`, record the golden files, and put the new tables on this page.
3. If none does, stop and ask the owner of the project.

**Never** edit the roster, a count, a map or one scenario to pass a band, and never widen a band in the change that
moved the numbers. A library that is tuned to the heroes of the day is what this rule replaced.

### When the day tells nobody apart

`OptimizerGoldenTest` asks that at each level some build of the golden input clears the adventuring day on some of
its days and some build never does. The builds are all 192 of the input (48 a level, a fixed seed), so **choosing the
inputs again changes nothing here**: the generator has no choice to make. A level at which every build clears the
day, or none does, is a finding about the day at that level, and it is the likeliest of these checks to speak: at
level 17 only 2 of 48 builds clear a day today (6, 11 and 27 of 48 at levels 3, 5 and 11; it was 3 of 48 under rules
version 3).

1. If the change was not meant to move a fight, the test has found a bug: fix the code.
2. If it was, run `./gradlew :sim-domain:scenarioCensus` and read "The adventuring day" (the day's four fights and
   which class builds clear a day) against the solo table of that level: it shows which of the four fights stops
   everybody, or nobody.
3. Take that to the owner of the project with the change. The day has no knob of its own: it is one fight of each
   solo shape at the lowest difficulty the level has, with a short rest between fights, and what may change is that
   rule or what a short rest restores, by the owner's decision. A changed rule of the day changes
   `ScenarioLibrary.day`, raises `LibraryVersion.CURRENT`, and is recorded.

Do not change the builds, the number of days a case plays or the assertion to make it pass.

## What stays weak

The rule is not tuned, so some of its fights are poor tests. They are listed here and not repaired by hand.

- **A party of six at levels 5 and 11 wins most of its fights** (library means 0.95 and 0.79; at level 5 five of its
  six scenarios are won at 0.95 or more by every hero, and only three of the thirteen heroes have a mean below 0.95
  there). There is no step above High and no hand tuning: six fillers with six turns a round are stronger than the
  book's budget assumes, and more so since their healer reaches the ally it heals (rules version 3; the level 5 mean
  was 0.93).
- **The level 3 party swarms are mostly lost** by parties of six and four, against 13 or 9 gnoll warriors and 12 or 8
  bugbear warriors, all with ranged attacks. The gnoll swarms are won 0.49 and 0.41 of the time and the bugbear
  swarms 0.15 and 0.20; under rules version 3 they were won 0.34 and 0.21, and 0.12 and 0.16, and under rules version
  2 0.04 and 0.08, and 0.07 and 0.13. What moved the gnoll swarms was a healer that walks to the ally it heals in place
  of losing its turn (rules version 3); then, by what-if runs of rules version 4, mostly a healer that spends one slot
  a turn and so has one left when the next ally falls, and for the rest a wizard that casts what reaches in place of
  walking up with a spell that does not ([hero-play.md](hero-play.md)). Before that the losses were put down to a
  party that could not close in on archers, and the Dash action was expected to mend it. It did not. With a Dash
  taken whenever a creature's action would otherwise go unused, a party of four won 0.15 of the gnoll swarm and 0.07
  of the bugbear swarm; and that rule cost whoever followed it more fights than it won them (see
  [monster-fidelity.md](monster-fidelity.md#one-creature-to-a-cell-and-how-creatures-move)), so the policy Dashes
  only where no opponent can walk up and strike, which these fights hardly ever offer. The Dash was not what they
  lacked. The policy takes no cover and does not keep its distance from archers.
- **Level 17 has cells nobody wins:** the ancient white dragon with nine bone devils and 9 frost giants are won one
  time in twenty or less by every hero. With the six remorhazes that a party of six always beats they are the three
  dead cells of the 18. The 18 and 12 frost giants and the iron golem with four bone devils were dead too until rules
  version 4, and are won 0.12, 0.04 and 0.04 of the time now, by some heroes 0.22 to 0.41: a Hypnotic Pattern holds
  whoever is left alone for as long as the caster keeps it up.
- **The party of four at level 17 meets no monster that attacks an area.** Its budget buys remorhazes, medusas, frost
  giants, a purple worm with tyrannosaurs and a balor with stone golems; none has an action that forces a save on an
  area, and no difficulty the rule knows gives that party one either. Every other party library, and the solo
  libraries from level 11, hold one. `ScenarioBandsTest` asserts this gap as it is, so that it is seen when it closes.
- **A lone rogue wins nothing at level 17** and 0.05 at level 11: alone it never has Sneak Attack. **A lone bard
  wins 0.23 at level 11 and 0.10 at level 17**, where it won 0.29 until rules version 4: it beat a single monster by
  holding it in a Hypnotic Pattern and hitting it all the while, and by the spell's text the first hit frees it. (It
  heals itself since rules version 3, which took it from 0.21 to 0.38 at level 3.) See
  [hero-play.md](hero-play.md) and [hero-builds.md](hero-builds.md). The libraries show it; they do not cause it.
- **The warlock has no slot spell against the iron golem** (immune to fire, to psychic damage and to charms), which
  parties of three and six meet at level 17.
- **The roster stops at what the engine plays.** Ratings 12, 14, 17 and 18 have no eligible monster, so level 17
  encounters are built from many monsters of rating 6 to 11 more often than the book would.
- **The budget table is not fully checked** (above).

## What it costs

Both kinds of library are larger than the hand-written ones, and every default that is "runs a scenario" costs that
much more. No default run count was changed. (The times and fight counts below were measured under rules version 1.
Under version 2 a party fight takes about a tenth longer and a lone hero's fight between a twentieth and a tenth:
on a shared machine, CPU time of the library's party fights, version 2 against version 1 run alternately eleven times, came
out between 1.02 and 1.37 times, and 1.09 by the least-disturbed passes. An optimizer run also evaluates other
builds.) The solo libraries are two to three times as large (10, 10, 12, 12
scenarios where there were 5, 5, 4, 4). Measured on one thread of the development machine, the twelve class builds
for the evaluation, seeds 1 and 2 for the optimizer run the service starts when a request names no effort (`standard`
below level 11, `thorough` from it):

| Level | | Scenarios | One default solo evaluation | The default optimizer run | Its upper bound | Fights it played (seeds 1, 2) | Seconds (seeds 1, 2) |
|---|---|---|---|---|---|---|---|
| 3 | before | 5 | 80 fights, 14 ms | 32 x 12 x 12 | 24,960 | 7,500, 6,300 | 1.2, 0.9 |
| 3 | after | 10 | 160 fights, 23 ms | 32 x 12 x 12 | 49,920 | 14,760, 10,920 | 2.0, 1.2 |
| 5 | before | 5 | 80 fights, 11 ms | 32 x 12 x 12 | 24,960 | 7,200, 6,060 | 1.0, 0.8 |
| 5 | after | 10 | 160 fights, 23 ms | 32 x 12 x 12 | 49,920 | 12,720, 10,560 | 1.6, 1.4 |
| 11 | before | 4 | 64 fights, 12 ms | 64 x 24 x 20 | 128,000 | 17,920, 20,560 | 2.8, 3.1 |
| 11 | after | 12 | 192 fights, 39 ms | 64 x 24 x 20 | 384,000 | 57,600, 70,080 | 10.4, 11.5 |
| 17 | before | 4 | 64 fights, 12 ms | 64 x 24 x 20 | 128,000 | 19,920, 21,200 | 3.7, 4.2 |
| 17 | after | 12 | 192 fights, 47 ms | 64 x 24 x 20 | 384,000 | 56,880, 65,040 | 12.2, 13.4 |

An optimizer run plays far fewer fights than its upper bound (population x (generations + 1) x runs x scenarios),
because it evaluates each distinct build once; the bound is what `sim.limits.optimize-max-fights` (2,000,000) is
checked against, and the default run of level 11 or 17 now has a bound of 384,000 where it had 128,000.

**The party side grew more.** A default party evaluation (`POST /simulate/eval` with `context: party`: the three
reference parties, 12 runs a scenario) plays 18 cells where it played 6, two scenarios a party having become six, and
the fights of levels 11 and 17 hold up to 18 monsters where they held 3 to 7. That is three times the fights at
every level and five to six times the time at levels 11 and 17. Measured the same way, each of the twelve class
builds in the slot of its role:

| Level | | Cells (party and scenario) | One default party evaluation |
|---|---|---|---|
| 3 | before | 6 | 72 fights, 147 ms |
| 3 | after | 18 | 216 fights, 210 ms |
| 5 | before | 6 | 72 fights, 127 ms |
| 5 | after | 18 | 216 fights, 241 ms |
| 11 | before | 6 | 72 fights, 47 ms |
| 11 | after | 18 | 216 fights, 274 ms |
| 17 | before | 6 | 72 fights, 58 ms |
| 17 | after | 18 | 216 fights, 319 ms |

**What would keep the cost level,** for the owner of the project to choose (none of it is done here): 8 runs a solo
scenario in place of 16 for an evaluation at levels 3 and 5, and 5 or 6 in place of 16 at levels 11 and 17, play the
80 and 64 fights of before; in the optimizer's presets, 6 evaluation runs in place of 12 for `standard` and 7 in place
of 20 for `thorough` do the same; 4 runs a party scenario in place of 12 play the 72 fights of a party evaluation of
before (in about a third of the time measured above, which at levels 11 and 17 is still twice what it was, the fights
being larger). Fewer runs on more scenarios is not the same measurement: a win rate over 160 fights of ten scenarios
is steadier across builds than one over 80 fights of five, and the wider library is what stops a build from being
fitted to four fights.

## Versions

Two results are comparable only if they were made by the same rules on the same libraries. Two constants say so:

- `RulesVersion.CURRENT` (3): raised with any change after which the same fight, evaluation, build or
  compiled monster can come out differently. It was 1 until the turn policy weighed opportunity attacks, attacked
  an opponent it can get at, and took the Dash action where that does not deliver it to its opponents; and 2 until
  help arrived: a healer that walks to the ally it heals, a creature that heals itself, a buff that covers its
  caster, an area that hurts the fallen and says so in the log ([hero-play.md](hero-play.md)).
- `LibraryVersion.CURRENT` (2): raised when any scenario of any library changes for some level or party
  size, the day's list included, and when a map changes: `libraries.json` records each map's size, terrain and start
  cells, so a moved wall or start cell is seen there and the recorder asks for this constant, not the other. It was 1
  for the hand-written libraries.

Every result of the API carries them as `engine` (`name`, `rulesVersion`, `libraryVersion`), and
`GET /api/v1/content/engine` gives those of the running service. A stored report keeps the engine that made it:
rescoring keeps it, and the day cannot be added to a report made under other versions (`409 report-outdated`); a
report stored before versions existed has no `engine` and is treated as outdated. A client comparing two results
compares their `engine` first; see [api/README.md](api/README.md).

The golden files carry the same two numbers and a digest of what the input they were recorded from holds, and the
recorder holds the rule: it refuses to record a changed outcome of an unchanged input under an unchanged rules
version, and changed libraries under an unchanged library version, names the constant to raise, and writes every
file or none (see [porting.md](porting.md#recording-the-golden-files)).

## After a change to a fight

1. `./gradlew build`: `ScenarioBandsTest` says whether the libraries still tell heroes apart.
2. `./gradlew :sim-domain:scenarioCensus`: the tables of this page, in `sim-domain/build/reports/scenario-census.md`.
3. Raise `RulesVersion.CURRENT`, then `./gradlew recordGoldenFiles`.
4. Only if `GoldenInputsTest` says the committed inputs are no longer what the generator chooses, or
   `OptimizerGoldenTest` says a recorded optimizer run no longer ends on three fronts:
   `./gradlew :sim-domain:chooseGoldenInputs`, then record again. See
   [porting.md](porting.md#where-the-inputs-come-from).
5. If `OptimizerGoldenTest` says that at some level every build clears the day or none does, choosing the inputs
   again does not help: see "When the day tells nobody apart" above.
