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

**The table is the simulator's copy.** The seed declares the table `EncounterXpBudget` and has no rows for it (a test
holds that: the day a synced seed has them it fails and says to read them from the seed and delete this table). All 60
values were compared with the table "XP Budget per Character" of the SRD 5.2.1 (page 202): no difference.

**`easy` is the simulator's own step, not a 2024 difficulty:** half of Low, rounded down. It exists for the lone hero
only, who is one character with one turn a round and loses most fights the book sizes for a party member.

**`above-high` is the simulator's own step too, and the book has no budget for it:** a quarter more than High (1.25 x High),
rounded down. The figure is ours, for the simulator's own test fights. No library uses it yet, and a challenge cannot name it.

### The roster

`MonsterRoster` is an ordered list of 59 monsters (47 of fidelity `full`, the others `partial`).
It says which monsters the benchmark's world holds; it carries no counts and no difficulty.

| Challenge rating | XP (seed) | Monsters, in roster order (kind; fidelity) |
|---|---|---|
| 1/8 | 25 | `goblin-minion` (ranged; partial), `bandit` (ranged; full), `guard` (ranged; full) |
| 1/4 | 50 | `goblin-warrior` (ranged; partial), `skeleton` (ranged; full), `wolf` (melee; full), `grimlock` (melee; full) |
| 1/2 | 100 | `hobgoblin-warrior` (ranged; full), `gnoll-warrior` (ranged; full), `black-bear` (melee; full), `scout` (ranged; full), `worg` (melee; full) |
| 1 | 200 | `bugbear-warrior` (ranged; partial), `dire-wolf` (melee; full), `brown-bear` (melee; full), `tiger` (melee; partial) |
| 2 | 450 | `ogre` (ranged; full), `berserker` (melee; full), `bandit-captain` (ranged; full), `polar-bear` (melee; full), `black-dragon-wyrmling` (area; full) |
| 3 | 700 | `owlbear` (melee; full), `winter-wolf` (area; full), `knight` (ranged; full), `manticore` (ranged; full), `hell-hound` (area; full) |
| 4 | 1,100 | `ettin` (melee; full), `guard-captain` (ranged; full), `red-dragon-wyrmling` (area; full), `wereboar-human` (ranged; full) |
| 5 | 1,800 | `troll` (melee; partial), `hill-giant` (ranged; full), `werebear-human` (ranged; full), `earth-elemental` (ranged; full), `triceratops` (melee; full) |
| 6 | 2,300 | `wyvern` (melee; full), `young-white-dragon` (area; full), `mammoth` (melee; full), `medusa` (ranged; full) |
| 7 | 2,900 | `stone-giant` (ranged; partial), `young-black-dragon` (area; full), `shield-guardian` (melee; full), `giant-ape` (area; full) |
| 8 | 3,900 | `hezrou` (melee; full), `tyrannosaurus-rex` (melee; full), `frost-giant` (ranged; partial), `young-green-dragon` (area; full), `hydra` (melee; partial) |
| 9 | 5,000 | `fire-giant` (ranged; full), `young-blue-dragon` (area; full), `bone-devil` (melee; full) |
| 10 | 5,900 | `young-red-dragon` (area; full), `stone-golem` (ranged; partial) |
| 11 | 7,200 | `remorhaz` (melee; partial) |
| 13 | 10,000 | `adult-white-dragon` (area; full; legendary) |
| 15 | 13,000 | `purple-worm` (melee; partial) |
| 16 | 15,000 | `iron-golem` (area; full) |
| 19 | 22,000 | `balor` (melee; partial) |
| 20 | 25,000 | `ancient-white-dragon` (area; full; legendary) |

- **Eligibility is checked when the libraries are built**, and a monster that fails stops the service from starting:
  fidelity `full` or `partial`, never `minimal` (see [monster-fidelity.md](monster-fidelity.md)); at least one attack;
  a walking speed of 30 ft or more (the engine reads the walking speed only, so a creature that flies or swims would
  be understated); a challenge rating with an XP row in the seed.
- **A monster's kind is read from its stat block, not typed:** `area` if it has an action that forces a save for damage and
  can catch more than one creature (the mammoth's Trample names "one creature" and does not count), else `ranged` if one of
  its attacks has a range, else `melee`. A monster with legendary actions is `legendary`.
- **The order is part of the rule:** it breaks ties. By challenge rating, and within a rating as listed.
- **The roster is never edited to move a win rate.** It changes when a monster's fidelity changes (one that becomes
  `minimal` must leave; one that becomes playable may be appended at the end of its rating), and such a change raises
  the library version.
- Ratings 12, 14, 17 and 18 have no monster on the roster. The rule takes the next rating down. Since the dragons'
  spells are played, ratings 14 (the adult black and copper dragons) and 17 (the adult gold and red ones) have monsters
  that are eligible; none has been added.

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
   moderate 1, high 2, easy 3, above High 4. So two difficulties of one shape meet different monsters where the roster has a choice,
   and adding a difficulty changes no other scenario.
4. No candidate: no encounter.

A `mixed` encounter chooses its leader with half the budget, so the leader takes at most half, and its followers with
what the leader left and the leader's XP as the ceiling, so they are always lesser. The leader is placed first. The
leader depends on the budget, so a party of three and a party of six may meet different leaders in the scenario of
the same id.

An encounter becomes a scenario only with **an honest label**: it must spend more XP than the budget of the
difficulty one step down for the same party (`above-high` more than High, `high` more than Moderate, `moderate` more
than Low, `low` more than `easy`; `easy` has no floor). Where the challenge ratings are too coarse to spend more, the scenario is left out
rather than labelled above what it is. That is why level 3 has two `easy` scenarios and not four, why a lone hero of
level 3 has no single monster at High, and why a party of one has fewer party scenarios than a larger party at every
level but 17.

**No library holds two encounters of the same monsters, and no check is needed for it.** Two difficulties of one
shape that take the same monsters spend the same XP; that XP is within the lower difficulty's budget, which is at
most the budget one step below the higher difficulty, so the higher label is not honest and the encounter is left
out. Two shapes never take the same monsters: their counts differ (one; two or three; four or five; a leader with
lesser followers; and for a party `n` to `1.5 n` against `2 n` to `3 n`). The contract of the rule had a second check
against such twins; it could never decide anything and was removed. `EncounterRuleTest` holds the property for
every level from 1 to 20, a lone hero and parties of one to six, every set of difficulties, and two rosters.

A scenario's id is `<kind>-l<level>-<shape>-<difficulty>`: `solo-l5-single-low`, `party-l11-mixed-high`. The ids of
the hand-written libraries before this rule (`horde`, `boss-young-dragon`, `l3-pair-goblins` and sixteen more) name
nothing any more, and neither do the ids of a difficulty that a level's library
[no longer has](#the-retired-scenarios-for-a-client-that-wants-one-back); the API answers them with `422 retired-scenario`.

### Which difficulties make a library

| Library | Shapes | Level | Difficulties |
|---|---|---|---|
| Solo | `single`, `pack`, `swarm`, `mixed` | 3, 5 and 11 | `easy`, `low`, `moderate`, `high` |
| | | 17 | `low`, `moderate`, `high` |
| | | every other | `easy`, `low`, `moderate` |
| Party | `pack`, `swarm`, `mixed` | 5 and 11 | `high`, `above-high` |
| | | 17 | `high` |
| | | every other | `moderate`, `high` |

**The set goes by the level, because the heroes' strength against the book's budget does.** The sets of levels 11 and up
and of the parties were turned with rules version 26, which [gave every hero what it lacked](hero-play.md#what-rules-version-26-plays).
Mean win rate of the spread under rules version 26 on the sets before (library version 3) and on those of now, at the run
counts of the test, the mean of five sets of seeds:

| Level | Solo, sets before | Solo, sets of now | Party, sets before | Party, sets of now |
|---|---|---|---|---|
| 3 | 0.57 | the same | 0.74 | the same |
| 5 | 0.65 | the same | 0.93, above the band | 0.80 |
| 11 | 0.79, above the band | 0.65 | 0.95, above the band, 9.8 of 18 cells dead | 0.82 |
| 17 | 0.75, above the band, 2.2 of 12 cells dead | 0.48 | 0.98, above the band, 6.4 of 9 cells dead | 0.76 |

The pair Moderate and High, which had these parties between its two at levels 3 and 11 before, now has them there at level
3 alone. At levels 5 and 11 they are stronger than High and get High and the step above it; at level 17 High alone is left.
**This is a correction by level.** It names levels and difficulties, never a shape or a monster, so another roster gets the
same treatment.

**Solo,** without `easy` too many builds never win a fight at all (below), so `easy` stays up to level 11; `high` is added at
level 11, where the three lower difficulties are won more often than the [band](#the-bands) allows, and at level 17, where
it takes the place of `easy`. At levels 3 and 5 the fights below High are won about two times in three, next to the most
that the band allows, so High is there as well, although most builds lose those fights.

**Party:** at Low the spread won 0.88, 0.98, 0.93 and 0.90 on average at levels 3, 5, 11 and 17 when the sets were
fixed: little to tell apart, and the book calls Low a fight the party wins.

`ScenarioLibrary.difficulties(level)` and `PartyScenarios.difficulties(level)` give the sets. They are the one knob of
the libraries (see "When a band fails"). A library is built **for the level asked and no other**, and a party library
for the party size asked: `ScenarioLibrary.load(monsters, xpByCr, level)` gives 13, 14, 16 and 12 scenarios at levels
3, 5, 11 and 17; `PartyScenarios.load(monsters, xpByCr, partySize, level)` gives six for a party of two to six at
levels 3 and 11 and for a party of four to six at level 5 (five for a party of two or three, which has no `pack` above
High there), three at level 17, and four, three, four and two for a party of one.

### The adventuring day

A level's whole solo library in a row is no day, so the day is defined on its own: **one fight of each solo shape, in the
order single, pack, swarm, mixed, each at Easy, or at the lowest difficulty above Easy at which the rule can make that
shape**, with a short rest before every fight but the first. The day does not go by the difficulties that the level's
library lists, so a level whose library starts higher keeps its day. That is four fights at each of the four levels
(`MartialCatalog.dayScenarios()`): the four `easy` ones at levels 5, 11 and 17, and at level 3 `solo-l3-single-easy`,
`solo-l3-pack-easy`, `solo-l3-swarm-low` and `solo-l3-mixed-low`. The four of level 17 are in no library since library
version 4 ([retired](#the-retired-scenarios-for-a-client-that-wants-one-back)); its day alone plays them.

A short rest is what the 2024 rules make of it (since rules version 11; Short Rests and Hit Dice themselves are
[not in the seed](hero-play.md#rules-that-are-not-in-the-seed)). The hero takes its own form if it is in another, and then:

- **It spends Hit Dice.** It starts the day with as many as its level, of its class's size (the seed's `classHitDieSides`: 12, 10, 8 or
  6). It spends one after another while it misses at least what the next one gives on average, the middle of the die and its
  Constitution modifier. Each heals what it rolls and that modifier, 1 at the least. A die that is spent is gone for the day. So the
  dice give about the hero's maximum once a day, where before every rest gave back half of it: 1.5 times over the three.
- **What the seed gives back on a Short Rest comes back:** all of Pact Magic and of the Focus Points, one use of Rage and one of Wild
  Shape (of which a druid has 2, 2, 3 and 4 a day at the four levels; until rules version 10, which plays it [by the
  text](hero-play.md#wild-shape), 2 at every level and all of them back).
- **Once a day, a class's own recovery**: a wizard's Arcane Recovery and, from level 6, a druid's Natural Recovery (expended slots of a
  combined level of at most half its own, rounded up, none of level 6 or more), and from level 5 a sorcerer's Sorcerous Restoration
  (Sorcery Points, half its level, rounded down). A wizard or a druid picks the highest expended slots that fit, and holds the recovery
  until this pick comes to the full amount; the sorcerer holds its own until it has expended as many points as it can regain. At the
  day's last rest each takes what there is. So a wizard may wait although smaller slots would make up the amount, and get a level less
  at the end: at level 11, where 6 levels can come back, with slots of level 5, 4 and 2 expended the pick is the 5 alone. The slot that
  [Mage Armor](hero-builds.md#armor-shields-and-weapons) took before the first fight is not one it can get back.

Everything else comes back with the next day: the other spell slots, the paladin's free smite and Lay on Hands, the ranger's free marks.
A warlock's Magical Cunning and a monk's Uncanny Metabolism are not built, because they would never do anything here: with a short rest
before every fight no Pact Magic slot and no Focus Point is missing when they could be used. Uncanny Metabolism also heals, the monk's level
and a roll of its Martial Arts die, but by the text only when the monk regains its expended Focus Points with it ("When you do so"). That is
read as asking for one to be missing, so a monk with all of them is not healed either.

The dice are rolled from a stream of the day (`hero:hit-dice`, seeded from the day alone), so no fight's rolls depend on what was spent
before it, and the fights keep the seeds they had.

## What is measured

- **Win rate.** Solo: the hero's side won, so the hero is conscious and not turned [to stone](monster-fidelity.md#longer-effects). Party: the party won.
- **Allies alive** is the share of the hero's allies that are not dead when the fight ends; an ally at 0 Hit Points
  counts, and so does one of stone. **Allies standing** is the share that are conscious and not of stone. A party that wins with everybody but one on the floor
  has allies alive near 1 and allies standing near 0, so the two are reported side by side.
- **Rounds** is the real mean length of a fight. (`avgRoundsEffective`, which counts a lost fight as 50 rounds, is the
  optimizer's objective and is reported beside it.)

**The spread** the libraries are measured with is in the test sources: `ReferenceBuilds`, one sensible build of each
of the twelve classes. Solo, each of them plays every scenario. In a party, the reference party (six fillers; in
tables "reference party") and each of the twelve builds in the party slot of its role play every scenario in each of
the three party templates (`R6`, `R4`, `R3`: six, four and three members). A hero's *library mean* is its mean win
rate over the scenarios it played.

## What the libraries measure today

Rules version 26, library version 4; 400 runs a solo scenario and 200 a party scenario, with the evaluators' own seeds. These tables are the
output of `./gradlew :sim-domain:scenarioCensus`, unedited; the same engine prints them again to the digit. A *dead cell* is a scenario (for a party: a scenario of one
template) that every hero of the spread wins at least 0.95 of, or every hero at most 0.05 of: it tells no two heroes
apart.

**Every library is inside its [bands](#the-bands), at the runs of the test and at those of these tables.** Two stand at an edge: the solo library
of level 5 has the one dead cell it is allowed, and the party library of level 17 three of the three. The party library of level
11 is the one that [chance is most likely to put outside](#when-a-band-fails) at other seeds.

The sections after the tables say what each change of the rules and of the libraries did. Rules version 26 changed [fights at
every level](#what-rules-version-26-changed) and came with library version 4. Rules version 25 changed no number
of the tables of its time: it took the longsword from the rogue's proficiencies, and every rogue here has a rapier. Version 24 changed [some fights with
a boss](#what-aiming-between-turns-at-the-share-changed), which gets harder by it. Version 23 changed [the fights with
an area or a Hypnotic Pattern in them](#what-aiming-every-area-at-its-best-changed): the parties of levels 5 and 11 and the lone
casters of level 3 win more, and some single fights get much harder. Version 22 changed [the fights in
which somebody has to choose what a save is worth](#what-the-true-chance-of-a-save-changed): no level's mean moved by much more
than 0.01, and fights against a boss that can turn a failed save into a success move much more. Version 21 changed [the fights in
which an area meets a friend](#what-friends-in-areas-changed): parties and lone casters of level 3 win less, two fights of parties
of six are much harder, and elsewhere the means hardly move. Version 20 changed [fights with a
fighter, a monk or a barbarian in them, and those in which a Bless or a paladin's aura helps a death save](#what-the-small-class-rules-changed): no level's mean moved by much more than 0.01. Version
19 changed [the fights with a dragon that casts Fear](#what-meets-fear-charm-and-poison-changed) and version 18 [those with a dragon
that casts](#what-the-dragons-spells-changed) and few others: no level's mean moved by 0.01 with either. Version 17 changed fights
at every level, most of all those of [parties from level 11 on](#what-going-for-the-wizard-changed), and so did versions 16 ([the
tanks' damage](#what-the-tanks-damage-changed)), 15 ([the heroes' reactions and
saves](#what-the-heroes-reactions-and-saves-changed)) and 14 ([the chance to hit and the casters' spells](#what-the-chance-to-hit-and-the-casters-spells-changed)).
Of the three before them, version 13 changed [the barbarian's
days](#what-the-barbarians-rest-changed) and no fight, version 12 [fights of level 17 alone](#what-longer-effects-changed), and version 11
[the day](#what-the-day-changed) and no fight. All of these from version 20 down were measured on libraries of version 2 or before, which had other
difficulties at levels 3, 5 and 17.

| Level | Library | Mean win rate | Weakest hero | Strongest hero | Span | Heroes inside 0.05 to 0.95 | Dead cells |
|---|---|---|---|---|---|---|---|
| 3 | solo | 0.57 | 0.25 bard | 0.76 monk | 0.51 | 12 of 12 | 0 of 13 |
| 3 | party, three templates pooled | 0.74 | 0.62 warlock | 0.82 paladin | 0.21 | 13 of 13 | 3 of 18 |
| 3 | party R6 | 0.83 | 0.72 warlock | 0.92 paladin | 0.20 | 13 of 13 | 1 of 6 |
| 3 | party R4 | 0.68 | 0.57 warlock | 0.78 paladin | 0.21 | 13 of 13 | 1 of 6 |
| 3 | party R3 | 0.71 | 0.57 warlock | 0.80 barbarian | 0.24 | 13 of 13 | 1 of 6 |
| 5 | solo | 0.65 | 0.29 bard | 0.88 sorcerer | 0.59 | 12 of 12 | 1 of 14 |
| 5 | party, three templates pooled | 0.80 | 0.71 rogue | 0.89 druid | 0.18 | 13 of 13 | 2 of 17 |
| 5 | party R6 | 0.88 | 0.83 barbarian | 0.95 warlock | 0.12 | 12 of 13 | 2 of 6 |
| 5 | party R4 | 0.77 | 0.68 barbarian | 0.94 warlock | 0.25 | 13 of 13 | 0 of 6 |
| 5 | party R3 | 0.75 | 0.48 rogue | 0.90 sorcerer | 0.42 | 13 of 13 | 0 of 5 |
| 11 | solo | 0.65 | 0.32 bard | 0.91 sorcerer | 0.59 | 12 of 12 | 0 of 16 |
| 11 | party, three templates pooled | 0.83 | 0.66 rogue | 0.90 bard | 0.24 | 13 of 13 | 5 of 18 |
| 11 | party R6 | 0.91 | 0.87 druid | 0.94 monk | 0.07 | 13 of 13 | 3 of 6 |
| 11 | party R4 | 0.77 | 0.68 druid | 0.87 bard | 0.18 | 13 of 13 | 2 of 6 |
| 11 | party R3 | 0.81 | 0.38 rogue | 0.93 sorcerer | 0.55 | 13 of 13 | 0 of 6 |
| 17 | solo | 0.48 | 0.18 ranger | 0.96 sorcerer | 0.78 | 11 of 12 | 0 of 12 |
| 17 | party, three templates pooled | 0.76 | 0.60 rogue | 0.87 barbarian | 0.27 | 13 of 13 | 3 of 9 |
| 17 | party R6 | 0.70 | 0.63 druid | 0.88 warlock | 0.25 | 13 of 13 | 1 of 3 |
| 17 | party R4 | 0.87 | 0.79 reference party | 0.94 barbarian | 0.15 | 13 of 13 | 1 of 3 |
| 17 | party R3 | 0.72 | 0.34 rogue | 0.95 sorcerer | 0.61 | 13 of 13 | 1 of 3 |

### Level 3, solo

| Scenario | Monsters | XP of budget | Mean win rate | Weakest build | Strongest build | Mean rounds |
|---|---|---|---|---|---|---|
| solo-l3-single-easy | 1 grimlock | 50 of 75 | 0.98 | 0.89 bard | 1.00 fighter | 2.0 |
| solo-l3-single-low | 1 black-bear | 100 of 150 | 0.95 | 0.71 bard | 1.00 fighter | 2.6 |
| solo-l3-single-moderate | 1 brown-bear | 200 of 225 | 0.90 | 0.44 bard | 1.00 barbarian | 2.8 |
| solo-l3-pack-easy | 3 goblin-minion | 75 of 75 | 0.93 | 0.60 bard | 1.00 barbarian | 4.2 |
| solo-l3-pack-low | 3 goblin-warrior | 150 of 150 | 0.72 | 0.26 bard | 0.97 monk | 4.9 |
| solo-l3-pack-moderate | 2 gnoll-warrior | 200 of 225 | 0.59 | 0.21 bard | 0.97 monk | 6.2 |
| solo-l3-pack-high | 2 bugbear-warrior | 400 of 400 | 0.15 | 0.00 bard | 0.49 barbarian | 4.2 |
| solo-l3-swarm-low | 5 goblin-minion | 125 of 150 | 0.63 | 0.04 bard | 0.93 monk | 5.4 |
| solo-l3-swarm-moderate | 4 grimlock | 200 of 225 | 0.37 | 0.00 bard | 0.62 monk | 3.9 |
| solo-l3-swarm-high | 4 black-bear | 400 of 400 | 0.04 | 0.00 bard | 0.19 barbarian | 3.3 |
| solo-l3-mixed-low | 1 goblin-warrior, 3 goblin-minion | 125 of 150 | 0.71 | 0.10 bard | 0.94 fighter | 4.8 |
| solo-l3-mixed-moderate | 1 gnoll-warrior, 2 skeleton | 200 of 225 | 0.41 | 0.01 bard | 0.89 monk | 5.1 |
| solo-l3-mixed-high | 1 bugbear-warrior, 2 scout | 400 of 400 | 0.06 | 0.00 bard | 0.19 paladin | 2.7 |

### Level 3, party

| Party | Scenario | Monsters | XP of budget | Reference party | Mean of the spread | Weakest hero | Strongest hero | Mean rounds | Allies alive | Allies standing |
|---|---|---|---|---|---|---|---|---|---|---|
| R6 | party-l3-pack-moderate | 6 brown-bear | 1200 of 1350 | 1.00 | 1.00 | 1.00 reference party | 1.00 reference party | 3.2 | 1.00 | 1.00 |
| R6 | party-l3-pack-high | 9 tiger | 1800 of 2400 | 0.92 | 0.92 | 0.85 warlock | 1.00 barbarian | 7.8 | 0.96 | 0.86 |
| R6 | party-l3-swarm-moderate | 13 gnoll-warrior | 1300 of 1350 | 0.94 | 0.91 | 0.77 barbarian | 0.99 paladin | 13.2 | 0.95 | 0.82 |
| R6 | party-l3-swarm-high | 12 bugbear-warrior | 2400 of 2400 | 0.59 | 0.58 | 0.40 warlock | 0.80 paladin | 12.7 | 0.89 | 0.47 |
| R6 | party-l3-mixed-moderate | 1 black-dragon-wyrmling, 9 worg | 1350 of 1350 | 0.82 | 0.85 | 0.73 warlock | 0.95 barbarian | 7.9 | 0.95 | 0.79 |
| R6 | party-l3-mixed-high | 1 red-dragon-wyrmling, 6 tiger | 2300 of 2400 | 0.71 | 0.73 | 0.56 warlock | 0.84 sorcerer | 7.7 | 0.95 | 0.67 |
| R4 | party-l3-pack-moderate | 4 brown-bear | 800 of 900 | 1.00 | 1.00 | 1.00 reference party | 1.00 reference party | 2.9 | 1.00 | 0.99 |
| R4 | party-l3-pack-high | 6 tiger | 1200 of 1600 | 0.72 | 0.80 | 0.65 warlock | 0.99 barbarian | 7.5 | 0.93 | 0.67 |
| R4 | party-l3-swarm-moderate | 9 gnoll-warrior | 900 of 900 | 0.43 | 0.49 | 0.35 warlock | 0.74 paladin | 13.5 | 0.84 | 0.38 |
| R4 | party-l3-swarm-high | 8 bugbear-warrior | 1600 of 1600 | 0.22 | 0.25 | 0.11 warlock | 0.48 paladin | 9.9 | 0.86 | 0.17 |
| R4 | party-l3-mixed-moderate | 1 black-dragon-wyrmling, 4 worg | 850 of 900 | 0.91 | 0.89 | 0.82 warlock | 0.94 barbarian | 5.8 | 0.97 | 0.83 |
| R4 | party-l3-mixed-high | 1 winter-wolf, 4 tiger | 1500 of 1600 | 0.60 | 0.63 | 0.48 warlock | 0.84 barbarian | 7.5 | 0.91 | 0.51 |
| R3 | party-l3-pack-moderate | 3 brown-bear | 600 of 675 | 1.00 | 1.00 | 1.00 paladin | 1.00 reference party | 3.1 | 1.00 | 0.99 |
| R3 | party-l3-pack-high | 4 tiger | 800 of 1200 | 0.87 | 0.90 | 0.74 warlock | 0.98 barbarian | 7.3 | 0.94 | 0.78 |
| R3 | party-l3-swarm-moderate | 6 gnoll-warrior | 600 of 675 | 0.71 | 0.76 | 0.56 warlock | 0.92 bard | 12.4 | 0.93 | 0.69 |
| R3 | party-l3-swarm-high | 6 bugbear-warrior | 1200 of 1200 | 0.15 | 0.20 | 0.07 warlock | 0.32 barbarian | 10.0 | 0.89 | 0.15 |
| R3 | party-l3-mixed-moderate | 1 bugbear-warrior, 4 worg | 600 of 675 | 0.73 | 0.79 | 0.58 warlock | 0.98 barbarian | 8.4 | 0.92 | 0.67 |
| R3 | party-l3-mixed-high | 1 black-dragon-wyrmling, 3 tiger | 1050 of 1200 | 0.54 | 0.61 | 0.46 warlock | 0.82 barbarian | 7.4 | 0.94 | 0.54 |

### Level 3, each hero's library mean

| Hero | Solo | Party, pooled | R6 | R4 | R3 |
|---|---|---|---|---|---|
| reference party |  | 0.71 | 0.83 | 0.64 | 0.67 |
| fighter | 0.69 | 0.73 | 0.82 | 0.68 | 0.69 |
| barbarian | 0.76 | 0.79 | 0.84 | 0.73 | 0.80 |
| rogue | 0.54 | 0.73 | 0.84 | 0.66 | 0.70 |
| ranger | 0.50 | 0.76 | 0.82 | 0.70 | 0.76 |
| paladin | 0.73 | 0.82 | 0.92 | 0.78 | 0.78 |
| monk | 0.76 | 0.73 | 0.79 | 0.66 | 0.72 |
| wizard | 0.52 | 0.70 | 0.82 | 0.63 | 0.66 |
| cleric | 0.45 | 0.71 | 0.83 | 0.63 | 0.67 |
| bard | 0.25 | 0.76 | 0.84 | 0.70 | 0.74 |
| sorcerer | 0.62 | 0.77 | 0.86 | 0.71 | 0.74 |
| warlock | 0.48 | 0.62 | 0.72 | 0.57 | 0.57 |
| druid | 0.56 | 0.77 | 0.86 | 0.71 | 0.74 |

### Level 5, solo

| Scenario | Monsters | XP of budget | Mean win rate | Weakest build | Strongest build | Mean rounds |
|---|---|---|---|---|---|---|
| solo-l5-single-easy | 1 dire-wolf | 200 of 250 | 1.00 | 0.99 bard | 1.00 fighter | 2.1 |
| solo-l5-single-low | 1 berserker | 450 of 500 | 0.91 | 0.77 cleric | 1.00 fighter | 5.2 |
| solo-l5-single-moderate | 1 owlbear | 700 of 750 | 0.66 | 0.01 bard | 0.98 barbarian | 3.4 |
| solo-l5-single-high | 1 ettin | 1100 of 1100 | 0.35 | 0.00 bard | 0.82 barbarian | 3.9 |
| solo-l5-pack-easy | 2 hobgoblin-warrior | 200 of 250 | 0.96 | 0.81 bard | 1.00 fighter | 2.4 |
| solo-l5-pack-low | 2 bugbear-warrior | 400 of 500 | 0.85 | 0.48 bard | 1.00 monk | 4.6 |
| solo-l5-pack-moderate | 3 bugbear-warrior | 600 of 750 | 0.57 | 0.05 bard | 0.95 sorcerer | 4.9 |
| solo-l5-pack-high | 2 ogre | 900 of 1100 | 0.48 | 0.04 cleric | 0.97 monk | 5.2 |
| solo-l5-swarm-easy | 5 grimlock | 250 of 250 | 0.88 | 0.29 bard | 1.00 wizard | 3.5 |
| solo-l5-swarm-low | 5 black-bear | 500 of 500 | 0.69 | 0.04 bard | 1.00 sorcerer | 4.2 |
| solo-l5-swarm-high | 5 tiger | 1000 of 1100 | 0.32 | 0.00 cleric | 0.83 sorcerer | 3.9 |
| solo-l5-mixed-easy | 1 hobgoblin-warrior, 3 skeleton | 250 of 250 | 0.77 | 0.36 ranger | 1.00 fighter | 3.7 |
| solo-l5-mixed-low | 1 bugbear-warrior, 3 hobgoblin-warrior | 500 of 500 | 0.55 | 0.10 cleric | 0.97 sorcerer | 3.6 |
| solo-l5-mixed-high | 1 black-dragon-wyrmling, 3 bugbear-warrior | 1050 of 1100 | 0.17 | 0.00 cleric | 0.62 sorcerer | 3.2 |

### Level 5, party

| Party | Scenario | Monsters | XP of budget | Reference party | Mean of the spread | Weakest hero | Strongest hero | Mean rounds | Allies alive | Allies standing |
|---|---|---|---|---|---|---|---|---|---|---|
| R6 | party-l5-pack-high | 6 ettin | 6600 of 6600 | 1.00 | 1.00 | 0.99 cleric | 1.00 fighter | 4.3 | 1.00 | 0.99 |
| R6 | party-l5-pack-above-high | 7 ettin | 7700 of 8250 | 0.98 | 0.98 | 0.96 wizard | 1.00 warlock | 5.2 | 0.99 | 0.95 |
| R6 | party-l5-swarm-high | 14 ogre | 6300 of 6600 | 0.98 | 0.97 | 0.88 barbarian | 1.00 sorcerer | 6.9 | 0.99 | 0.96 |
| R6 | party-l5-swarm-above-high | 18 ogre | 8100 of 8250 | 0.66 | 0.69 | 0.46 barbarian | 0.97 warlock | 7.7 | 0.97 | 0.68 |
| R6 | party-l5-mixed-high | 1 young-black-dragon, 8 berserker | 6500 of 6600 | 0.94 | 0.95 | 0.91 cleric | 0.99 monk | 5.5 | 0.99 | 0.92 |
| R6 | party-l5-mixed-above-high | 1 young-green-dragon, 6 owlbear | 8100 of 8250 | 0.66 | 0.72 | 0.66 paladin | 0.83 monk | 6.1 | 0.97 | 0.69 |
| R4 | party-l5-pack-high | 4 ettin | 4400 of 4400 | 0.98 | 0.98 | 0.93 monk | 1.00 bard | 4.2 | 0.99 | 0.94 |
| R4 | party-l5-pack-above-high | 5 ettin | 5500 of 5500 | 0.79 | 0.82 | 0.72 fighter | 0.98 warlock | 5.2 | 0.98 | 0.77 |
| R4 | party-l5-swarm-high | 9 ogre | 4050 of 4400 | 0.79 | 0.87 | 0.76 fighter | 0.99 bard | 5.8 | 0.97 | 0.83 |
| R4 | party-l5-swarm-above-high | 12 ogre | 5400 of 5500 | 0.30 | 0.43 | 0.14 barbarian | 0.96 warlock | 6.3 | 0.95 | 0.40 |
| R4 | party-l5-mixed-high | 1 earth-elemental, 5 berserker | 4050 of 4400 | 0.96 | 0.97 | 0.92 fighter | 1.00 bard | 5.9 | 0.99 | 0.95 |
| R4 | party-l5-mixed-above-high | 1 young-white-dragon, 4 owlbear | 5100 of 5500 | 0.45 | 0.54 | 0.45 reference party | 0.71 warlock | 5.6 | 0.95 | 0.48 |
| R3 | party-l5-pack-high | 3 ettin | 3300 of 3300 | 0.98 | 0.94 | 0.81 monk | 0.99 sorcerer | 5.3 | 0.99 | 0.91 |
| R3 | party-l5-swarm-high | 7 ogre | 3150 of 3300 | 0.91 | 0.76 | 0.22 rogue | 0.96 sorcerer | 7.4 | 0.98 | 0.73 |
| R3 | party-l5-swarm-above-high | 9 ogre | 4050 of 4125 | 0.50 | 0.39 | 0.00 rogue | 0.72 druid | 6.8 | 0.98 | 0.36 |
| R3 | party-l5-mixed-high | 1 red-dragon-wyrmling, 3 owlbear | 3200 of 3300 | 0.86 | 0.87 | 0.68 monk | 0.98 bard | 7.4 | 0.99 | 0.84 |
| R3 | party-l5-mixed-above-high | 1 werebear-human, 3 owlbear | 3900 of 4125 | 0.87 | 0.80 | 0.50 rogue | 0.95 bard | 7.2 | 0.99 | 0.77 |

### Level 5, each hero's library mean

| Hero | Solo | Party, pooled | R6 | R4 | R3 |
|---|---|---|---|---|---|
| reference party |  | 0.80 | 0.87 | 0.71 | 0.82 |
| fighter | 0.80 | 0.78 | 0.87 | 0.69 | 0.79 |
| barbarian | 0.81 | 0.76 | 0.83 | 0.68 | 0.77 |
| rogue | 0.54 | 0.71 | 0.87 | 0.73 | 0.48 |
| ranger | 0.56 | 0.76 | 0.87 | 0.79 | 0.59 |
| paladin | 0.80 | 0.81 | 0.88 | 0.73 | 0.83 |
| monk | 0.79 | 0.74 | 0.91 | 0.75 | 0.53 |
| wizard | 0.74 | 0.81 | 0.88 | 0.73 | 0.82 |
| cleric | 0.35 | 0.80 | 0.87 | 0.70 | 0.83 |
| bard | 0.29 | 0.86 | 0.88 | 0.88 | 0.84 |
| sorcerer | 0.88 | 0.88 | 0.92 | 0.81 | 0.90 |
| warlock | 0.68 | 0.86 | 0.95 | 0.94 | 0.65 |
| druid | 0.62 | 0.89 | 0.91 | 0.86 | 0.89 |

### Level 11, solo

| Scenario | Monsters | XP of budget | Mean win rate | Weakest build | Strongest build | Mean rounds |
|---|---|---|---|---|---|---|
| solo-l11-single-easy | 1 owlbear | 700 of 950 | 0.99 | 0.95 bard | 1.00 fighter | 2.9 |
| solo-l11-single-low | 1 troll | 1800 of 1900 | 0.75 | 0.00 bard | 1.00 fighter | 7.1 |
| solo-l11-single-moderate | 1 shield-guardian | 2900 of 2900 | 0.53 | 0.00 bard | 0.99 fighter | 7.3 |
| solo-l11-single-high | 1 hydra | 3900 of 4100 | 0.38 | 0.00 druid | 0.94 fighter | 6.0 |
| solo-l11-pack-easy | 2 bandit-captain | 900 of 950 | 0.99 | 0.91 bard | 1.00 fighter | 4.5 |
| solo-l11-pack-low | 2 knight | 1400 of 1900 | 0.89 | 0.42 bard | 1.00 fighter | 5.0 |
| solo-l11-pack-moderate | 2 wereboar-human | 2200 of 2900 | 0.66 | 0.08 warlock | 1.00 fighter | 6.2 |
| solo-l11-pack-high | 2 earth-elemental | 3600 of 4100 | 0.24 | 0.00 ranger | 0.72 fighter | 5.7 |
| solo-l11-swarm-easy | 4 dire-wolf | 800 of 950 | 0.99 | 0.88 bard | 1.00 fighter | 4.2 |
| solo-l11-swarm-low | 4 berserker | 1800 of 1900 | 0.91 | 0.23 bard | 1.00 fighter | 8.5 |
| solo-l11-swarm-moderate | 4 owlbear | 2800 of 2900 | 0.40 | 0.00 ranger | 0.97 sorcerer | 4.5 |
| solo-l11-swarm-high | 5 owlbear | 3500 of 4100 | 0.21 | 0.00 rogue | 0.88 sorcerer | 3.7 |
| solo-l11-mixed-easy | 1 black-dragon-wyrmling, 2 bugbear-warrior | 850 of 950 | 0.97 | 0.85 rogue | 1.00 fighter | 4.6 |
| solo-l11-mixed-low | 1 winter-wolf, 2 ogre | 1600 of 1900 | 0.88 | 0.51 ranger | 1.00 fighter | 6.9 |
| solo-l11-mixed-moderate | 1 red-dragon-wyrmling, 2 manticore | 2500 of 2900 | 0.46 | 0.01 warlock | 0.98 fighter | 5.3 |
| solo-l11-mixed-high | 1 earth-elemental, 2 guard-captain | 4000 of 4100 | 0.17 | 0.00 ranger | 0.57 sorcerer | 4.5 |

### Level 11, party

| Party | Scenario | Monsters | XP of budget | Reference party | Mean of the spread | Weakest hero | Strongest hero | Mean rounds | Allies alive | Allies standing |
|---|---|---|---|---|---|---|---|---|---|---|
| R6 | party-l11-pack-high | 6 hydra | 23400 of 24600 | 1.00 | 1.00 | 1.00 reference party | 1.00 reference party | 4.8 | 1.00 | 1.00 |
| R6 | party-l11-pack-above-high | 6 bone-devil | 30000 of 30750 | 0.99 | 0.98 | 0.96 warlock | 1.00 monk | 7.6 | 1.00 | 0.97 |
| R6 | party-l11-swarm-high | 13 earth-elemental | 23400 of 24600 | 1.00 | 1.00 | 1.00 paladin | 1.00 reference party | 5.8 | 1.00 | 1.00 |
| R6 | party-l11-swarm-above-high | 17 werebear-human | 30600 of 30750 | 0.91 | 0.92 | 0.85 druid | 0.99 warlock | 6.8 | 1.00 | 0.91 |
| R6 | party-l11-mixed-high | 1 adult-white-dragon, 8 troll | 24400 of 24600 | 0.60 | 0.64 | 0.56 druid | 0.73 monk | 5.3 | 0.97 | 0.61 |
| R6 | party-l11-mixed-above-high | 1 iron-golem, 8 troll | 29400 of 30750 | 0.89 | 0.91 | 0.87 wizard | 0.96 barbarian | 6.6 | 0.99 | 0.89 |
| R4 | party-l11-pack-high | 4 hydra | 15600 of 16400 | 0.96 | 0.98 | 0.93 druid | 1.00 barbarian | 4.9 | 0.99 | 0.94 |
| R4 | party-l11-pack-above-high | 4 bone-devil | 20000 of 20500 | 0.50 | 0.68 | 0.43 druid | 0.95 bard | 6.7 | 0.95 | 0.61 |
| R4 | party-l11-swarm-high | 9 earth-elemental | 16200 of 16400 | 0.97 | 0.98 | 0.95 cleric | 1.00 barbarian | 5.2 | 0.99 | 0.93 |
| R4 | party-l11-swarm-above-high | 11 werebear-human | 19800 of 20500 | 0.67 | 0.74 | 0.60 druid | 0.99 bard | 6.2 | 0.97 | 0.68 |
| R4 | party-l11-mixed-high | 1 remorhaz, 4 wyvern | 16400 of 16400 | 1.00 | 1.00 | 1.00 paladin | 1.00 reference party | 6.4 | 1.00 | 0.99 |
| R4 | party-l11-mixed-above-high | 1 adult-white-dragon, 4 wyvern | 19200 of 20500 | 0.18 | 0.23 | 0.15 rogue | 0.40 sorcerer | 5.3 | 0.95 | 0.20 |
| R3 | party-l11-pack-high | 3 hydra | 11700 of 12300 | 0.99 | 0.94 | 0.65 rogue | 1.00 fighter | 6.2 | 0.97 | 0.85 |
| R3 | party-l11-pack-above-high | 3 bone-devil | 15000 of 15375 | 0.65 | 0.64 | 0.20 warlock | 0.87 paladin | 7.3 | 0.94 | 0.56 |
| R3 | party-l11-swarm-high | 6 earth-elemental | 10800 of 12300 | 1.00 | 0.92 | 0.54 rogue | 1.00 reference party | 7.7 | 0.99 | 0.89 |
| R3 | party-l11-swarm-above-high | 8 werebear-human | 14400 of 15375 | 0.85 | 0.62 | 0.02 rogue | 0.90 sorcerer | 6.9 | 0.97 | 0.56 |
| R3 | party-l11-mixed-high | 1 young-red-dragon, 3 troll | 11300 of 12300 | 0.85 | 0.80 | 0.43 rogue | 1.00 barbarian | 7.7 | 0.96 | 0.75 |
| R3 | party-l11-mixed-above-high | 1 remorhaz, 4 troll | 14400 of 15375 | 1.00 | 0.92 | 0.44 rogue | 1.00 fighter | 7.7 | 0.98 | 0.90 |

### Level 11, each hero's library mean

| Hero | Solo | Party, pooled | R6 | R4 | R3 |
|---|---|---|---|---|---|
| reference party |  | 0.83 | 0.90 | 0.71 | 0.89 |
| fighter | 0.88 | 0.86 | 0.91 | 0.76 | 0.92 |
| barbarian | 0.80 | 0.88 | 0.92 | 0.80 | 0.92 |
| rogue | 0.57 | 0.66 | 0.89 | 0.71 | 0.38 |
| ranger | 0.42 | 0.78 | 0.90 | 0.79 | 0.64 |
| paladin | 0.77 | 0.87 | 0.90 | 0.79 | 0.92 |
| monk | 0.77 | 0.82 | 0.94 | 0.83 | 0.67 |
| wizard | 0.67 | 0.83 | 0.90 | 0.72 | 0.89 |
| cleric | 0.64 | 0.84 | 0.90 | 0.73 | 0.90 |
| bard | 0.32 | 0.90 | 0.90 | 0.87 | 0.92 |
| sorcerer | 0.91 | 0.89 | 0.93 | 0.82 | 0.93 |
| warlock | 0.53 | 0.81 | 0.92 | 0.82 | 0.68 |
| druid | 0.53 | 0.79 | 0.87 | 0.68 | 0.82 |

### Level 17, solo

| Scenario | Monsters | XP of budget | Mean win rate | Weakest build | Strongest build | Mean rounds |
|---|---|---|---|---|---|---|
| solo-l17-single-low | 1 hezrou | 3900 of 4500 | 0.86 | 0.04 druid | 1.00 fighter | 6.1 |
| solo-l17-single-moderate | 1 remorhaz | 7200 of 7200 | 0.79 | 0.12 rogue | 1.00 barbarian | 8.0 |
| solo-l17-single-high | 1 adult-white-dragon | 10000 of 11700 | 0.33 | 0.00 bard | 0.95 barbarian | 4.7 |
| solo-l17-pack-low | 2 hill-giant | 3600 of 4500 | 0.89 | 0.37 ranger | 1.00 fighter | 4.9 |
| solo-l17-pack-moderate | 3 medusa | 6900 of 7200 | 0.32 | 0.00 rogue | 0.99 sorcerer | 4.0 |
| solo-l17-pack-high | 3 frost-giant | 11700 of 11700 | 0.12 | 0.00 barbarian | 0.88 sorcerer | 2.7 |
| solo-l17-swarm-low | 4 ettin | 4400 of 4500 | 0.63 | 0.00 rogue | 1.00 sorcerer | 5.0 |
| solo-l17-swarm-moderate | 4 triceratops | 7200 of 7200 | 0.34 | 0.00 rogue | 1.00 wizard | 4.1 |
| solo-l17-swarm-high | 4 shield-guardian | 11600 of 11700 | 0.19 | 0.00 fighter | 1.00 sorcerer | 3.8 |
| solo-l17-mixed-low | 1 hill-giant, 2 guard-captain | 4000 of 4500 | 0.74 | 0.10 ranger | 1.00 fighter | 5.6 |
| solo-l17-mixed-moderate | 1 giant-ape, 2 werebear-human | 6500 of 7200 | 0.43 | 0.00 rogue | 1.00 sorcerer | 5.6 |
| solo-l17-mixed-high | 1 young-blue-dragon, 2 stone-giant | 10800 of 11700 | 0.14 | 0.00 rogue | 0.85 sorcerer | 3.1 |

### Level 17, party

| Party | Scenario | Monsters | XP of budget | Reference party | Mean of the spread | Weakest hero | Strongest hero | Mean rounds | Allies alive | Allies standing |
|---|---|---|---|---|---|---|---|---|---|---|
| R6 | party-l17-pack-high | 9 remorhaz | 64800 of 70200 | 1.00 | 1.00 | 1.00 reference party | 1.00 reference party | 3.5 | 1.00 | 1.00 |
| R6 | party-l17-swarm-high | 18 frost-giant | 70200 of 70200 | 0.74 | 0.81 | 0.71 druid | 0.95 monk | 3.0 | 0.99 | 0.79 |
| R6 | party-l17-mixed-high | 1 ancient-white-dragon, 9 bone-devil | 70000 of 70200 | 0.23 | 0.29 | 0.18 druid | 0.73 warlock | 5.2 | 0.92 | 0.23 |
| R4 | party-l17-pack-high | 6 remorhaz | 43200 of 46800 | 1.00 | 1.00 | 1.00 reference party | 1.00 reference party | 3.3 | 1.00 | 1.00 |
| R4 | party-l17-swarm-high | 12 frost-giant | 46800 of 46800 | 0.50 | 0.67 | 0.49 rogue | 0.84 barbarian | 2.8 | 0.99 | 0.62 |
| R4 | party-l17-mixed-high | 1 balor, 4 stone-golem | 45600 of 46800 | 0.89 | 0.94 | 0.89 reference party | 0.99 barbarian | 4.7 | 0.99 | 0.80 |
| R3 | party-l17-pack-high | 4 remorhaz | 28800 of 35100 | 1.00 | 1.00 | 0.97 rogue | 1.00 reference party | 5.1 | 0.99 | 0.97 |
| R3 | party-l17-swarm-high | 9 frost-giant | 35100 of 35100 | 0.75 | 0.56 | 0.00 rogue | 0.97 barbarian | 3.4 | 0.98 | 0.48 |
| R3 | party-l17-mixed-high | 1 iron-golem, 4 bone-devil | 35000 of 35100 | 0.77 | 0.59 | 0.05 rogue | 0.90 sorcerer | 6.6 | 0.92 | 0.49 |

### Level 17, each hero's library mean

| Hero | Solo | Party, pooled | R6 | R4 | R3 |
|---|---|---|---|---|---|
| reference party |  | 0.76 | 0.65 | 0.79 | 0.84 |
| fighter | 0.62 | 0.80 | 0.68 | 0.81 | 0.89 |
| barbarian | 0.59 | 0.87 | 0.73 | 0.94 | 0.93 |
| rogue | 0.20 | 0.60 | 0.65 | 0.80 | 0.34 |
| ranger | 0.18 | 0.65 | 0.65 | 0.88 | 0.42 |
| paladin | 0.37 | 0.85 | 0.77 | 0.92 | 0.88 |
| monk | 0.52 | 0.71 | 0.75 | 0.94 | 0.45 |
| wizard | 0.83 | 0.78 | 0.66 | 0.83 | 0.87 |
| cleric | 0.51 | 0.80 | 0.69 | 0.84 | 0.88 |
| bard | 0.29 | 0.70 | 0.66 | 0.93 | 0.51 |
| sorcerer | 0.96 | 0.85 | 0.69 | 0.93 | 0.95 |
| warlock | 0.47 | 0.79 | 0.88 | 0.91 | 0.58 |
| druid | 0.25 | 0.74 | 0.63 | 0.81 | 0.79 |

### The day

16 days a build, a short rest with Hit Dice before every fight but the first.

| Level | The day's fights | Builds that clear a day | Day win rate of each build |
|---|---|---|---|
| 3 | solo-l3-single-easy, solo-l3-pack-easy, solo-l3-swarm-low, solo-l3-mixed-low | 7 of 12 | fighter 0.75, barbarian 0.63, rogue 0.06, ranger 0.00, paladin 0.19, monk 0.94, wizard 0.00, cleric 0.00, bard 0.00, sorcerer 0.00, warlock 0.44, druid 0.06 |
| 5 | solo-l5-single-easy, solo-l5-pack-easy, solo-l5-swarm-easy, solo-l5-mixed-easy | 10 of 12 | fighter 1.00, barbarian 0.81, rogue 0.50, ranger 0.13, paladin 0.63, monk 1.00, wizard 0.25, cleric 0.00, bard 0.00, sorcerer 0.06, warlock 0.81, druid 0.06 |
| 11 | solo-l11-single-easy, solo-l11-pack-easy, solo-l11-swarm-easy, solo-l11-mixed-easy | 11 of 12 | fighter 1.00, barbarian 1.00, rogue 0.81, ranger 0.81, paladin 1.00, monk 1.00, wizard 0.88, cleric 0.13, bard 0.00, sorcerer 1.00, warlock 0.94, druid 0.94 |
| 17 | solo-l17-single-easy, solo-l17-pack-easy, solo-l17-swarm-easy, solo-l17-mixed-easy | 11 of 12 | fighter 1.00, barbarian 1.00, rogue 0.50, ranger 0.25, paladin 0.88, monk 1.00, wizard 1.00, cleric 0.63, bard 0.00, sorcerer 1.00, warlock 0.69, druid 0.25 |

### What conditions changed

Rules version 5 gave monsters what their hits and failed saves do beyond damage, and both sides the rules of the
conditions ([monster-fidelity.md](monster-fidelity.md#conditions-what-a-hit-and-a-failed-save-do)). Library mean win
rates at levels 3 / 5 / 11 / 17, at the runs of the tables above. The column between has the new rules and no monster
that brings a condition about; it, the fights with another winner and the figures below that name it were measured with
48 runs a solo scenario and 16 a party scenario, the same fights on all three engines:

| | Before | The rules alone | After |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.59 / 0.61 / 0.54 / 0.43 | no change | 0.59 / 0.61 / 0.54 / 0.40 |
| Party, mean of the thirteen heroes | 0.67 / 0.85 / 0.73 / 0.50 | -0.01 / -0.02 / +0.01 / 0.00 | 0.63 / 0.80 / 0.74 / 0.46 |
| Fights with another winner, solo | | 0 / 0 / 0 / 0 % | 0 / 0 / 1 / 4 % |
| Fights with another winner, party | | 8 / 4 / 7 / 4 % | 12 / 6 / 11 / 9 % |

- **Alone**, only level 17 moves: the remorhaz holds what it bites, and is beaten 0.21 of the time where it was 0.48.
  At the lower levels few monsters of the solo libraries do more than damage, and a lone hero has nobody to bring it
  back from 0 Hit Points.
- **What the rules alone do in a party** is mostly one of them: a hero that a healer brings back from 0 Hit Points lies
  Prone. Whoever stands beside it hits it more easily, and it gives half its Speed to stand up: ogres, berserkers,
  owlbears and tigers gain by that (0.03 to 0.13 in a scenario). Whoever shoots at it from afar hits it less: the
  parties win more against thirteen gnoll warriors (0.50, then 0.68), bugbear warriors and earth elementals.
- **What the monsters' texts add**: tigers, ettins and worgs, whose hits knock down or help the next attack (up to 0.14
  in a scenario), and at level 17 the remorhazes, which hold hero after hero: four of them against a party of three
  are beaten 0.49 of the time where it was 0.79, six against a party of four 0.47 where it was 0.68.
- **Two texts help the heroes.** The earth elemental's Rock Launch knocks its target down from afar, and the other
  elementals then throw at a creature that lies Prone, with Disadvantage: a party of six beats thirteen of them 0.78 of
  the time, 0.58 before and 0.68 by the rules alone. And the tyrannosaurus cannot strike with its Tail what its jaws
  hold. The policy sees neither: it weighs damage alone.

### What the Attack action changed

Rules version 6 gave the attacks that are left when a target drops to another one, for both sides; a rogue its Steady Aim, a
warlock Hex and a bard Vicious Mockery; a mark that moves on; a spell's attack roll Disadvantage beside an enemy, as a
weapon's; and it made both sides count that when they choose among weapons and cantrips ([hero-play.md](hero-play.md)). Library
mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above; the fights with another winner were counted at 200
runs a solo scenario and 40 a party scenario:

| | Before | After | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.59 / 0.61 / 0.54 / 0.40 | 0.60 / 0.65 / 0.58 / 0.43 | 9 / 9 / 8 / 8 % |
| Party, mean of the thirteen heroes | 0.63 / 0.80 / 0.74 / 0.46 | 0.66 / 0.81 / 0.73 / 0.46 | 9 / 4 / 8 / 6 % |

- **Alone**, the rogue is no longer the weakest build at any level: 0.56 / 0.39 / 0.47 / 0.34 where it was 0.27 / 0.17 / 0.05 /
  0.00. The weakest is the bard now, which lives by a crossbow and beside an enemy shoots it with Disadvantage.
- **In a party** the rogue gains, as the hero and as a filler, and so do the monsters that make several attacks: what is left of a
  frost giant's, a stone golem's or a tyrannosaur's turn goes to the next hero. With that rule for the heroes alone the
  party's mean would be 0.77 at level 11 and 0.47 at level 17.
- **The swarms of level 3** are beaten more often, by up to 0.09. The gnoll warriors, archers all, shoot with Disadvantage once a
  hero stands among them; drawing their blades there gives them back about half of it. The bugbear warriors fall mostly to
  the rogue filler's Steady Aim. (What-if runs of the same fights.)

### What traits, reactions and dying changed

Rules version 7 gave monsters ten kinds of trait and two reactions (Magic Resistance, Legendary Resistance, Pack Tactics,
Bloodied Frenzy, Parry and the like), attacks a condition for their Advantage or their extra dice, and a monster its death at 0
Hit Points; it ended a Rage when the barbarian falls; and it made both sides count damage that cannot hurt a target as nothing when
they choose what to do ([monster-fidelity.md](monster-fidelity.md#traits-reactions-and-dying)). Library mean win rates at levels
3 / 5 / 11 / 17, at the runs of the tables above; the fights with another winner, and the figures without one of the causes, were
measured with 48 runs a solo scenario and 16 a party scenario, the same fights on every engine:

| | Before | After | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.60 / 0.65 / 0.58 / 0.43 | 0.61 / 0.60 / 0.56 / 0.44 | 2 / 9 / 3 / 2 % |
| Party, mean of the thirteen heroes | 0.66 / 0.81 / 0.73 / 0.46 | 0.67 / 0.81 / 0.73 / 0.48 | 11 / 4 / 6 / 8 % |

The means hide moves both ways. Each of these was measured by taking that one cause away:

- **Heroes throw no more fire at what fire cannot hurt**, and the parties gain wherever a red dragon or a remorhaz stands: the red
  dragon wyrmling with six tigers is beaten 0.44 of the time (0.22 before), the young red dragon with three trolls 0.69 (0.48), four
  and six remorhazes 0.69 and 0.72 (0.51 and 0.62). Without this rule all four go back to within 0.04 of where they were.
- **Legendary Resistance** keeps the adult white dragon in its fights: no spell holds it before it has turned three failed saves.
  With eight trolls it is beaten 0.12 of the time (0.42 before), with four shield guardians 0.23 (0.31). Of the roster only
  the ancient white dragon and the balor have it as well.
- **Bugbear warriors** strike with Advantage what they hold, and each takes hold for itself. Two of them beat a lone hero of level 5
  more often (its win rate is 0.66, 0.84 before), and three (0.29, 0.43 before).
- **Berserkers** strike with Advantage once they are Bloodied: one is beaten 0.81 of the time by a lone hero of level 5 (0.93
  before), four by one of level 11 0.62 (0.73), and an earth elemental with five of them by a party of four 0.66 (0.77).
- **A barbarian that falls stops raging**, and has to spend another Bonus Action and another Rage when it is healed. In a party it
  loses 0.05 at level 3 and 0.03 at level 5 by all that changed; without this rule it would have gained at level 3.
- **Pack Tactics** takes 0.05 and 0.06 from the lone hero that meets a hobgoblin warrior with three skeletons (level 5) or a winter
  wolf with two ogres (level 11), and **Magic Resistance** 0.04 from the one that meets a hezrou (level 17). No scenario without one
  of the causes named here moved by 0.05.

### What the second weapon changed

Rules version 8 gave every martial hero the second weapon of its class ([hero-builds.md](hero-builds.md#the-second-weapon)) and let
whoever attacks with weapons choose among them for every attack ([hero-play.md](hero-play.md#which-weapon)). A monk pays for a
Flurry of Blows with its first strike, no longer on a turn on which it strikes nobody. No monster of the libraries plays
differently: all have routines. Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above, the same fights
on both engines:

| | Before | After | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.61 / 0.60 / 0.56 / 0.44 | 0.63 / 0.62 / 0.57 / 0.45 | 3 / 4 / 2 / 1 % |
| Party, mean of the thirteen heroes | 0.67 / 0.81 / 0.73 / 0.48 | 0.75 / 0.86 / 0.79 / 0.51 | 15 / 8 / 10 / 7 % |

- **In a party, two fillers no longer stand by.** The rogue, with a rapier alone, made no attack on nearly a quarter of its turns, and
  the tank on a quarter; both walked behind the others towards enemies whom nobody could get at. Now the rogue shoots, aimed, on
  every turn, and the tank throws a javelin where it cannot strike (it still has no attack on one turn in eighteen). At level 5
  the rogue's bow is worth 0.020 of the mean, and the javelins of the tank, the fighter and the paladin 0.022 (what-if runs without
  the one or the other). The most is gained against few strong enemies that a line of heroes hides: the four hydras of level 11 against
  a party of four (0.61 to 0.83).
- **Alone, the rogue gains most,** 0.69 / 0.51 / 0.56 / 0.44 where it was 0.57 / 0.34 / 0.40 / 0.35: it aims and shoots while the enemy
  comes, and draws its rapier when it is there. The barbarian and the monk gain 0.02 at level 5. The others that fight alone with
  weapons move by 0.01 or less, and the casters not at all, but for one:
- **The lone ranger** strikes with its shortsword when the enemy it would shoot at is the one beside it. It wins more at level 3
  (0.54, 0.52 before) and **less at levels 5** (0.65, 0.67 before) and 11 (0.48, 0.49); at level 17 it is the same. The reason is
  the policy's scale, not the rules: it counts a shot at Disadvantage as 0.6 of its worth, where Archery makes it nearer to 0.7. In a
  what-if run that weighed blade and bow by their real chance to hit, the ranger kept what it gains at level 3 and won 0.67 at level 5.
  That scale was not changed then ([it is now](#what-the-chance-to-hit-and-the-casters-spells-changed)). (If the blade went at whoever is in its reach, in place of the enemy the ranger has chosen, it would win 0.63 at level 5 and 0.48 at
  level 11.) In a party, whose others stand in front, the ranger gains 0.03 to 0.05.

### What routines and moves changed

Rules version 9 made save actions parts of a monster's Multiattack, and gave monsters charges, rampages and teleports
([monster-fidelity.md](monster-fidelity.md#routines-and-moves)). No hero plays differently, and four monsters of the roster do in
these fights: the gnoll warrior has its Rampage, the troll its Charge, the balor its Teleport, and the bugbear warrior swings its hammer
at the next hero when its one hand already holds somebody. (The mammoth's Trample is a fifth,
and nobody lies Prone before a mammoth.) Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above; the
fights with another winner were measured with 48 runs a solo scenario and 16 a party scenario, the same fights on both engines:

| | Before | After | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.63 / 0.62 / 0.57 / 0.45 | 0.62 / 0.62 / 0.57 / 0.45 | 1 / 0 / 0 / 0 % |
| Party, mean of the thirteen heroes | 0.75 / 0.86 / 0.79 / 0.51 | 0.72 / 0.86 / 0.78 / 0.51 | 3 / 0 / 2 / 0 % |

Eight of the 116 scenarios (44 for a lone hero, 72 for the three parties) moved by more than 0.01, all of them against the
heroes. Taking one move away at a time brings the fights of that monster back to what they were:

- **Gnoll warriors rampage.** Whoever hurts a Bloodied creature walks on and strikes once more, about three times a fight in
  the swarms. Those of 13, 9 and 6 are beaten 0.70, 0.57 and 0.70 of the time (0.85, 0.75 and 0.82 before), and by a lone hero of level
  3 the pair 0.41 (0.45) and the one with two skeletons 0.23 (0.25). A barbarian in the party loses most, 0.33 and 0.37 against
  13 and 6.
- **Trolls charge,** nearly every one of them once a fight, and are upon the heroes sooner. The adult white
  dragon with eight trolls is beaten 0.08 of the time (0.20 before) and in one round less, the young red dragon with three trolls by a
  party of three 0.64 (0.75).
- **The balor** teleports where it would have walked, in two fights of its scenario in three: with four stone golems it is beaten 0.08 of
  the time (0.11).
- **The bugbear warrior** changes no mean. It goes on in another way in a quarter of the fights of `party-l3-swarm-high` and in one in twelve of
  `party-l5-swarm-moderate`, and hardly ever wins or loses one by it.
- **Of the four, level 5 has the bugbear warrior alone,** so its party library stayed above the ceiling of its band at 200 runs, at 0.857.

### What Wild Shape changed

Rules version 10 plays the druid's Wild Shape [by the seed's text](hero-play.md#wild-shape). Until then the form was invented: Temporary Hit
Points of twice the level, an Armor Class of 13 and a Bite of 9 at every level, begun on the first turn and again whenever it was
gone, and the druid cast its spells from inside it. **Its fights are the only ones that moved.** (Version 10 also gives a creature with
a routine the attack of [a Haste](hero-play.md#the-rest-of-the-attacks), which no monster has here.) The druid's library mean win rates at levels
3 / 5 / 11 / 17, at the runs of the tables above, the same fights on both engines:

| | Rules version 9 | Rules version 10 | Fights with another winner |
|---|---|---|---|
| The druid alone | 0.71 / 0.55 / 0.53 / 0.56 | 0.67 / 0.43 / 0.41 / 0.40 | 18 / 17 / 13 / 17 % |
| A party with the druid for its healer | 0.75 / 0.86 / 0.83 / 0.52 | 0.79 / 0.83 / 0.78 / 0.50 | 15 / 6 / 7 / 6 % |

The mean of the twelve builds alone falls by at most 0.014, that of the thirteen heroes in a party moves by less than 0.005: at level 5
from 0.857 to 0.855, which was still above the ceiling of its band.

- **What it loses is the Temporary Hit Points.** They were 6, 10, 22 and 34 a use, two uses a fight, and cost the druid no spell. By
  the text a druid that is in a form casts nothing, so it takes none while it has a slot for a spell, and gets 3, 5, 11 or 17 when it does.
- **At levels 11 and 17 the form is seldom taken.** Produce Flame grows with the druid, and no Beast of Challenge Rating 1 does as much.
  Alone, one fight in eighty at level 11 and none at level 17 goes otherwise without any Wild Shape; one in 600 at level 11 has another
  winner. In a party of level 17 it is worth 0.02, nearly all of it a party of three against remorhazes, which fire does not hurt. That
  a lion may roar in place of one of its attacks counts when the form is weighed, and changes 6 fights of 16,000 and no winner.
- **At level 3 the form is worth 0.13 alone and 0.02 in a party** (what-if runs without any Wild Shape: 0.54 and 0.77), with a Bite of 11
  where the cantrip deals 4.5. Alone, 0.08 of it comes from not keeping its own form for slots that only heal; in 14,400 fights of a party
  that changes nothing. That a party with a druid wins 0.04 more than before is for the other half the old form's going:
  the party did better with no Wild Shape at all than with that one. Most is gained in the hard swarm, 0.37 to 0.61 for a party of
  four and 0.36 to 0.48 for one of three.
- **It clears fewer days:** 3 of 400 at level 3, where it cleared 16, none of 400 at level 5, where it cleared 13, and 0.13 at level 11 in
  place of 0.45.

### What the day changed

Rules version 11 changes no fight: every event of 16 runs of every library scenario, 22,272 fights, is the same as before but for the
new field `taken`. It changes what a [short rest](#the-adventuring-day) gives back, and what the evaluators count.

**The day.** Days won and fights cleared of the twelve builds, 400 days each:

| Level | Before | With Hit Dice in place of half the maximum | And the recoveries |
|---|---|---|---|
| 3 | 0.12 / 2.20 | 0.09 / 2.13 | 0.09 / 2.14 |
| 5 | 0.21 / 2.58 | 0.20 / 2.54 | 0.20 / 2.58 |
| 11 | 0.62 / 3.25 | 0.57 / 3.21 | 0.59 / 3.23 |
| 17 | 0.30 / 2.59 | 0.20 / 2.50 | 0.20 / 2.51 |

- **Whoever won days wins fewer,** most of all at level 17: the barbarian goes from 0.74 of its days to 0.21, the fighter from 0.82 to 0.50, the
  warlock from 0.79 to 0.67, the rogue from 0.37 to 0.25, the ranger from 0.10 to 0.02 and the monk from 0.70 to 0.63. At level 11
  the ranger, the barbarian, the paladin and the rogue lose 0.06 to 0.08 and nobody else more than 0.05; at levels 3 and 5 nobody loses
  more than 0.08.
- **Who gains are the three casters with a recovery,** and little: the wizard has 0.00 before and 0.02 after at level 3, 0.01 and 0.04 at level
  5; the sorcerer 0.10 and 0.13 at level 5, 0.96 and 0.98 at 11. At level 11 the druid wins 0.17 (0.13 before; 0.10 with Hit Dice alone)
  and the wizard 0.68 (0.68; 0.59). At level 17 a recovery decides next to nothing.
- **Holding a recovery until its pick is the full amount** is worth a little to the wizard from level 11 on: used at the first rest at which
  anything was expended it won 0.64 of its days at level 11 and 0.04 at 17, in place of 0.68 and 0.05. The sorcerer wins 0.98 at level 11
  either way. The druid there wins 0.17 in place of 0.16, but clears fewer fights a day, 2.40 in place of 2.56. Levels 3 and 5 stay as
  they were.

**What counts as offense.** Damage beyond what the target had left counts no more. It was nearly half of what a paladin of level 3 was
credited with. Each build alone, 16 runs a scenario:

| Level | What was counted before, for each Hit Point taken away | Order of the builds by offense, now | Who moved |
|---|---|---|---|
| 3 | 1.11 (bard) to 1.78 (paladin) | paladin, sorcerer, barbarian, rogue, druid, wizard, warlock, cleric, ranger, monk, fighter, bard | sorcerer 5th to 2nd, wizard 9th to 6th, rogue 2nd to 4th, druid, warlock, cleric and ranger one down |
| 5 | 1.09 (bard) to 1.39 (sorcerer) | sorcerer, barbarian, paladin, warlock, wizard, ranger, monk, fighter, druid, rogue, cleric, bard | barbarian 3rd to 2nd, paladin 2nd to 3rd; druid 10th to 9th, rogue 9th to 10th |
| 11 | 1.05 (bard) to 1.22 (rogue) | sorcerer, paladin, fighter, monk, barbarian, warlock, rogue, wizard, ranger, druid, cleric, bard | rogue 5th to 7th, barbarian and warlock one up |
| 17 | 1.03 (bard) to 1.20 (rogue) | sorcerer, druid, monk, warlock, barbarian, wizard, fighter, rogue, paladin, ranger, cleric, bard | rogue 3rd to 8th, the five between them one up |

**What counts as support.** The Hit Points a hero restored, and in place of a count of the attacks its buffs touched the Hit Points of those that
would have missed without the die, and of those that Haste gave. In a party that is the paladin's Bless, and from level 11 the bard's Bless
and Haste: 6.2, 6.0, 11.7 and 6.3 Hit Points a fight for the paladin at the four levels (it touched 5.2, 5.8, 7.1 and 6.3 attacks), and 17.0 and
5.4 for the bard at levels 11 and 17 (2.4 and 0.6). So the paladin is third of the four builds with any support at level 3, where it was fourth,
and the bard second at level 11, where it was fourth.

A hero's own attack that its own buff turned into a hit counts on both axes, as offense and as support: at level 17 about half of what the
paladin's Bless was worth came from its own blows. Of two dice on one attack each is judged with the other in place, so where either alone
would have done nobody is credited. No build brings two such dice today: only Bless adds one to an attack.

### What longer effects changed

Rules version 12 gave monsters what goes on after a hit or a failed save: sleep, stone and paralysis at the second failure, charm, what a
charge adds, pushes and pulls, damage at the start of a turn, and auras ([monster-fidelity.md](monster-fidelity.md#longer-effects)). No hero
plays differently. Six monsters of the roster have some of it, the medusa, the balor, the hezrou, the triceratops, the mammoth and the fire
giant, and the libraries use the first four, at level 17 alone. **At levels 3, 5 and 11 every event of every fight is what it was.** At level 17,
the same fights on both engines, at the runs of the tables above (fights with another winner: those of the twelve builds):

| | Before | After | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.44 | 0.43 | 0.5 % |
| Party, mean of the thirteen heroes | 0.50 | 0.46 | 4.9 % |
| `party-l17-swarm-moderate`: 18, 12 and 9 medusas | 0.46, 0.40, 0.33 | 0.05, 0.12, 0.17 | 42, 29 and 15 % |
| `party-l17-mixed-high`, party of four: a balor and four stone golems | 0.08 | 0.06 | 3 % |
| `solo-l17-single-low`: a hezrou | 0.56 | 0.53 | 4 % |
| `solo-l17-pack-moderate`: three medusas | 0.03 | 0.02 | 1.5 % |
| `solo-l17-single-easy` and `-swarm-moderate`: one and four triceratops | 0.93, 0.05 | 0.93, 0.05 | 0.2 % and none |

- **The medusas took nearly all of it.** Each has a cone of 30 feet as a Bonus Action: a hero that fails a save of DC 13 against it is Restrained,
  and of stone if it fails again at the end of its next turn. In what-if runs (32 a scenario) the three swarms together are beaten 0.37 of the time
  before, 0.37 with the gaze taken out again, 0.24 with a gaze that only restrains for a turn, and 0.09 as it is. So about half of the fall is
  the hero held and half the hero of stone, which nothing brings back in the fight: hardly any ally is dead at the end (0.99 alive), and hardly
  any is standing. Alone, the monk that beat three of them 0.18 of the time beats them 0.03.
- **It is the text, and it is harsher here than at a table,** for three reasons that have nothing to do with the gaze: an area caught the
  opponents of whoever uses it and never its own side (until rules version 21), so eighteen medusas gazed through each other at no price; nobody has
  the Greater Restoration that the seed gives against stone; and heroes neither spread out nor avert their eyes.
- **The hezrou's Stench** poisons whoever starts a turn beside it and fails a save, which is Disadvantage on its attacks: the lone rogue falls from 0.99 to
  0.79 against it and the ranger from 0.95 to 0.87; the casters do not notice.
- **The balor's whip** pulls its target 25 feet and leaves it Prone before the sword. **The triceratops** now does more and knocks down when it comes from
  20 feet away, and moves nobody's win rate by more than 0.01.
- **The day** of level 17 begins with a triceratops: 0.19 of the days won and 2.50 fights cleared (0.20 and 2.51 before), the monk 0.59 (0.63) and the fighter
  0.47 (0.50) over 400 days. The other levels' days are the same. A hero shakes off with [the rest](#the-adventuring-day) whatever the last fight left on
  it; one that turned to stone as the last enemy fell has not cleared the fight.

### What the barbarian's rest changed

Rules version 13 ends a Reckless Attack with the fight. Its price, Advantage for whoever attacks the barbarian, lasts "until the start of your
next turn"; but a barbarian that had attacked recklessly in the last round of a fight took it through the hour's rest into the next one, and
paid it there until its first turn. So it had been in every version before, and the barbarian's days in the sections above are counted that
way. No single fight changes, for a hero comes to it fresh, and no other hero's day. Days won and fights cleared, 400 days each:

| Level | Barbarian before | Barbarian after | Mean of the twelve builds before | After |
|---|---|---|---|---|
| 3 | 0.06 / 2.35 | 0.16 / 2.63 | 0.09 / 2.14 | 0.10 / 2.16 |
| 5 | 0.34 / 3.07 | 0.45 / 3.21 | 0.20 / 2.58 | 0.21 / 2.59 |
| 11 | 0.88 / 3.88 | 0.93 / 3.93 | 0.59 / 3.23 | 0.59 / 3.23 |
| 17 | 0.20 / 3.14 | 0.26 / 3.22 | 0.19 / 2.50 | 0.20 / 2.51 |

`RestedHeroTest` holds it for every hero: after a fight that is cut off and a full rest it is as one that has never fought, field by field but
for three that count for a turn, and plays the next fight event by event as that one.

### What the chance to hit and the casters' spells changed

Until rules version 14 everybody gauged everybody else by weapons alone, so that a wizard counted for its dagger, and took every attack to hit
0.6 of the time. Now what a turn of a creature is worth counts its best damage spell too, and that decides whom others attack and what
it is worth to take a turn away; an attack is weighed by its bonus and the target's Armor Class; and one that does not reach the
target goes to a neighbour ([monster-fidelity.md](monster-fidelity.md#whom-a-creature-attacks)). One rule for heroes and monsters; no weight of the policy, no
roster, map or band was changed with it. Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above; the
fights with another winner were measured with 48 runs a solo scenario and 16 a party scenario, the same fights on both engines:

| | Before | After | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.62 / 0.61 / 0.56 / 0.43 | 0.62 / 0.62 / 0.58 / 0.43 | 3 / 5 / 3 / 3 % |
| Party, mean of the thirteen heroes | 0.73 / 0.86 / 0.77 / 0.46 | 0.57 / 0.77 / 0.65 / 0.40 | 25 / 13 / 17 / 9 % |

"Before" is rules version 13, "after" and "now" are version 14. The counts and the what-if runs in the list were made while the work stood on version 10. At levels 3, 5 and 11 those are the
same fights; at level 17 they are from before [the medusas' gaze](#what-longer-effects-changed), which has since taken for itself much of what the monsters
gained there: the parties' mean fell from 0.50 to 0.42 without it and falls from 0.46 to 0.40 with it.

- **Monsters go for the casters, and parties win less at every level.** Most of the loss comes from that. The casters of a party have
  the best turns of all and few Hit Points, and they count for that until their slots are spent. Many monsters cost most, for some of them always get
  past the front line: ten wereboars against a
  party of four at level 11 (0.77 to 0.38), thirteen earth elementals against six (0.91 to 0.53), nine gnoll warriors against four at
  level 3 (0.57 to 0.20), six remorhazes against four at level 17 (0.78 to 0.48).
- **The new scale costs the heroes something by itself.** A turn denied counts for what it is expected to deal, 0.6 of what it
  counted for, so the casters hold less: at level 11 parties cast Hypnotic Pattern 266 times instead of 520 in 702 fights, and
  the monsters lose 3,995 turns instead of 5,980 (at level 17 816 casts for 1,031, and 6,863 turns for 8,642). Heroes that choose so
  win 0.02 / 0.01 / 0.03 / 0.02 less than before against monsters that choose as they did; at levels 11 and 17 all of it is this
  rule, at level 3 all of it is the true chance to hit. Against the monsters as they are now the rule costs nothing at levels 3 and 5, and
  0.015 and 0.012 at levels 11 and 17, an eighth of the whole loss. The rest of the
  party gains time by a pattern too, so it may be worth more than the turns it denies; that is not counted.
- **Who loses most in a party are, from level 11 on, those who are there to be hit.** The **paladin** falls from 0.82 to 0.52 at level 11
  and from 0.46 to 0.35 at level 17, the **barbarian** from 0.68 to 0.49 and from 0.43 to 0.33; the mean of the thirteen falls by 0.13 and
  0.06. Monsters made 73% of their attacks at the paladin of a party at level 11, and make 29% at it now (55% and 22% at level 17); at the
  barbarian it was 61% and is 43% (46% and 31%; 8 runs a scenario). They walk or shoot past it, and **nothing in the engine lets anybody stand in
  their way**: no hero shoves, grapples or keeps the caster behind itself, and a caster does not step back. The armor and the Hit Points
  of a tank are worth little where nobody attacks it.
- **Who loses least** are the barbarian and the paladin at level 3 (0.04 and 0.06), the barbarian and the bard at level 5 (0.04 each), and
  the sorcerer and the bard above it (0.05 at most; the sorcerer at level 17 nothing).
- **Level 3 loses most as a whole,** 0.16, and there the ranger and the warlock (0.21 and 0.20): a blow or two drops a caster.
- **Alone,** there is nobody else to attack, and hardly anything changes but for two casters. A turn denied was counted as if all
  its attacks hit, which overrated a control spell by two thirds; now it counts for what it is expected to deal. The warlock wins 0.76 at
  level 5 and 0.64 at level 11 (0.69 and 0.54 before) and the wizard 0.63 and 0.60 (0.61 and 0.56).
- **The lone ranger** has the choice that [version 8](#what-the-second-weapon-changed) left open. It shoots beside an enemy wherever Archery
  makes even two rolls better than the blade, and wins 0.54 / 0.66 / 0.49 / 0.42 where it was 0.54 / 0.65 / 0.48 / 0.42.
- **A druid** weighs its cantrip and the Beast by what each hits the target with. That moves little: alone it wins 0.67 / 0.44 / 0.42 / 0.38,
  where it was 0.67 / 0.43 / 0.41 / 0.40.
- **The day** gains by the same two casters and the sorcerer. Days won and fights cleared, 400
  days each, mean of the twelve builds: 0.10 / 2.16 at level 3 as before, 0.24 / 2.72 at level 5 (0.21 / 2.59), 0.61 / 3.25 at level 11 (0.59 / 3.23)
  and 0.20 / 2.54 at level 17 (0.20 / 2.51). The warlock wins 0.76 of its days at level 5 (0.54) and 0.98 at level 11 (0.92), the wizard 0.14 (0.04)
  and 0.71 (0.68), the sorcerer 0.21 (0.13) and 0.99 (0.98); the ranger of level 5 loses 0.04 and the barbarian 0.03, and nobody else more than 0.01.

### What the heroes' reactions and saves changed

Rules version 15 gives six classes what their text lets them do about a hit or a failed save: Shield (wizard and sorcerer), Uncanny Dodge (rogue), Deflect
Attacks (monk), Evasion (rogue and monk), Slippery Mind (rogue), Indomitable (fighter), Disciplined Survivor (monk), Danger Sense and Relentless Rage (barbarian)
([hero-play.md](hero-play.md#on-the-turns-of-others)). No monster, roster, map or band was changed with it. Library mean win rates at levels
3 / 5 / 11 / 17, at the runs of the tables above; the fights with another winner with 48 runs a solo scenario and 16 a party scenario, the
same fights on both engines:

| | Before (version 14) | After (version 15) | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.62 / 0.62 / 0.58 / 0.43 | 0.67 / 0.68 / 0.64 / 0.49 | 6 / 6 / 6 / 6 % |
| Party, mean of the thirteen heroes | 0.57 / 0.77 / 0.65 / 0.40 | 0.67 / 0.84 / 0.75 / 0.43 | 14 / 8 / 11 / 5 % |

All but one of the 1,508 lone fights that turned went to the hero, and 1,168 of the 1,293 party fights to the party.

**Alone,** the six classes gain and the other six play the fights they played:

| Alone | Level 3 | Level 5 | Level 11 | Level 17 | By |
|---|---|---|---|---|---|
| monk | 0.57 to 0.93 | 0.63 to 0.89 | 0.73 to 0.92 | 0.60 to 0.81 | Deflect Attacks (below) |
| sorcerer | 0.70 to 0.83 | 0.83 to 0.93 | 0.83 to 0.90 | 0.57 to 0.73 | Shield |
| wizard | 0.60 to 0.74 | 0.63 to 0.79 | 0.60 to 0.74 | 0.42 to 0.54 | Shield |
| rogue | 0.69 | 0.51 to 0.70 | 0.56 to 0.76 | 0.42 to 0.50 | Uncanny Dodge from level 5; Evasion 0.03 at level 11 |
| barbarian | 0.72 | 0.77 | 0.61 to 0.76 | 0.52 to 0.67 | Relentless Rage from level 11; Danger Sense next to nothing |
| fighter | 0.54 | 0.57 | 0.72 to 0.73 | 0.50 to 0.51 | Indomitable from level 9 |

- **What the monk's jump is made of: Deflect Attacks, at every level.** Without that one feature the monk of today wins 0.57 / 0.63 / 0.75 / 0.62 alone; without
  Evasion it loses 0.01 at levels 11 and 17, and without Disciplined Survivor 0.02 at level 17 (400 runs a scenario, the same fights). Deflect Attacks takes 1d10 +
  Dexterity + level off one hit a round for nothing but the Reaction: about 11 at level 3 and 27 at level 17. A hero alone is hit about once a round, so it
  meets three quarters of these hits at level 3, where most are for 5 to 9 and vanish whole, and half of them at level 17. What two gnoll warriors take
  from the monk falls from 20.5 to 4.7 a fight. It gains most in the middle of the library, against two to five creatures with a blow or two each:

  | Level | Scenario | With | Without |
  |---|---|---|---|
  | 3 | two gnoll warriors; a gnoll warrior and two skeletons; four grimlocks | 0.97; 0.89; 0.62 | 0.31; 0.24; 0.10 |
  | 5 | three bugbear warriors; a bugbear and three hobgoblins; five black bears | 0.89; 0.65; 0.57 | 0.22; 0.21; 0.17 |
  | 11 | a wyrmling and two manticores; four berserkers; a shield guardian | 0.91; 1.00; 0.97 | 0.51; 0.68; 0.68 |
  | 17 | a giant ape and two werebears; three medusas; a hill giant and two guard captains | 0.83; 0.61; 0.95 | 0.22; 0.16; 0.54 |

  It is the seed's number, and the one choice in it is that the monk takes the first hit it can and does not wait for a harder one. In a party
  the monk wins 0.63 / 0.85 / 0.73 / 0.48 with it and 0.53 / 0.77 / 0.68 / 0.45 without; the rest of its gain there is the wizard's Shield.
- **What the parties gain is mostly the wizard's Shield.** Every party but some of three has a wizard or a sorcerer in it, and since version 14 the monsters go for
  the casters. The mean of the thirteen heroes when nobody in the party has a feature (16 runs a scenario, the same fights):

  | Level | With everything | Without Shield | Without Relentless Rage | Without Indomitable | Without Deflect Attacks | Without Uncanny Dodge | Without any |
  |---|---|---|---|---|---|---|---|
  | 3 | 0.678 | 0.585 | | | 0.670 | | 0.579 |
  | 5 | 0.833 | 0.780 | | | 0.826 | 0.832 | 0.770 |
  | 11 | 0.751 | 0.675 | 0.742 | 0.745 | 0.749 | 0.749 | 0.656 |
  | 17 | 0.429 | 0.403 | 0.424 | 0.422 | 0.426 | 0.426 | 0.387 |

  On top of version 12, when monsters still went for the front line, the same features gave the parties 0.02 / 0.02 / 0.05 / 0.02. In a party of three the ranger,
  the bard and the warlock stand in the wizard's place, nobody there has a Shield, and they gain 0.01 at most. The wizard of a party casts Shield about once a
  fight, and that costs it hardly another spell: 0.92 of level 1 a fight at level 3 where it casts 0.99 without it.
- **In a party the barbarian of level 11 gains most,** 0.49 to 0.73, 0.10 of it by its own Relentless Rage: it has gone from the
  bottom of that library to its middle. The weakest hero of a party at levels 11 and 17 is the ranger now (0.59 and 0.39), which has nothing of its own to
  put against a blow.
- **Where many attackers come, a party gains most:** ten wereboars against four at level 11 (0.38 to 0.76), nine and fourteen ogres at level 5 (0.13 to
  0.41 and 0.45 to 0.73), the gnolls and the bugbears of level 3. Against the frost giants of level 17 it helps nothing, and against the medusas little (0.03 to 0.06 more).
- **Being knocked Prone is not worth a use of Indomitable or Disciplined Survivor** ([the rule](hero-play.md#saves)). With this rule a lone fighter of level 17
  uses Indomitable 0.10 times a fight in place of 0.16, for it no longer spends it on the giant ape's boulder, and wins as often. No other fight of the
  libraries depends on it, but for a few of the lone monk at level 17.
- **The day** gains wherever a class of these plays it. Days won and fights cleared of four, 400 days each, mean of the twelve builds: 0.10 / 2.16 to 0.16 / 2.29 at level
  3, 0.24 / 2.72 to 0.34 / 2.93 at level 5, 0.61 / 3.25 to 0.67 / 3.35 at level 11 and 0.20 / 2.54 to 0.33 / 2.73 at level 17. The monk wins 0.76 / 0.90 / 1.00 / 0.95 of
  its days (0.08 / 0.36 / 0.80 / 0.59), so from level 11 on the day tells little of it; the rogue 0.49 / 0.91 / 0.71 from level 5 on (0.14 / 0.58 / 0.25); the
  barbarian 1.00 and 0.87 at levels 11 and 17 (0.93 and 0.26); the wizard 0.35 and 0.89 at levels 5 and 11 (0.14 and 0.71) and the sorcerer 0.39 at level 5 (0.21). At level 3 a
  caster's day gains nothing (wizard and sorcerer 0.01, where they had 0.02): the slots of level 1 are few there, and a Shield takes one.
- **A turn that is lost is a turn as well:** what lasts "until the start of your next turn" now ends with one that a creature spends on the floor or Stunned, and so does what a
  Reckless Attack costs a barbarian. That moves the barbarian's party by 0.01 at levels 3 and 11, and nobody else.

### What the tanks' damage changed

Rules version 16 plays two features that were in the seed and not in the simulator, the barbarian's Frenzy and the paladin's Radiant Strikes from level 11, and counts what a
hit adds in [what a turn is worth](monster-fidelity.md#what-a-turn-is-worth), for whoever asks: these two, a Rage, a Divine Smite, a Sneak Attack, Colossus Slayer, a mark, and
what a monster deals to somebody Bloodied or Grappled ([hero-play.md](hero-play.md#what-a-hit-adds)). So monsters see what a tank deals and stay with it. No
monster, roster, map or band was changed with it. Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above; the fights with another winner with 48
runs a solo scenario and 16 a party scenario, the same fights on both engines:

| | Before (version 15) | After (version 16) | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.67 / 0.68 / 0.64 / 0.49 | 0.68 / 0.68 / 0.66 / 0.51 | 1 / 1 / 2 / 2 % |
| the barbarian alone | 0.72 / 0.77 / 0.76 / 0.67 | 0.85 / 0.86 / 0.90 / 0.80 | |
| the paladin alone | 0.87 / 0.86 / 0.75 / 0.48 | 0.87 / 0.86 / 0.85 / 0.55 | |
| Party, mean of the thirteen heroes | 0.67 / 0.84 / 0.75 / 0.43 | 0.65 / 0.84 / 0.77 / 0.45 | 7 / 3 / 5 / 3 % |
| the barbarian's parties | 0.71 / 0.89 / 0.73 / 0.41 | 0.76 / 0.88 / 0.82 / 0.51 | |
| the paladin's parties | 0.81 / 0.89 / 0.69 / 0.40 | 0.83 / 0.92 / 0.83 / 0.47 | |

- **Alone** it is what they deal; nobody has a choice whom to attack. A fighter, a monk and the casters but the warlock, which curses, fight to the last event as before.
- **In a party** monsters stay with the tank. At level 11 casters are the target of 0.22 of the monsters' attacks where a barbarian stands in front (0.43
  before), of 0.25 where a paladin does (0.63) and of 0.23 with the fighter of the reference party (0.27).
- **Where it helps most** few strong monsters meet a tank that holds them: hydras at level 11 (six, four and three of them, 0.90 to 0.97, 0.87 to 0.92 and 0.68 to
  0.76), remorhazes at level 17 (0.88 to 0.91, 0.62 to 0.68 and 0.69 to 0.75) and the earth elementals of level 11 (0.65 to 0.70 and 0.25 to 0.32).
- **At level 3 the parties with a rogue lose,** all of six and of four: 0.76 to 0.72 and 0.65 to 0.63, most of it against the twelve bugbears and the thirteen gnolls (0.47 to 0.40 and
  0.81 to 0.75). With its Sneak Attack the rogue is worth nearly twice the fighter's turn, with a quarter fewer Hit Points and an
  Armor Class 4 lower: of the attacks on the reference party of four it draws 0.19 where it drew 0.08, and it is the fighter and the wizard who are spared. Were the Sneak Attack
  not counted, the mean at level 3 would be 0.69 in place of 0.67 (16 runs); at level 11 it would be 0.76 in place of 0.77, for there it is as well that monsters go for the rogue and not for the wizard.
  A party of three has a rogue only when the hero is one, and wins 0.60 where it won 0.59.
- **Level 5 parties have no room left.** What they gain is little, 0.003 of the mean, but it stands at 0.844 of 0.85 now, with 6 dead cells of 6; [the bands](#the-bands) has more.
- **At level 17 the heroes are farther apart,** 0.115 where it was 0.101: the barbarian has gone from the last places to the first (0.41 to 0.51), and the ranger is last as before (0.39).
- **The day** is the barbarian's and the paladin's gain. Days won, 400 each: the barbarian 0.16 to 0.30 at level 3, 0.42 to 0.63 at level 5 and 0.87 to 1.00 at level 17 (1.00 before and after at level 11);
  the paladin 0.71 to 0.96 at level 11 and 0.04 to 0.53 at level 17. The mean of the twelve builds goes from 0.16 / 0.34 / 0.67 / 0.33 to 0.17 / 0.36 / 0.70 / 0.38. From level 11 on
  the day tells little of a barbarian, as of a monk.
- **"Either an action or a Bonus Action, not both"** now holds for a smite too, which is cast on a hit before the action counts as spent, and for the attack of a Haste after a
  Bonus Action. Only the breath of a copper dragon and the cloud of a dretch lay that on anybody, and neither is in the libraries.

### What going for the wizard changed

Rules version 17 lets danger count up to 50 a turn where it ended at 30 ([whom a creature attacks](monster-fidelity.md#whom-a-creature-attacks)), so that monsters tell a wizard from
a cleric. It also gives every hero the Speed of its class on top of the 30 ft that all of them had, lets a rogue, a monk and some monsters Dash for a Bonus Action, lets a monster walk on to whom it fights
hand to hand after it has breathed or thrown its web, and counts a monk's strikes in what its turn is worth. No
monster, roster, map or band was changed with it. Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above; the fights with another winner with 48
runs a solo scenario and 16 a party scenario, the same fights on both engines:

| | Before (version 16) | After (version 17) | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.68 / 0.68 / 0.66 / 0.51 | 0.68 / 0.68 / 0.66 / 0.51 | 0 / 0 / 1 / 2 % |
| Party, mean of the thirteen heroes | 0.65 / 0.84 / 0.77 / 0.45 | 0.65 / 0.84 / 0.67 / 0.39 | 3 / 3 / 18 / 10 % |
| the reference party | 0.62 / 0.83 / 0.80 / 0.45 | 0.62 / 0.82 / 0.65 / 0.36 | |
| the barbarian's parties | 0.76 / 0.88 / 0.82 / 0.51 | 0.76 / 0.87 / 0.80 / 0.51 | |
| the monk's parties | 0.63 / 0.85 / 0.73 / 0.48 | 0.64 / 0.77 / 0.60 / 0.48 | |

- **Parties lose 0.10 of their fights at level 11 and 0.06 at level 17, because monsters go for the wizard.** In the reference party's fights at level 11 it draws 32% of the monsters'
  attacks where it drew 14%, and the tank 43% where it drew 61%. With danger ending at 30 and all else of this version in place, level 11 has 0.75 and level 17 0.46 (48
  runs). At levels 3 and 5 nobody deals enough for the difference.
- **Nobody answers it yet.** A caster stays beside whoever has come to it and casts there ([hero-play.md](hero-play.md)); no healer or tank stands in the way of whom it would guard.
- **It is the fights with several strong monsters that turn.** At level 11 the hydras (six, four and three of them, 0.97 to 0.75, 0.92 to 0.73 and 0.76 to 0.51), the
  dragons and the remorhaz with their ettins (0.98 to 0.83, 0.89 to 0.57 and 0.83 to 0.66) and the red dragon with its trolls (0.68 to 0.46); at level 17 the
  remorhazes (nine, six and four, 0.91 to 0.76, 0.68 to 0.40 and 0.75 to 0.52) and the tyrannosaurs (0.92 to 0.80 and 0.95 to 0.80). Fights that were lost stay lost. One turns the other way: the white dragon with four
  shield guardians, 0.39 to 0.54.
- **A party behind a barbarian hardly notices** (0.80 at level 11, 0.51 at level 17), one behind a paladin little (0.83 to 0.79 and 0.47 to 0.45): at level 11 they deal 44 and
  41 a turn to the wizard's 49 and stand nearer, and draw 64% and 57% of the attacks. A fighter deals 29 at both levels and holds fewer than before.
- **A monk's parties win less at level 5,** 0.85 to 0.77, and in a party of three 0.70 to 0.56. Nearly all of it is its Speed: at 30 ft they would win 0.84 (60 runs). It is
  beside the enemy sooner, when none has fallen yet: in the first two rounds the monsters make 12 attacks a fight and not 10, seven in ten of them at the monk. At level 17 its
  Speed makes no difference, and alone a monk wins as much as before or more.
- **Alone** next to nothing changes. The monk clears more days (0.94 of them at level 3 where it was 0.88, all at levels 5 and 17 where it was 0.94), and at level 3 three of the four monks of the
  optimizer's input clear one, where two did.
- **The heroes of level 17 are farther apart,** 0.22 where it was 0.11: the barbarian (0.51) and the monk (0.48) stay and the ranger (0.39 to 0.29), the warlock and the druid fall.

### What the dragons' spells changed

Since rules version 18 monsters cast the spells of their stat blocks ([Spells](monster-fidelity.md#spells)): fourteen of them, among them all that an adult or
an ancient dragon has for a fight. The dragons also play what takes something off rolls and off the Armor Class, the gold ones send a hero away, a boss weighs
its legendary options by what they are worth at that moment, and whoever takes a turn away reckons with the breath that a monster has ready. No monster, roster,
map or band was changed with it.

**The libraries hardly move,** for the one dragon on the roster that casts is the white one, adult and ancient, and it stands in three party scenarios. Library
mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above; the fights with another winner with 48 runs a solo scenario and 16 a party scenario,
the same fights on both engines:

| | Before (version 17) | After (version 18) | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.68 / 0.68 / 0.66 / 0.51 | 0.68 / 0.68 / 0.66 / 0.51 | 0 / 0 / 0 / 0 % |
| Party, mean of the thirteen heroes | 0.65 / 0.84 / 0.67 / 0.39 | 0.65 / 0.84 / 0.67 / 0.39 | 0 / 0.1 / 0.3 / 0.6 % |
| the reference party | 0.62 / 0.82 / 0.65 / 0.36 | 0.62 / 0.82 / 0.65 / 0.36 | |

- **One hero loses a fight by it, the barbarian.** Its party of three beat the adult white dragon with four shield guardians 0.98 of the time and does so 0.86
  of the time now: the dragon casts Fear with a legendary action, and the barbarian, whom its Rage should keep from being Frightened, runs away. Its Rage
  does since rules version 19 ([hero-play.md](hero-play.md#against-fear-charm-and-poison)). The mean of that fight stays at 0.54, for other parties win it more often. With eight trolls (level
  11) the white dragon is beaten 0.15 of the time, for 0.14 before, and with nine bone devils (level 17) never.
- **Nine more scenarios have a few fights that go otherwise,** most of them with a young dragon, a wyrmling or a winter wolf: whoever takes a turn away counts
  the breath that such a monster has ready. The most is 37 of 208, of a red dragon wyrmling with three owlbears against a party of three; two swarms of medusas
  have one each. No mean moves by more than 0.01.
- **The dragons themselves are harder.** One monster against four heroes, the twelve builds each in the slot of its role, on the party field, 1,200 fights a
  cell (at a half known to about 0.015); the share of fights that the heroes win, and in brackets the share of the heroes who are down at the end:

  | Against four heroes | Level 11, before | Level 11, after | Level 17, before | Level 17, after | What it casts and does most, beside its breath |
  |---|---|---|---|---|---|
  | adult red dragon | 0.22 (0.85) | **0.00** (1.00) | 0.99 (0.06) | **0.95** (0.13) | Command, Scorching Ray; Fireball once |
  | adult gold dragon | 0.14 (0.91) | 0.08 (0.95) | 0.98 (0.12) | **0.93** (0.18) | Banish, Guiding Bolt; Flame Strike once |
  | adult silver dragon | 0.43 (0.68) | **0.22** (0.84) | 0.99 (0.04) | 0.97 (0.07) | Hold Monster, Ice Storm |
  | adult blue dragon | 0.96 (0.18) | **0.82** (0.32) | 1.00 | 1.00 | Invisibility, Shatter |
  | adult black dragon | 0.99 (0.13) | **0.84** (0.27) | 1.00 | 1.00 | Fear, Acid Arrow; Vitriolic Sphere once |
  | adult green dragon | 0.77 (0.39) | **0.63** (0.53) | 1.00 | 1.00 | Mind Spike, Noxious Miasma |
  | adult white dragon | 0.93 (0.18) | 0.87 (0.22) | 1.00 | 1.00 | Fear |
  | adult copper dragon | 0.96 (0.18) | 0.90 (0.28) | 1.00 | 1.00 | Mind Spike, Giggling Magic |
  | adult brass dragon | 0.61 (0.52) | 0.61 (0.54) | 1.00 | 1.00 | Scorching Ray |
  | adult bronze dragon | 0.82 (0.35) | 0.83 (0.32) | 1.00 | 1.00 | Guiding Bolt, seldom |
  | lich | 0.09 (0.94) | 0.02 (0.99) | 0.98 (0.12) | **0.90** (0.19) | Fear, Fireball |
  | mummy lord | 0.95 (0.13) | **0.80** (0.28) | 1.00 | 1.00 | Command |

  The mage, the guardian naga and the vampire cast as well, and four heroes of level 11 beat each of them every time, as before.
- **The ancient dragons against six heroes of level 17,** measured the same way: red 0.08 to 0.01, gold 0.08 to 0.03, silver 0.10 to 0.06, green 0.29 to 0.21,
  blue 0.93 to 0.83, brass 0.60 to 0.56, white 0.92 to 0.90, black 1.00 to 0.99 and copper 1.00 as before. **The bronze one alone gets easier,** 0.47 to 0.57:
  it pounces where it took one in eight of its Thunderclaps (8.9 a fight for 10.1), for an option counts now with the chance of its save and with no more than
  its victims have left, where each creature caught counted with the full damage. The reason is that it
  knew how likely each attack was to hit, but took every save to fail half of the time, so it thought less of its Thunderclap than that is worth. Since version 22 it knows
  the chance of a save too, takes the Thunderclap more often, and six heroes win 0.21 ([below](#what-the-true-chance-of-a-save-changed)).
- **The day** is the same to the digit.
- **Nobody shakes an ally out of a Hypnotic Pattern,** as before. It is built and taken out again ([why](monster-fidelity.md#what-is-left)).

### What meets fear, charm and poison changed

Since rules version 19 heroes use what their classes have against these three conditions ([Against fear, charm and poison](hero-play.md#against-fear-charm-and-poison)), and the monsters know
it. No monster, roster, map or band was changed with it.

**The libraries hardly move,** for the only Fear in them is that of the white dragons, in three party scenarios. In two more a monk rids itself of a poison and a druid is never
poisoned: an iron golem with four bone devils at level 17, and a remorhaz with four wyverns at level 11. Beside the dragons' fights only the monk's with the bone devils have another winner now and
then, 10 of 2,000; the wyverns' have none. Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above;
the fights with another winner with 48 runs a solo scenario and 16 a party scenario, the same fights on both engines:

| | Before (version 18) | After (version 19) | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.68 / 0.68 / 0.66 / 0.51 | 0.68 / 0.68 / 0.66 / 0.51 | none |
| Party, mean of the thirteen heroes | 0.65 / 0.84 / 0.67 / 0.39 | 0.65 / 0.84 / 0.67 / 0.39 | 0 / 0 / 0.1 / 0.1 % |
| the reference party | 0.62 / 0.82 / 0.65 / 0.36 | 0.62 / 0.82 / 0.65 / 0.36 | |

- **The barbarian has its fight back:** its party of three beats the adult white dragon with four shield guardians 0.95 of the time, for 0.87 before (1,600 fights; the tables of versions 19 and 18 had 0.96 and 0.86 at 200). A
  paladin's party wins 0.61 of them, for 0.63, and a monk's 0.42 as before.
- **Alone** a druid of level 17 is not poisoned by a hezrou any more, and a monk rids itself of that. Neither wins or loses a fight by it.
- **What casts Fear gets easier.** One monster against four heroes, the twelve builds each in the slot of its role, on the party field, 1,200 fights a cell, of which 100 for each build (so that only the
  large steps of a single build mean something):

  | Against four heroes | Before | After | Whose party gains or loses the most |
  |---|---|---|---|
  | adult black dragon, level 11 | 0.84 | 0.86 | bard 0.48 to 0.59, monk 0.84 to 0.92 |
  | adult white dragon, level 11 | 0.87 | 0.89 | bard 0.76 to 0.89, paladin 0.78 to 0.87, barbarian 0.91 to 0.99 |
  | two adult white dragons, level 17 | 0.78 | 0.81 | barbarian 0.57 to 0.95 |
  | two adult black dragons, level 17 | 0.50 | 0.52 | barbarian 0.60 to 0.90, paladin 0.55 to 0.47 |
  | ancient black dragon, level 17 | 0.34 | 0.37 | barbarian 0.67 to 0.90, paladin 0.26 to 0.37 |
  | ancient white dragon, level 17 | 0.54 | 0.56 | barbarian 0.54 to 0.94 |
  | lich, level 17 | 0.90 | 0.91 | |

- **A paladin's party does worse against the two adult white dragons,** 0.66 for 0.71 (2,400 fights), though the aura works: 0.73 against dragons that know nothing of it, and 0.57 against dragons without
  Fear. [The reason](hero-play.md#what-changed-in-the-numbers) is what the dragons take Fear for.
- **The day** is the same to the digit.

### What the small class rules changed

Since rules version 20 ([hero-play.md](hero-play.md)) a failed death save can be rolled again and what counts on every save counts on it, a
champion fighter from level 3 and a barbarian from level 7 roll Initiative with Advantage, a fighter learns from a miss at level 13
(Studied Attacks), a saved Stunning Strike still slows its target and gives Advantage on the next attack roll against it, and a monk of
level 6 deals Force damage with its strikes. No monster, roster, map or band was changed with it.

**The means move by about a point at most.** Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above; the fights
with another winner with 48 runs a solo scenario and 16 a party scenario, the same fights on both engines:

| | Before (version 19) | After (version 20) | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.68 / 0.68 / 0.66 / 0.51 | 0.68 / 0.69 / 0.66 / 0.51 | 0.1 / 0.5 / 0.2 / 0.5 % |
| Party, mean of the thirteen heroes | 0.65 / 0.84 / 0.67 / 0.39 | 0.66 / 0.84 / 0.68 / 0.40 | 5.0 / 2.2 / 4.1 / 3.2 % |
| the reference party | 0.62 / 0.82 / 0.65 / 0.36 | 0.63 / 0.83 / 0.67 / 0.37 | 8.0 / 3.5 / 5.2 / 5.2 % |

- **The parties gain a little.** At the 200 runs of the tables, the same fights on both engines, their means go from 0.653, 0.836, 0.672 and
  0.389 to 0.658, 0.840, 0.681 and 0.401. That is small, but more than chance gives: at each level the fights won instead of lost outnumber
  the others by more than four times the spread of such a difference. One party does not gain: the barbarian's at level 11 goes from 0.799 to 0.792. Which of the rules brings
  how much was not measured.
- **Many more fights change winner than the means show,** and in both directions. Whoever rolls Initiative with Advantage often acts
  earlier, and from there the fight runs differently: without that rule 0, 0.03, 0.11 and 1.26 % of the parties' fights would have another winner.
- **Two parties do without the fighter,** for a paladin or a barbarian takes its place. At levels 3 and 5 none of their fights has another winner. From level 11 on
  the barbarian's do, which has its Initiative by then. In the paladin's party a Bless and the paladin's aura count on the death saves: at level 17 a third of its fights
  go differently from there on, and 1 of 3,600 has another winner.
- **Alone** only the fighter, the monk and the barbarian change; the other nine builds win the same fights. The largest step of a mean is the
  fighter's at level 17, by 0.016 (48 runs a scenario).
- **One scenario moves by more than 0.05** in the mean of the heroes: the adult white dragon with four shield guardians against a party of
  three, 0.54 to 0.61.
- **The day** differs in one figure: the fighter of level 17 clears 0.63 of its 16 days, for 0.75. That is two days, which chance can give.

### What the library's third version changed

Since library version 3 [the difficulties go by the level](#which-difficulties-make-a-library): the party libraries of level 5
have High alone and those of level 17 Moderate alone, and the solo libraries of levels 3 and 5 have High as well. No rule of
a fight, no monster, roster, map, budget or band was changed with it, and the rules version is 20 as before.

Library mean win rates and dead cells at the runs of the tables above, on the same engine:

| Library | Level | Version 2 | Version 3 |
|---|---|---|---|
| Solo | 3 | 0.68, 0 dead of 10, span 0.66 | 0.54, 0 of 13, span 0.55 |
| Solo | 5 | 0.69, 1 of 10, span 0.62 | 0.56, 1 of 14, span 0.62 |
| Party | 5 | 0.84, 6 of 18, span 0.16 | 0.71, 0 of 9, span 0.25 |
| Party | 17 | 0.40, 4 of 18, span 0.21 | 0.60, 1 of 9, span 0.21 |

- **A scenario that stayed is the same fight,** and its row in the tables is the same to the digit.
- **Six party ids are [retired](#the-retired-scenarios-for-a-client-that-wants-one-back),** and seven solo scenarios are new:
  `solo-l3-pack-high`, `solo-l3-swarm-high`, `solo-l3-mixed-high`
  and the four `high` scenarios of level 5.
- **A default party evaluation plays each scenario of levels 5 and 17 twice as often,** 24 runs for 12, so it plays the 216
  fights of before. A request that names `runs` gets those.
- **The day is the same four fights at every level.**
- **A party of four at level 5 and a party of two at level 17 meet no monster that attacks an area any more**
  ([What stays weak](#what-stays-weak)).
- **Results of version 2 are not comparable,** at any level: `libraryVersion` is one number for everything, so the day cannot be
  added to a report of version 2 (`409 report-outdated`).

### What friends in areas changed

Since rules version 21 an area catches whoever stands in it, of either side, for heroes and monsters alike
([monster-fidelity.md](monster-fidelity.md#whom-an-area-catches), [hero-play.md](hero-play.md#friends-in-an-area)). Burning Hands
is the cone of its text, where it took every enemy within 15 feet of its caster, and everybody in a hero's area saves before
anybody is hurt. No monster, roster, map, budget or band was changed with it.

Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above, and the fights with another winner with 48 runs
a solo scenario and 16 a party scenario, the same fights on both engines. The column in the middle is version 21 with Burning Hands
as it was before, catching no friend: a build made for this measurement only.

| | Before (version 20) | Burning Hands as it was | After (version 21) | Fights with another winner |
|---|---|---|---|---|
| Solo, mean of the twelve builds | 0.54 / 0.56 / 0.66 / 0.51 | 0.54 / 0.57 / 0.66 / 0.51 | 0.50 / 0.56 / 0.66 / 0.51 | 5.2 / 2.1 / 1.4 / 1.4 % |
| Party, mean of the thirteen heroes | 0.66 / 0.71 / 0.68 / 0.60 | 0.66 / 0.72 / 0.68 / 0.59 | 0.60 / 0.70 / 0.68 / 0.59 | 8.4 / 10.9 / 6.1 / 6.5 % |
| the reference party | 0.63 / 0.68 / 0.67 / 0.57 | 0.63 / 0.69 / 0.66 / 0.56 | 0.55 / 0.67 / 0.66 / 0.56 | 7.3 / 17.4 / 5.9 / 8.3 % |

- **Level 3 is harder, for whoever has Burning Hands and for every party.** Alone, the wizard goes from 0.59 to 0.38, the sorcerer
  from 0.67 to 0.49 and the warlock from 0.54 to 0.38; the other nine builds keep their means (the druid's fights differ, whose
  Moonbeam now catches a druid that stands in it). In a party every hero's mean falls, by 0.03 to 0.09. With Burning Hands as it
  was, none of this happens: the three casters keep their means and no hero's mean in a party moves by more than 0.01. A lone hero
  has no friend to burn, so what costs the three casters is the shape: a cone reaches fewer of those who stand around its caster
  than everybody within 15 feet.
- **Lone casters clear fewer days.** 4 and 6 of the 12 builds clear a day at levels 3 and 5, for 7 and 8: the wizard and the
  sorcerer none of theirs at either level (0.06 and 0.06 of them at level 3 before, 0.44 and 0.31 at level 5) and the warlock none
  at level 3 (0.75). With Burning Hands as it was, 7 and 8 builds clear a day as before. Of the other days the largest moves are
  the wizard's at level 11, from 0.81 to 1.00, and the warlock's at level 17, from 0.75 to 0.44.
- **A party of six meets a harder dragon and a harder golem.** Against the adult white dragon with eight trolls
  (`party-l11-mixed-high`) the mean of the heroes falls from 0.20 to 0.07, and against the iron golem with seven tyrannosaurs
  (`party-l17-mixed-moderate`) from 0.80 to 0.66. It was not the heroes' own spells: both figures were the same when no spell
  caught a friend. It was the monsters' breaths. Over 416 fights of each, 32 a hero, the dragon's Cold Breath caught 3.7 heroes a
  use where it had caught 2.5 and took 171 Hit Points from them where it had taken 101, and the golem's Poison Breath 3.6 for 2.8
  and 139 for 97. What they took from their own side was little beside that (12 and 9 Hit Points a use). The two had different
  causes, found by switching parts of the rule off:
  - **The golem stepped aside.** Under that version a monster with its own side in the way looked further for its aim and walked
    to a better place, which a monster with nobody in the way did not; since [version 23](#what-aiming-every-area-at-its-best-changed)
    every monster does ([how](monster-fidelity.md#how-a-monster-chooses)). Without the search the heroes won 0.81, as before.
  - **The dragon waited for a better moment.** With version 21 the harm to its trolls came to count in what a breath is worth to
    it. In version 20 it breathed in the first round, on 1.9 heroes. With the trolls counted but without the search it mostly
    waited for the second round, caught 4.1 and the heroes won 0.10; with the search it found 4.0 in the first round.
- **Elsewhere little moves in the means.** Outside level 3 and those two fights, two rows of the tables move by 0.05 or more: a
  lone hero's fight with a bugbear warrior and three hobgoblin warriors rises from 0.36 to 0.42 (with the heroes' spells: it stays
  0.36 when no spell catches a friend), and a party of four falls from 0.86 to 0.80 against an earth elemental and five berserkers
  (0.84 when no spell catches a friend). Single fights change winner far more often than the means show, in both directions.
- **The bands** hold at every level ([The bands](#the-bands)).

### What the true chance of a save changed

Since rules version 22 the policy weighs a save at the chance that whoever would have to make it fails it, where it took a half
for every save ([monster-fidelity.md](monster-fidelity.md#the-chance-that-a-save-fails), [hero-play.md](hero-play.md)). A hold
goes at whom it is worth the most, turn times chance. Two smaller weights went with it: an action that only knocks a victim Prone
hinders none of its attacks, and Vicious Mockery takes from a blow what is expected of it, not the whole hit. No monster, roster,
map, budget or band was changed with it.

Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above, and the fights with another winner with 48 runs
a solo scenario and 16 a party scenario, the same fights on both engines.

| | Before (version 21) | After (version 22) | Fights with another winner |
|---|---|---|---|
| Solo, mean of the twelve builds | 0.50 / 0.56 / 0.66 / 0.51 | 0.50 / 0.56 / 0.66 / 0.51 | 0.6 / 1.7 / 2.2 / 2.4 % |
| Party, mean of the thirteen heroes | 0.60 / 0.70 / 0.68 / 0.59 | 0.60 / 0.70 / 0.68 / 0.58 | 2.1 / 3.6 / 4.9 / 4.5 % |
| the reference party | 0.55 / 0.67 / 0.66 / 0.56 | 0.55 / 0.67 / 0.66 / 0.55 | 1.4 / 6.2 / 4.9 / 4.2 % |

- **The libraries hardly move.** No hero's library mean moves by 0.03, and no solo fight's mean by 0.05. Of the party fights the mean of
  the heroes moves most against the twelve bugbear warriors (from 0.30 to 0.36) and, for a party of six and one of four at level 17,
  against the fights of `party-l17-mixed-moderate` (from 0.66 to 0.62 and from 0.82 to 0.78).
- **A dragon's Legendary Resistance is no longer spent on whatever comes first.** A hero counts nothing for what a failed save
  would do beyond damage while the boss has a use left. Two adult white dragons at level 17 use it 1.2 times a fight against a
  paladin's party, down from 3.6, and the party wins 0.86 of those fights, with Fear or without it (0.72 and 0.64 before). A single
  adult black dragon at level 11 does the reverse: the party wins 0.81 of them, and 0.89 against it without Fear (0.90 and 0.94
  before). Both are 6,000 fights a figure.
- **The legendary creatures alone move in both directions.** Over all 32, at 720 fights each, the mean of the heroes' wins goes from
  0.40 to 0.39 for four heroes at level 11, from 0.66 to 0.65 for four at level 17 and stays 0.80 for six. Single creatures move
  further, at 5,760 fights each:

  | Creature, heroes | Heroes' wins before | After |
  |---|---|---|
  | adult black dragon, four at level 11 | 0.72 | 0.66 |
  | adult bronze dragon, four at level 11 | 0.57 | 0.47 |
  | ancient black dragon, four at level 17 | 0.25 | 0.17 |
  | ancient brass dragon, four at level 17 | 0.10 | 0.14 |
  | ancient copper dragon, four at level 17 | 0.39 | 0.32 |
  | ancient brass dragon, six at level 17 | 0.63 | 0.79 |
  | ancient bronze dragon, six at level 17 | 0.32 | 0.21 |
  | kraken, four at level 17 | 0.18 | 0.03 |

  The ancient brass dragon is the one that got much weaker: its legendary attacks and spells do not share a target, which the
  policy now pays for ([what is not played](monster-fidelity.md#how-a-monster-chooses)).
- **The lone warlock of level 17 loses by it,** through an old fault that this version brings out. Before it casts Hex it compares what
  Hex would *add* to its Eldritch Blast with the *whole* worth of its best other spell. At the true chances that spell comes out ahead
  more often, so the warlock leaves Hex; then Eldritch Blast alone beats that spell, and no slot is spent at all. Its days won fall from
  0.56 to 0.47 and its fights with a remorhaz from 0.62 to 0.57 (1,600 of each). Counting only what the other spell adds would give most of
  that back (0.55 of its days), but costs it fights against four ettins (0.26 instead of 0.43), so it waits for a change of its own.
  All of these figures are version 22's. [Version 23](#what-aiming-every-area-at-its-best-changed) wins the lost days back, most of
  them through Hypnotic Pattern; the fault is still there, and so is the loss against the remorhaz.
- **The day** is cleared by the same number of builds at every level. The reference builds' mean day win rate, at 400 days a build
  (a measurement of its own: the 16 days of the tables are too few to read a change of one cell), is 0.12, 0.30, 0.69 and 0.36 at
  the four levels (before: 0.12, 0.31, 0.70 and 0.37).
- **The bands** hold at every level ([The bands](#the-bands)).

### What aiming every area at its best changed

Since rules version 23 everybody, hero or monster, aims an area at the point where it does the most, and a monster walks to the
place from which it does the most ([monster-fidelity.md](monster-fidelity.md#how-a-monster-chooses),
[hero-play.md](hero-play.md#friends-in-an-area)). Until then a spell went where its target stood unless that caught a friend (a
cone was tried at each enemy), and a monster looked further only when its own side stood in the way. And whoever fails against
Hypnotic Pattern is Charmed, as the text says, with all that hangs on that. No monster, roster, map, budget or band was changed
with it.

Library mean win rates at levels 3 / 5 / 11 / 17, at the runs of the tables above, and the fights with another winner with 48 runs
a solo scenario and 16 a party scenario, the same fights on version 22 and on version 23. The column in the middle is version 22
with only Hypnotic Pattern changed, Charmed and aimed at its best: a build of that step alone, measured for this.

| | Before (version 22) | Hypnotic Pattern alone | After (version 23) | Fights with another winner |
|---|---|---|---|---|
| Solo, mean of the twelve builds | 0.50 / 0.56 / 0.66 / 0.51 | 0.50 / 0.56 / 0.66 / 0.51 | 0.53 / 0.58 / 0.66 / 0.52 | 4.1 / 2.7 / 1.1 / 1.6 % |
| Party, mean of the thirteen heroes | 0.60 / 0.70 / 0.68 / 0.58 | 0.60 / 0.71 / 0.72 / 0.62 | 0.60 / 0.76 / 0.73 / 0.59 | 6.0 / 10.8 / 13.2 / 12.6 % |
| the reference party | 0.55 / 0.67 / 0.66 / 0.55 | 0.55 / 0.68 / 0.71 / 0.59 | 0.55 / 0.74 / 0.72 / 0.56 | 4.5 / 11.8 / 17.7 / 11.8 % |

The counts of creatures caught and of Hit Points below are from fights played again for this section on all three builds: the
party fights with 32 runs a scenario and hero, the solo fights with 64 runs a scenario.

- **Hypnotic Pattern catches more.** In the party fights of level 5 it catches 4.5 creatures a cast where it caught 3.2, at level 11
  4.6 for 3.4 and at level 17 3.6 for 2.7, with that step alone. The parties of levels 11 and 17 win 0.04 more with it.
- **Parties of level 5 win more,** 0.76 for 0.70: the band's ceiling of 0.85 is 0.09 away where it was 0.15. A Fireball of theirs
  catches 6.2 enemies for 5.1. The other side gains too: the Acid Breath of the young black dragon catches 2.0 heroes for 1.1 and
  takes 57 Hit Points from them a use for 33, and a party of six beats it and its eight berserkers 0.84 of the time for 0.95. The
  ogres go the other way (fourteen of them 0.82 for 0.70, nine 0.62 for 0.45, seven 0.50 for 0.36).
- **A lone caster of level 3 burns more of them.** Burning Hands catches 1.5 to 2.0 creatures a cast for 1.1 to 1.6: its cone was
  tried at each enemy and nowhere else. The wizard's mean goes from 0.38 to 0.51, the sorcerer's from 0.49 to 0.62 and the
  warlock's from 0.38 to 0.48; the step of Hypnotic Pattern moves none of the three.
- **More lone builds clear a day:** 5 of 12 at level 3 for 4, the warlock, and 8 at level 5 for 6, the wizard and the sorcerer.
  The reference builds' mean day win rate, at 400 days a build, is 0.14, 0.36, 0.70 and 0.38 at the four levels (before: 0.12,
  0.30, 0.69 and 0.36).
- **A party of six meets a much harder dragon and a much harder golem.** Mean of the heroes, before / Hypnotic Pattern alone /
  after:

  | Fight | Party of six | Party of four | Party of three |
  |---|---|---|---|
  | `party-l11-mixed-high`: for six, adult white dragon and trolls | 0.10 / 0.17 / 0.03 | 0.92 / 0.91 / 0.92 | 0.51 / 0.53 / 0.41 |
  | `party-l17-mixed-moderate`: for six, iron golem and tyrannosaurs | 0.62 / 0.63 / 0.42 | 0.78 / 0.80 / 0.80 | 0.60 / 0.60 / 0.48 |
  | `party-l11-swarm-high`: earth elementals | 0.63 / 0.82 / 0.68 | 0.24 / 0.44 / 0.42 | 0.41 / 0.56 / 0.56 |

  Against the party of six the dragon's Cold Breath now catches 5.5 heroes a use where it caught 3.6 and takes 239 Hit Points
  from them where it took 167, and it catches its own trolls 0.01 times a fight for 0.24. The golem's Poison Breath catches 5.4
  heroes for 3.6 and takes 223 Hit Points for 144. The earth elementals are a different case: the party of six wins that fight
  more often than in version 22, but less often than with the step of Hypnotic Pattern alone. It is now shorter than under either
  (9.3 rounds, 11.7 before, 14.7 with the Pattern alone), and a Fireball catches 6.8 elementals for 5.8 (4.0 with the Pattern
  alone); why the party nevertheless wins less than with the Pattern alone was not measured.
- **The lone warlock of level 17** wins 0.57 of its days, for 0.47 in version 22 (0.56 with the step of Hypnotic Pattern alone,
  1,600 of each). Its solo mean goes from 0.45 to 0.48. Against the remorhaz it stays at 0.57, and it still weighs Hex as
  [version 22 describes](#what-the-true-chance-of-a-save-changed).
- **A monk and a paladin can get a friend out of the party's own Pattern.** A monk who is held ends the Charmed condition
  himself at the end of his turn (Self-Restoration), and a friend is not held while he is in a paladin's Aura of Devotion. Both
  hang on Charmed, so neither did anything before. That Charmed now carries the rest changes a result only in fights with a monk
  or a paladin and a friend held in this way: 1 at the runs of the test and 16 of 140,400 at 200 runs, measured on that change
  alone, on top of version 22.
- **The bands** hold at every level ([The bands](#the-bands)). No limit holds a single fight.

### What aiming between turns at the share changed

Since rules version 24 a boss's legendary attack, and its legendary spell cast at one creature for the damage, go between turns
at whom they take the greatest share from of what that creature has left, and both let a sleeper lie
([monster-fidelity.md](monster-fidelity.md#what-the-engine-plays-now)). Until then an attack went at the nearest opponent,
asleep or not. No monster, roster, map, budget or band was changed with it.

Only a fight with a legendary creature can differ. No solo library has one, and no party fight of level 3 or 5 changes. At 16
runs a party scenario, the same fights on version 23 and on version 24, 0.1 % of the fights of level 11 and 1.1 % of those of
level 17 have another winner (the reference party: none and 1.4 %). The party mean of level 17 goes from 0.59 to 0.58 at the
runs of the tables above; the other means stay where they were. The fight that moves most is that of the adult white dragon with
four shield guardians against a party of three (`party-l17-mixed-moderate`): the mean of the heroes goes from 0.48 to 0.44, the
reference party from 0.57 to 0.50.

**Bosses alone get harder.** Over all 32 legendary creatures, at 720 fights each, the mean of the heroes' wins goes from 0.32 to
0.31 for four heroes at level 11, from 0.63 to 0.61 for four at level 17 and from 0.78 to 0.76 for six. Single creatures move
further, at 5,760 fights each:

| Creature, heroes | Heroes' wins before | After |
|---|---|---|
| adult copper dragon, four at level 11 | 0.47 | 0.39 |
| adult green dragon, four at level 11 | 0.24 | 0.18 |
| adult red dragon, four at level 17 | 0.72 | 0.63 |
| ancient brass dragon, four at level 17 | 0.09 | 0.06 |
| ancient brass dragon, six at level 17 | 0.73 | 0.57 |
| ancient copper dragon, four at level 17 | 0.25 | 0.11 |
| ancient copper dragon, six at level 17 | 0.95 | 0.87 |
| ancient white dragon, four at level 17 | 0.48 | 0.43 |

- **The ancient brass dragon gains mostly by letting its sleepers lie.** With that alone, and still the nearest first, heroes of
  level 17 win 0.07 of the fights as a party of four and 0.62 as a party of six (5,760 fights each), of the way from 0.09 to 0.06
  and from 0.73 to 0.57. The ancient copper dragon, which puts nobody to sleep, wins no more with that alone: all of its gain is
  from the share.
- **A spell that keeps its victim from acting is left out of the share,** whatever damage it does beside. By the share the
  adult gold dragon's Banish would send away whoever has the fewest Hit Points left, and not whoever has the most to lose:
  a party of six wins 0.98 against it then, for 0.97 before and now, and a party of four 0.63, for 0.64 before and 0.58 now
  (level 17, 5,760 fights each).
- **A boss's areas still do not count that they wake its own sleepers,** and on its own turn a boss goes by another measure
  than between turns ([what is not played](monster-fidelity.md#how-a-monster-chooses)).
- **The bands** hold at every level ([The bands](#the-bands)). At the runs of the test the party library of level 11 has 4 dead
  cells for 3, of the 6 it may have.

### What rules version 26 changed

Every hero got [what it lacked](hero-play.md#what-rules-version-26-plays): higher spell slots and a ranger's slots, spell
lists up to level 9 with a warlock's Mystic Arcanum, weapon masteries, a fighter's Second Wind and Action Surge, a druid's
Circle Spells; a spell needs a free hand where the book says so, and a monster has the size of its stat block. No monster,
roster, map, budget or band was changed. The figures below are means of five sets of seeds at the runs of the test.

- **On the sets before, five of the eight groups left a band:** the lone heroes of levels 11 and 17 and the parties of levels
  5, 11 and 17 ([the table](#which-difficulties-make-a-library)). Library version 4 turned their sets by whole difficulties.
- **On the sets of now**, parties win 0.74, 0.80, 0.82 and 0.76 of their fights at levels 3, 5, 11 and 17 where they won
  0.61, 0.76, 0.73 and 0.57 under version 25 on the sets before, and lone heroes 0.57, 0.65, 0.65 and 0.48 where they won
  0.53, 0.57, 0.66 and 0.52. At level 20, whose sets did not change and which has no band, lone heroes win 0.65 for 0.45 and
  parties 0.62 for 0.15.
- **The day keeps its fights.** It is made at Easy where the rule can make the shape, so level 17 still plays its `easy`
  fights although its library starts at `low` now. Over 400 days no build clears its day less often than under version 25
  by more than 0.03. At level 3 the fighter goes from 0.02 to 0.60 and the barbarian from 0.30 to 0.60, at level 5 the
  fighter from 0.31 to 0.94, at level 11 the ranger from 0.41 to 0.85 and the druid from 0.33 to 0.90, and at level 17 the
  sorcerer from 0.00 to 0.99, the wizard from 0.20 to 0.97, the fighter from 0.55 to 1.00, the cleric from 0.00 to 0.45,
  the paladin from 0.54 to 0.77, the warlock from 0.57 to 0.71, the ranger from 0.02 to 0.25 and the druid from 0.00 to
  0.24. A day of the `low` fights of level 17 would have been far harder: the barbarian 0.24, the monk 0.26, the rogue,
  the paladin, the ranger, the cleric and the druid never or hardly ever.
- **Power Word Kill** is kept for a creature it kills while another spell of a level is worth casting. Cast on the first turn
  at a creature above 100 Hit Points it was 12d12 for the turn and the only slot of level 9: a lone bard of level 20 won 0.11
  of its fights against the moderate single monster of that level, and wins 0.26 (400 runs).
- **Some lone heroes lose ground** against one monster, though no class wins less on average over the sets before at levels
  3, 5, 11 and 17, and no party was found that does. Win rates under version 25 and 26, 1,000 to 2,000 fights each:
  - a ranger of levels 8 to 15 against a troll (level 11: 0.55 to 0.25) and of level 11 against a chimera (0.58 to 0.42):
    it spends its turns on Cure Wounds while the troll grows back;
  - a wizard of levels 7 to 11 (level 9: 0.76 to 0.32) and a sorcerer of levels 7 to 9 (level 9: 0.96 to 0.81) against a
    treant: it casts Vitriolic Sphere where Fireball is worth more, as it does not know that a treant burns;
  - a druid of level 3 against a giant eagle (0.68 to 0.31), an imp (0.75 to 0.31) or a brown bear (0.82 to 0.72): it
    walks in for Burning Hands, where it cast Moonbeam from afar. Over 91 single monsters of challenge rating 1 to 3 it
    is down on average too, 0.27 to 0.24.

  The troll of level 11 and the brown bear of level 3 are fights of the libraries (`solo-l11-single-low`,
  `solo-l3-single-moderate`). These are choices in play, not rules.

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

`POST /simulate/encounter` has always taken `enemies` as well as a `scenarioId`, so a retired fight can still be played
that way. Of the hand-written fights the map is `open-field` unless said, and for a party `party-field`:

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

Thirteen ids were built by the rule at a difficulty that their level no longer has. Four are solo fights of level 17,
on `open-field` (`pack` and `mixed` on `corridor-chokepoint`), which the [adventuring day](#the-adventuring-day) of that
level still plays, although nobody can ask for one by its id:

| Retired id | Enemies |
|---|---|
| `solo-l17-single-easy` | 1 `triceratops` |
| `solo-l17-pack-easy` | 2 `wereboar-human` |
| `solo-l17-swarm-easy` | 5 `polar-bear` |
| `solo-l17-mixed-easy` | 1 `red-dragon-wyrmling`, 2 `bandit-captain` |

The monsters of the nine party ids went by the number of party members; all were on `party-field`, the leader first:

| Retired id | 1 member | 2 | 3 | 4 | 5 | 6 |
|---|---|---|---|---|---|---|
| `party-l5-pack-moderate` | 1 `owlbear` | 2 | 3 | 4 | 5 | 6 |
| `party-l5-swarm-moderate` | 3 `bugbear-warrior` | 6 | 9 | 12 | 15 | 18 |
| `party-l5-mixed-moderate` | none | 1 `hell-hound`, 3 `brown-bear` | 1 `red-dragon-wyrmling`, 4 `brown-bear` | 1 `red-dragon-wyrmling`, 4 `polar-bear` | 1 `werebear-human`, 7 `brown-bear` | 1 `werebear-human`, 6 `polar-bear` |
| `party-l11-pack-moderate` | 1 `shield-guardian` | 2 | 3 | 4 | 5 | 6 |
| `party-l11-swarm-moderate` | 2 `wereboar-human` | 5 | 7 | 10 | 13 | 15 |
| `party-l11-mixed-moderate` | none | 1 `giant-ape`, 2 `ettin` | 1 `young-green-dragon`, 4 `ettin` | 1 `young-blue-dragon`, 6 `ettin` | 1 `remorhaz`, 6 `ettin` | 1 `remorhaz`, 9 `ettin` |
| `party-l17-pack-moderate` | 1 `remorhaz` | 2 | 3 | 4 | 5 | 6 |
| `party-l17-swarm-moderate` | 3 `medusa` | 6 | 9 | 12 | 12 `stone-giant` | 18 `medusa` |
| `party-l17-mixed-moderate` | 1 `giant-ape`, 1 `mammoth` | 1 `remorhaz`, 3 `mammoth` | 1 `adult-white-dragon`, 4 `shield-guardian` | 1 `purple-worm`, 4 `tyrannosaurus-rex` | 1 `iron-golem`, 7 `shield-guardian` | 1 `iron-golem`, 7 `tyrannosaurus-rex` |

The encounter endpoint seeds a fight from the request's seed, its map and its enemies, never from a scenario id.

## The bands

`ScenarioBandsTest` plays the spread on the libraries with 16 runs a solo scenario and
8 a party scenario, 16 at level 17, whose party library has half the scenarios (17,944 fights, well under a minute),
and asserts:

| Band | Solo, each level | Party, each level, the three templates pooled |
|---|---|---|
| Mean win rate of the spread over the library | 0.30 to 0.70 | 0.35 to 0.85 |
| Strongest minus weakest hero (library mean) | at least 0.40 | at least 0.10 |
| Heroes with a library mean strictly between 0.05 and 0.95 | at least 10 of 12 | all 13 |
| Dead cells | at most 1 | at most a third: 6 of 18, 5 of 17 at level 5 and 3 of 9 at level 17 |
| Variety, checked on the plans | a melee and a ranged monster at every level, an area monster from level 11; all four shapes | a melee and a ranged monster at every level in every template, and an area monster in all of them but one (below); all three shapes |

What the test measures inside them, at its own run counts:

| Level | Library | Mean win rate | Weakest hero | Strongest hero | Span | Heroes inside 0.05 to 0.95 | Dead cells |
|---|---|---|---|---|---|---|---|
| 3 | solo | 0.58 | 0.28 bard | 0.75 paladin | 0.47 | 12 of 12 | 1 of 13 |
| 3 | party, three templates pooled | 0.75 | 0.68 cleric | 0.85 barbarian | 0.17 | 13 of 13 | 3 of 18 |
| 5 | solo | 0.64 | 0.25 bard | 0.88 sorcerer | 0.63 | 12 of 12 | 1 of 14 |
| 5 | party, three templates pooled | 0.81 | 0.73 rogue | 0.91 druid | 0.18 | 13 of 13 | 2 of 17 |
| 11 | solo | 0.65 | 0.31 bard | 0.93 sorcerer | 0.62 | 12 of 12 | 1 of 16 |
| 11 | party, three templates pooled | 0.83 | 0.67 rogue | 0.91 barbarian | 0.24 | 13 of 13 | 3 of 18 |
| 17 | solo | 0.47 | 0.19 ranger | 0.97 sorcerer | 0.78 | 11 of 12 | 0 of 12 |
| 17 | party, three templates pooled | 0.76 | 0.58 rogue | 0.85 paladin | 0.28 | 13 of 13 | 3 of 9 |

**The solo libraries of levels 3, 5 and 11 have the one dead cell they are allowed** at the test's sixteen runs: every build
beats the single grimlock of level 3, the single dire wolf of level 5 and the single owlbear of level 11 every time. At the
400 runs of the tables above only the dire wolf is one (the bard beats it 0.99 of the time, the grimlock 0.89 and the owlbear
0.95). A second fight that every lone hero of a level wins would fail the band; at level 5 the next is the pair of hobgoblin
warriors, which the bard beats 0.81 of the time. Alone, all twelve builds are inside 0.05 to 0.95 at levels 3, 5 and 11 and
eleven at level 17, where the sorcerer wins 0.97 (0.96 at 400 runs) and 10 are asked inside. The test is deterministic: it
cannot flicker, and it fails only when a change moved a fight.

**The test's seeds are one draw, and the party library of level 11 is near enough to a limit for that to matter.** Over 80 other
sets of seeds at the runs of the test its mean was 0.83 (standard deviation 0.012): 4 sets were above 0.85, and in a fifth one of
the thirteen heroes won more than 0.95. The party library of level 5 left a limit on 1 set of 80 (a hero above 0.95). The solo
libraries and the parties of levels 3 and 17 left none on 20. So a later change that moves the dice of level 11 without making
anybody stronger fails this test about once in 16 to 25 times: when it does, read step 3 below before anything else.

### When a band fails

1. Run `./gradlew :sim-domain:scenarioCensus -PsoloRuns=16 -PpartyRuns=8` and read which level and kind left its band
   (`-PpartyRuns=16` for the parties of level 17); run it without the two properties for the tables of this page.
2. **The only knob is the set of difficulties of a kind of library, for each level**
   (`ScenarioLibrary.difficulties`, `PartyScenarios.difficulties`). The rule for turning it:
   - only when a level leaves a limit at the runs of the tables above, or is measured to leave it with a change that is
     decided;
   - only by whole difficulties, of the book or the step above High, which is ours; never by the shape of an encounter or
     by a monster;
   - only by the decision of the owner of the project. If several sets put the level inside every limit, the owner sees all of
     them with their figures, first the one that changes the fewest difficulties.
3. If a level leaves a limit at the runs of the test and is inside it at the runs of the tables, that is the chance of few runs.
   Then the test plays more runs for that library, as it does for the parties of level 17; the knob and the band stay.
4. With the decision, raise `LibraryVersion.CURRENT`, record the golden files, and put the new tables on this page. If no set
   of difficulties puts the level inside every limit, say so to the owner.

**The sets were turned twice.** Library version 3 turned those of levels 3, 5 and 17 ahead of a change; version 4 turned
those of levels 11 and 17 of a lone hero and of levels 5, 11 and 17 of a party with rules version 26, under which [five of the
eight groups left a limit](#what-rules-version-26-changed) on the sets before.

**Never** edit the roster, a count, a map or one scenario to pass a band, and never widen a band in the change that
moved the numbers. A library that is tuned to the heroes of the day is what this rule replaced.

### When the day tells nobody apart

`OptimizerGoldenTest` asks that at each level some build of the golden input clears the adventuring day on some of its
days and some build never does. The builds are all 192 of the input (48 a level, a fixed seed), so **choosing the inputs
again changes nothing here**: the generator has no choice to make. A level at which every build clears the day, or none
does, is a finding about the day at that level, and it is the likeliest of these checks to speak. Under rules version 26,
10, 22, 32 and 21 builds clear a day at levels 3, 5, 11 and 17. Until rules version 26 it was 5 at level 3 and 8 at
level 17 (18 and 29 at levels 5 and 11). Under rules version 22 it was 3 at level 3 and 9 at level 17 (16 and 29 at levels
5 and 11). Until rules version 21 it was 7 at level 3, the four warlocks among them, and 8 at level 17. At level 17 it was
10 of 48 under rules version 17, with two warlocks that cleared one day in eight, 7 under rules version 15, 5 under
version 14, 3 under versions 11 to 13, the monks alone, 5 under version 10, before a short rest gave back Hit Dice in
place of half the maximum, and 2 under version 5.

The check spoke once, when library version 4 was made. The day then took each shape at the lowest difficulty of the
level's library, and that of level 17 starts at `low` since that version: **none of its 48 builds cleared a day of `low`
fights** in the 8 days a case plays (7 did now and then, played 200 days). The day was kept at Easy instead.

1. If the change was not meant to move a fight, the test has found a bug: fix the code.
2. If it was, run `./gradlew :sim-domain:scenarioCensus` and read "The adventuring day" (the day's four fights and
   which class builds clear a day) against the solo table of that level: it shows which of the four fights stops
   everybody, or nobody.
3. Take that to the owner of the project with the change. The day has no knob of its own: it is one fight of each
   solo shape at Easy, or at the lowest difficulty above it that makes the shape, with a short rest between fights, and
   what may change is that rule or what a short rest restores, by the owner's decision. A changed rule of the day changes
   `ScenarioLibrary.day`, raises `LibraryVersion.CURRENT`, and is recorded.

Do not change the builds, the number of days a case plays or the assertion to make it pass.

## What stays weak

The rule is not tuned, so some of its fights are poor tests. They are listed here and not repaired by hand.

- **Parties of six at levels 5 and 11 win most of their fights** (library means of 0.88 and 0.91), the step above High
  included: six fillers with six turns a round are stronger than the book's budget assumes. At level 11 three of their six
  fights are dead cells (the six hydras, thirteen earth elementals and six bone devils), at level 5 two (six and seven ettins).
- **The level 3 party swarms are the hardest fights of their level,** against 13, 9 or 6 gnoll warriors and 12, 8 or 6 bugbear warriors,
  all with ranged attacks. Parties of six and four win the gnoll swarms 0.91 and 0.49 of the time and the bugbear swarms 0.58
  and 0.25. Under rules version 25 it was 0.75 and 0.33, and 0.39 and 0.17. Under rules version 22 it was 0.76 and 0.32, and
  0.36 and 0.16. Under rules version 21, when [Burning Hands became a cone](#what-friends-in-areas-changed), it was
  0.76 and 0.32, and 0.30 and 0.16. From version 16, when
  [all of them began to shoot at the rogue](#what-the-tanks-damage-changed), it was 0.76 and 0.34, and 0.39 and 0.24. Under rules version 15, when [a wizard had got its
  Shield](#what-the-heroes-reactions-and-saves-changed), it was 0.81 and 0.37, and 0.47 and 0.27. Under rules version 14 it was 0.61 and 0.20, and 0.24
  and 0.14, for all of them can shoot at [the caster behind the
  others](#what-the-chance-to-hit-and-the-casters-spells-changed). Under rules versions 10 to 13 it was 0.71 and 0.57, and 0.46 and
  0.45. Under rules version 8, before the gnolls had their Rampage, they were won 0.85 and 0.75. Under
  version 7, when the tank and the rogue had nothing to throw or shoot, they were won 0.78 and 0.63, and 0.34 and 0.25; under
  version 6 0.76 and 0.59, and 0.29 and 0.27; under version 5 0.68 and 0.50, and 0.23 and 0.23; under version 4 0.49 and 0.41, and
  0.15 and 0.20; under version 3 0.34 and 0.21, and 0.12 and 0.16; and under version 2 0.04 and 0.08, and 0.07 and 0.13. The step to
  version 6 was [the Attack action](#what-the-attack-action-changed), and the one before it one of the few places where conditions
  helped the heroes (see [What conditions changed](#what-conditions-changed)). What moved the gnoll swarms before those was a healer
  that walks to the ally it heals in place of losing its turn (rules version 3); then, by what-if runs of rules version 4, mostly a
  healer that spends one slot a turn and so has one left when the next ally falls, and for the rest a wizard that casts what reaches
  in place of walking up with a spell that does not ([hero-play.md](hero-play.md)). Before that the losses were put down to a party
  that could not close in on archers, and the Dash action was expected to mend it. It did not. With a Dash taken whenever a
  creature's action would otherwise go unused, a party of four won 0.15 of the gnoll swarm and 0.07 of the bugbear swarm; and that
  rule cost whoever followed it more fights than it won them (see
  [monster-fidelity.md](monster-fidelity.md#one-creature-to-a-cell-and-how-creatures-move)), so the policy Dashes only where no
  opponent can walk up and strike, which these fights hardly ever offer. The Dash was not what they lacked. The policy takes no
  cover and does not keep its distance from archers.
- **Every party of level 17 always beats its remorhazes** (9, 6 and 4 of them for six, four and three): three dead cells of the
  nine, which is all the band allows.
- **A party of four meets no monster that attacks an area at level 17.** Its budget at High buys remorhazes, frost giants and a
  balor with stone golems; none has an action that forces a save against damage on an area, and the level's one difficulty
  gives that party no other fight. Of the smaller parties, which no evaluation plays, a party of two meets none at level 3 and a
  party of one none at levels 3, 5 and 11. Every other party library, and the solo libraries from level 11, hold one.
  `ScenarioBandsTest` asserts these five gaps as they are, so that it is seen when one closes or another opens.
- **Two of the High fights of a lone hero at level 3 tell little:** four black bears are beaten 0.04 of the time and a bugbear warrior with
  two scouts 0.06, by the best hero 0.19 both.
- **A lone bard is the weakest build up to level 11:** 0.25, 0.29 and 0.32. Alone it has a crossbow, shot with
  Disadvantage beside an enemy since rules version 6, and Vicious Mockery, which takes few
  Hit Points. Until rules version 4 it held a single monster in a Hypnotic Pattern and hit it all the while; by the spell's
  text the first hit frees it. **A lone cleric** is the next weakest at level 5 (0.35) and third at level 3 (0.45): half its
  Guiding Bolts are thrown beside an enemy, with Disadvantage since rules version 6. **At level 17 the weakest lone heroes are
  the ranger (0.18), the rogue (0.20) and the druid (0.25),** where the sorcerer wins 0.96 and the wizard 0.83: [its Wild
  Shape](#what-wild-shape-changed) is no second pool of Hit Points, and when a druid's slots are gone it has a cantrip or a
  Beast of a low Challenge Rating. See [hero-play.md](hero-play.md) and [hero-builds.md](hero-builds.md). The libraries show
  it; they do not cause it.
- **Whoever takes the wizard's place in a party of three can make it weak from level 5 on:** at levels 5, 11 and 17 the rogue has
  0.48, 0.38 and 0.34 there, the ranger 0.59, 0.64 and 0.42 and the monk 0.53, 0.67 and 0.45, where the reference party has 0.82,
  0.89 and 0.84. With the wizard goes the Shield, and whoever deals the most is attacked
  ([monsters went for the one that deals most](#what-going-for-the-wizard-changed)).
- **The iron golem leaves a warlock little** (immune to fire, to poison and psychic damage and to charms); a party of six meets
  it at level 11 and one of three at level 17.
- **One fight of level 11 has turned around:** the adult white dragon with eight trolls, which a party of six won 0.42 of the time
  while a spell could hold the dragon, won 0.12 of the time once it had its Legendary Resistance and 0.20 once the heroes
  had a second weapon, 0.08 once [the trolls charged](#what-routines-and-moves-changed) and 0.20 until rules version 21, 0.07
  once [the dragon breathed better among its trolls](#what-friends-in-areas-changed), 0.10 once a hero
  [counted on nothing that the dragon can still turn away](#what-the-true-chance-of-a-save-changed), and wins 0.03 since
  [the dragon goes to where its breath catches the most](#what-aiming-every-area-at-its-best-changed), 0.02 since
  [its attacks between turns let a sleeper lie and go by the share](#what-aiming-between-turns-at-the-share-changed), and wins
  0.64 since [rules version 26](#what-rules-version-26-changed).
- **The roster stops at what the engine played when it was drawn up.** It has no monster of ratings 12, 14, 17 and 18 ([the roster](#the-roster)), so level 17
  encounters are built from many monsters of rating 6 to 11 more often than the book would.
- **The budget table is not fully checked** (above).

## What it costs

Both kinds of library are larger than the hand-written ones, and every default that is "runs a scenario" costs that much more. No
default run count was changed. (The times and fight counts below were measured under rules version 1. Under version 2 a party fight
takes about a tenth longer and a lone hero's fight between a twentieth and a tenth: on a shared machine, CPU time of the library's
party fights, version 2 against version 1 run alternately eleven times, came out between 1.02 and 1.37 times, and 1.09 by the
least-disturbed passes. Under version 5 a party fight takes about a seventh more CPU time than under version 4: 63 s against 55 s
for 29,952 fights, run alternately. Under version 7 a party fight takes about what it did under version 6, and a lone hero's a tenth
to a fifth more: 0.96 and 1.09 times by the medians of seven alternate runs, 1.09 and 1.21 times by the least-disturbed ones. Under
version 8 both take about what they did under version 7: 1.04 and 1.01 times by the medians of five alternate runs, 0.99 times by
the least-disturbed ones. Under version 9 both take about what they did under version 8: medians of 1.04 and 1.07 times in one
series on a busy machine, 0.98 and 1.03 in another. Version 10 takes little more, if any: medians of 1.08 and 1.06 times over seven
alternate runs on a busy machine, and 0.95 to 1.11 for single heroes whose fights are the same. The longer effects of
version 12, measured on top of version 9, make a party fight take 1.06 times and a lone hero's 1.00 times what it did, by the medians of
six alternate runs. With the chance to hit and the casters' spells of version 14 both take about the same again, measured on top of version 10:
medians of 1.02 and 1.02 times over six and four alternate runs on a busy
machine; a round takes 1.11 and 1.05 times as long, and fights end sooner. The heroes' reactions and saves of version 15 make a party fight take 1.14 times
and a lone hero's 1.08 times what it did under version 14, by the medians of five alternate runs on a busy machine; some of that is that fights last longer, by a twentieth in
rounds. Version 16 takes what version 15 did, as far as a busy machine shows, and with version 17 a party fight takes
1.03 to 1.09 times what it did. Version 18 makes a party fight take 1.05 times and a lone hero's 1.03 times what it did, by the best of 28 passes in turn on a busy machine (1.06 both by the medians), and
both allocate 1.03 times as much. Version 21 makes a party fight of level 5 take 1.02 times and one of level 17 1.08 to 1.09 times
the processor time of version 20, by the best and the median of passes in turn in one program (the party libraries, 16 runs a
scenario); a round takes 1.07 and 1.10 to 1.12 times as long, fights ending sooner, and allocates 1.03 and 1.06 times as much.
With random builds for heroes a fight of either level took 1.08 to 1.09 times as long. Version 23 makes a party fight of level 5
take 1.02 times and one of level 17 1.08 times the processor time of version 22; a round takes 1.15 and 1.10 times as long,
partly because fights get shorter (6.72 to 5.98 rounds and 7.80 to 7.62) and an average round is an earlier and fuller one (the
party libraries, 16 runs a scenario, the geometric mean of four runs; measured with one more commit, not in version 23, which
changes no fight and whose gain could not be told from noise). Version 24 changes no fight without a
legendary creature, and the party libraries of levels 5 and 17 take what they took (0.99 to 1.01 times, a round and a fight);
against the 32 legendary creatures alone a party of four takes 1.04 times as long a round and 1.06 to 1.09 times as long a fight,
for fights last longer (3.18 to 3.34 rounds at level 11, 3.45 to 3.55 at level 17). The solo libraries were not timed by
themselves. An optimizer run also evaluates other builds.) The solo libraries are two and a half to four times as large (13, 14, 16, 12 scenarios where the hand-written ones had 5, 5,
4, 4). Measured, when levels 3 and 5 had ten scenarios, on one thread of the development machine, the twelve class builds for the evaluation, seeds 1 and 2 for the optimizer run the
service starts when a request names no effort (`standard` below level 11, `thorough` from it):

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
checked against, and the default run of level 11 or 17 now has a bound of 384,000 where it had 128,000. With High, a default
solo evaluation of level 3 or 5 plays 208 or 224 fights, and the default run there has a bound of 64,896 or 69,888. Since library
version 4 one of level 11 plays 256, and its default run has a bound of 512,000.

**The party side grew more.** A default party evaluation (`POST /simulate/eval` with `context: party`: the three
reference parties, 12 runs a scenario) plays 18 cells where it played 6, two scenarios a party having become six, and
the fights of levels 11 and 17 hold up to 18 monsters where they held 3 to 7. That is three times the fights at
every level and five to six times the time at levels 11 and 17. At level 17 the cells are nine and each plays 24 runs,
the same fights; level 5 has 17 since library version 4 and plays 204. Measured the same way, when they had 18, each of the twelve class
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

**What would keep the cost level,** for the owner of the project to choose (none of it is done here): 6 runs a solo
scenario in place of 16 for an evaluation at levels 3 and 5, and 5 or 6 in place of 16 at levels 11 and 17, play about the
80 and 64 fights of before; in the optimizer's presets, 5 evaluation runs in place of 12 for `standard` and 7 in place
of 20 for `thorough` do about the same; 4 runs a party scenario in place of 12 (8 in place of 24 at levels 5 and 17) play
the 72 fights of a party evaluation of before (in about a third of the time measured above, which at levels 11 and 17 is
still twice what it was, the fights being larger). Fewer runs on more scenarios is not the same measurement: a win rate
over 160 fights of ten scenarios is steadier across builds than one over 80 fights of five, and the wider library is what
stops a build from being fitted to four fights.

## Versions

Two results are comparable only if they were made by the same rules on the same libraries. Two constants say so:

- `RulesVersion.CURRENT` (26): raised with any change after which the same fight, evaluation, build or
  compiled monster can come out differently. It was 1 until the turn policy weighed opportunity attacks, attacked
  an opponent it can get at, and took the Dash action where that does not deliver it to its opponents; and 2 until
  help arrived: a healer that walks to the ally it heals, a creature that heals itself, a buff that covers its
  caster, an area that hurts the fallen and says so in the log ([hero-play.md](hero-play.md)); 3 until one spell at a
  time; 4 until a monster's hit and a failed save did more than damage, conditions had a source and an ending, and
  Advantage and Disadvantage were netted once
  ([monster-fidelity.md](monster-fidelity.md#conditions-what-a-hit-and-a-failed-save-do)); 5 until the attacks that are left
  went to another target, marks moved, a rogue aimed, and whoever is beside an enemy counted that against its shots
  ([What the Attack action changed](#what-the-attack-action-changed)); 6 until monsters had traits and reactions and died at 0
  Hit Points, a Rage ended with the barbarian that falls, and nobody chose an attack for damage that cannot hurt its target
  ([What traits, reactions and dying changed](#what-traits-reactions-and-dying-changed)); 7 until every martial hero had a second
  weapon and chose one for each attack ([What the second weapon changed](#what-the-second-weapon-changed)); 8 until a monster's
  save action could be a part of its Multiattack, and monsters charged, rampaged and teleported
  ([What routines and moves changed](#what-routines-and-moves-changed)); 9 until a druid took the form of a Beast by the seed's text,
  and whoever attacks by a routine made the attack that Haste gives ([What Wild Shape changed](#what-wild-shape-changed)); 10 until a
  short rest gave back Hit Dice and a class's own recovery, and offense and support were counted in the Hit Points that were taken away
  and restored ([What the day changed](#what-the-day-changed)); 11 until monsters had their longer effects: sleep and stone at a second
  failure, charges, pushes and pulls, damage that goes on and auras ([What longer effects changed](#what-longer-effects-changed)); 12 until
  a barbarian's Reckless Attack ended with the fight ([What the barbarian's rest changed](#what-the-barbarians-rest-changed)); 13 until a
  creature counted the spells of whom it attacks and whose turn it denies, weighed an attack by its bonus and the target's Armor Class, and gave
  an attack that falls short to a neighbour ([What the chance to hit and the casters' spells
  changed](#what-the-chance-to-hit-and-the-casters-spells-changed)); 14 until heroes turned a hit aside, halved it or took less of it, rolled a failed save
  again, and a barbarian stood up from what would have dropped it ([What the heroes' reactions and saves
  changed](#what-the-heroes-reactions-and-saves-changed)); 15 until Frenzy and Radiant Strikes were played and what a hit adds counted in what a
  turn is worth ([What the tanks' damage changed](#what-the-tanks-damage-changed)); 16 until danger counted up to 50 a turn, heroes had what their class adds to
  their Speed, a Dash could be a Bonus Action, a monster walked on after a breath, and a monk's strikes counted ([What going for the wizard changed](#what-going-for-the-wizard-changed));
  17 until monsters cast the spells of their stat blocks, dragons weakened and banished, and a boss weighed its legendary options by what they are worth at that
  moment ([What the dragons' spells changed](#what-the-dragons-spells-changed)); 18 until heroes used what their classes have against being charmed,
  frightened or poisoned ([What meets fear, charm and poison changed](#what-meets-fear-charm-and-poison-changed)); 19 until a failed death save could
  be rolled again, some Initiative was rolled with Advantage, a fighter learned from a miss and a monk's saved Stunning Strike still counted
  ([What the small class rules changed](#what-the-small-class-rules-changed)); 20 until an area caught whoever stands in it
  ([What friends in areas changed](#what-friends-in-areas-changed)); 21 until a save was weighed at the chance that it is
  failed ([What the true chance of a save changed](#what-the-true-chance-of-a-save-changed)); and 22 until everybody aimed an area
  where it does the most and Hypnotic Pattern charmed
  ([What aiming every area at its best changed](#what-aiming-every-area-at-its-best-changed)); and 23 until a boss aimed
  between turns at whom it takes the greatest share from
  ([What aiming between turns at the share changed](#what-aiming-between-turns-at-the-share-changed)); 24 until the rogue lost
  the longsword; and 25 until every hero had the habits of rules 26 and a monster its size
  ([What rules version 26 changed](#what-rules-version-26-changed)).
- `LibraryVersion.CURRENT` (4): raised when any scenario of any library changes for some level or party
  size, the day's list included, and when a map changes: `libraries.json` records each map's size, terrain and start
  cells, so a moved wall or start cell is seen there and the recorder asks for this constant, not the other. It was 1
  for the hand-written libraries, 2 until [the difficulties went by the level](#what-the-librarys-third-version-changed), and 3
  until [the sets were turned for the heroes of rules version 26](#what-rules-version-26-changed).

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
