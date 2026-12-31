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

Taken from the class features alone; chosen spells do not move it. The three words are those of the monsters.

- `full`: no row misses anything.
- `minimal`: more big things are missing (`gap` = `main`) than big things are played (`plays` = `main`).
- `partial`: the rest.

`side` rows never count, so ten small played features cannot hide a missing big one. From level 11 the Spellcasting of a
full caster no longer counts as a big thing played: half of its spell levels or more are missing.

The tier is coarse: for many classes and levels one other weight would change it. A reader should be shown the text first.

## The answer

A hero (a member that named a level) has `hero.fidelity`, with the `tier`, one line of `text` and the `entries`: the
features that miss something, the big gaps first and then by level. The line names the first three big gaps.

No gap is said twice. A row whose `with` names another row that the same hero has a gap in is left out of the entries,
though it still counts for the tier. For a hero whose spells were chosen, the entry about the spells as a whole takes the
place of the Spellcasting or Pact Magic row (the ranger's row stays: it is about its slots), and the entries about single
spells that of the subclass's spell table. Magical Secrets and Magical Discoveries go when the hero named them, and the
line no longer misses "Spells above level 3" for a hero who holds such a spell. The fields are in
[api/openapi.yaml](api/openapi.yaml).

## What favours every hero

These are in no hero's entries, and they make every hero stronger than at the table:

- A hero changes from a sword to a bow and back at no cost, and no arrows, javelins or daggers are counted
  ([hero-play.md](hero-play.md#which-weapon)).
- A hero knows from the first round on what a creature is immune to, what it absorbs and what magic cannot do to it
  ([monster-fidelity.md](monster-fidelity.md#assumptions)). Resistances are not known.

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
asking the class for it. Both are for the author and the reviewer.
