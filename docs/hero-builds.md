# Hero builds

What a hero is built from, which rules it follows, what makes a build legal, and what is still missing.

The engine was ported with heroes that never left the standard array, wore chain mail at best, kept armor their class
cannot wear after a change of class, and cast spells their class does not have. The first package of "hero
correctness" fixed the build side: **what a hero is built from changed; how a fight is played did not** (the turn
policy, movement and what a spell does when cast are as they were, with the one exception of Great Weapon Fighting
below).

## Where the rules come from

The rules are those of the seed (`sim-content/src/main/resources/db`), not of anybody's memory. Structured columns are
read when the catalogs are built: class proficiencies, feature levels, the monk's Martial Arts die, armor, class spell
lists. A number that stands in prose (a critical hit on "18-20", "three Unarmed Strikes", "+2 bonus to attack rolls")
is written in the code beside a quotation of the sentence, and `SqliteContentSourceTest` holds every quotation against
the seed, so a synced seed that changes a sentence fails a test.

Two things are not in the seed and are marked so in the code:

- **What the Strength requirement of heavy armor does.** The seed has the numbers (chain mail 13, splint and plate 15)
  and no text for the consequence. The engine takes 10 ft off the wearer's Speed.
- **Dueling.** The seed's Fighting Style feats are Archery, Defense, Great Weapon Fighting and Two-Weapon Fighting. There
  is no Dueling, so no build has it.

## One way to build a hero

`ClassKit` (`domain.content.build`) holds what a hero of one class is built from at one level: the class data, the
fixed SRD subclass, the class table's values and, for a caster, its spell and gear package. `ClassKit.martial` and
`ClassKit.caster` are the only assembly. The builds the optimizer evolves (`Genomes.build`) and the six fillers of the
reference party (`Fillers`) both go through it, so a filler is the hero the genome of its class, array and gear
compiles to (`FillersTest` compares them number for number).

### Ability scores

A genome assigns the standard array (15, 14, 13, 12, 10, 8) to the six abilities. `AbilityProgression` then adds:

1. **A background**: +2 to the highest score and +1 to the second highest.
2. **An Ability Score Improvement at every level at which the class grants a feat**: +2 to the highest score below 20,
   or, when that score is 19, +1 to it and +1 to the next highest below 20. No score exceeds 20.

The feat levels are read from the seed: 4, 8, 12, 16 and 19 for every class, with 6 and 14 more for the fighter and
10 for the rogue. Level 19 is the Epic Boon, which is not modelled and counts as one more increase.

**The allocation is a fixed function of the scores and the level, not a gene.** A hero always raises what it is best
at. It becomes a choice when feats are built: until then "no feats" means that every feat a class grants is spent on
Ability Score Improvement.

Everything derived from a score follows the raised scores: weapon attack and damage, spell save DC and spell attack,
Armor Class from Dexterity (with the armor's cap), Hit Points from Constitution for every level, saving throws,
initiative, Unarmored Defense, Draconic Resilience, the paladin's aura, Stunning Strike's DC, Dark One's Blessing, and
the description a report gives of a build (`STR 20, CON 20`).

### Armor, shields and weapons

The catalog's armors are studded leather, chain shirt, breastplate, chain mail, **splint and plate**. What a class may
use is read from the seed's proficiency rows:

| Class | Armor | Shield | Weapons |
| --- | --- | --- | --- |
| Fighter, paladin | light, medium, heavy | yes | simple, martial |
| Barbarian, ranger | light, medium | yes | simple, martial |
| Cleric | light, medium | yes | simple |
| Druid | light | yes | simple |
| Bard, warlock | light | no | simple |
| Rogue | light | no | simple; longsword, rapier, scimitar, shortsword, whip, hand crossbow |
| Monk | none | no | simple; scimitar, shortsword, hand crossbow |
| Sorcerer, wizard | none | no | simple |

(The seed stores the rogue's and the monk's single weapons as rows of kind `tool`; they are read as the weapon
proficiencies they are.)

- The proficiency bonus is added to an attack only with a weapon the class is proficient with.
- Armor that asks for more Strength than its wearer has makes the hero 10 ft slower.
- A fighter or a paladin whose genome names no armor wears plate; a rogue or a ranger studded leather; a barbarian
  and a monk none. **Equipment has no price**, so plate is worn at level 3 too.
- **Mage Armor.** A caster whose class has the spell on its list (sorcerer, wizard) and who wears no armor has it cast
  before the first fight whenever it raises its Armor Class: 13 + Dexterity, for one level 1 slot that is gone for the
  day. A Draconic sorcerer with Charisma 17 or more already has at least that from Draconic Resilience and keeps its
  slot.

### Fighting styles

Fighter (level 1), paladin and ranger (level 2) have a style; the levels are the seed's. A Champion has a second one
from level 7.

| Style | Does | For |
| --- | --- | --- |
| Archery | +2 to attack rolls | a ranged weapon |
| Defense | +1 Armor Class | any armor |
| Great Weapon Fighting | a 1 or a 2 on a damage die counts as a 3 | a melee weapon with the Two-Handed or Versatile property held in two hands |
| Two-Weapon Fighting | nothing yet | (no build fights with two weapons) |

- A genome keeps a style only where it does something for its weapon and armor; otherwise it takes Defense. **A
  genome never draws or keeps Two-Weapon Fighting** until fighting with two weapons exists. The API still accepts
  `two-weapon` and answers with the repaired genome.
- Great Weapon Fighting applies to the weapon's own damage dice, the extra dice of a critical hit included, and not
  to dice other features add to the hit (Divine Smite, Hunter's Mark). The sentence allows a wider reading; this is
  the narrower. It is the one change to how a fight is played: a `Feature` hook the weapon attack resolver asks, which
  draws exactly the dice it drew before.
- The Champion's second style is not a choice: it is the first of Defense, Great Weapon Fighting and Archery that
  the build does not have and that does something for it.

### Class numbers

- **Monk.** The Martial Arts die is the seed's (d6, d8 from level 5, d10 from 11, d12 from 17). Flurry of Blows makes
  two Unarmed Strikes for a Focus Point, three from level 10; without it the monk makes one bonus strike.
- **Champion.** A critical hit on 19 or 20 from level 3 and on 18 to 20 from level 15.

### Caster packages

A caster is built from a fixed package (spell selection is not evolved). Every spell is on the class's list in the
seed, and a package holds only the spells the class has a slot for at the level.

| Class | Cantrips | Spells (a level 3 spell from hero level 5) | Weapon | Armor |
| --- | --- | --- | --- | --- |
| Wizard | Fire Bolt, Ray of Frost | Burning Hands, Scorching Ray, Hold Person, Fireball, Hypnotic Pattern | dagger | Mage Armor |
| Sorcerer | Fire Bolt | Burning Hands, Scorching Ray, Hold Person, Fireball | dagger | Draconic Resilience or Mage Armor |
| Cleric | Sacred Flame | Cure Wounds, Healing Word, Guiding Bolt | mace | scale mail, shield |
| Druid | Produce Flame | Cure Wounds, Moonbeam | mace | leather |
| Bard | Starry Wisp | Cure Wounds, Healing Word, Hold Person, Hypnotic Pattern | light crossbow | leather |
| Warlock | Eldritch Blast | Hold Person, Mind Spike, Hypnotic Pattern | dagger | leather |

The paladin carries Bless and Cure Wounds.

- **Bard.** Bless and Haste, its package of old, are not bard spells. The bard list holds no buff the engine plays, so
  the bard heals and controls; the filler in the reference party's `buffer` slot keeps the role's name and no longer
  buffs. Its cantrip is Starry Wisp, not Vicious Mockery: the engine cannot play "Disadvantage on the next attack
  roll", and half a spell is not played.
- **Warlock.** Hold Person takes hold of Humanoids only and no monster of the scenario libraries is one, so Pact Magic
  was never used. Mind Spike and Hypnotic Pattern are on the warlock list and give the slots a use at every level.
- Starry Wisp and Mind Spike are new in the spell catalog. What each does beyond damage concerns light, hiding and
  invisibility, which have nothing to act on in the arena (it is lit, every creature is in view, none is ever
  Invisible).

### The reference party's fillers

| Role | Filler | Array (Str Dex Con Int Wis Cha) | Gear |
| --- | --- | --- | --- |
| tank | Fighter, Champion | 15 13 14 10 12 8 | longsword, plate, shield, Defense |
| sustained-dps | Ranger, Hunter | 10 15 14 8 13 12 | longbow, studded leather, Archery |
| burst | Rogue, Thief | 10 15 13 12 14 8 | rapier, studded leather |
| healer | Cleric, Life | 13 10 14 8 15 12 | the cleric package |
| controller | Wizard, Evoker | 8 13 14 15 12 10 | the wizard package |
| buffer | Bard, Lore | 8 14 13 10 12 15 | the bard package |

Three defects went with this: the fighter had no class table and so no Extra Attack at any level; the casters' spell
lists were the same at every level (a level 3 wizard held Fireball and no spell for its level 1 slots); and the
wizard's array held 14 twice.

## What makes a build legal

`Genomes.repair` makes a genome legal for its class, the same way every time, after every operator:

- a weapon the class is not proficient with gives way to the catalog's first weapon of the same kind (melee or ranged)
  that it is proficient with;
- armor the class is not trained for gives way to the class's default armor; a barbarian and a monk wear none;
- a shield is dropped by a class not trained for shields, and by a build with a two-handed weapon;
- a style goes to a class that has the feature at the level and only where it does something (see above).

`Genomes.build` repairs what it is given, so a genome from a stored report or a caller's own hand compiles to a legal
hero too, and `ClassKit.martial` refuses armor, a shield or a weapon the class may not use. Casters are built from
their package whatever their genome's gear genes say. `GenomeLegalityTest` checks 80,000 random and handed-in genomes
and 120,000 operator steps with a check written apart from the repair, and `CasterPackagesTest` and `FillersTest` hold
every package, every compiled hero and every filler to the seed's class spell lists.

## Known gaps

- **Feats.** Every feat level is an Ability Score Improvement, the Epic Boon included.
- **Dueling** is not in the seed and not built.
- **Fighting with two weapons** does not exist, so Two-Weapon Fighting is never chosen.
- **No operator changes a genome's armor.** A random genome starts with its class's default armor, and mutation has no
  case for armor. Chain shirt, breastplate, chain mail and splint are reached through the API's `armorName` or by a
  change of class, not by the optimizer's own search.
- **Equipment has no price**, so a level 3 fighter wears plate.
- **The Heavy weapon property** (Disadvantage with a heavy weapon below Strength or Dexterity 13) and the monk's
  **Unarmored Movement** are in the seed and not played.
- **Hex** needs its extra damage on spell attacks (Eldritch Blast), which only weapon attacks have today.
- **Spells a subclass adds.** A Fiend warlock always has Burning Hands, Scorching Ray and Fireball prepared, and a Lore
  bard may learn two spells of another list at level 6 (which could be Bless and Haste). Neither is used: packages
  hold spells of the class's own list only.
- **The turn policy does not know Great Weapon Fighting**: it values the weapon at its plain average.
- **The fights of the build sweep are recipes, not legal characters.** `build-sweep.json.gz` holds rogues in chain
  mail and bards with Bless; they are compiled as written, to pin the compilers, and a weapon their class is not
  proficient with attacks without the proficiency bonus.
- **A report carries no rules or engine version.** `version` is the format's. A stored report cannot say which rules
  made it (see below).

## What changed in the numbers

**Stored reports made before this change are not comparable with those made after it.** Every hero number moved. A
report is stored under the key of its request, so asking again overwrites the old report; nothing in a report says
which rules made it.

Mean solo win rate of one sensible build a class (15 in the attack or casting stat; fighter greatsword, ranger
longbow, rogue rapier, paladin longsword and shield, casters as packaged) over the solo library, before and after.
The seeds are the evaluator's and the same on both sides; 400 runs a scenario. The fighter and the paladin wear chain
mail before, the best there was, and plate after (in chain mail the fighter's "after" is 0.47, 0.96, 0.57 and 0.61).

| Build | Level 3 | Level 5 | Level 11 | Level 17 |
| --- | --- | --- | --- | --- |
| fighter | 0.32 -> 0.60 | 0.84 -> 0.98 | 0.02 -> 0.70 | 0.00 -> 0.74 |
| barbarian | 0.70 -> 0.77 | 0.95 -> 1.00 | 0.11 -> 0.55 | 0.07 -> 0.74 |
| rogue | 0.07 -> 0.15 | 0.22 -> 0.56 | 0.00 -> 0.00 | 0.00 -> 0.00 |
| ranger | 0.28 -> 0.50 | 0.84 -> 0.97 | 0.01 -> 0.36 | 0.00 -> 0.47 |
| paladin | 0.53 -> 0.82 | 0.95 -> 0.99 | 0.02 -> 0.28 | 0.01 -> 0.27 |
| monk | 0.15 -> 0.38 | 0.77 -> 0.87 | 0.02 -> 0.62 | 0.10 -> 0.87 |
| wizard | 0.35 -> 0.50 | 0.89 -> 0.95 | 0.08 -> 0.46 | 0.09 -> 0.55 |
| cleric | 0.47 -> 0.52 | 0.76 -> 0.84 | 0.07 -> 0.15 | 0.14 -> 0.42 |
| bard | 0.04 -> 0.05 | 0.14 -> 0.42 | 0.00 -> 0.02 | 0.00 -> 0.08 |
| sorcerer | 0.53 -> 0.60 | 0.97 -> 0.98 | 0.73 -> 0.95 | 0.67 -> 0.92 |
| warlock | 0.12 -> 0.34 | 0.68 -> 0.81 | 0.00 -> 0.41 | 0.00 -> 0.81 |
| druid | 0.49 -> 0.52 | 0.93 -> 0.95 | 0.23 -> 0.34 | 0.25 -> 0.61 |

The rogue still wins nothing at levels 11 and 17: alone it never has Sneak Attack, which is a matter of the turn
policy and not of the build.

The reference party (all fillers, the tank filler in the hero's slot) against the party library, 200 runs a scenario:

| Level | Scenario | R6 | R4 | R3 |
| --- | --- | --- | --- | --- |
| 3 | `horde` | 0.00 -> 0.18 | 0.00 -> 0.45 | 0.00 -> 0.55 |
| 3 | `mixed` | 0.00 -> 0.03 | 0.00 -> 0.07 | 0.00 -> 0.12 |
| 5 | `horde` | 0.88 -> 1.00 | 0.94 -> 1.00 | 0.99 -> 1.00 |
| 5 | `mixed` | 0.58 -> 1.00 | 0.86 -> 1.00 | 0.87 -> 1.00 |
| 11 | `boss-young-dragon` | 0.99 -> 1.00 | 0.51 -> 0.98 | 0.16 -> 0.95 |
| 11 | `troll-pack` | 0.98 -> 1.00 | 0.72 -> 1.00 | 0.34 -> 1.00 |
| 17 | `boss-adult-dragon` | 0.62 -> 1.00 | 0.05 -> 0.79 | 0.01 -> 0.56 |
| 17 | `giant-pack` | 1.00 -> 1.00 | 0.92 -> 1.00 | 0.43 -> 1.00 |

**The scenario libraries were tuned against the heroes of before.** The party library at levels 5, 11 and 17 is now
won almost always, and level 3 still fights the encounters written for level 5. Re-tuning them is separate work, and
the figures above are measured on an engine in which creatures can still share a cell (see
[monster-fidelity.md](monster-fidelity.md#known-defect-creatures-can-share-a-cell)).

Monsters are untouched: all 341 compiled templates are identical before and after, and the golden files of the
monsters and of the fights between written-out stat blocks did not change.
