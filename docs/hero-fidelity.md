# Hero fidelity

Monsters are not all played in full, and neither are heroes. This page says how the class features of a hero are graded,
what the answer makes of the grades, and how to change them. The monsters have their own page,
[monster-fidelity.md](monster-fidelity.md).

## The table

`sim-content/src/main/resources/mechanics/feature-fidelity.tsv` has a row for every class feature of the seed (twelve
classes, one subclass each), and a further row for a feature whose grade or weight changes at a higher level. The columns
are named in its first line; a test holds the slugs, names and levels to the seed.

A hero has the rows of its class, and those of its subclass if it has that subclass. Of each feature the row with the
highest `from` that is not above the hero's level counts.

**A row speaks of a hero who chose no spells.** Chosen spells are graded one by one in `spell-fidelity.tsv`
([hero-builds.md](hero-builds.md#picking-spells)). A feature that acts only through chosen spells, such as Magical Secrets
or Mystic Arcanum, changes nothing for the standard lists, and its text says what is true for them.

| Grade | Meaning |
| --- | --- |
| `full` | played as the seed has it |
| `partial` | played, and the text says what is missing |
| `not-played` | would count in a fight and does nothing |
| `no-effect` | nothing to play in this simulator: languages, skills, pointers such as "Cleric Subclass", and points given back before a fight that starts full. Never in the answer |

**Weight.** `plays` and `gap` are `main` or `side`: what the played part is worth, and what the missing part is. `main` is
about .05 of the win rate or more; small, rare or situational is `side`. For most played features the weight was measured
by taking the feature away (column `worth`). **For what is not played it is a judgment** by comparison with those. A
weight is corrected with a measurement when the feature gets built.

**Direction** (`bias`). `weak` says that the gap makes the hero weaker than at the table. `unclear` says that it cuts both
ways, and the text shows both sides.

**Text.** One sentence of at most 130 characters, about the hero ("they"), in plain words. It says nothing about the
party's numbers, since monsters have gaps too.

## The tier

Drawn from the same gaps as the line, so that the two never say different things: from the class features and, for a
hero whose spells were chosen, from those spells ([below](#chosen-spells)). The three words are those of the monsters.

- `full`: nothing is missed.
- `minimal`: more big things are missing (`gap` = `main`) than big things are played (`plays` = `main`).
- `partial`: the rest.

Small gaps never decide between `partial` and `minimal`, so ten small played features cannot hide a missing big one.
From level 11 the Spellcasting of a full caster no longer counts as a big thing played: half of its spell levels or more
are missing.

The tier is coarse: for many classes and levels one other weight would change it. A reader should be shown the text first.

## The answer

A hero (a member that named a level) has `hero.fidelity`, with the `tier`, one line of `text` and the `entries`: the
features that miss something, the big gaps first and then by level, and after them the chosen feats and the chosen
spells. The line names the first three big gaps. No gap is said twice: a row whose `with` names another row that the same hero has a gap in is left
out of the entries, though it still counts for the tier. The fields are in [api/openapi.yaml](api/openapi.yaml).

### Chosen spells

A row speaks of the standard list. Where a person named a list, the rows about it step aside, from the entries, the line
and the tier:

- With the prepared spells named: Spellcasting or Pact Magic, Magical Secrets, and Words of Creation, whose two spells
  then have entries of their own.
- With the Magical Discoveries named: their row.
- With a spell named for Mystic Arcanum: that row.
- Always: the tables of a subclass's spells, as each of their spells has an entry of its own.

With only cantrips or discoveries named, the rows about the prepared list stay, since the standard list is what is
played.

The chosen spells stand in their place. Only the lists that the person named are counted, not the standard cantrips beside
prepared spells that were named:

- A third or more of these `not-played`: one more big gap, first in the line, "N of the M chosen spells". That is said of
  a spell without use in a fight too, such as Detect Magic: the simulator does not tell the two apart yet.
- Fewer, or one played only in part: a small gap.
- All played: no gap. An empty list is no gap either: at the table the hero would have no spells.

A row about the prepared spells that stepped
aside still counts as a big thing played if at least one of these spells is played.

### Chosen feats

For a member that names a background or a feat, each of those feats has an entry, the background's among them
(`of`: `feat`; `from`: `background`, `species`, `other` or the class). The feats that the rules pick for the class have none. Its
grade and text are those `GET /content/feats` shows for it, except where the hero's gear makes it `no-effect`.

They count in the line and the tier by the rule of the chosen spells, beside them:

- A third or more of these `not-played`: one big gap, "N of the M chosen feats", named before that of the spells.
- Fewer, or one played only in part: a small gap.
- `full` and `no-effect`: no gap. A chosen feat never counts as a big thing played.

A feat alone can therefore be "the only chosen feat", as a background's Magic Initiate is. The row about the Epic Boon
steps aside once the feat of level 19 is named.

### Chosen items

Each item that a member names has an entry (`of`: `item`; `from`: `user`; `name`: the slug that was named), after the
chosen feats and before the chosen spells. Its grade is the one `GET /content/items` shows for the class and level,
except where the hero's gear, scores or other items make it `no-effect`: a belt for a hero that has the same modifier
without it, Bracers of Defense beside armor. Its text says what the item does for this hero, with the hero's own numbers
and weapon, and so is worded otherwise than the list's. A giant's belt and gauntlets are `partial` for a bard, cleric,
druid, sorcerer, warlock and wizard, whom the simulator then has strike where casting would often serve the party better. A War Mage's wand held with a weapon and a shield, or with a weapon in two hands, is
`partial`, as hands are not counted.

They count in the line and the tier by the same rule as the chosen feats, beside them: a third or more `not-played` is
one big gap, "N of the M chosen magic items", named after that of the feats and before that of the spells.

### Chosen species

For a member that names a [species](species.md), each trait the hero has at its level has an entry (`of`: `trait`;
`from`: `user`), also one that does nothing in a fight, after the chosen items and before the chosen spells. Its grade
and text are those `GET /content/species` shows for the class and level, but for Versatile, which says which feat was
named.

A trait is never a big gap: in small probes of single heroes against mixed, pack and swarm fights the most a species was
worth was about .06 of the win rate (a fighter who is a goliath with Fire's Burn, or an orc), most .01 to .035. Not every
class and level was probed. One `partial` or `not-played` is a small gap, `full` and `no-effect` are none, and a full trait never counts as a
big thing played. So a species can turn `full` into `partial`, never into `minimal`. The feat of Versatile counts at
its own entry, as [a chosen feat](#chosen-feats), not a second time at the trait's.

### Named masteries

A member that sends `masteries` has its own list and not the standard one. With a property of the list played, the row of
Weapon Mastery is `partial`: a small gap if the weapon the hero fights with is among them, else a big one. With none
played, it is `not-played`, and so is a fighter's Tactical Master from level 9, which then has nothing to replace.

## What favours every hero

These are in no hero's entries, and each gives a hero more than it has at the table:

- A hero changes from a sword to a bow and back at no cost, and no arrows, javelins or daggers are counted
  ([hero-play.md](hero-play.md#which-weapon)).
- A hero knows from the first round on what a creature is immune to, what it absorbs and what magic cannot do to it
  ([monster-fidelity.md](monster-fidelity.md#assumptions)). Resistances are not known.
- The choice of a turn reads the exact Hit Points of every creature: a hero counts no more damage on an enemy than it
  has left, and goes for one that it can take down. The monsters choose by the same rule.

Two gaps are in no entry either, as their rows are graded `full`: of the Fighting Styles only Defense, Great Weapon
Fighting and Archery do something (Two-Weapon Fighting does nothing, and Blessed Warrior and Druidic Warrior are not
offered), and Nick, the mastery property of the extra attack of a Light weapon, does nothing on any of the four classes
whose Weapon Mastery is `full`. The rogue's row says it, as a rogue's Dagger is where a person meets it.

## Changing a row

**A package that plays a feature, or more of one, changes its row in the same change**: the grade, `gap`, `bias`, the
text and `shown`, and the weight if it was measured. Three tests hold the table to the code.

- `FeatureFidelityTruthTest` fights every row. A `full` or `partial` row says in `shown` how it shows: `fight@L` (the
  solo and party scenarios of level L with and without the feature, at least one log differs), `duel@L:monster`, `day@L`
  (adventuring days), `sign@L` (an event that only this makes) or `built` (the built hero differs). A hero without a
  `not-played` or `no-effect` feature has to fight as before at levels 5 and 20.
- `HeroFidelityTest` writes out the count of each grade and the tier of each class at levels 1, 5, 11, 17 and 20. Change
  it on purpose.
- `FeatureFidelityFileTest` holds the table to the seed and each row to its form.

The tests cannot see everything. A `partial` row that became complete stays green, and so does a feature built without
asking the class for it. A played row can be graded `not-played` or `no-effect` and stay green, where the fights of
levels 5 and 20 do not show the feature:

- losing it takes nothing from the hero that the test can see: both Unarmored Defenses, Lay on Hands, Eldritch
  Invocations, Fiend Spells, Metamagic;
- it works between the fights of a day only: Arcane Recovery, Sorcerous Restoration, Natural Recovery;
- the two fights of each scenario do not show it: Persistent Rage, Empowered Strikes, Aura of Courage, Sculpt Spells,
  Nature's Ward, Roving, the Ranger's Epic Boon.

All of these are for the author and the reviewer. A few proofs show in few fights only; the test fights those more often
(`SELDOM`), so that they do not hang on the seed.
